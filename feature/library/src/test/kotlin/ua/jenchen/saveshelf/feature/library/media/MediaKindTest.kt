package ua.jenchen.saveshelf.feature.library.media

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.jenchen.saveshelf.core.model.ConsoleId

class MediaKindTest {
    @Test
    fun `every console has a medium`() {
        ConsoleId.entries.forEach { it.media() } // exhaustive `when`, but keep the guarantee explicit
    }

    @Test
    fun `consoles on the Odin3 map to their real media`() {
        assertEquals(MediaKind.CARTRIDGE_WIDE, ConsoleId.SNES.media())
        assertEquals(MediaKind.CARTRIDGE_SHORT, ConsoleId.GBA.media())
        assertEquals(MediaKind.MINI_DISC, ConsoleId.GAMECUBE.media())
        assertEquals(MediaKind.DVD_CASE_WHITE, ConsoleId.WII.media())
        assertEquals(MediaKind.UMD, ConsoleId.PSP.media())
        assertEquals(MediaKind.GENERIC, ConsoleId.UNKNOWN.media())
    }

    @Test
    fun `label text keeps the distinctive part of a title`() {
        assertEquals("Oracle of Ages", shortTitle("The Legend of Zelda - Oracle of Ages"))
        assertEquals("EarthBound", shortTitle("EarthBound"))
        assertEquals("Super Mario World", shortTitle("Super Mario Advance 2 - Super Mario World"))
        assertEquals("Kingdom Hearts Ch…", shortTitle("Kingdom Hearts Chain of Memories"))
    }

    @Test
    fun `label colour is stable per game`() {
        assertEquals(labelColor("gba:mother3"), labelColor("gba:mother3"))
    }
}
