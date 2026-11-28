package ua.jenchen.saveshelf.core.sync

/** The last version this device synced: B in design §7. */
data class SyncBase(val versionId: String, val contentHash: String)

/** What to do with one save. Produced by [SyncDecider], executed by the sync engine. */
sealed interface SyncAction {
    /** L = R: nothing to transfer; remember [head] as the new base. */
    data class InSync(val head: VersionMeta) : SyncAction

    /** Local content is new: upload it as a child of [parents] (empty for the first version). */
    data class Upload(val parents: List<VersionMeta>) : SyncAction

    /** Cloud content is new: back up the local file, then replace it with [head]. */
    data class Download(val head: VersionMeta) : SyncAction

    /** Both sides changed, or the cloud has several heads. Never resolved silently (design §7). */
    data class Conflict(val heads: List<VersionMeta>, val reason: ConflictReason) : SyncAction

    /** The local file was synced before and is gone now: ask the user, never delete the cloud copy. */
    data class LocalMissing(val head: VersionMeta?) : SyncAction

    /** Neither side has content (e.g. a cloud save with no versions yet and no local file). */
    data object Nothing : SyncAction
}

enum class ConflictReason {
    /** L ≠ B and R ≠ B. */
    BOTH_CHANGED,
    /** The cloud already has two or more heads (two devices uploaded children of the same version). */
    DIVERGED_CLOUD,
    /** First sync on this device, but the cloud already has different content for the same save. */
    UNRELATED_HISTORY,
}

/**
 * The L/B/R table from design §7 as a pure function. Content is compared by hash only — never by
 * mtime, since device clocks differ and copies rewrite timestamps.
 */
object SyncDecider {

    /**
     * @param localHash content hash of the local file/folder, or null if it is not present locally.
     * @param base the version this device last synced (null if never synced).
     * @param versions all cloud versions of this save (empty if it is not in the cloud).
     */
    fun decide(localHash: String?, base: SyncBase?, versions: Collection<VersionMeta>): SyncAction {
        val graph = VersionGraph(versions)
        val heads = graph.heads

        if (localHash == null) {
            return when {
                base != null -> SyncAction.LocalMissing(heads.singleOrNull())
                heads.isEmpty() -> SyncAction.Nothing
                heads.size == 1 -> SyncAction.Download(heads.single()) // new device
                else -> SyncAction.Conflict(heads, ConflictReason.DIVERGED_CLOUD)
            }
        }

        if (heads.isEmpty()) return SyncAction.Upload(parents = emptyList())
        if (heads.size > 1) return SyncAction.Conflict(heads, ConflictReason.DIVERGED_CLOUD)

        val head = heads.single()
        if (head.contentHash == localHash) return SyncAction.InSync(head)

        // A base the cloud no longer knows tells us nothing about R; treat it as unknown.
        val knownBase = base?.takeIf { it.versionId in graph }
        return when {
            knownBase == null -> SyncAction.Conflict(heads, ConflictReason.UNRELATED_HISTORY)
            head.versionId == knownBase.versionId -> SyncAction.Upload(parents = listOf(head)) // R = B, L ≠ B
            localHash == knownBase.contentHash -> SyncAction.Download(head)                    // L = B, R ≠ B
            else -> SyncAction.Conflict(heads, ConflictReason.BOTH_CHANGED)
        }
    }
}
