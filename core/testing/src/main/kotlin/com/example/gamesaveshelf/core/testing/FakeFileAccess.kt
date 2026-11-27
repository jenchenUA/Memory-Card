package com.example.gamesaveshelf.core.testing

import com.example.gamesaveshelf.core.files.Availability
import com.example.gamesaveshelf.core.files.FileAccess
import com.example.gamesaveshelf.core.files.FileEntry
import com.example.gamesaveshelf.core.files.FileRef
import com.example.gamesaveshelf.core.files.Resolution
import com.example.gamesaveshelf.core.model.AccessMethod
import com.example.gamesaveshelf.core.model.StorageRoot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.io.InputStream

/**
 * In-memory [FileAccess]. Paths are relative to the fake storage root, '/'-separated.
 * Reused by SyncEngine tests in later stages.
 */
class FakeFileAccess(
    override val method: AccessMethod = AccessMethod.SAF,
    var availability: Availability = Availability.Available,
) : FileAccess {

    private class Node(val isDirectory: Boolean, var bytes: ByteArray = ByteArray(0), var lastModified: Long = 0)

    private val nodes = sortedMapOf<String, Node>("" to Node(isDirectory = true))

    /** Paths for which [resolve] answers NoPermission (prefix match). */
    val deniedPrefixes = mutableSetOf<String>()

    /** Roots for which [resolve] answers Unsupported. */
    val unsupportedRoots = mutableSetOf<StorageRoot>()

    fun addFile(path: String, content: ByteArray = ByteArray(16), lastModified: Long = 0): FakeFileAccess = apply {
        val p = norm(path)
        ensureDirs(parentOf(p))
        nodes[p] = Node(isDirectory = false, bytes = content, lastModified = lastModified)
    }

    fun addFile(path: String, text: String): FakeFileAccess = addFile(path, text.toByteArray())

    fun addDir(path: String): FakeFileAccess = apply { ensureDirs(norm(path)) }

    override suspend fun availability(): Availability = availability

    override suspend fun resolve(root: StorageRoot, relativePath: String): Resolution {
        if (root in unsupportedRoots) return Resolution.Unsupported("fake: unsupported root $root")
        val p = norm(relativePath)
        if (deniedPrefixes.any { p == it || p.startsWith("$it/") }) return Resolution.NoPermission("fake: denied")
        val node = nodes[p] ?: return Resolution.NotFound
        return Resolution.Found(FileRef(method, p), node.isDirectory)
    }

    override suspend fun list(dir: FileRef): List<FileEntry> {
        val prefix = if (dir.id.isEmpty()) "" else dir.id + "/"
        return nodes.entries
            .filter { (path, _) -> path.startsWith(prefix) && path != dir.id && !path.removePrefix(prefix).contains('/') }
            .map { (path, node) ->
                FileEntry(
                    name = path.substringAfterLast('/'),
                    isDirectory = node.isDirectory,
                    sizeBytes = node.bytes.size.toLong(),
                    lastModified = node.lastModified,
                    ref = FileRef(method, path),
                )
            }
    }

    override fun walk(dir: FileRef, maxDepth: Int): Flow<FileEntry> = flow {
        var level = listOf(dir)
        var depth = 1
        while (level.isNotEmpty() && depth <= maxDepth) {
            val next = mutableListOf<FileRef>()
            for (folder in level) for (e in list(folder)) {
                emit(e)
                if (e.isDirectory) next += e.ref
            }
            level = next
            depth++
        }
    }

    override suspend fun openRead(file: FileRef): InputStream {
        val node = nodes[file.id]?.takeIf { !it.isDirectory } ?: throw FileNotFoundException(file.id)
        return ByteArrayInputStream(node.bytes)
    }

    private fun ensureDirs(path: String) {
        if (path.isEmpty()) return
        var acc = ""
        for (part in path.split('/')) {
            acc = if (acc.isEmpty()) part else "$acc/$part"
            nodes.getOrPut(acc) { Node(isDirectory = true) }
        }
    }

    private fun parentOf(p: String) = p.substringBeforeLast('/', "")

    private fun norm(p: String) = p.trim('/').replace(Regex("/+"), "/")
}
