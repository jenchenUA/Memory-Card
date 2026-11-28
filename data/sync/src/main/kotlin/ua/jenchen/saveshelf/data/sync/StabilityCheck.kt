package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.toList
import ua.jenchen.saveshelf.core.files.FileAccess
import ua.jenchen.saveshelf.core.files.FileRef

/**
 * "Don't touch a file while the emulator writes it" (design §7): size and mtime must stay the same
 * for [windowMs]. mtime is only used to notice activity here, never to decide what to sync.
 */
class StabilityCheck(private val windowMs: Long = 10_000, private val folderDepth: Int = 8) {

    class Target(val key: String, val access: FileAccess, val parent: FileRef, val name: String, val isFolder: Boolean)

    suspend fun isStable(access: FileAccess, parent: FileRef, name: String, isFolder: Boolean): Boolean {
        val before = fingerprint(access, parent, name, isFolder)
        delay(windowMs)
        return before == fingerprint(access, parent, name, isFolder)
    }

    /** One shared window for many files: keys of the targets that changed while waiting. */
    suspend fun busyAmong(targets: List<Target>): Set<String> {
        if (targets.isEmpty()) return emptySet()
        val before = targets.associate { it.key to fingerprint(it.access, it.parent, it.name, it.isFolder) }
        delay(windowMs)
        return targets.filter { before[it.key] != fingerprint(it.access, it.parent, it.name, it.isFolder) }.map { it.key }.toSet()
    }

    private suspend fun fingerprint(access: FileAccess, parent: FileRef, name: String, isFolder: Boolean): List<Long>? {
        val entry = access.child(parent, name) ?: return null
        if (!isFolder) return listOf(entry.sizeBytes, entry.lastModified)
        val files = access.walk(entry.ref, folderDepth).filter { !it.isDirectory }.toList()
        return listOf(files.size.toLong(), files.sumOf { it.sizeBytes }, files.maxOfOrNull { it.lastModified } ?: 0)
    }
}
