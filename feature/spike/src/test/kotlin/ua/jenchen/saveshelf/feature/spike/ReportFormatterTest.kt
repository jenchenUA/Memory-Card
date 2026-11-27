package ua.jenchen.saveshelf.feature.spike

import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.AppBuildInfo
import ua.jenchen.saveshelf.core.model.DeviceInfo
import ua.jenchen.saveshelf.core.model.ProbeOutcome
import ua.jenchen.saveshelf.core.model.ProbeResult
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.feature.spike.report.AccessStatus
import ua.jenchen.saveshelf.feature.spike.report.InstalledSummary
import ua.jenchen.saveshelf.feature.spike.report.ReportFormatter
import ua.jenchen.saveshelf.feature.spike.report.SpikeReport
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportFormatterTest {
    private val report = SpikeReport(
        generatedAt = "2026-11-27T21:05:00+02:00",
        device = DeviceInfo("Google", "Pixel 7", "15", 35),
        build = AppBuildInfo("0.1.0", "sideload"),
        accesses = listOf(AccessStatus(AccessMethod.SAF, "available"), AccessStatus(AccessMethod.SHIZUKU, "unsupported", "Phase 3")),
        installed = listOf(InstalledSummary("ppsspp", "PPSSPP", "org.ppsspp.ppsspp", "1.18", 11800)),
        results = listOf(
            ProbeResult("ppsspp", SaveCandidate("PSP/SAVEDATA", kind = SaveKind.FOLDER), AccessMethod.SAF, ProbeOutcome.OK, filesMatched = 4, totalBytes = 2048),
            ProbeResult("ppsspp", SaveCandidate("PSP/SAVEDATA", kind = SaveKind.FOLDER), AccessMethod.SHIZUKU, ProbeOutcome.UNSUPPORTED, error = "a|b"),
        ),
    )

    @Test
    fun `markdown has header and one row per result`() {
        val md = ReportFormatter.toMarkdown(report)
        assertTrue(md.contains("Google Pixel 7"))
        assertTrue(md.contains("API 35"))
        assertTrue(md.contains("| ppsspp | 1.18 | `PSP/SAVEDATA` | SHARED_STORAGE | PROFILE | UNVERIFIED | SAF | ✅ OK | 4 | 2.0 KB |"))
        assertTrue("pipes in errors are escaped", md.contains("a\\|b"))
        assertEquals(2, md.lines().count { it.startsWith("| ppsspp | 1.18 | `PSP") })
    }

    @Test
    fun `json round-trips`() {
        val text = ReportFormatter.toJson(report)
        assertEquals(report, Json.decodeFromString(SpikeReport.serializer(), text))
    }

    @Test
    fun `file name is filesystem-safe`() {
        assertEquals("spike-report-Google_Pixel_7-api35-202611272105", ReportFormatter.fileBaseName(report))
    }

    @Test
    fun `bytes are human readable`() {
        assertEquals("—", ReportFormatter.formatBytes(0))
        assertEquals("512 B", ReportFormatter.formatBytes(512))
        assertEquals("1.5 MB", ReportFormatter.formatBytes(1_572_864))
    }
}
