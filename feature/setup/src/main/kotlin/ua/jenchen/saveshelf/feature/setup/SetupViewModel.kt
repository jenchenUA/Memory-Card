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
import ua.jenchen.saveshelf.core.files.Resolution
import ua.jenchen.saveshelf.core.files.SafTreeGrants
import ua.jenchen.saveshelf.core.files.TreeLocation
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.CandidateOrigin
import ua.jenchen.saveshelf.core.model.InstalledEmulator
import ua.jenchen.saveshelf.core.model.ProbeOutcome
import ua.jenchen.saveshelf.core.model.ProbeResult
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.model.SaveFamily
import ua.jenchen.saveshelf.core.model.EmulatorProfile
import ua.jenchen.saveshelf.core.model.KnownSaveExtensions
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
            results[AccessMethod.SAF]?.outcome == ProbeOutcome.PERMISSION_DENIED &&
            // All files already looked and the folder isn't there: a SAF grant won't help.
            results[AccessMethod.ALL_FILES]?.outcome != ProbeOutcome.NOT_FOUND
}

data class SetupEmulator(val installed: InstalledEmulator, val rows: List<SetupRow>)

data class PendingCustomFolder(val emulatorId: String, val treeUri: String, val path: String, val volume: String? = null)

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
    /** A string resource with its arguments, resolved in the UI's language. */
    data class Message(@androidx.annotation.StringRes val id: Int, val args: List<Any> = emptyList()) : SetupEvent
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

    /**
     * Folders added manually in this session but not saved yet. reload() runs on every resume —
     * including the return from the folder picker — so they must survive it.
     */
    private val sessionCustom = mutableListOf<Pair<String, SaveCandidate>>()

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
                    val addedNow = sessionCustom.filter { it.first == id }.map { it.second }
                    val addedNowKeys = addedNow.map { SaveLibrary.sourceKey(id, it) }.toSet()
                    val candidates = (emulator.profile.saveCandidates + fromConfig + userAdded + addedNow)
                        .distinctBy { SaveLibrary.sourceKey(id, it) }
                    val rows = candidates.map { c ->
                        val key = SaveLibrary.sourceKey(id, c)
                        val row = SetupRow(c, probeAll(id, c, emulator))
                        val wasEnabled = existing.any { it.enabled && SaveLibrary.sourceKey(it.emulatorId, it.candidate) == key }
                        val default = if (key in addedNowKeys) {
                            previousTicks[key] ?: true
                        } else if (firstLoad) {
                            wasEnabled || (existing.isEmpty() && row.method != null && c.kind != SaveKind.STATE && row.savesFound > 0)
                        } else {
                            previousTicks[key] ?: false
                        }
                        row.copy(selected = default && row.method != null)
                    }
                    SetupEmulator(emulator, rows)
                }
                firstLoad = false
                _state.update { it.copy(loading = false, emulators = emulators.oneEmulatorPerFolder(), allFiles = allFiles) }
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

    fun toggle(emulatorId: String, candidate: SaveCandidate) {
        updateRow(emulatorId, candidate) { if (it.method == null) it else it.copy(selected = !it.selected) }
        val ticked = _state.value.emulators.firstOrNull { it.installed.profile.id == emulatorId }
            ?.rows?.firstOrNull { it.candidate == candidate }?.selected == true
        if (ticked) claimFolder(emulatorId, candidate)
    }

    /**
     * Ticking a folder another emulator already reads (melonDS and WatermelonDS both offer the ROM
     * folder) moves it to this emulator, and says so: one file must never become two saves.
     */
    private fun claimFolder(emulatorId: String, candidate: SaveCandidate) {
        val claim = _state.value.emulators.claimFolder(emulatorId, candidate)
        if (claim.lostFolder.isEmpty() && claim.lostFamily.isEmpty()) return
        _state.update { it.copy(emulators = claim.emulators) }
        val name = claim.emulators.first { it.installed.profile.id == emulatorId }.installed.profile.displayName
        viewModelScope.launch {
            if (claim.lostFolder.isNotEmpty()) {
                _events.send(SetupEvent.Message(R.string.setup_msg_folder_moved, listOf(name, claim.lostFolder.joinToString())))
            }
            if (claim.lostFamily.isNotEmpty()) {
                _events.send(SetupEvent.Message(R.string.setup_msg_family_moved, listOf(name, claim.lostFamily.joinToString())))
            }
        }
    }

    fun onTreeGranted(treeUri: String) {
        viewModelScope.launch {
            runCatching { safGrants.persist(treeUri) }.onFailure { _events.send(SetupEvent.Message(R.string.setup_msg_grant_failed, listOf(it.message.orEmpty()))) }
            reload()
        }
    }

    /**
     * Step 1 of "add folder manually": the user picked a tree (internal storage or SD card).
     * If it is — or contains — a layout the emulator's profile knows (PPSSPP memory stick → PSP/SAVEDATA),
     * add that right away; otherwise ask what kind of saves the folder holds.
     */
    fun onCustomFolderPicked(emulatorId: String, treeUri: String) {
        val location = safGrants.locationOf(treeUri)
        if (location == null) {
            viewModelScope.launch { _events.send(SetupEvent.Message(R.string.setup_msg_pick_storage)) }
            return
        }
        viewModelScope.launch {
            runCatching { safGrants.persist(treeUri) }
            val emulator = _state.value.emulators.firstOrNull { it.installed.profile.id == emulatorId }?.installed ?: return@launch
            val known = findKnownLayout(emulator, location)
            if (known != null) {
                addCustomCandidate(emulatorId, emulator, known)
            } else {
                _state.update { it.copy(pendingCustom = PendingCustomFolder(emulatorId, treeUri, location.path, location.volume)) }
            }
        }
    }

    fun dismissCustomFolder() = _state.update { it.copy(pendingCustom = null) }

    /** Step 2: kind chosen — add as a USER candidate, probe it and tick it. */
    fun confirmCustomFolder(kind: SaveKind) {
        val pending = _state.value.pendingCustom ?: return
        _state.update { it.copy(pendingCustom = null) }
        viewModelScope.launch {
            val emulator = _state.value.emulators.firstOrNull { it.installed.profile.id == pending.emulatorId }?.installed ?: return@launch
            addCustomCandidate(pending.emulatorId, emulator, userCandidate(pending.path, pending.volume, kind, emulator.profile))
        }
    }

    private suspend fun addCustomCandidate(emulatorId: String, emulator: InstalledEmulator, candidate: SaveCandidate) {
        val key = SaveLibrary.sourceKey(emulatorId, candidate)
        sessionCustom.removeAll { (id, c) -> id == emulatorId && SaveLibrary.sourceKey(id, c) == key }
        sessionCustom += emulatorId to candidate
        val row = SetupRow(candidate, probeAll(emulatorId, candidate, emulator)).let { it.copy(selected = it.method != null) }
        _state.update { s ->
            s.copy(emulators = s.emulators.map { e ->
                if (e.installed.profile.id != emulatorId) e
                else e.copy(rows = e.rows.filterNot { SaveLibrary.sourceKey(emulatorId, it.candidate) == key } + row)
            })
        }
        if (row.selected) claimFolder(emulatorId, candidate)
        val message = when {
            row.method == null -> SetupEvent.Message(R.string.setup_msg_added_unreadable)
            else -> SetupEvent.Message(R.string.setup_msg_added, listOf(candidate.path, row.savesFound))
        }
        _events.send(message)
    }

    /**
     * Profile save folders (not states) are matched by their trailing segments: picking "…/PSP " or the
     * memory stick root finds "PSP/SAVEDATA" below it; picking "…/SAVEDATA" itself matches too.
     */
    private suspend fun findKnownLayout(emulator: InstalledEmulator, location: TreeLocation): SaveCandidate? {
        val readers = accesses.filter { it.method != AccessMethod.SHIZUKU }
        suspend fun isDir(path: String) = readers.any { access ->
            (access.resolve(StorageRoot.SHARED_STORAGE, path, location.volume) as? Resolution.Found)?.isDirectory == true
        }
        val picked = location.path
        val templates = emulator.profile.saveCandidates.filter { it.kind != SaveKind.STATE }
        for (template in templates) {
            val segments = template.path.split('/')
            for (k in segments.size downTo 1) {
                val suffix = segments.takeLast(k).joinToString("/")
                val matches = buildList {
                    if (picked.equals(suffix, ignoreCase = true) || picked.endsWith("/$suffix", ignoreCase = true)) add(picked)
                    add(if (picked.isEmpty()) suffix else "$picked/$suffix")
                }
                val found = matches.firstOrNull { isDir(it) } ?: continue
                return template.copy(
                    path = found,
                    volume = location.volume,
                    root = rootOf(found),
                    origin = CandidateOrigin.USER,
                    verification = VerificationStatus.UNVERIFIED,
                    note = "Added manually",
                )
            }
        }
        return null
    }

    /**
     * A folder picked by hand may be the ROM folder itself (melonDS keeps saves next to the ROMs), so
     * only the save files of that kind count: the emulator's own extensions for it, else the common ones.
     * ROMs, save states and anything else in the folder are left alone.
     */
    private fun userCandidate(path: String, volume: String?, kind: SaveKind, profile: EmulatorProfile) = SaveCandidate(
        path = path,
        root = rootOf(path),
        kind = kind,
        extensions = userExtensions(kind, profile),
        verification = VerificationStatus.UNVERIFIED,
        origin = CandidateOrigin.USER,
        note = "Added manually",
        volume = volume,
    )

    private fun rootOf(path: String) =
        if (path.startsWith("Android/data/")) StorageRoot.APP_SPECIFIC_EXTERNAL else StorageRoot.SHARED_STORAGE

    fun save() {
        val selections = _state.value.emulators.flatMap { e ->
            e.rows.mapNotNull { r -> r.method?.takeIf { r.selected }?.let { SourceSelection(e.installed.profile.id, r.candidate, it) } }
        }
        viewModelScope.launch {
            _state.update { it.copy(saving = true) }
            runCatching { library.applySelection(selections) }
                .onSuccess { _events.send(SetupEvent.Done) }
                .onFailure { _events.send(SetupEvent.Message(R.string.setup_msg_save_failed, listOf(it.message.orEmpty()))) }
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

/** The extensions a hand-picked folder of [kind] is scanned for (empty for game folders). */
internal fun userExtensions(kind: SaveKind, profile: EmulatorProfile): List<String> {
    if (kind == SaveKind.FOLDER) return emptyList()
    val own = profile.saveCandidates.filter { it.kind == kind }.flatMap { it.extensions }.map { it.lowercase() }.distinct()
    if (own.isNotEmpty()) return own
    return when (kind) {
        SaveKind.BATTERY -> KnownSaveExtensions.battery
        SaveKind.MEMORY_CARD -> KnownSaveExtensions.memoryCard
        SaveKind.STATE -> KnownSaveExtensions.state
        else -> emptySet()
    }.sorted()
}

/** The wizard after ticking a folder, and the emulators that had to let go: of that folder, or of their family. */
internal data class FolderClaim(val emulators: List<SetupEmulator>, val lostFolder: List<String>, val lostFamily: List<String>)

/**
 * Ticks [candidate] for [emulatorId] only. The same folder ticked for another emulator is unticked,
 * and so is every folder of another emulator in the same save family (Citra and Azahar, melonDS and
 * WatermelonDS): on one device a family syncs through one emulator, so one game is one cloud save.
 */
internal fun List<SetupEmulator>.claimFolder(emulatorId: String, candidate: SaveCandidate): FolderClaim {
    val folder = SaveLibrary.locationKey(candidate)
    val family = SaveFamily.of(emulatorId)
    val lostFolder = mutableListOf<String>()
    val lostFamily = mutableListOf<String>()
    val updated = map { e ->
        val id = e.installed.profile.id
        if (id == emulatorId) return@map e
        val sameFamily = SaveFamily.of(id) == family
        var byFolder = false
        var byFamily = false
        val rows = e.rows.map { r ->
            when {
                !r.selected -> r
                SaveLibrary.locationKey(r.candidate) == folder -> { byFolder = true; r.copy(selected = false) }
                sameFamily -> { byFamily = true; r.copy(selected = false) }
                else -> r
            }
        }
        if (byFolder) lostFolder += e.installed.profile.displayName else if (byFamily) lostFamily += e.installed.profile.displayName
        e.copy(rows = rows)
    }
    return FolderClaim(updated, lostFolder, lostFamily)
}

/**
 * On loading: a folder ticked for several emulators stays ticked for the first only, and of a save
 * family only one emulator keeps its ticks — the one whose ticked folders hold the most saves (Azahar
 * with 20 games over Citra with one), so a device that had both ticked keeps what it really uses.
 */
internal fun List<SetupEmulator>.oneEmulatorPerFolder(): List<SetupEmulator> {
    val familyOwner = filter { e -> e.rows.any { it.selected } }
        .groupBy { SaveFamily.of(it.installed.profile.id) }
        .mapValues { (_, members) -> members.maxBy { e -> e.rows.filter { it.selected }.sumOf { it.savesFound } }.installed.profile.id }
    val taken = mutableSetOf<String>()
    return map { e ->
        val id = e.installed.profile.id
        val owner = familyOwner[SaveFamily.of(id)]
        e.copy(rows = e.rows.map { r ->
            if (!r.selected) return@map r
            if (owner != id || !taken.add(SaveLibrary.locationKey(r.candidate))) r.copy(selected = false) else r
        })
    }
}
