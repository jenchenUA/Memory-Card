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
import ua.jenchen.saveshelf.data.sync.BackupPolicy
import ua.jenchen.saveshelf.data.sync.BackupSettings
import ua.jenchen.saveshelf.data.sync.BackupStore
import ua.jenchen.saveshelf.data.sync.BackupUsage
import ua.jenchen.saveshelf.data.sync.ConflictChoice
import ua.jenchen.saveshelf.data.sync.DeleteMode
import ua.jenchen.saveshelf.data.sync.Deletion
import ua.jenchen.saveshelf.data.sync.Outcome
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
    data class Message(val text: String) : LibraryEvent
    data class LaunchConsent(val pendingIntent: PendingIntent) : LibraryEvent

    /** A done deletion; the snackbar offers "Скасувати". */
    data class Deleted(val text: String, val deletion: Deletion) : LibraryEvent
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
) : ViewModel() {

    val backupPolicy: StateFlow<BackupPolicy> = backupSettings.policy
    private val _backupUsage = MutableStateFlow<BackupUsage?>(null)
    val backupUsage: StateFlow<BackupUsage?> = _backupUsage

    fun loadBackupUsage() = launchSafely { _backupUsage.value = backups.usage() }

    fun setBackupPolicy(policy: BackupPolicy) = launchSafely {
        backupSettings.set(policy)
        backups.pruneAll()
        _backupUsage.value = backups.usage()
        message("Збережено: до ${policy.keepCount} копій, ${policy.maxAgeDays} дн.")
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

    init { refresh() }

    /** Rescan; when Drive is connected also refresh the sync badges. Then look for missing box art. */
    fun refresh() = launchSafely {
        try {
            if (auth.connection.value is DriveConnection.Connected) {
                sync.check()
            } else {
                library.scan().errors.forEach { message("${it.emulatorId} /${it.path}: ${it.error}") }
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
                if (it is SteamGridDbAuthException) message("SteamGridDB не прийняв API-ключ — перевірте його в меню «Обкладинки»")
            }
        }
    }

    /** Checks the key with SteamGridDB, saves it and searches all covers again with it. */
    fun saveSteamGridDbKey(key: String) = launchSafely {
        val trimmed = key.trim()
        if (!steamGridDb.isValid(trimmed)) {
            message("SteamGridDB не прийняв цей ключ")
            return@launchSafely
        }
        artSettings.setSteamGridDbKey(trimmed)
        art.forgetAll()
        message("Ключ збережено — шукаю обкладинки")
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
            message("Підключення скасовано")
            return@launchSafely
        }
        auth.completeConsent(data)
        sync.check()
    }

    fun disconnectDrive() {
        auth.disconnect()
        message("Google Drive відключено. Дані в хмарі не видалено.")
    }

    fun push() = launchSafely { report("Відправлено", sync.push()) }

    fun pull() = launchSafely { report("Отримано", sync.pull()) }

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
                    Outcome.RESOLVED -> "Конфлікт «${details.title}» вирішено"
                    Outcome.SKIPPED_BUSY -> "Файл зараз змінюється — закрийте емулятор і спробуйте ще раз"
                    else -> "Не вдалося вирішити: ${result.message ?: result.outcome}"
                },
            )
        }
    }

    fun delete(saveId: String, title: String, mode: DeleteMode) = launchSafely {
        val deletion = sync.delete(saveId, mode)
        val where = when (mode) {
            DeleteMode.DEVICE -> "з цього пристрою"
            DeleteMode.CLOUD -> "з хмари"
            DeleteMode.EVERYWHERE -> "скрізь"
        }
        _events.send(LibraryEvent.Deleted("«$title» видалено $where", deletion))
    }

    fun undo(deletion: Deletion) = launchSafely {
        sync.undo(deletion)
        message("Видалення скасовано")
    }

    fun resumeSync(saveId: String) = launchSafely {
        sync.resumeSync(saveId)
        message("Збереження знову синхронізується — натисніть «Відправити»")
    }

    fun unhideAll() = launchSafely {
        sync.unhideAll()
        message("«Забрати» поверне приховані збереження")
    }

    private suspend fun report(verb: String, r: SyncReport) {
        val done = r.count(Outcome.UPLOADED) + r.count(Outcome.DOWNLOADED)
        val parts = buildList {
            add("$verb: $done")
            r.count(Outcome.DELETED).takeIf { it > 0 }?.let { add("видалено скрізь: $it") }
            r.count(Outcome.SKIPPED_CONFLICT).takeIf { it > 0 }?.let { add("конфліктів: $it") }
            r.count(Outcome.SKIPPED_BUSY).takeIf { it > 0 }?.let { add("зайняті емулятором: $it") }
            r.count(Outcome.FAILED).takeIf { it > 0 }?.let { add("помилок: $it") }
        }
        message(parts.joinToString(" · "))
        r.results.firstOrNull { it.outcome == Outcome.FAILED }?.message?.let { message(it) }
    }

    private fun message(text: String) {
        viewModelScope.launch { _events.send(LibraryEvent.Message(text)) }
    }

    private fun launchSafely(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: DriveAuthException) {
                message(e.message ?: "Потрібно знову підключити Google Drive")
                auth.disconnect() // shows the "connect" card again
            } catch (e: Exception) {
                message(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }
}
