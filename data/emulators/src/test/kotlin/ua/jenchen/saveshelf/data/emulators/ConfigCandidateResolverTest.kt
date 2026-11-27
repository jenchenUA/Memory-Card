package ua.jenchen.saveshelf.data.emulators

import ua.jenchen.saveshelf.core.model.CandidateOrigin
import ua.jenchen.saveshelf.core.model.ConfigHint
import ua.jenchen.saveshelf.core.model.ConfigKey
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.EmulatorProfile
import ua.jenchen.saveshelf.core.model.InstalledEmulator
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.model.StorageRoot
import ua.jenchen.saveshelf.core.testing.FakeFileAccess
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigCandidateResolverTest {
    private val profile = EmulatorProfile(
        id = "retroarch", displayName = "RetroArch", packages = listOf("com.retroarch"), consoles = listOf(ConsoleId.SNES),
        saveCandidates = listOf(SaveCandidate("RetroArch/saves", kind = SaveKind.BATTERY)),
        configFiles = listOf(
            ConfigHint("RetroArch/retroarch.cfg", StorageRoot.SHARED_STORAGE, "retroarchCfg",
                listOf(ConfigKey("savefile_directory", SaveKind.BATTERY), ConfigKey("savestate_directory", SaveKind.STATE))),
        ),
    )
    private val emulator = InstalledEmulator(profile, "com.retroarch", "1.20", 1)

    @Test
    fun `reads directories from retroarch cfg`() = runTest {
        val fs = FakeFileAccess().addFile(
            "RetroArch/retroarch.cfg",
            "savefile_directory = \"/storage/emulated/0/Saves/RA\"\nsavestate_directory = \"/storage/emulated/0/Android/data/com.retroarch/files/states\"\n",
        )
        val read = ConfigCandidateResolver().resolve(emulator, listOf(fs)).single()
        assertEquals(2, read.candidates.size)
        val battery = read.candidates.first { it.kind == SaveKind.BATTERY }
        assertEquals("Saves/RA", battery.path)
        assertEquals(CandidateOrigin.CONFIG, battery.origin)
        assertEquals(StorageRoot.APP_SPECIFIC_EXTERNAL, read.candidates.first { it.kind == SaveKind.STATE }.root)
    }

    @Test
    fun `missing config yields nothing`() = runTest {
        assertTrue(ConfigCandidateResolver().resolve(emulator, listOf(FakeFileAccess())).isEmpty())
    }
}
