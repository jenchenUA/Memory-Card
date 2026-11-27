package ua.jenchen.saveshelf.data.emulators

import ua.jenchen.saveshelf.core.files.Availability
import ua.jenchen.saveshelf.core.model.GameIdStrategy
import ua.jenchen.saveshelf.core.model.ProbeOutcome
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.model.StorageRoot
import ua.jenchen.saveshelf.core.testing.FakeFileAccess
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveCandidateProbeTest {
    private val probe = SaveCandidateProbe(ProbeLimits(maxDepth = 2, maxEntries = 50))
    private val fileStem = GameIdStrategy("fileNameStem")

    @Test
    fun `counts files with expected extensions`() = runTest {
        val fs = FakeFileAccess()
            .addFile("RetroArch/saves/Zelda.srm", ByteArray(8))
            .addFile("RetroArch/saves/Mario.SRM", ByteArray(8))
            .addFile("RetroArch/saves/readme.txt")
        val r = probe.probe("retroarch", SaveCandidate("RetroArch/saves", kind = SaveKind.BATTERY, extensions = listOf("srm")), fileStem, fs)
        assertEquals(ProbeOutcome.OK, r.outcome)
        assertEquals(2, r.filesMatched)
        assertEquals(16, r.totalBytes)
    }

    @Test
    fun `empty folder is EMPTY, missing is NOT_FOUND`() = runTest {
        val fs = FakeFileAccess().addDir("RetroArch/saves")
        val c = SaveCandidate("RetroArch/saves", kind = SaveKind.BATTERY)
        assertEquals(ProbeOutcome.EMPTY, probe.probe("ra", c, fileStem, fs).outcome)
        assertEquals(ProbeOutcome.NOT_FOUND, probe.probe("ra", c.copy(path = "Nope"), fileStem, fs).outcome)
    }

    @Test
    fun `permission and unsupported are reported`() = runTest {
        val fs = FakeFileAccess().addDir("PSP/SAVEDATA")
        fs.deniedPrefixes += "PSP"
        fs.unsupportedRoots += StorageRoot.APP_SPECIFIC_EXTERNAL
        val c = SaveCandidate("PSP/SAVEDATA", kind = SaveKind.FOLDER)
        assertEquals(ProbeOutcome.PERMISSION_DENIED, probe.probe("ppsspp", c, fileStem, fs).outcome)
        assertEquals(
            ProbeOutcome.UNSUPPORTED,
            probe.probe("ppsspp", c.copy(root = StorageRoot.APP_SPECIFIC_EXTERNAL), fileStem, fs).outcome,
        )
    }

    @Test
    fun `folder kind counts game folders matching pattern`() = runTest {
        val fs = FakeFileAccess()
            .addFile("PSP/SAVEDATA/ULUS10041DATA00/DATA.BIN")
            .addFile("PSP/SAVEDATA/NPJH50017/DATA.BIN")
            .addDir("PSP/SAVEDATA/garbage")
        val r = probe.probe(
            "ppsspp", SaveCandidate("PSP/SAVEDATA", kind = SaveKind.FOLDER),
            GameIdStrategy("folderNamePrefix", "^[A-Z]{4}\\d{5}"), fs,
        )
        assertEquals(2, r.filesMatched)
        assertTrue(r.sampleNames.containsAll(listOf("ULUS10041DATA00", "NPJH50017")))
    }

    @Test
    fun `respects depth and entry limits`() = runTest {
        val fs = FakeFileAccess().addFile("s/a/b/c/deep.srm")
        repeat(60) { fs.addFile("t/f$it.srm") }
        val c = SaveCandidate("s", kind = SaveKind.BATTERY, extensions = listOf("srm"))
        assertEquals(ProbeOutcome.EMPTY, probe.probe("x", c, fileStem, fs).outcome) // depth 2 never reaches c/
        val big = probe.probe("x", c.copy(path = "t"), fileStem, fs)
        assertTrue(big.truncated)
        assertEquals(50, big.filesMatched)
    }

    @Test
    fun `unknown extensions fall back to the known list`() = runTest {
        val fs = FakeFileAccess().addFile("m/card.mcd").addFile("m/x.iso")
        val r = probe.probe("x", SaveCandidate("m", kind = SaveKind.MEMORY_CARD), fileStem, fs)
        assertEquals(1, r.filesMatched)
    }

    @Test
    fun `a file instead of a folder is an error`() = runTest {
        val fs = FakeFileAccess(availability = Availability.Available).addFile("f.srm")
        assertEquals(ProbeOutcome.ERROR, probe.probe("x", SaveCandidate("f.srm", kind = SaveKind.BATTERY), fileStem, fs).outcome)
    }

    @Test
    fun `excluded files are not counted`() = runTest {
        // Dolphin GC/: SRAM.raw is IPL settings, not a game save (spike on AYN Odin3).
        val fs = FakeFileAccess().addFile("GC/SRAM.raw").addFile("GC/01-GMSE-super_mario_sunshine.gci")
        val c = SaveCandidate("GC", kind = SaveKind.MEMORY_CARD, extensions = listOf("raw", "gci"), excludeFiles = listOf("sram.RAW"))
        val r = probe.probe("dolphin", c, fileStem, fs)
        assertEquals(1, r.filesMatched)
        assertEquals(listOf("01-GMSE-super_mario_sunshine.gci"), r.sampleNames)
    }
}
