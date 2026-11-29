package ua.jenchen.saveshelf.data.cloud

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import ua.jenchen.saveshelf.core.sync.ChangePage
import ua.jenchen.saveshelf.core.sync.CloudProvider
import ua.jenchen.saveshelf.core.sync.RemoteSave
import ua.jenchen.saveshelf.core.sync.SaveMeta
import ua.jenchen.saveshelf.core.sync.VersionMeta
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/** OAuth access token for the drive.appdata scope. */
interface DriveTokenProvider {
    suspend fun token(): String

    /** Called when Drive answered 401 with [token]; the next [token] call must fetch a fresh one. */
    suspend fun invalidate(token: String)
}

class DriveAuthException(message: String) : IOException(message)

/**
 * [CloudProvider] on Google Drive REST v3, in the hidden appDataFolder (scope drive.appdata, design §6).
 *
 * Layout — flat, no folders (ADR-019): one meta file per save and one file per version, told apart by
 * appProperties, so a single files.list returns everything with no per-file downloads:
 * - `meta-<saveId>`: appProperties {type=meta, saveId}; the SaveMeta JSON in `description`.
 * - `<saveId>-<versionId>`: appProperties {type=version, saveId, versionId, parents, contentHash,
 *   blobSha256, deviceId, createdAt, size}; the blob as content. Never modified after upload.
 */
class DriveCloudProvider(
    private val http: HttpTransport,
    private val tokens: DriveTokenProvider,
    private val baseUrl: String = "https://www.googleapis.com",
) : CloudProvider {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    /** versionId / meta saveId → Drive file id, filled by listings; avoids a lookup per download. */
    private val fileIds = ConcurrentHashMap<String, String>()

    override suspend fun listChanges(token: String?): ChangePage {
        if (token == null) {
            val start = startPageToken() // taken first, so nothing changed during the listing is missed
            return ChangePage(group(listFiles("trashed = false")), start)
        }
        val changedSaveIds = linkedSetOf<String>()
        var pageToken: String = token
        var newStart: String? = null
        while (newStart == null) {
            val url = api("drive/v3/changes")
                .addQueryParameter("pageToken", pageToken)
                .addQueryParameter("spaces", "appDataFolder")
                .addQueryParameter("fields", "nextPageToken,newStartPageToken,changes(fileId,removed,file(appProperties))")
                .addQueryParameter("pageSize", "1000")
                .build()
            val page = json.decodeFromString<ChangeList>(call("GET", url).text())
            page.changes.mapNotNullTo(changedSaveIds) { it.file?.appProperties?.get(P_SAVE_ID) }
            newStart = page.newStartPageToken
            pageToken = page.nextPageToken ?: newStart ?: break
        }
        val saves = changedSaveIds.flatMap { id -> listFiles("trashed = false and appProperties has { key='$P_SAVE_ID' and value='$id' }") }
        return ChangePage(group(saves), newStart ?: token)
    }

    override suspend fun putMeta(meta: SaveMeta) {
        val description = json.encodeToString(SaveMeta.serializer(), meta)
        val existing = fileIds["meta:${meta.saveId}"]
            ?: listFiles("trashed = false and appProperties has { key='$P_TYPE' and value='meta' } and appProperties has { key='$P_SAVE_ID' and value='${meta.saveId}' }")
                .firstOrNull()?.id
        if (existing != null) {
            call("PATCH", api("drive/v3/files/$existing").build(), jsonBody(DriveFileMetadata(description = description)))
            return
        }
        val created = DriveFileMetadata(
            name = "meta-${meta.saveId}",
            parents = listOf("appDataFolder"),
            description = description,
            appProperties = mapOf(P_TYPE to "meta", P_SAVE_ID to meta.saveId),
        )
        val file = json.decodeFromString<DriveFile>(call("POST", api("drive/v3/files").addQueryParameter("fields", "id").build(), jsonBody(created)).text())
        fileIds["meta:${meta.saveId}"] = file.id
    }

    override suspend fun upload(version: VersionMeta, data: InputStream) {
        val bytes = data.use { it.readBytes() }
        val metadata = DriveFileMetadata(
            name = "${version.saveId}-${version.versionId}",
            parents = listOf("appDataFolder"),
            appProperties = mapOf(
                P_TYPE to "version",
                P_SAVE_ID to version.saveId,
                P_VERSION_ID to version.versionId,
                P_PARENTS to version.parentVersionIds.joinToString(","),
                P_CONTENT_HASH to version.contentHash,
                P_BLOB_SHA to version.blobSha256,
                P_DEVICE to version.deviceId,
                P_CREATED to version.createdAt.toString(),
                P_SIZE to version.sizeBytes.toString(),
                P_SAVED to version.savedAt.toString(),
            ),
        )
        // Resumable upload (design §6): one session request, then the bytes. Works for any size.
        val session = call(
            "POST",
            api("upload/drive/v3/files").addQueryParameter("uploadType", "resumable").addQueryParameter("fields", "id").build(),
            jsonBody(metadata),
            extraHeaders = mapOf("X-Upload-Content-Type" to "application/octet-stream", "X-Upload-Content-Length" to bytes.size.toString()),
        )
        val location = session.header("Location") ?: throw IOException("Drive returned no upload address")
        val done = call("PUT", location.toHttpUrl(), Body(bytes, "application/octet-stream"))
        json.decodeFromString<DriveFile>(done.text()).id.let { fileIds[version.versionId] = it }
    }

    override suspend fun download(saveId: String, versionId: String): InputStream {
        val id = fileIds[versionId]
            ?: listFiles("trashed = false and appProperties has { key='$P_VERSION_ID' and value='$versionId' }").firstOrNull()?.id
            ?: throw IOException("Version $versionId is not in Drive")
        val response = call("GET", api("drive/v3/files/$id").addQueryParameter("alt", "media").build())
        return ByteArrayInputStream(response.body)
    }

    override suspend fun deleteVersion(saveId: String, versionId: String) {
        val id = fileIds[versionId]
            ?: listFiles("trashed = false and appProperties has { key='$P_VERSION_ID' and value='$versionId' }").firstOrNull()?.id
            ?: return
        deleteFile(id)
        fileIds.remove(versionId)
    }

    override suspend fun deleteSave(saveId: String) {
        val files = listFiles("trashed = false and appProperties has { key='$P_SAVE_ID' and value='$saveId' }")
        // Versions first, meta last: an interrupted run leaves a tombstone the next run finishes.
        files.sortedBy { it.appProperties[P_TYPE] == "meta" }.forEach { deleteFile(it.id) }
        fileIds.remove("meta:$saveId")
        files.mapNotNull { it.appProperties[P_VERSION_ID] }.forEach { fileIds.remove(it) }
    }

    /** Permanent delete (appDataFolder files have no trash). Already gone is not an error. */
    private suspend fun deleteFile(id: String) {
        try {
            call("DELETE", api("drive/v3/files/$id").build())
        } catch (e: IOException) {
            if (e !is DriveAuthException && e.message?.startsWith("Google Drive 404") == true) return
            throw e
        }
    }

    // --- listing ---

    private suspend fun startPageToken(): String {
        val url = api("drive/v3/changes/startPageToken").addQueryParameter("spaces", "appDataFolder").build()
        return json.decodeFromString<StartPageToken>(call("GET", url).text()).startPageToken
    }

    private suspend fun listFiles(query: String): List<DriveFile> {
        val files = mutableListOf<DriveFile>()
        var pageToken: String? = null
        do {
            val url = api("drive/v3/files")
                .addQueryParameter("spaces", "appDataFolder")
                .addQueryParameter("q", query)
                .addQueryParameter("fields", "nextPageToken,files(id,name,description,appProperties)")
                .addQueryParameter("pageSize", "1000")
                .apply { pageToken?.let { addQueryParameter("pageToken", it) } }
                .build()
            val page = json.decodeFromString<FileList>(call("GET", url).text())
            files += page.files
            pageToken = page.nextPageToken
        } while (pageToken != null)
        return files
    }

    private fun group(files: List<DriveFile>): List<RemoteSave> {
        val bySave = files.groupBy { it.appProperties[P_SAVE_ID] }.filterKeys { it != null }
        return bySave.mapNotNull { (saveId, group) ->
            val metaFile = group.firstOrNull { it.appProperties[P_TYPE] == "meta" } ?: return@mapNotNull null // meta comes first; a version without it is a half-finished upload
            metaFile.id.let { fileIds["meta:$saveId"] = it }
            val meta = runCatching { json.decodeFromString(SaveMeta.serializer(), metaFile.description.orEmpty()) }.getOrNull() ?: return@mapNotNull null
            val versions = group.filter { it.appProperties[P_TYPE] == "version" }.mapNotNull { f ->
                fileIds[f.appProperties[P_VERSION_ID] ?: return@mapNotNull null] = f.id
                f.toVersion()
            }
            RemoteSave(meta, versions)
        }
    }

    private fun DriveFile.toVersion(): VersionMeta? {
        val p = appProperties
        return VersionMeta(
            versionId = p[P_VERSION_ID] ?: return null,
            saveId = p[P_SAVE_ID] ?: return null,
            parentVersionIds = p[P_PARENTS].orEmpty().split(',').filter { it.isNotEmpty() },
            contentHash = p[P_CONTENT_HASH] ?: return null,
            blobSha256 = p[P_BLOB_SHA] ?: return null,
            sizeBytes = p[P_SIZE]?.toLongOrNull() ?: 0,
            deviceId = p[P_DEVICE].orEmpty(),
            createdAt = p[P_CREATED]?.toLongOrNull() ?: 0,
            savedAt = p[P_SAVED]?.toLongOrNull() ?: 0,
        )
    }

    // --- HTTP ---

    private class Body(val bytes: ByteArray, val contentType: String)

    private fun jsonBody(metadata: DriveFileMetadata) =
        Body(json.encodeToString(DriveFileMetadata.serializer(), metadata).toByteArray(), "application/json; charset=UTF-8")

    private fun api(path: String): HttpUrl.Builder = "$baseUrl/$path".toHttpUrl().newBuilder()

    /** Authorized call; retries once with a fresh token after 401. Non-2xx → exception with Drive's message. */
    private suspend fun call(method: String, url: HttpUrl, body: Body? = null, extraHeaders: Map<String, String> = emptyMap()): HttpResponse {
        repeat(2) { attempt ->
            val token = tokens.token()
            val response = http.execute(
                HttpRequest(method, url.toString(), extraHeaders + ("Authorization" to "Bearer $token"), body?.bytes, body?.contentType),
            )
            if (response.code == 401 && attempt == 0) {
                tokens.invalidate(token)
                return@repeat
            }
            if (response.code == 401) throw DriveAuthException("Google Drive refused access, sign in again")
            if (!response.isSuccessful) throw IOException(describeError(response))
            return response
        }
        error("unreachable")
    }

    /** Drive's JSON error → a short message; the known setup mistakes get a hint. */
    private fun describeError(response: HttpResponse): String {
        val error = runCatching { json.decodeFromString<ErrorBody>(response.text()).error }.getOrNull()
        val reasons = error?.errors.orEmpty().map { it.reason } + listOfNotNull(error?.status)
        return when {
            "accessNotConfigured" in reasons || "SERVICE_DISABLED" in reasons ->
                "Google Drive API is not enabled in the Google Cloud project (APIs & Services → Library → Google Drive API → Enable)"
            "storageQuotaExceeded" in reasons -> "Google Drive is out of space"
            response.code == 429 || "rateLimitExceeded" in reasons || "userRateLimitExceeded" in reasons ->
                "Google Drive is rate limiting requests, try again in a minute"
            else -> "Google Drive ${response.code}: ${error?.message ?: response.text().take(200)}"
        }
    }

    @Serializable
    private class ErrorBody(val error: ErrorDetail? = null)

    @Serializable
    private class ErrorDetail(val code: Int = 0, val message: String? = null, val status: String? = null, val errors: List<ErrorReason> = emptyList())

    @Serializable
    private class ErrorReason(val reason: String = "")

    @Serializable
    private class StartPageToken(val startPageToken: String)

    @Serializable
    internal class DriveFile(
        val id: String,
        val name: String? = null,
        val description: String? = null,
        val appProperties: Map<String, String> = emptyMap(),
    )

    @Serializable
    private class FileList(val files: List<DriveFile> = emptyList(), val nextPageToken: String? = null)

    @Serializable
    private class Change(val fileId: String? = null, val removed: Boolean = false, val file: DriveFile? = null)

    @Serializable
    private class ChangeList(val changes: List<Change> = emptyList(), val nextPageToken: String? = null, val newStartPageToken: String? = null)

    @Serializable
    internal class DriveFileMetadata(
        val name: String? = null,
        val parents: List<String>? = null,
        val description: String? = null,
        val appProperties: Map<String, String>? = null,
    )

    companion object {
        const val SCOPE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
        private const val P_TYPE = "type"
        private const val P_SAVE_ID = "saveId"
        private const val P_VERSION_ID = "versionId"
        private const val P_PARENTS = "parents"
        private const val P_CONTENT_HASH = "contentHash"
        private const val P_BLOB_SHA = "blobSha256"
        private const val P_DEVICE = "deviceId"
        private const val P_CREATED = "createdAt"
        private const val P_SIZE = "size"
        private const val P_SAVED = "savedAt"
    }
}
