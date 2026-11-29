package ua.jenchen.saveshelf.feature.library

import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ua.jenchen.saveshelf.core.sync.SyncAction
import ua.jenchen.saveshelf.core.sync.VersionGraph
import ua.jenchen.saveshelf.core.sync.VersionMeta
import ua.jenchen.saveshelf.data.art.ArtResolver
import ua.jenchen.saveshelf.data.art.ArtSettings
import ua.jenchen.saveshelf.data.art.SteamGridDb
import ua.jenchen.saveshelf.data.art.SteamGridDbAuthException
import ua.jenchen.saveshelf.data.cloud.AuthorizeOutcome
import ua.jenchen.saveshelf.data.cloud.DriveAuthException
import ua.jenchen.saveshelf.data.cloud.DriveConnection
import ua.jenchen.saveshelf.data.cloud.GoogleDriveAuth
import ua.jenchen.saveshelf.data.saves.SaveLibrary
import ua.jenchen.saveshelf.data.saves.ScanReport
import ua.jenchen.saveshelf.data.sync.AutoSyncPrefs
import ua.jenchen.saveshelf.data.sync.AutoSyncSettings
import ua.jenchen.saveshelf.data.sync.BackupPolicy
import ua.jenchen.saveshelf.data.sync.BackupSettings
import ua.jenchen.saveshelf.data.sync.BackupStore
import ua.jenchen.saveshelf.data.sync.BackupUsage
import ua.jenchen.saveshelf.data.sync.ConflictChoice
import ua.jenchen.saveshelf.data.sync.DeleteMode
import ua.jenchen.saveshelf.data.sync.Deletion
import ua.jenchen.saveshelf.data.sync.Outcome
import ua.jenchen.saveshelf.data.sync.RESOLVED_BY_DATE
import ua.jenchen.saveshelf.data.sync.SyncReport
import ua.jenchen.saveshelf.data.sync.SyncRepository
import ua.jenchen.saveshelf.data.sync.SyncState
import javax.inject.Inject

/** What the conflict dialog compares (design §7): the local copy against each cloud head. */
data class ConflictDetails(
    val saveId: String,
    val title: String,
    val localSize: Long,
    val localModified: Long,
    val heads: List<VersionMeta>,
)

data class LibraryUiState(
    val loaded: Boolean = false,
    val shelves: List<ConsoleShelf> = emptyList(),
    val isScanning: Boolean = false,
    val lastReport: ScanReport? = null,
    val drive: DriveConnection = DriveConnection.Disconnected,
    val sync: SyncState = SyncState(),
    val conflict: ConflictDetails? = null,
) {
    val gameCount: Int get() = shelves.sumOf { it.games.size }
    val saveCount: Int get() = shelves.sumOf { s -> s.games.sumOf { it.entries.size } }
    val busy: Boolean get() = isScanning || sync.running != null
}

sealed interface LibraryEvent {
    data class Message(val text: UiText) : LibraryEvent
    data class LaunchConsent(val pendingIntent: PendingIntent) : LibraryEvent

    /** A done deletion; the snackbar offers "Undo". */
    data class Deleted(val text: UiText, val deletion: Deletion) : LibraryEvent
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val library: SaveLibrary,
    private val sync: SyncRepository,
    private val auth: GoogleDriveAuth,
    private val art: ArtResolver,
    private val artSettings: ArtSettings,
    private val steamGridDb: SteamGridDb,
    private val backupSettings: BackupSettings,
    private val backups: BackupStore,
    private val autoSync: AutoSyncSettings,
) : ViewModel() {

    val backupPolicy: StateFlow<BackupPolicy> = backupSettings.policy
    private val _backupUsage = MutableStateFlow<BackupUsage?>(null)
    val backupUsage: StateFlow<BackupUsage?> = _backupUsage

    fun loadBackupUsage() = launchSafely { _backupUsage.value = backups.usage() }

    fun setBackupPolicy(policy: BackupPolicy) = launchSafely {
        backupSettings.set(policy)
        backups.pruneAll()
        _backupUsage.value = backups.usage()
        message(text(R.string.msg_backups_saved, policy.keepCount, policy.maxAgeDays))
    }

    val hasSteamGridDbKey: StateFlow<Boolean> = artSettings.hasKey

    private val conflict = MutableStateFlow<ConflictDetails?>(null)

    val state: StateFlow<LibraryUiState> =
        combine(
            combine(library.library, library.isScanning, library.lastReport, ::Triple),
            auth.connection,
            sync.state,
            conflict,
        ) { (entries, scanning, report), drive, syncState, dialog ->
            LibraryUiState(true, LibraryGrouping.group(entries), scanning, report, drive, syncState, dialog)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    private val _events = Channel<LibraryEvent>(Channel.BUFFERED)
    val events: Flow<LibraryEvent> = _events.receiveAsFlow()

    val autoSyncPrefs: StateFlow<AutoSyncPrefs> = autoSync.state

    fun setAutoSync(prefs: AutoSyncPrefs) = autoSync.set(prefs)

    private var started = false
    private var lastAutoSync = 0L

    /** Sources already told about files Android won't let us read: once per screen, not every scan. */
    private val warnedUnreadable = mutableSetOf<Long>()

    init {
        viewModelScope.launch {
            library.lastReport.collect { report ->
                report?.unreadable?.filter { warnedUnreadable.add(it.sourceId) }
                    ?.distinctBy { it.emulatorId }
                    ?.forEach { message(text(R.string.msg_unreadable_files, it.emulatorName)) }
            }
        }
    }

    /**
     * The library came on screen: the first time a scan (or, with "when the app opens" on, a full
     * automatic sync); later returns from another app sync again, at most once a minute.
     */
    fun onStarted() {
        val first = !started
        started = true
        val auto = autoSync.state.value.onAppOpen && auth.connection.value is DriveConnection.Connected
        val now = android.os.SystemClock.elapsedRealtime()
        when {
            auto && (first || now - lastAutoSync > AUTO_SYNC_INTERVAL_MS) -> {
                lastAutoSync = now
                launchSafely {
                    try {
                        val r = sync.autoSync()
                        if (r.worthReporting()) report(R.string.msg_auto_synced, r)
                    } finally {
                        if (first) findArt()
                    }
                }
            }
            first -> refresh()
        }
    }

    private fun SyncReport.worthReporting() = results.any { it.outcome != Outcome.MARKED_SYNCED && it.outcome != Outcome.SKIPPED_NO_TARGET }

    /** Rescan; when Drive is connected also refresh the sync badges. Then look for missing box art. */
    fun refresh() = launchSafely {
        try {
            if (auth.connection.value is DriveConnection.Connected) {
                sync.check()
            } else {
                library.scan().errors.forEach { message(UiText.Raw("${it.emulatorId} /${it.path}: ${it.error}")) }
            }
        } finally {
            findArt()
        }
    }

    /** Box art is a nicety: failures (offline, GitHub rate limit) are silent and retried next time. */
    private fun findArt() {
        viewModelScope.launch {
            runCatching { art.resolveMissing() }.onFailure {
                Log.w("MemoryCard", "Box art lookup failed", it)
                if (it is SteamGridDbAuthException) message(text(R.string.msg_sgdb_key_rejected_menu))
            }
        }
    }

    /** Checks the key with SteamGridDB, saves it and searches all covers again with it. */
    fun saveSteamGridDbKey(key: String) = launchSafely {
        val trimmed = key.trim()
        if (!steamGridDb.isValid(trimmed)) {
            message(text(R.string.covers_error_key))
            return@launchSafely
        }
        artSettings.setSteamGridDbKey(trimmed)
        art.forgetAll()
        message(text(R.string.msg_key_saved))
        findArt()
    }

    fun removeSteamGridDbKey() = launchSafely {
        artSettings.setSteamGridDbKey(null)
        art.forgetAll()
        findArt()
    }

    fun connectDrive() = launchSafely {
        when (val outcome = auth.authorize()) {
            is AuthorizeOutcome.NeedsConsent -> _events.send(LibraryEvent.LaunchConsent(outcome.pendingIntent))
            is AuthorizeOutcome.Authorized -> sync.check()
        }
    }

    /** The consent screen closed. On failure Google puts the reason into [data]; show it. */
    fun onConsentResult(ok: Boolean, data: Intent?) = launchSafely {
        if (!ok && data == null) {
            message(text(R.string.msg_connect_cancelled))
            return@launchSafely
        }
        auth.completeConsent(data)
        sync.check()
    }

    fun disconnectDrive() {
        auth.disconnect()
        message(text(R.string.msg_drive_disconnected))
    }

    fun push() = launchSafely { report(R.string.msg_pushed, sync.push()) }

    fun pull() = launchSafely { report(R.string.msg_pulled, sync.pull()) }

    fun openConflict(saveId: String) {
        val item = state.value.sync.plan.firstOrNull { it.saveId == saveId && it.action is SyncAction.Conflict } ?: return
        val unit = item.unit ?: return
        val title = state.value.shelves.flatMap { it.games }.firstOrNull { g -> g.entries.any { it.unit.saveId == saveId } }?.game?.title ?: unit.relativePath
        conflict.value = ConflictDetails(saveId, title, unit.sizeBytes, unit.lastModified, VersionGraph(item.remote?.versions.orEmpty()).heads)
    }

    fun dismissConflict() { conflict.value = null }

    fun resolve(choice: ConflictChoice) {
        val details = conflict.value ?: return
        conflict.value = null
        launchSafely {
            val result = sync.resolve(details.saveId, choice)
            message(
                when (result.outcome) {
                    Outcome.RESOLVED -> text(R.string.msg_conflict_resolved, details.title)
                    Outcome.SKIPPED_BUSY -> text(R.string.msg_conflict_busy)
                    else -> text(R.string.msg_conflict_failed, result.message ?: result.outcome.name)
                },
            )
        }
    }

    fun delete(saveId: String, title: String, mode: DeleteMode) = launchSafely {
        val deletion = sync.delete(saveId, mode)
        val done = when (mode) {
            DeleteMode.DEVICE -> R.string.msg_deleted_device
            DeleteMode.CLOUD -> R.string.msg_deleted_cloud
            DeleteMode.EVERYWHERE -> R.string.msg_deleted_everywhere
        }
        _events.send(LibraryEvent.Deleted(text(done, title), deletion))
    }

    fun undo(deletion: Deletion) = launchSafely {
        sync.undo(deletion)
        message(text(R.string.msg_undo_done))
    }

    fun resumeSync(saveId: String) = launchSafely {
        sync.resumeSync(saveId)
        message(text(R.string.msg_resumed))
    }

    fun unhideAll() = launchSafely {
        sync.unhideAll()
        message(text(R.string.msg_unhidden))
    }

    private suspend fun report(@androidx.annotation.StringRes verb: Int, r: SyncReport) {
        val done = r.count(Outcome.UPLOADED) + r.count(Outcome.DOWNLOADED)
        val parts = buildList {
            add(text(verb, done))
            r.count(Outcome.DELETED).takeIf { it > 0 }?.let { add(text(R.string.msg_report_deleted, it)) }
            r.results.count { it.message == RESOLVED_BY_DATE }.takeIf { it > 0 }?.let { add(text(R.string.msg_report_by_date, it)) }
            r.count(Outcome.SKIPPED_CONFLICT).takeIf { it > 0 }?.let { add(text(R.string.msg_report_conflicts, it)) }
            r.count(Outcome.SKIPPED_BUSY).takeIf { it > 0 }?.let { add(text(R.string.msg_report_busy, it)) }
            r.count(Outcome.FAILED).takeIf { it > 0 }?.let { add(text(R.string.msg_report_failed, it)) }
        }
        message(UiText.Joined(parts))
        r.results.firstOrNull { it.outcome == Outcome.FAILED }?.message?.let { message(UiText.Raw(it)) }
    }

    private fun message(text: UiText) {
        viewModelScope.launch { _events.send(LibraryEvent.Message(text)) }
    }

    private fun launchSafely(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: DriveAuthException) {
                message(text(R.string.msg_reconnect_drive))
                auth.disconnect() // shows the "connect" card again
            } catch (e: Exception) {
                message(UiText.Raw(e.message ?: e::class.simpleName.orEmpty()))
            }
        }
    }

    private companion object {
        const val AUTO_SYNC_INTERVAL_MS = 60_000L
    }
}
