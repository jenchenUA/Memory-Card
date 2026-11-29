package ua.jenchen.saveshelf.data.sync

import ua.jenchen.saveshelf.core.model.CardSave
import ua.jenchen.saveshelf.core.model.SaveUnit
import ua.jenchen.saveshelf.core.sync.VersionMeta

/** When the save itself was last written: for a memory card its newest game save, otherwise the file time. */
fun SaveUnit.savedAt(): Long = card?.saves?.maxOfOrNull { it.modified }?.takeIf { it > 0 } ?: lastModified

/**
 * Which side of a conflict holds the newer save, by the saves' own dates (the user's choice: the
 * newer one wins, the other is kept in a backup or the cloud history). Null whenever that is not
 * clear-cut, and the conflict then waits for the user as before.
 */
object NewerSide {
    sealed interface Winner {
        data object Local : Winner
        data class Cloud(val head: VersionMeta) : Winner
    }

    /** Plain saves: strictly newer local time, or exactly one strictly newest head. Unknown dates decide nothing. */
    fun ofFiles(localSavedAt: Long, heads: List<VersionMeta>): Winner? {
        if (localSavedAt <= 0 || heads.isEmpty() || heads.any { it.savedAt <= 0 }) return null
        val newest = heads.maxOf { it.savedAt }
        val newestHeads = heads.filter { it.savedAt == newest }
        return when {
            localSavedAt > newest -> Winner.Local
            newest > localSavedAt && newestHeads.size == 1 -> Winner.Cloud(newestHeads.single())
            else -> null
        }
    }

    /**
     * Memory cards, game by game: every game that differs must be newer on the same side. A card with
     * one game newer here and another newer in the cloud cannot be split, so it stays a conflict.
     */
    fun ofCards(local: List<CardSave>, cloud: List<CardSave>): Side? {
        val l = local.associate { it.folder to it.modified }
        val c = cloud.associate { it.folder to it.modified }
        val sides = (l.keys + c.keys).mapNotNull { folder ->
            val a = l[folder] ?: 0
            val b = c[folder] ?: 0
            when {
                a > b -> Side.LOCAL
                b > a -> Side.CLOUD
                else -> null
            }
        }.toSet()
        return sides.singleOrNull()
    }

    enum class Side { LOCAL, CLOUD }
}
