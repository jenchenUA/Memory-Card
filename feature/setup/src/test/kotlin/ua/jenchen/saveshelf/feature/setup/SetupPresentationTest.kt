package ua.jenchen.saveshelf.feature.setup

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.EmulatorProfile
import ua.jenchen.saveshelf.core.model.InstalledEmulator
import ua.jenchen.saveshelf.core.model.ProbeOutcome
import ua.jenchen.saveshelf.core.model.ProbeResult
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind

class SetupPresentationTest {
    private val z = "00000000000000000000000000000000"

    @Test
    fun `paths fold 3ds ids and trailing spaces`() {
        assertEquals(
            "Games/3DS/sdmc/Nintendo 3DS/…/title/00040000",
            SaveCandidate("Games/3DS/sdmc/Nintendo 3DS/$z/$z/title/00040000", kind = SaveKind.FOLDER).shortPath(),
        )
        assertEquals("Games/PSP/PSP/SAVEDATA", SaveCandidate("Games /PSP /PSP/SAVEDATA", kind = SaveKind.FOLDER).shortPath())
    }

    private fun row(path: String, outcome: ProbeOutcome, kind: SaveKind = SaveKind.BATTERY, found: Int = 0, selected: Boolean = false): SetupRow {
        val c = SaveCandidate(path, kind = kind)
        return SetupRow(c, mapOf(AccessMethod.ALL_FILES to ProbeResult("e", c, AccessMethod.ALL_FILES, outcome, filesMatched = found)), selected)
    }

    @Test
    fun `missing folders and states go under other places, found and ticked ones stay up front`() {
        val e = SetupEmulator(
            InstalledEmulator(EmulatorProfile("ra", "RetroArch", listOf("p"), listOf(ConsoleId.GBA), emptyList()), "p", null, 1),
            listOf(
                row("RetroArch/saves", ProbeOutcome.OK, found = 19, selected = true),
                row("RetroArch/states", ProbeOutcome.EMPTY, kind = SaveKind.STATE),
                row("Android/data/com.retroarch/files/saves", ProbeOutcome.NOT_FOUND),
                row("Games/GBA", ProbeOutcome.EMPTY),
            ),
        )
        assertEquals(listOf("RetroArch/saves", "Games/GBA"), e.mainRows().map { it.candidate.path })
        assertEquals(listOf("RetroArch/states", "Android/data/com.retroarch/files/saves"), e.otherRows().map { it.candidate.path })
        assertEquals(19, e.selectedSaves())
    }
}
