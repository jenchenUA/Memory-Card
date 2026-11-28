package ua.jenchen.saveshelf.data.art

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Fallback cover source: libretro-thumbnails files on raw.githubusercontent.com, checked by exact
 * name only (no GitHub API, no rate limit). RetroArch names saves after the ROM, and thumbnails
 * are named after ROMs too, so the save's file name is usually the thumbnail name.
 */
class LibretroThumbnails(private val client: OkHttpClient, private val io: CoroutineDispatcher) {
    suspend fun exists(repo: String, name: String): Boolean = withContext(io) {
        val request = Request.Builder().url(BoxartMatcher.url(repo, name)).head().header("User-Agent", "MemoryCard-Android").build()
        runCatching { client.newCall(request).execute().use { it.isSuccessful } }.getOrDefault(false)
    }
}
