package com.example.gamesaveshelf.data.emulators

import com.example.gamesaveshelf.core.files.FileAccess
import com.example.gamesaveshelf.core.files.FileRef
import com.example.gamesaveshelf.core.model.KnownSaveExtensions
import com.example.gamesaveshelf.core.model.SaveKind
import kotlinx.coroutines.flow.takeWhile
import javax.inject.Inject

/** Heuristic scan of a user-picked folder by known save extensions (design §4.4 step 6, fallback only). */
class FolderScanner @Inject constructor() {

    data class ExtensionStat(val extension: String, val kind: SaveKind, val count: Int, val bytes: Long, val samples: List<String>)

    data class Result(val scannedEntries: Int, val truncated: Boolean, val byExtension: List<ExtensionStat>) {
        val totalMatched: Int get() = byExtension.sumOf { it.count }
    }

    suspend fun scan(access: FileAccess, dir: FileRef, maxDepth: Int = 6, maxEntries: Int = 20_000): Result {
        data class Acc(var count: Int = 0, var bytes: Long = 0, val samples: MutableList<String> = mutableListOf())
        val stats = sortedMapOf<String, Acc>()
        var seen = 0
        access.walk(dir, maxDepth).takeWhile { seen < maxEntries }.collect { e ->
            seen++
            if (e.isDirectory) return@collect
            val ext = e.name.substringAfterLast('.', "").lowercase()
            if (KnownSaveExtensions.kindOf(ext) == null) return@collect
            val acc = stats.getOrPut(ext) { Acc() }
            acc.count++
            acc.bytes += e.sizeBytes
            if (acc.samples.size < 3) acc.samples += e.name
        }
        return Result(
            scannedEntries = seen,
            truncated = seen >= maxEntries,
            byExtension = stats.map { (ext, a) -> ExtensionStat(ext, KnownSaveExtensions.kindOf(ext)!!, a.count, a.bytes, a.samples) }
                .sortedByDescending { it.count },
        )
    }
}
