package ua.jenchen.saveshelf.core.sync

/**
 * The versions of one save form a DAG through [VersionMeta.parentVersionIds] (design §6).
 * Two devices that each upload a child of the same version produce two heads — that is a conflict,
 * detected without any locking.
 */
class VersionGraph(versions: Collection<VersionMeta>) {
    private val byId: Map<String, VersionMeta> = versions.associateBy { it.versionId }

    /** Versions that are nobody's parent, oldest first (ties broken by id for determinism). */
    val heads: List<VersionMeta> = run {
        val parents = byId.values.flatMap { it.parentVersionIds }.toSet()
        byId.values.filter { it.versionId !in parents }.sortedWith(compareBy({ it.createdAt }, { it.versionId }))
    }

    operator fun get(versionId: String): VersionMeta? = byId[versionId]

    operator fun contains(versionId: String): Boolean = versionId in byId

    /** True if [ancestorId] is [descendantId] itself or reachable through parents. */
    fun isAncestor(ancestorId: String, descendantId: String): Boolean {
        val seen = HashSet<String>()
        val queue = ArrayDeque(listOf(descendantId))
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (id == ancestorId) return true
            if (!seen.add(id)) continue
            byId[id]?.parentVersionIds?.let(queue::addAll)
        }
        return false
    }
}
