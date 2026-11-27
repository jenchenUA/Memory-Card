package com.example.gamesaveshelf.feature.spike

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.gamesaveshelf.core.files.AllFilesPermission
import com.example.gamesaveshelf.core.files.Availability
import com.example.gamesaveshelf.core.files.FileAccess
import com.example.gamesaveshelf.core.files.SafTreeGrants
import com.example.gamesaveshelf.core.model.AccessMethod
import com.example.gamesaveshelf.core.model.AppBuildInfo
import com.example.gamesaveshelf.core.model.DeviceInfo
import com.example.gamesaveshelf.core.model.InstalledEmulator
import com.example.gamesaveshelf.core.model.ProbeResult
import com.example.gamesaveshelf.core.model.SaveCandidate
import com.example.gamesaveshelf.data.emulators.ConfigCandidateResolver
import com.example.gamesaveshelf.data.emulators.EmulatorCatalog
import com.example.gamesaveshelf.data.emulators.EmulatorDetector
import com.example.gamesaveshelf.data.emulators.FolderScanner
import com.example.gamesaveshelf.data.emulators.SaveCandidateProbe
import com.example.gamesaveshelf.feature.spike.report.AccessStatus
import com.example.gamesaveshelf.feature.spike.report.ExportedReport
import com.example.gamesaveshelf.feature.spike.report.InstalledSummary
import com.example.gamesaveshelf.feature.spike.report.ReportExporter
import com.example.gamesaveshelf.feature.spike.report.SpikeReport
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import javax.inject.Inject

sealed interface SpikeEvent {
    data class ShareReport(val report: ExportedReport) : SpikeEvent
    data class Message(val text: String) : SpikeEvent
}

@HiltViewModel
class SpikeViewModel @Inject constructor(
    private val catalog: EmulatorCatalog,
    private val detector: EmulatorDetector,
    private val accesses: List<@JvmSuppressWildcards FileAccess>,
    private val safGrants: SafTreeGrants,
    val allFilesPermission: AllFilesPermission,
    private val configResolver: ConfigCandidateResolver,
    private val probe: SaveCandidateProbe,
    private val folderScanner: FolderScanner,
    private val exporter: ReportExporter,
    device: DeviceInfo,
    build: AppBuildInfo,
    private val clock: Clock,
) : ViewModel() {

    private val _state = MutableStateFlow(SpikeUiState(device = device, build = build))
    val state: StateFlow<SpikeUiState> = _state.asStateFlow()

    private val _events = Channel<SpikeEvent>(Channel.BUFFERED)
    val events: Flow<SpikeEvent> = _events.receiveAsFlow()

    val safGrantsForUi: SafTreeGrants get() = safGrants

    private var installed: List<InstalledEmulator> = emptyList()
    private var scanJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                detector.observe().collect { list ->
                    installed = list
                    rescan()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(isScanning = false, error = e.message ?: e::class.simpleName) }
            }
        }
    }

    /** Re-check permissions and probe everything again (after returning from settings, etc.). */
    fun refresh() = rescan()

    fun onTreeGranted(treeUri: String) {
        viewModelScope.launch {
            runCatching { safGrants.persist(treeUri) }
                .onFailure { _events.send(SpikeEvent.Message("Не вдалося зберегти доступ: ${it.message}")) }
            rescan()
        }
    }

    fun onCustomFolderPicked(treeUri: String) {
        val saf = accesses.firstOrNull { it.method == AccessMethod.SAF } ?: return
        viewModelScope.launch {
            val label = treeUri.substringAfterLast("%3A", treeUri.substringAfterLast('/')).replace("%2F", "/")
            _state.update { it.copy(customScan = CustomScanUi(label, result = null)) }
            val scan = runCatching {
                val ref = safGrants.persist(treeUri)
                folderScanner.scan(saf, ref)
            }
            _state.update {
                it.copy(customScan = CustomScanUi(label, scan.getOrNull(), scan.exceptionOrNull()?.let { e -> e.message ?: e::class.simpleName }))
            }
        }
    }

    fun export() {
        viewModelScope.launch {
            val report = buildReport()
            runCatching { exporter.export(report) }
                .onSuccess { _events.send(SpikeEvent.ShareReport(it)) }
                .onFailure { _events.send(SpikeEvent.Message("Експорт не вдався: ${it.message}")) }
        }
    }

    fun buildReport(): SpikeReport {
        val s = _state.value
        return SpikeReport(
            generatedAt = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS).toString(),
            device = s.device,
            build = s.build,
            accesses = s.accesses.map { a ->
                when (val av = a.availability) {
                    Availability.Available -> AccessStatus(a.method, "available")
                    is Availability.NeedsPermission -> AccessStatus(a.method, "needsPermission", av.hint)
                    is Availability.Unsupported -> AccessStatus(a.method, "unsupported", av.reason)
                }
            },
            installed = s.emulators.map {
                InstalledSummary(it.installed.profile.id, it.installed.profile.displayName, it.installed.packageName, it.installed.versionName, it.installed.versionCode)
            },
            results = s.emulators.flatMap { e -> e.candidates.flatMap { c -> c.results.values } },
        )
    }

    private fun rescan() {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _state.update { it.copy(isScanning = true, error = null) }
            try {
                val accessUi = accesses.map { AccessUi(it.method, it.availability()) }
                val granted = safGrants.grantedPaths()
                val profiles = catalog.profiles()
                val installedIds = installed.map { it.profile.id }.toSet()
                // RetroArch 32/64 can both be installed: one card per package.
                val cards = installed.map { emulator ->
                    val configReads = configResolver.resolve(emulator, accesses)
                    val candidates = (emulator.profile.saveCandidates + configReads.flatMap { it.candidates })
                        .distinctBy { it.root to it.path.trim('/').lowercase() }
                    EmulatorUi(emulator, candidates.map { CandidateUi(it, emptyMap()) }, configReads.map { it.configPath })
                }
                _state.update {
                    it.copy(
                        accesses = accessUi,
                        grantedSafPaths = granted,
                        emulators = cards,
                        notInstalled = profiles.filter { p -> p.id !in installedIds },
                    )
                }
                cards.forEachIndexed { ei, card ->
                    card.candidates.forEachIndexed { ci, cand ->
                        accesses.forEach { access ->
                            val result = probe.probe(card.installed.profile.id, cand.candidate, card.installed.profile.gameId, access)
                            updateCandidate(ei, ci, cand.candidate) { it + (access.method to result) }
                        }
                    }
                }
                _state.update { it.copy(isScanning = false) }
            } catch (e: CancellationException) {
                throw e // a newer rescan replaced this one; it owns isScanning now
            } catch (e: Exception) {
                _state.update { it.copy(isScanning = false, error = e.message ?: e::class.simpleName) }
            }
        }
    }

    private fun updateCandidate(
        emulatorIndex: Int,
        candidateIndex: Int,
        candidate: SaveCandidate,
        transform: (Map<AccessMethod, ProbeResult>) -> Map<AccessMethod, ProbeResult>,
    ) = _state.update { s ->
        val emulators = s.emulators.toMutableList()
        val card = emulators.getOrNull(emulatorIndex) ?: return@update s
        val cands = card.candidates.toMutableList()
        val c = cands.getOrNull(candidateIndex)?.takeIf { it.candidate == candidate } ?: return@update s
        cands[candidateIndex] = c.copy(results = transform(c.results))
        emulators[emulatorIndex] = card.copy(candidates = cands)
        s.copy(emulators = emulators)
    }
}
