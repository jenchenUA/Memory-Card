package ua.jenchen.saveshelf.feature.library

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.LibraryEntry
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.model.SaveUnit

class LibraryGroupingTest {
    private fun entry(key: String, console: ConsoleId, title: String, slot: String? = null) = LibraryEntry(
        SaveUnit("id-$key-$slot", key, "emu", 1, SaveKind.BATTERY, slot, "$key$slot", false, 10, 0, 1, "h", scannedAt = 0),
        Game(key, console, title),
    )

    @Test
    fun `shelves follow console order with unknown last, games sorted, slots grouped`() {
        val shelves = LibraryGrouping.group(listOf(
            entry("unknown:x", ConsoleId.UNKNOWN, "Zelda"),
            entry("psp:B", ConsoleId.PSP, "b game", "DATA01"),
            entry("gba:m3", ConsoleId.GBA, "Mother 3"),
            entry("psp:B", ConsoleId.PSP, "b game", "DATA00"),
            entry("psp:A", ConsoleId.PSP, "A game"),
        ))
        assertEquals(listOf(ConsoleId.GBA, ConsoleId.PSP, ConsoleId.UNKNOWN), shelves.map { it.console })
        val psp = shelves[1]
        assertEquals(listOf("A game", "b game"), psp.games.map { it.game.title })
        assertEquals(listOf("DATA00", "DATA01"), psp.games[1].entries.map { it.unit.slotLabel })
        assertEquals(20, psp.games[1].totalBytes)
    }
}
