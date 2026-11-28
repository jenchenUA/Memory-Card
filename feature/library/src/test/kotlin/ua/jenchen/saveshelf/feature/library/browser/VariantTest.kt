package ua.jenchen.saveshelf.feature.library.browser

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.LibraryEntry
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.model.SaveUnit

class VariantTest {
    private fun entry(path: String, slot: String? = null) = LibraryEntry(
        SaveUnit("id", "gba:mother3", "retroarch", 1, SaveKind.BATTERY, slot, path, false, 1, 1, 1, "h", scannedAt = 0),
        Game("gba:mother3", ConsoleId.GBA, "Mother 3"),
    )

    @Test
    fun `file tags tell variants apart`() {
        assertEquals("(Japan) [T-En by Chewy & Jeffman & Tomato v1.3a]", variantOf(entry("mGBA/Mother 3 (Japan) [T-En by Chewy & Jeffman & Tomato v1.3a].srm")))
    }

    @Test
    fun `slot wins when known`() {
        assertEquals("DATA00", variantOf(entry("ULUS10041DATA00", slot = "DATA00")))
    }

    @Test
    fun `no tags falls back to the file name`() {
        assertEquals("Legend of Zelda, The_ Oracle of Ages", variantOf(entry("mGBA/Legend of Zelda, The_ Oracle of Ages.srm")))
    }
}
