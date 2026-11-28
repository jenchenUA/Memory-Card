package ua.jenchen.saveshelf.data.cloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * In-memory Google Drive v3 speaking the subset of the REST API that [DriveCloudProvider] uses:
 * files.list (appProperties queries, paging), files.get alt=media, files.create (metadata only),
 * files.update (PATCH), resumable upload, changes.getStartPageToken, changes.list.
 */
class FakeDrive(private val pageSize: Int = 2) : HttpTransport {
    class File(val id: String, var name: String, var description: String?, val appProperties: Map<String, String>, var content: ByteArray = ByteArray(0))

    val files = linkedMapOf<String, File>()
    private val changes = mutableListOf<String>() // file ids in change order; token = index
    private val sessions = hashMapOf<String, JsonObject>()
    private var nextId = 0
    var validToken = "token-1"
    val requests = mutableListOf<String>()

    override suspend fun execute(request: HttpRequest): HttpResponse {
        val url = request.url.toHttpUrl()
        requests += "${request.method} ${url.encodedPath}"
        if (request.headers["Authorization"] != "Bearer $validToken") return resp(401, """{"error":"invalid"}""")
        val path = url.encodedPath
        val body = request.body?.toString(Charsets.UTF_8)
        return when {
            request.method == "GET" && path == "/drive/v3/changes/startPageToken" -> resp(200, """{"startPageToken":"${changes.size}"}""")
            request.method == "GET" && path == "/drive/v3/changes" -> listChanges(url.queryParameter("pageToken")!!.toInt())
            request.method == "GET" && path == "/drive/v3/files" -> list(url.queryParameter("q").orEmpty(), url.queryParameter("pageToken")?.toInt() ?: 0)
            request.method == "GET" && path.startsWith("/drive/v3/files/") && url.queryParameter("alt") == "media" ->
                files[path.removePrefix("/drive/v3/files/")]?.let { HttpResponse(200, emptyMap(), it.content) } ?: resp(404, "{}")
            request.method == "POST" && path == "/drive/v3/files" -> create(Json.parseToJsonElement(body!!).jsonObject, ByteArray(0))
            request.method == "PATCH" && path.startsWith("/drive/v3/files/") -> {
                val f = files[path.removePrefix("/drive/v3/files/")] ?: return resp(404, "{}")
                Json.parseToJsonElement(body!!).jsonObject["description"]?.jsonPrimitive?.content?.let { f.description = it }
                changes += f.id
                resp(200, """{"id":"${f.id}"}""")
            }
            request.method == "DELETE" && path.startsWith("/drive/v3/files/") -> {
                val f = files.remove(path.removePrefix("/drive/v3/files/")) ?: return resp(404, """{"error":{"code":404,"message":"File not found"}}""")
                changes += f.id
                HttpResponse(204, emptyMap(), ByteArray(0))
            }
            request.method == "POST" && path == "/upload/drive/v3/files" && url.queryParameter("uploadType") == "resumable" -> {
                val session = "s${++nextId}"
                sessions[session] = Json.parseToJsonElement(body!!).jsonObject
                HttpResponse(200, mapOf("Location" to "${url.scheme}://${url.host}/upload/drive/v3/files?uploadType=resumable&upload_id=$session"), ByteArray(0))
            }
            request.method == "PUT" && path == "/upload/drive/v3/files" -> {
                val meta = sessions.remove(url.queryParameter("upload_id")) ?: return resp(404, "{}")
                create(meta, request.body ?: ByteArray(0))
            }
            else -> resp(400, """{"error":"unsupported ${request.method} $path"}""")
        }
    }

    private fun create(meta: JsonObject, content: ByteArray): HttpResponse {
        val props = meta["appProperties"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty()
        props.forEach { (k, v) -> require((k + v).toByteArray().size <= 124) { "appProperty too long: $k" } }
        val f = File("f${++nextId}", meta["name"]!!.jsonPrimitive.content, meta["description"]?.jsonPrimitive?.content, props, content)
        files[f.id] = f
        changes += f.id
        return resp(200, """{"id":"${f.id}"}""")
    }

    private fun list(q: String, offset: Int): HttpResponse {
        val conditions = Regex("""appProperties has \{ key='([^']*)' and value='([^']*)' \}""").findAll(q).map { it.groupValues[1] to it.groupValues[2] }.toList()
        val matching = files.values.filter { f -> conditions.all { (k, v) -> f.appProperties[k] == v } }
        val page = matching.drop(offset).take(pageSize)
        val next = if (offset + pageSize < matching.size) offset + pageSize else null
        val json = buildJsonObject {
            put("files", buildJsonArray { page.forEach { add(fileJson(it)) } })
            next?.let { put("nextPageToken", it.toString()) }
        }
        return resp(200, json.toString())
    }

    private fun listChanges(from: Int): HttpResponse {
        val slice = changes.drop(from).take(pageSize)
        val end = from + slice.size
        val json = buildJsonObject {
            put("changes", buildJsonArray {
                slice.forEach { id -> add(buildJsonObject { put("fileId", id); files[id]?.let { put("file", fileJson(it)) } }) }
            })
            if (end < changes.size) put("nextPageToken", end.toString()) else put("newStartPageToken", end.toString())
        }
        return resp(200, json.toString())
    }

    private fun fileJson(f: File) = buildJsonObject {
        put("id", f.id)
        put("name", f.name)
        f.description?.let { put("description", it) }
        put("appProperties", buildJsonObject { f.appProperties.forEach { (k, v) -> put(k, v) } })
    }

    private fun resp(code: Int, body: String) = HttpResponse(code, emptyMap(), body.toByteArray())
}
