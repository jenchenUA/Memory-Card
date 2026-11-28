package ua.jenchen.saveshelf.data.sync

import ua.jenchen.saveshelf.core.sync.CloudProvider
import ua.jenchen.saveshelf.core.sync.RemoteSave
import ua.jenchen.saveshelf.core.sync.VersionGraph
import java.time.Clock

/**
 * Cloud cleanup (design §11). Saves whose tombstone is older than [tombstoneTtlMs] go for good —
 * until then "delete" can still be undone or synced again. Of a live save's versions, the heads,
 * the newest [keepVersions] and every version younger than [versionTtlMs] stay, so a device that
 * has not synced for weeks still finds its base and gets no false conflict.
 */
class Janitor(
    private val cloud: CloudProvider,
    private val clock: Clock,
    private val keepVersions: Int = 10,
    private val versionTtlMs: Long = 90 * DAY,
    private val tombstoneTtlMs: Long = 30 * DAY,
) {
    data class Plan(val saves: List<String>, val versions: List<Pair<String, String>>)

    data class Result(val savesRemoved: Int, val versionsRemoved: Int)

    suspend fun run(): Result {
        val plan = plan(cloud.listChanges(null).saves, clock.millis())
        plan.saves.forEach { cloud.deleteSave(it) }
        plan.versions.forEach { (saveId, versionId) -> cloud.deleteVersion(saveId, versionId) }
        return Result(plan.saves.size, plan.versions.size)
    }

    fun plan(saves: List<RemoteSave>, now: Long): Plan {
        val expired = saves.filter { s -> s.meta.tombstone && s.meta.deletedAt?.let { now - it > tombstoneTtlMs } == true }
        val old = saves.filterNot { it.meta.tombstone }.flatMap { save ->
            val heads = VersionGraph(save.versions).heads.map { it.versionId }.toSet()
            save.versions.sortedByDescending { it.createdAt }.drop(keepVersions)
                .filter { it.versionId !in heads && now - it.createdAt > versionTtlMs }
                .map { save.meta.saveId to it.versionId }
        }
        return Plan(expired.map { it.meta.saveId }, old)
    }

    companion object {
        const val DAY = 24L * 60 * 60 * 1000
    }
}

/** When the janitor last ran: it runs at most once a day, after a Push or Pull. */
interface JanitorSchedule {
    fun lastRun(): Long
    fun markRun(at: Long)
}
