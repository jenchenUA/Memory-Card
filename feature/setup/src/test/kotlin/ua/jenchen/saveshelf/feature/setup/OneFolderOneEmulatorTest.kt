package ua.jenchen.saveshelf.feature.setup

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.EmulatorProfile
import ua.jenchen.saveshelf.core.model.ProbeOutcome
import ua.jenchen.saveshelf.core.model.ProbeResult
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.model.InstalledEmulator

class OneFolderOneEmulatorTest {
    private val roms = SaveCandidate("Games/NDS", kind = SaveKind.BATTERY, extensions = listOf("sav"))
    private val own = SaveCandidate("Android/data/me.magnum.melondualds/files/saves", kind = SaveKind.BATTERY)

    private fun emulator(id: String, name: String, vararg rows: Pair<SaveCandidate, Boolean>) = SetupEmulator(
        InstalledEmulator(EmulatorProfile(id, name, listOf("p.$id"), listOf(ConsoleId.NDS), emptyList()), "p.$id", null, 1),
        rows.map { (c, on) -> SetupRow(c, mapOf(AccessMethod.ALL_FILES to ProbeResult(id, c, AccessMethod.ALL_FILES, ProbeOutcome.OK, filesMatched = 1)), on) },
    )

    @Test
    fun `ticking the rom folder for one emulator unticks it for the other`() {
        val list = listOf(emulator("melonds", "melonDS", roms to true), emulator("watermelonds", "WatermelonDS", roms to true, own to true))
        val (updated, lost) = list.claimFolder("watermelonds", roms)
        assertEquals(listOf("melonDS"), lost)
        assertEquals(false, updated[0].rows.single().selected)
        assertEquals(listOf(true, true), updated[1].rows.map { it.selected })
    }

    @Test
    fun `a folder ticked by default for two emulators stays with the first`() {
        val list = listOf(emulator("melonds", "melonDS", roms to true), emulator("watermelonds", "WatermelonDS", roms to true, own to true))
        val fixed = list.oneEmulatorPerFolder()
        assertEquals(true, fixed[0].rows.single().selected)
        assertEquals(listOf(false, true), fixed[1].rows.map { it.selected })
    }
}
