package ua.jenchen.saveshelf.feature.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ua.jenchen.saveshelf.core.files.AllFilesPermission
import ua.jenchen.saveshelf.core.files.Availability
import ua.jenchen.saveshelf.core.files.FileAccess
import ua.jenchen.saveshelf.core.files.SafTreeGrants
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.CandidateOrigin
import ua.jenchen.saveshelf.core.model.InstalledEmulator
import ua.jenchen.saveshelf.core.model.ProbeOutcome
import ua.jenchen.saveshelf.core.model.ProbeResult
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.model.StorageRoot
import ua.jenchen.saveshelf.core.model.VerificationStatus
import ua.jenchen.saveshelf.data.emulators.ConfigCandidateResolver
import ua.jenchen.saveshelf.data.emulators.EmulatorDetector
import ua.jenchen.saveshelf.data.emulators.SaveCandidateProbe
import ua.jenchen.saveshelf.data.saves.SaveLibrary
import ua.jenchen.saveshelf.data.saves.SourceSelection
import javax.inject.Inject

data class SetupRow(
    val candidate: SaveCandidate,
    val results: Map<AccessMethod, ProbeResult> = emptyMap(),
    val selected: Boolean = false,
) {
    /** Least privilege first: SAF if it works, else All files. Null = can't be tracked yet. */
    val method: AccessMethod?
        get() = listOf(AccessMethod.SAF, AccessMethod.ALL_FILES).firstOrNull { m ->
            results[m]?.outcome in setOf(ProbeOutcome.OK, ProbeOutcome.EMPTY)
        }
    val savesFound: Int get() = method?.let { results[it]?.filesMatched } ?: 0
    val needsSafGrant: Boolean
        get() = method == null && candidate.root == StorageRoot.SHARED_STORAGE &&
            results[AccessMethod.SAF]?.outcome == ProbeOutcome.PERMISSION_DENIED
}

data class SetupEmulator(val installed: InstalledEmulator, val rows: List<SetupRow>)

data class PendingCustomFolder(val emulatorId: String, val treeUri: String, val path: String)

data class SetupUiState(
    val loading: Boolean = true,
    val emulators: List<SetupEmulator> = emptyList(),
    val allFiles: Availability? = null,
    val pendingCustom: PendingCustomFolder? = null,
    val saving: Boolean = false,
    val error: String? = null,
) {
    val selectedCount: Int get() = emulators.sumOf { e -> e.rows.count { it.selected && it.method != null } }
}

sealed interface SetupEvent {
    data object Done : SetupEvent
    data class Message(val text: String) : SetupEvent
}

/** First-run wizard (design §4.4): pick which emulator folders to track. */
@HiltViewModel
class SetupViewModel @Inject constructor(
    private val detector: EmulatorDetector,
    private val accesses: List<@JvmSuppressWildcards FileAccess>,
    val safGrants: SafTreeGrants,
    val allFilesPermission: AllFilesPermission,
    private val configResolver: ConfigCandidateResolver,
    private val probe: SaveCandidateProbe,
    private val library: SaveLibrary,
) : ViewModel() {

    private val _state = MutableStateFlow(SetupUiState())
    val state: StateFlow<SetupUiState> = _state.asStateFlow()

    private val _events = Channel<SetupEvent>(Channel.BUFFERED)
    val events: Flow<SetupEvent> = _events.receiveAsFlow()

    private var loadJob: Job? = null
    private var firstLoad = true

    init { reload() }

    /** Re-detect and re-probe, keeping the user's ticks. */
    fun reload() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val allFiles = accesses.firstOrNull { it.method == AccessMethod.ALL_FILES }?.availability()
                val existing = library.sources.first()
                val previousTicks = _state.value.emulators
                    .flatMap { e -> e.rows.map { SaveLibrary.sourceKey(e.installed.profile.id, it.candidate) to it.selected } }
                    .toMap()
                // One card per emulator profile even if 32- and 64-bit RetroArch are both installed.
                val installed = detector.detectOnce().distinctBy { it.profile.id }
                val emulators = installed.map { emulator ->
                    val id = emulator.profile.id
                    val fromConfig = configResolver.resolve(emulator, accesses).flatMap { it.candidates }
                    val userAdded = existing.filter { it.emulatorId == id && it.candidate.origin == CandidateOrigin.USER }.map { it.candidate }
                    val candidates = (emulator.profile.saveCandidates + fromConfig + userAdded)
                        .distinctBy { SaveLibrary.sourceKey(id, it) }
                    val rows = candidates.map { c ->
                        val key = SaveLibrary.sourceKey(id, c)
                        val row = SetupRow(c, probeAll(id, c, emulator))
                        val wasEnabled = existing.any { it.enabled && SaveLibrary.sourceKey(it.emulatorId, it.candidate) == key }
                        val default = if (firstLoad) {
                            wasEnabled || (existing.isEmpty() && row.method != null && c.kind != SaveKind.STATE && row.savesFound > 0)
                        } else {
                            previousTicks[key] ?: false
                        }
                        row.copy(selected = default && row.method != null)
                    }
                    SetupEmulator(emulator, rows)
                }
                firstLoad = false
                _state.update { it.copy(loading = false, emulators = emulators, allFiles = allFiles) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: e::class.simpleName) }
            }
        }
    }

    private suspend fun probeAll(emulatorId: String, c: SaveCandidate, emulator: InstalledEmulator): Map<AccessMethod, ProbeResult> =
        accesses.filter { it.method != AccessMethod.SHIZUKU }.associate { access ->
            access.method to probe.probe(emulatorId, c, c.gameId ?: emulator.profile.gameId, access)
        }

    fun toggle(emulatorId: String, candidate: SaveCandidate) = updateRow(emulatorId, candidate) {
        if (it.method == null) it else it.copy(selected = !it.selected)
    }

    fun onTreeGranted(treeUri: String) {
        viewModelScope.launch {
            runCatching { safGrants.persist(treeUri) }.onFailure { _events.send(SetupEvent.Message("Не вдалося зберегти доступ: ${it.message}")) }
            reload()
        }
    }

    /** Step 1 of "add folder manually": the user picked a tree; ask what kind of saves it holds. */
    fun onCustomFolderPicked(emulatorId: String, treeUri: String) {
        val path = safGrants.relativePathOf(treeUri)
        if (path == null) {
            viewModelScope.launch { _events.send(SetupEvent.Message("Підтримуються лише теки у внутрішній пам'яті")) }
            return
        }
        _state.update { it.copy(pendingCustom = PendingCustomFolder(emulatorId, treeUri, path)) }
    }

    fun dismissCustomFolder() = _state.update { it.copy(pendingCustom = null) }

    /** Step 2: kind chosen — add as a USER candidate, probe it and tick it. */
    fun confirmCustomFolder(kind: SaveKind) {
        val pending = _state.value.pendingCustom ?: return
        _state.update { it.copy(pendingCustom = null) }
        viewModelScope.launch {
            runCatching { safGrants.persist(pending.treeUri) }
            val emulator = _state.value.emulators.firstOrNull { it.installed.profile.id == pending.emulatorId }?.installed ?: return@launch
            val candidate = SaveCandidate(
                path = pending.path,
                root = if (pending.path.startsWith("Android/data/")) StorageRoot.APP_SPECIFIC_EXTERNAL else StorageRoot.SHARED_STORAGE,
                kind = kind,
                verification = VerificationStatus.UNVERIFIED,
                origin = CandidateOrigin.USER,
                note = "Додано вручну",
            )
            val row = SetupRow(candidate, probeAll(pending.emulatorId, candidate, emulator)).let { it.copy(selected = it.method != null) }
            _state.update { s ->
                s.copy(emulators = s.emulators.map { e ->
                    if (e.installed.profile.id != pending.emulatorId) e
                    else e.copy(rows = e.rows.filterNot { SaveLibrary.sourceKey(pending.emulatorId, it.candidate) == SaveLibrary.sourceKey(pending.emulatorId, candidate) } + row)
                })
            }
            if (row.method == null) _events.send(SetupEvent.Message("Теку додано, але прочитати її не вдалося"))
        }
    }

    fun save() {
        val selections = _state.value.emulators.flatMap { e ->
            e.rows.mapNotNull { r -> r.method?.takeIf { r.selected }?.let { SourceSelection(e.installed.profile.id, r.candidate, it) } }
        }
        viewModelScope.launch {
            _state.update { it.copy(saving = true) }
            runCatching { library.applySelection(selections) }
                .onSuccess { _events.send(SetupEvent.Done) }
                .onFailure { _events.send(SetupEvent.Message("Не вдалося зберегти: ${it.message}")) }
            _state.update { it.copy(saving = false) }
        }
    }

    private fun updateRow(emulatorId: String, candidate: SaveCandidate, transform: (SetupRow) -> SetupRow) = _state.update { s ->
        s.copy(emulators = s.emulators.map { e ->
            if (e.installed.profile.id != emulatorId) e
            else e.copy(rows = e.rows.map { if (it.candidate == candidate) transform(it) else it })
        })
    }
}
