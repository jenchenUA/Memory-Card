package ua.jenchen.saveshelf.data.art

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.jenchen.saveshelf.core.model.ConsoleId

class BoxartMatcherTest {
    @Test
    fun `rom name candidates strip hacks and patches`() {
        assertEquals(
            listOf("Mother 3 (Japan) [T-En by Chewy _ Jeffman _ Tomato v1.3a]", "Mother 3 (Japan)"),
            BoxartMatcher.romNameCandidates("Mother 3 (Japan) [T-En by Chewy & Jeffman & Tomato v1.3a]"),
        )
        assertEquals(
            listOf("Legend of Zelda, The - The Minish Cap (USA) (patched)", "Legend of Zelda, The - The Minish Cap (USA)"),
            BoxartMatcher.romNameCandidates("Legend of Zelda, The - The Minish Cap (USA) (patched)"),
        )
    }

    @Test
    fun `base title ignores tags, articles and punctuation`() {
        assertEquals(BoxartMatcher.base("The Legend of Zelda: Four Swords Adventures"), BoxartMatcher.base("Legend of Zelda, The - Four Swords Adventures (USA)"))
    }

    @Test
    fun `url keeps libretro's spelling`() {
        assertEquals(
            "https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Super_Nintendo_Entertainment_System/master/Named_Boxarts/Super%20Metroid%20(Japan,%20USA)%20(En,Ja).png",
            BoxartMatcher.url(ConsoleId.SNES.libretroRepo()!!, "Super Metroid (Japan, USA) (En,Ja)"),
        )
    }
}
