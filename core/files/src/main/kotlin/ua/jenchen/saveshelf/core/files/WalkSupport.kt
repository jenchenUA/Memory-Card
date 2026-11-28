package ua.jenchen.saveshelf.core.files

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Generic BFS used by implementations that only know how to [FileAccess.list]. */
internal fun FileAccess.walkByListing(dir: FileRef, maxDepth: Int): Flow<FileEntry> = flow {
    var level = listOf(dir to "")
    var depth = 1
    while (level.isNotEmpty() && depth <= maxDepth) {
        val next = mutableListOf<Pair<FileRef, String>>()
        for ((folder, prefix) in level) {
            for (entry in list(folder)) {
                val withPath = entry.copy(relativePath = prefix + entry.name)
                emit(withPath)
                if (entry.isDirectory) next += entry.ref to (withPath.relativePath + "/")
            }
        }
        level = next
        depth++
    }
}

/** Separators only: spaces are kept, folder names like "Games " (trailing space) are real on SD cards. */
internal fun String.normalizedRelativePath(): String =
    replace('\\', '/').trim('/').replace(Regex("/+"), "/")
