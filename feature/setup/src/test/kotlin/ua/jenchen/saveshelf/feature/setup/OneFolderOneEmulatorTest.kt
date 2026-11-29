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

    private fun emulator(id: String, name: String, vararg rows: Pair<SaveCandidate, Boolean>, found: Int = 1) = SetupEmulator(
        InstalledEmulator(EmulatorProfile(id, name, listOf("p.$id"), listOf(ConsoleId.NDS), emptyList()), "p.$id", null, 1),
        rows.map { (c, on) -> SetupRow(c, mapOf(AccessMethod.ALL_FILES to ProbeResult(id, c, AccessMethod.ALL_FILES, ProbeOutcome.OK, filesMatched = found)), on) },
    )

    @Test
    fun `ticking the rom folder for one emulator unticks it for the other`() {
        val list = listOf(emulator("melonds", "melonDS", roms to true), emulator("watermelonds", "WatermelonDS", roms to true, own to true))
        val claim = list.claimFolder("watermelonds", roms)
        assertEquals(listOf("melonDS"), claim.lostFolder)
        assertEquals(false, claim.emulators[0].rows.single().selected)
        assertEquals(listOf(true, true), claim.emulators[1].rows.map { it.selected })
    }

    @Test
    fun `of one save family the emulator with the most saves keeps its ticks on loading`() {
        val citra = SaveCandidate("citra-emu/sdmc/x/title/00040000", kind = SaveKind.FOLDER)
        val azahar = SaveCandidate("Games/3DS/sdmc/x/title/00040000", kind = SaveKind.FOLDER)
        val list = listOf(emulator("citra", "Citra", citra to true, found = 1), emulator("azahar", "Azahar", azahar to true, found = 20))
        val fixed = list.oneEmulatorPerFolder()
        assertEquals(false, fixed[0].rows.single().selected)
        assertEquals(true, fixed[1].rows.single().selected)
    }

    @Test
    fun `ticking azahar unticks citra's other folder, but not an unrelated emulator`() {
        val citraDir = SaveCandidate("citra-emu/sdmc/x/title/00040000", kind = SaveKind.FOLDER)
        val azaharDir = SaveCandidate("Games/3DS/sdmc/x/title/00040000", kind = SaveKind.FOLDER)
        val list = listOf(
            emulator("citra", "Citra", citraDir to true),
            emulator("azahar", "Azahar", azaharDir to true),
            emulator("ppsspp", "PPSSPP", SaveCandidate("PSP/SAVEDATA", kind = SaveKind.FOLDER) to true),
        )
        val claim = list.claimFolder("azahar", azaharDir)
        assertEquals(listOf("Citra"), claim.lostFamily)
        assertEquals(false, claim.emulators[0].rows.single().selected)
        assertEquals(true, claim.emulators[2].rows.single().selected)
    }
}
