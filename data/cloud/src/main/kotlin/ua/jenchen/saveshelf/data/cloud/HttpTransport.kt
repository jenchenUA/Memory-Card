package ua.jenchen.saveshelf.data.cloud

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import java.io.IOException

class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val contentType: String? = null,
)

class HttpResponse(val code: Int, val headers: Map<String, String>, val body: ByteArray) {
    val isSuccessful get() = code in 200..299
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    fun text() = body.toString(Charsets.UTF_8)
}

/** The only place that touches the network, so DriveCloudProvider is testable against a fake Drive. */
fun interface HttpTransport {
    suspend fun execute(request: HttpRequest): HttpResponse
}

class OkHttpTransport(private val client: OkHttpClient, private val io: CoroutineDispatcher) : HttpTransport {
    override suspend fun execute(request: HttpRequest): HttpResponse = withContext(io) {
        val body = request.body?.toRequestBody(request.contentType?.toMediaTypeOrNull())
            ?: if (request.method in setOf("POST", "PUT", "PATCH")) ByteArray(0).toRequestBody(null) else null
        val okRequest = Request.Builder().url(request.url).method(request.method, body).apply {
            request.headers.forEach { (k, v) -> header(k, v) }
        }.build()
        try {
            client.newCall(okRequest).execute().use { r ->
                HttpResponse(r.code, r.headers.toMap(), r.body.bytes())
            }
        } catch (e: IOException) {
            throw IOException("No connection to Google Drive: ${e.message}", e)
        }
    }
}
