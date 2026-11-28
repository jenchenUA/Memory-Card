package ua.jenchen.saveshelf.data.art

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.time.Clock

/**
 * Names of the boxarts in one libretro-thumbnails repository, from the GitHub trees API
 * (two requests per console), cached as a text file for [maxAgeMs]. GitHub allows 60
 * unauthenticated requests per hour per IP — plenty for a handful of consoles a month.
 */
class BoxartIndex(
    private val client: OkHttpClient,
    private val dir: File,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    private val maxAgeMs: Long = 30L * 24 * 60 * 60 * 1000,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Null when the list could not be fetched and nothing is cached (try again later). */
    suspend fun names(repo: String): Set<String>? = withContext(io) {
        val cache = File(dir, "$repo.txt")
        val fresh = cache.exists() && clock.millis() - cache.lastModified() < maxAgeMs
        if (fresh) return@withContext cache.readLines().toSet()
        val fetched = runCatching { fetch(repo) }
            .onFailure { android.util.Log.w("MemoryCard", "Boxart list for $repo failed", it) }
            .getOrNull()
        if (fetched != null) {
            dir.mkdirs()
            val tmp = File(dir, "$repo.txt.tmp")
            tmp.writeText(fetched.joinToString("\n"))
            tmp.renameTo(cache)
            fetched.toSet()
        } else {
            cache.takeIf { it.exists() }?.readLines()?.toSet()
        }
    }

    /** Whether a boxart file exists (raw.githubusercontent.com — no API rate limit). */
    suspend fun exists(repo: String, name: String): Boolean = withContext(io) {
        val request = Request.Builder().url(BoxartMatcher.url(repo, name)).head().header("User-Agent", "MemoryCard-Android").build()
        runCatching { client.newCall(request).execute().use { it.isSuccessful } }.getOrDefault(false)
    }

    private fun fetch(repo: String): List<String> {
        val root = tree("https://api.github.com/repos/libretro-thumbnails/$repo/git/trees/master")
        val boxarts = root.tree.firstOrNull { it.path == "Named_Boxarts" && it.type == "tree" } ?: return emptyList()
        return tree("https://api.github.com/repos/libretro-thumbnails/$repo/git/trees/${boxarts.sha}")
            .tree.filter { it.type == "blob" && it.path.endsWith(".png") }
            .map { it.path.removeSuffix(".png") }
    }

    private fun tree(url: String): Tree {
        val request = Request.Builder().url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "MemoryCard-Android")
            .build()
        client.newCall(request).execute().use { r ->
            check(r.isSuccessful) { "GitHub ${r.code}" }
            return json.decodeFromString(Tree.serializer(), r.body.string())
        }
    }

    @Serializable
    private class Tree(val tree: List<Entry> = emptyList())

    @Serializable
    private class Entry(val path: String, val type: String, val sha: String)
}
