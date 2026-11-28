package ua.jenchen.saveshelf.data.art

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.jenchen.saveshelf.core.model.ConsoleId

class BoxartMatcherTest {
    private val gba = listOf(
        "Mother 3 (Japan)",
        "Final Fantasy VI Advance (USA)",
        "Final Fantasy VI Advance (Europe) (En,Fr,De,Es,It)",
        "Legend of Zelda, The - The Minish Cap (USA)",
        "Legend of Zelda, The - The Minish Cap (Europe) (En,Fr,De,Es,It)",
        "Super Mario Advance 2 - Super Mario World (USA, Australia)",
    )

    @Test
    fun `retroarch file stem matches directly, hacks and patches stripped`() {
        assertEquals("Mother 3 (Japan)", BoxartMatcher.match(gba, "Mother 3", "Japan", "Mother 3 (Japan) [T-En by Chewy & Jeffman & Tomato v1.3a]"))
        assertEquals("Legend of Zelda, The - The Minish Cap (USA)", BoxartMatcher.match(gba, "x", null, "Legend of Zelda, The - The Minish Cap (USA) (patched)"))
    }

    @Test
    fun `title match prefers the save's region`() {
        assertEquals("Final Fantasy VI Advance (Europe) (En,Fr,De,Es,It)", BoxartMatcher.match(gba, "Final Fantasy VI Advance", "Europe"))
        assertEquals("Final Fantasy VI Advance (USA)", BoxartMatcher.match(gba, "Final Fantasy VI Advance", null))
    }

    @Test
    fun `article moved to the front still matches`() {
        assertEquals("Legend of Zelda, The - The Minish Cap (USA)", BoxartMatcher.match(gba, "The Legend of Zelda - The Minish Cap", "USA"))
    }

    @Test
    fun `redump names with language lists match by title and region`() {
        val psp = listOf("LittleBigPlanet (USA) (En,Fr,De,Es,It,Pt)", "LittleBigPlanet (Europe, Australia) (En,Fr,De,Es,It,Nl,Pt,Sv,No,Da,Fi,Pl,Ru)", "LittleBigPlanet Portable (Japan)")
        assertEquals(psp[1], BoxartMatcher.match(psp, "LittleBigPlanet™", "Europe"))
    }

    @Test
    fun `wii and gamecube titles from save metadata match`() {
        val wii = listOf("New Super Mario Bros. Wii (USA) (En,Fr,Es)", "New Super Mario Bros. Wii (Europe) (En,Fr,De,Es,It)")
        assertEquals(wii[0], BoxartMatcher.match(wii, "New Super Mario Bros. Wii", "USA"))
        val gc = listOf("Legend of Zelda, The - Four Swords Adventures (USA)")
        // The .gci comment says only "Four Swords Adventures".
        assertEquals(gc[0], BoxartMatcher.match(gc, "Four Swords Adventures", "USA"))
    }

    @Test
    fun `unrelated titles do not match`() {
        assertNull(BoxartMatcher.match(gba, "EarthBound", "USA"))
        assertNull(BoxartMatcher.match(gba, "Mo", null))
    }

    @Test
    fun `url keeps libretro's spelling`() {
        assertEquals(
            "https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Super_Nintendo_Entertainment_System/master/Named_Boxarts/Super%20Metroid%20(Japan,%20USA)%20(En,Ja).png",
            BoxartMatcher.url(ConsoleId.SNES.libretroRepo()!!, "Super Metroid (Japan, USA) (En,Ja)"),
        )
    }

    @Test
    fun `direct candidates start with the rom name and fall back to no-intro title with region`() {
        val c = BoxartMatcher.directCandidates("The Legend of Zelda - The Minish Cap", "USA", "Legend of Zelda, The - The Minish Cap (USA) (patched)")
        assertEquals("Legend of Zelda, The - The Minish Cap (USA) (patched)", c.first())
        assertTrue("Legend of Zelda, The - The Minish Cap (USA)" in c)
        assertEquals(listOf("LittleBigPlanet (Europe)", "LittleBigPlanet (USA)", "LittleBigPlanet (Japan)"), BoxartMatcher.directCandidates("LittleBigPlanet™", "Europe", null))
    }
}
