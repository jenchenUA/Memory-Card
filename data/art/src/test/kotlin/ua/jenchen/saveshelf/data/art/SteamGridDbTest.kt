package ua.jenchen.saveshelf.data.art

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SteamGridDbTest {
    private val requests = mutableListOf<Pair<String, Map<String, String>>>()

    private fun api(vararg routes: Pair<String, Pair<Int, String>>) = SteamGridDb({ url, headers ->
        requests += url to headers
        routes.firstOrNull { url.contains(it.first) }?.second ?: (404 to "")
    }, baseUrl = "https://sgdb.test/api/v2")

    @Test
    fun `finds the matching game and its best portrait grid`() = runTest {
        val sgdb = api(
            "search/autocomplete/LittleBigPlanet" to (200 to """{"success":true,"data":[{"id":7,"name":"LittleBigPlanet 3"},{"id":5,"name":"LittleBigPlanet"}]}"""),
            "grids/game/5" to (200 to """{"success":true,"data":[
                {"url":"https://cdn/a.png","thumb":"https://cdn/ta.png","score":3,"nsfw":false,"humor":false},
                {"url":"https://cdn/b.png","thumb":"https://cdn/tb.png","score":9,"nsfw":false,"humor":false},
                {"url":"https://cdn/c.png","score":99,"nsfw":true,"humor":false}]}"""),
        )
        val found = sgdb.cover("key", "LittleBigPlanet™")
        assertEquals(SteamGridDb.Found("LittleBigPlanet", "https://cdn/tb.png"), found)
        assertEquals("Bearer key", requests.first().second["Authorization"])
        assertTrue(requests.last().first.contains("dimensions=600x900"))
    }

    @Test
    fun `no plausible match means no cover, not the first hit`() = runTest {
        val sgdb = api("search/autocomplete/EarthBound" to (200 to """{"success":true,"data":[{"id":1,"name":"Mother 3"}]}"""))
        assertNull(sgdb.cover("key", "EarthBound"))
    }

    @Test
    fun `subtitle-only titles from saves still match`() {
        val results = listOf(1L to "The Legend of Zelda: Four Swords Adventures", 2L to "Four Swords")
        assertEquals(1L, SteamGridDb.pickGame(results, "Four Swords Adventures")?.first)
    }

    @Test(expected = SteamGridDbAuthException::class)
    fun `rejected key is reported as such`() = runTest {
        api("search" to (401 to """{"success":false}""")).cover("bad", "Mario Party 9")
    }

    @Test
    fun `key check distinguishes a bad key`() = runTest {
        assertFalse(api("search" to (401 to "")).isValid("bad"))
        assertTrue(api("search" to (200 to """{"success":true,"data":[]}""")).isValid("good"))
    }

    @Test
    fun `search term drops trademark signs and tags`() {
        assertEquals("LittleBigPlanet", SteamGridDb.searchTerm("LittleBigPlanet™"))
        assertEquals("Mother 3", SteamGridDb.searchTerm("Mother 3 (Japan) [T-En]"))
    }

    @Test
    fun `cartridges ask for landscape covers and fall back to portrait`() = runTest {
        val sgdb = api(
            "search/autocomplete/EarthBound" to (200 to """{"success":true,"data":[{"id":3,"name":"EarthBound"}]}"""),
            "dimensions=920x430" to (200 to """{"success":true,"data":[]}"""),
            "dimensions=600x900" to (200 to """{"success":true,"data":[{"url":"https://cdn/p.png","score":1}]}"""),
        )
        assertEquals("https://cdn/p.png", sgdb.cover("key", "EarthBound", ArtShape.LANDSCAPE)?.imageUrl)
        assertTrue(requests.any { it.first.contains("dimensions=920x430") })
    }

    @Test
    fun `landscape cover is used when there is one`() = runTest {
        val sgdb = api(
            "search/autocomplete/EarthBound" to (200 to """{"success":true,"data":[{"id":3,"name":"EarthBound"}]}"""),
            "dimensions=920x430" to (200 to """{"success":true,"data":[{"url":"https://cdn/wide.png","score":5}]}"""),
        )
        assertEquals("https://cdn/wide.png", sgdb.cover("key", "EarthBound", ArtShape.LANDSCAPE)?.imageUrl)
    }

    @Test
    fun `ds cards ask for square covers first, then portrait, then wide`() = runTest {
        val sgdb = api(
            "search/autocomplete/Chrono" to (200 to """{"success":true,"data":[{"id":7,"name":"Chrono Trigger"}]}"""),
            "dimensions=512x512" to (200 to """{"success":true,"data":[{"url":"https://cdn/sq.png","score":3}]}"""),
        )
        assertEquals("https://cdn/sq.png", sgdb.cover("key", "Chrono Trigger", ArtShape.SQUARE)?.imageUrl)
        assertTrue(requests.first { it.first.contains("/grids/") }.first.contains("dimensions=512x512"))
    }

    @Test
    fun `without a square cover a ds card takes a portrait one before a banner`() = runTest {
        val sgdb = api(
            "search/autocomplete/Chrono" to (200 to """{"success":true,"data":[{"id":7,"name":"Chrono Trigger"}]}"""),
            "dimensions=512x512" to (200 to """{"success":true,"data":[]}"""),
            "dimensions=600x900" to (200 to """{"success":true,"data":[{"url":"https://cdn/p.png","score":1}]}"""),
            "dimensions=920x430" to (200 to """{"success":true,"data":[{"url":"https://cdn/wide.png","score":9}]}"""),
        )
        assertEquals("https://cdn/p.png", sgdb.cover("key", "Chrono Trigger", ArtShape.SQUARE)?.imageUrl)
    }

    @Test
    fun `snes asks for a square cover first and falls back to a banner, not a portrait box`() = runTest {
        val sgdb = api(
            "search/autocomplete/EarthBound" to (200 to """{"success":true,"data":[{"id":3,"name":"EarthBound"}]}"""),
            "dimensions=512x512" to (200 to """{"success":true,"data":[]}"""),
            "dimensions=920x430" to (200 to """{"success":true,"data":[{"url":"https://cdn/wide.png","score":2}]}"""),
            "dimensions=600x900" to (200 to """{"success":true,"data":[{"url":"https://cdn/p.png","score":9}]}"""),
        )
        assertEquals("https://cdn/wide.png", sgdb.cover("key", "EarthBound", ArtShape.SQUARE_WIDE)?.imageUrl)
        assertEquals(ArtShape.SQUARE_WIDE, ua.jenchen.saveshelf.core.model.ConsoleId.SNES.artShape())
    }

    @Test
    fun `a shorter title of the series is not the same game`() {
        val results = listOf(1L to "Super Mario Advance", 2L to "Super Mario World")
        assertNull(SteamGridDb.pickGame(results, "Super Mario Advance 2 - Super Mario World"))
        assertEquals(9L, SteamGridDb.pickGame(listOf(9L to "Eternal Darkness: Sanity's Requiem"), "Eternal Darkness")?.first)
    }
}
