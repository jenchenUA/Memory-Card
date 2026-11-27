package com.example.gamesaveshelf.feature.spike

import app.cash.turbine.test
import com.example.gamesaveshelf.core.files.AllFilesPermission
import com.example.gamesaveshelf.core.files.Availability
import com.example.gamesaveshelf.core.files.FileRef
import com.example.gamesaveshelf.core.files.SafTreeGrants
import com.example.gamesaveshelf.core.model.AccessMethod
import com.example.gamesaveshelf.core.model.AppBuildInfo
import com.example.gamesaveshelf.core.model.ConsoleId
import com.example.gamesaveshelf.core.model.DeviceInfo
import com.example.gamesaveshelf.core.model.EmulatorProfile
import com.example.gamesaveshelf.core.model.GameIdStrategy
import com.example.gamesaveshelf.core.model.InstalledEmulator
import com.example.gamesaveshelf.core.model.ProbeOutcome
import com.example.gamesaveshelf.core.model.SaveCandidate
import com.example.gamesaveshelf.core.model.SaveKind
import com.example.gamesaveshelf.core.testing.FakeFileAccess
import com.example.gamesaveshelf.data.emulators.ConfigCandidateResolver
import com.example.gamesaveshelf.data.emulators.EmulatorCatalog
import com.example.gamesaveshelf.data.emulators.EmulatorDetector
import com.example.gamesaveshelf.data.emulators.FolderScanner
import com.example.gamesaveshelf.data.emulators.SaveCandidateProbe
import com.example.gamesaveshelf.feature.spike.report.ExportedReport
import com.example.gamesaveshelf.feature.spike.report.ReportExporter
import com.example.gamesaveshelf.feature.spike.report.SpikeReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class SpikeViewModelTest {

    private val ppsspp = EmulatorProfile(
        id = "ppsspp", displayName = "PPSSPP", packages = listOf("org.ppsspp.ppsspp"), consoles = listOf(ConsoleId.PSP),
        saveCandidates = listOf(SaveCandidate("PSP/SAVEDATA", kind = SaveKind.FOLDER)),
        gameId = GameIdStrategy("folderNamePrefix", "^[A-Z]{4}\\d{5}"),
    )
    private val dolphin = ppsspp.copy(id = "dolphin", displayName = "Dolphin", packages = listOf("org.dolphinemu.dolphinemu"))

    private val installedFlow = MutableStateFlow(listOf(InstalledEmulator(ppsspp, "org.ppsspp.ppsspp", "1.18", 1)))

    private val saf = FakeFileAccess(AccessMethod.SAF).addFile("PSP/SAVEDATA/ULUS10041/DATA.BIN")
    private val allFiles = FakeFileAccess(AccessMethod.ALL_FILES, Availability.NeedsPermission("grant")).also {
        it.deniedPrefixes += ""
        it.deniedPrefixes += "PSP"
    }

    private val grants = object : SafTreeGrants {
        val persisted = mutableListOf<String>()
        override fun initialUriFor(relativePath: String) = throw NotImplementedError()
        override suspend fun persist(treeUri: String): FileRef { persisted += treeUri; return FileRef(AccessMethod.SAF, "PSP") }
        override suspend fun grantedPaths() = listOf("PSP")
    }

    private val exporter = object : ReportExporter {
        var last: SpikeReport? = null
        override suspend fun export(report: SpikeReport): ExportedReport { last = report; return ExportedReport("md", "json", "base") }
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = SpikeViewModel(
        catalog = object : EmulatorCatalog { override suspend fun profiles() = listOf(ppsspp, dolphin) },
        detector = object : EmulatorDetector {
            override fun observe() = installedFlow
            override suspend fun detectOnce() = installedFlow.value
        },
        accesses = listOf(saf, allFiles),
        safGrants = grants,
        allFilesPermission = object : AllFilesPermission { override fun permissionIntent() = null },
        configResolver = ConfigCandidateResolver(),
        probe = SaveCandidateProbe(),
        folderScanner = FolderScanner(),
        exporter = exporter,
        device = DeviceInfo("Google", "Pixel", "15", 35),
        build = AppBuildInfo("0.1.0", "sideload"),
        clock = Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC),
    )

    @Test
    fun `probes every candidate with every access method`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        val s = vm.state.value
        assertFalse(s.isScanning)
        assertEquals(listOf("dolphin"), s.notInstalled.map { it.id })
        val results = s.emulators.single().candidates.single().results
        assertEquals(ProbeOutcome.OK, results.getValue(AccessMethod.SAF).outcome)
        assertEquals(1, results.getValue(AccessMethod.SAF).filesMatched)
        assertEquals(ProbeOutcome.PERMISSION_DENIED, results.getValue(AccessMethod.ALL_FILES).outcome)
        assertEquals(listOf("PSP"), s.grantedSafPaths)
    }

    @Test
    fun `newly installed emulator triggers a rescan`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        installedFlow.value = installedFlow.value + InstalledEmulator(dolphin, "org.dolphinemu.dolphinemu", "5.0", 2)
        advanceUntilIdle()
        assertEquals(2, vm.state.value.emulators.size)
        assertTrue(vm.state.value.notInstalled.isEmpty())
    }

    @Test
    fun `export builds report with all results and emits share event`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.events.test {
            vm.export()
            val event = awaitItem()
            assertTrue(event is SpikeEvent.ShareReport)
        }
        val report = exporter.last!!
        assertEquals("2026-11-27T10:00Z", report.generatedAt)
        assertEquals(2, report.results.size)
        assertEquals("org.ppsspp.ppsspp", report.installed.single().packageName)
        assertEquals("needsPermission", report.accesses.first { it.method == AccessMethod.ALL_FILES }.state)
    }

    @Test
    fun `granting a tree persists it`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.onTreeGranted("content://tree/primary%3APSP")
        advanceUntilIdle()
        assertEquals(listOf("content://tree/primary%3APSP"), grants.persisted)
    }

    @Test
    fun `custom folder scan reports known extensions`() = runTest {
        saf.addFile("PSP/x/game.srm").addFile("PSP/x/card.mcd")
        val vm = viewModel()
        advanceUntilIdle()
        vm.onCustomFolderPicked("content://tree/primary%3APSP")
        advanceUntilIdle()
        val scan = vm.state.value.customScan!!
        assertEquals("PSP", scan.folderLabel)
        assertEquals(2, scan.result!!.totalMatched)
    }
}
