package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ua.jenchen.saveshelf.core.sync.SyncAction
import ua.jenchen.saveshelf.data.saves.SaveLibrary
import javax.inject.Inject
import javax.inject.Singleton

enum class SyncOp { CHECK, PUSH, PULL, RESOLVE, DELETE, AUTO }

data class SyncState(
    val running: SyncOp? = null,
    /** Last plan: what each save would do. Cloud-only saves appear only here, not in the library. */
    val plan: List<SyncItem> = emptyList(),
    val lastReport: SyncReport? = null,
    /** Saves removed from this device only; their cloud copies stay. */
    val hiddenCount: Int = 0,
) {
    /** Cloud saves that "Pull" will bring to this device. */
    val cloudOnly: List<SyncItem> get() = plan.filter { it.unit == null && it.action is SyncAction.Download && it.hasTarget }

    /** Cloud saves of emulators (or kinds) this device does not track; Pull leaves them alone. */
    val cloudOnlyElsewhere: List<SyncItem> get() = plan.filter { it.unit == null && it.action is SyncAction.Download && !it.hasTarget }
    val conflicts: List<SyncItem> get() = plan.filter { it.action is SyncAction.Conflict }
}

/**
 * Manual sync for the UI (design §8, "two buttons"): every operation rescans first, so decisions use
 * fresh hashes, and operations never overlap. Errors propagate to the caller.
 */
@Singleton
class SyncRepository @Inject constructor(
    private val library: SaveLibrary,
    private val engine: SyncEngine,
    private val janitor: Janitor,
    private val janitorSchedule: JanitorSchedule,
    private val clock: java.time.Clock,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    /** Rescan + plan: refreshes the status badges without transferring anything. */
    suspend fun check() = run(SyncOp.CHECK) { null }

    suspend fun push(): SyncReport = run(SyncOp.PUSH) { engine.push() }!!

    suspend fun pull(): SyncReport = run(SyncOp.PULL) { engine.pull() }!!

    /**
     * Automatic sync (app opened, emulator closed): upload, then download, in one operation. Same
     * safeguards as the buttons: conflicts and files still being written are skipped and reported.
     */
    suspend fun autoSync(): SyncReport = run(SyncOp.AUTO) {
        val pushed = engine.push()
        val pulled = engine.pull()
        // A save in sync is reported by both passes; keep one result per save, the more telling one.
        val merged = (pushed.results + pulled.results).groupBy { it.saveId }.map { (_, rs) ->
            rs.firstOrNull { it.outcome != Outcome.MARKED_SYNCED } ?: rs.first()
        }
        SyncReport(merged)
    }!!

    suspend fun resolve(saveId: String, choice: ConflictChoice): ItemResult {
        var result: ItemResult? = null
        run(SyncOp.RESOLVE) { result = engine.resolve(saveId, choice); null }
        return result!!
    }

    /** Deletes a save (design §11); keep the result to [undo] it. */
    suspend fun delete(saveId: String, mode: DeleteMode): Deletion {
        var deletion: Deletion? = null
        run(SyncOp.DELETE) { deletion = engine.delete(saveId, mode); null }
        return deletion!!
    }

    suspend fun undo(deletion: Deletion) = run(SyncOp.DELETE) { engine.undo(deletion); null }

    suspend fun resumeSync(saveId: String) = run(SyncOp.CHECK) { engine.resumeSync(saveId); null }

    suspend fun unhideAll() = run(SyncOp.CHECK) { engine.unhideAll(); null }

    /** Janitor at most once a day; its failure never fails the sync that triggered it. */
    private suspend fun cleanCloudIfDue() {
        val now = clock.millis()
        if (now - janitorSchedule.lastRun() < Janitor.DAY) return
        runCatching { janitor.run() }.onSuccess { janitorSchedule.markRun(now) }
    }

    private suspend fun run(op: SyncOp, action: suspend () -> SyncReport?): SyncReport? = mutex.withLock {
        _state.update { it.copy(running = op) }
        try {
            library.scan()
            val report = action()
            // Rescan after transfers so downloaded files show real sizes, regions and titles.
            if (op != SyncOp.CHECK) library.scan()
            if (op == SyncOp.PUSH || op == SyncOp.PULL || op == SyncOp.AUTO) cleanCloudIfDue()
            val plan = engine.plan()
            val hidden = engine.hiddenCount()
            _state.update { it.copy(plan = plan, lastReport = report ?: it.lastReport, hiddenCount = hidden) }
            report
        } finally {
            _state.update { it.copy(running = null) }
        }
    }
}
