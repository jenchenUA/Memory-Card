package com.example.gamesaveshelf.core.files

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Generic BFS used by implementations that only know how to [FileAccess.list]. */
internal fun FileAccess.walkByListing(dir: FileRef, maxDepth: Int): Flow<FileEntry> = flow {
    var level = listOf(dir)
    var depth = 1
    while (level.isNotEmpty() && depth <= maxDepth) {
        val next = mutableListOf<FileRef>()
        for (folder in level) {
            for (entry in list(folder)) {
                emit(entry)
                if (entry.isDirectory) next += entry.ref
            }
        }
        level = next
        depth++
    }
}

internal fun String.normalizedRelativePath(): String =
    trim().replace('\\', '/').trim('/').replace(Regex("/+"), "/")
