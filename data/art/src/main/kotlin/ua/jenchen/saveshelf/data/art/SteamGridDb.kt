package ua.jenchen.saveshelf.data.art

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

class SteamGridDbAuthException : IOException("SteamGridDB rejected the API key")

/** HTTP GET returning (status, body); the only network seam, so parsing is unit-testable. */
fun interface HttpGet {
    suspend fun get(url: String, headers: Map<String, String>): Pair<Int, String>
}

class OkHttpGet(private val client: OkHttpClient, private val io: CoroutineDispatcher) : HttpGet {
    override suspend fun get(url: String, headers: Map<String, String>): Pair<Int, String> = withContext(io) {
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        client.newCall(request).execute().use { it.code to it.body.string() }
    }
}

/**
 * SteamGridDB API v2 (design §9): title search, then a portrait grid (600×900) for the game.
 * Needs the user's own API key (steamgriddb.com → Preferences → API); the key is never bundled.
 */
class SteamGridDb(
    private val http: HttpGet,
    private val baseUrl: String = "https://www.steamgriddb.com/api/v2",
    private val log: (String) -> Unit = {},
) {
    private val json = Json { ignoreUnknownKeys = true }

    data class Found(val gameName: String, val imageUrl: String)

    /**
     * Best cover for [title] in the [shape] of the label it goes on: wide grids (920×430 / 460×215,
     * logo included) for cartridge labels, square ones (512×512 / 1024×1024) for the near-square
     * DS/3DS card label, portrait 600×900 for boxes and discs. Falls back to the next shape that fits
     * when the preferred one has none.
     */
    suspend fun cover(apiKey: String, title: String, shape: ArtShape = ArtShape.PORTRAIT): Found? {
        val term = searchTerm(title)
        if (term.length < 2) return null
        val games = call<Games>(apiKey, "$baseUrl/search/autocomplete/".toHttpUrl().newBuilder().addPathSegment(term).build().toString()).data
        val game = pickGame(games.map { it.id to it.name }, title) ?: return null
        val order = when (shape) {
            ArtShape.LANDSCAPE -> listOf(LANDSCAPE, PORTRAIT)
            // A portrait cover cropped to a square loses less than a banner letterboxed into one.
            ArtShape.SQUARE -> listOf(SQUARE, PORTRAIT, LANDSCAPE)
            ArtShape.SQUARE_WIDE -> listOf(SQUARE, LANDSCAPE, PORTRAIT)
            ArtShape.PORTRAIT -> listOf(PORTRAIT)
        }
        for (dimensions in order) {
            val gridsUrl = "$baseUrl/grids/game/${game.first}".toHttpUrl().newBuilder()
                .addQueryParameter("dimensions", dimensions)
                .addQueryParameter("types", "static")
                .addQueryParameter("nsfw", "false")
                .addQueryParameter("humor", "false")
                .build().toString()
            val all = call<Grids>(apiKey, gridsUrl).data
            log("grids ${game.second} [$dimensions]: ${all.size} (${all.map { "${it.width}x${it.height}" }.distinct().take(4)})")
            val grid = all.filter { !it.nsfw && !it.humor }.maxByOrNull { it.score }
            if (grid != null) return Found(game.second, grid.thumb ?: grid.url)
        }
        return null
    }

    /** Checks a key with a cheap search; false = rejected. Network errors propagate. */
    suspend fun isValid(apiKey: String): Boolean = runCatching {
        call<Games>(apiKey, "$baseUrl/search/autocomplete/mario")
    }.fold(onSuccess = { true }, onFailure = { if (it is SteamGridDbAuthException) false else throw it })

    private suspend inline fun <reified T> call(apiKey: String, url: String): T {
        val (code, body) = http.get(url, mapOf("Authorization" to "Bearer $apiKey", "User-Agent" to "MemoryCard-Android"))
        if (code == 401 || code == 403) throw SteamGridDbAuthException()
        if (code == 404) return json.decodeFromString("""{"success":true,"data":[]}""")
        if (code !in 200..299) throw IOException("SteamGridDB $code")
        return json.decodeFromString(body)
    }

    companion object {
        const val PORTRAIT = "600x900"
        const val LANDSCAPE = "920x430,460x215"
        const val SQUARE = "512x512,1024x1024"

        /** "LittleBigPlanet™" → "LittleBigPlanet"; trademark signs and file-name tags confuse the search. */
        fun searchTerm(title: String): String =
            title.replace(Regex("""[™®©]"""), "").replace(Regex("""\s*(\([^)]*\)|\[[^]]*])"""), "").trim()

        /**
         * The search result that is the same game: equal base title first, then a result that
         * extends our title ("Eternal Darkness" → "… Sanity's Requiem", "Four Swords Adventures" →
         * "The Legend of Zelda: …"). A result shorter than our title is never taken: "Super Mario
         * Advance" is a different game from "Super Mario Advance 2". Never just "the first hit".
         */
        fun pickGame(results: List<Pair<Long, String>>, title: String): Pair<Long, String>? {
            val wanted = BoxartMatcher.base(searchTerm(title))
            if (wanted.isEmpty()) return null
            results.firstOrNull { BoxartMatcher.base(it.second) == wanted }?.let { return it }
            if (wanted.length < 6) return null
            return results.firstOrNull { r ->
                val b = BoxartMatcher.base(r.second)
                b.length > wanted.length && (b.startsWith(wanted) || b.endsWith(wanted))
            }
        }
    }

    @Serializable private class Games(val data: List<Game> = emptyList())
    @Serializable private class Game(val id: Long, val name: String)
    @Serializable private class Grids(val data: List<Grid> = emptyList())
    @Serializable private class Grid(
        val url: String,
        val thumb: String? = null,
        val score: Int = 0,
        val nsfw: Boolean = false,
        val humor: Boolean = false,
        val width: Int = 0,
        val height: Int = 0,
    )
}
