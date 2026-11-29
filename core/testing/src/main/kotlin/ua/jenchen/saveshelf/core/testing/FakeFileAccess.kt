package ua.jenchen.saveshelf.core.testing

import ua.jenchen.saveshelf.core.files.Availability
import ua.jenchen.saveshelf.core.files.FileAccess
import ua.jenchen.saveshelf.core.files.FileEntry
import ua.jenchen.saveshelf.core.files.FileRef
import ua.jenchen.saveshelf.core.files.Resolution
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.StorageRoot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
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

    /** Files that are listed but refuse to open, like another app's private files (EACCES). */
    val unreadablePaths = mutableSetOf<String>()

    /** Roots for which [resolve] answers Unsupported. */
    val unsupportedRoots = mutableSetOf<StorageRoot>()

    fun addFile(path: String, content: ByteArray = ByteArray(16), lastModified: Long = 0): FakeFileAccess = apply {
        val p = norm(path)
        ensureDirs(parentOf(p))
        nodes[p] = Node(isDirectory = false, bytes = content, lastModified = lastModified)
    }

    fun addFile(path: String, text: String, lastModified: Long = 0): FakeFileAccess =
        addFile(path, text.toByteArray(), lastModified)

    fun remove(path: String): FakeFileAccess = apply {
        val p = norm(path)
        nodes.keys.filter { it == p || it.startsWith("$p/") }.forEach { nodes.remove(it) }
    }

    fun addDir(path: String): FakeFileAccess = apply { ensureDirs(norm(path)) }

    override suspend fun availability(): Availability = availability

    override suspend fun volumes(): List<String?> =
        listOf<String?>(null) + nodes.keys.filter { it.startsWith("volumes/") }.map { it.split('/')[1] }.distinct()

    /** Files of a non-primary volume live under "volumes/<uuid>/" in this fake. */
    override suspend fun resolve(root: StorageRoot, relativePath: String, volume: String?): Resolution {
        if (root in unsupportedRoots) return Resolution.Unsupported("fake: unsupported root $root")
        val p = norm(if (volume == null) relativePath else "volumes/$volume/$relativePath")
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
        var level = listOf(dir to "")
        var depth = 1
        while (level.isNotEmpty() && depth <= maxDepth) {
            val next = mutableListOf<Pair<FileRef, String>>()
            for ((folder, prefix) in level) for (e in list(folder)) {
                val withPath = e.copy(relativePath = prefix + e.name)
                emit(withPath)
                if (e.isDirectory) next += e.ref to (withPath.relativePath + "/")
            }
            level = next
            depth++
        }
    }

    override suspend fun openRead(file: FileRef): InputStream {
        val node = nodes[file.id]?.takeIf { !it.isDirectory } ?: throw FileNotFoundException(file.id)
        if (file.id in unreadablePaths) throw FileNotFoundException("${file.id}: open failed: EACCES (Permission denied)")
        return ByteArrayInputStream(node.bytes)
    }

    override suspend fun createFile(dir: FileRef, name: String): FileRef = create(dir, name, isDirectory = false)

    override suspend fun createDir(dir: FileRef, name: String): FileRef = create(dir, name, isDirectory = true)

    private fun create(dir: FileRef, name: String, isDirectory: Boolean): FileRef {
        check(nodes[dir.id]?.isDirectory == true) { "fake: no folder ${dir.id}" }
        val p = childPath(dir.id, name)
        if (p in nodes) throw IOException("fake: $p exists")
        failNextWriteAt?.let { if (p.endsWith(it)) { failNextWriteAt = null; throw IOException("fake: injected failure at $p") } }
        nodes[p] = Node(isDirectory)
        return FileRef(method, p)
    }

    override suspend fun openWrite(file: FileRef): OutputStream {
        val node = nodes[file.id]?.takeIf { !it.isDirectory } ?: throw FileNotFoundException(file.id)
        if (file.id in unreadablePaths) throw FileNotFoundException("${file.id}: open failed: EACCES (Permission denied)")
        return object : ByteArrayOutputStream() {
            override fun close() {
                super.close()
                node.bytes = toByteArray()
                node.lastModified = ++writeClock
            }
        }
    }

    override suspend fun rename(ref: FileRef, newName: String): FileRef {
        val from = ref.id
        val to = childPath(parentOf(from), newName)
        if (from !in nodes) throw FileNotFoundException(from)
        if (to in nodes) throw IOException("fake: $to exists")
        val moved = nodes.keys.filter { it == from || it.startsWith("$from/") }
        moved.forEach { old -> nodes[to + old.removePrefix(from)] = nodes.remove(old)!! }
        return FileRef(method, to)
    }

    override suspend fun delete(ref: FileRef) {
        nodes.keys.filter { it == ref.id || it.startsWith("${ref.id}/") }.forEach { nodes.remove(it) }
    }

    /** Next [createFile]/[createDir] whose path ends with this throws — to test interrupted writes. */
    var failNextWriteAt: String? = null

    private var writeClock = 1_000_000L

    /** Bytes of a file, or null. */
    fun read(path: String): ByteArray? = nodes[norm(path)]?.takeIf { !it.isDirectory }?.bytes

    /** All paths under [prefix] (files and folders), for assertions. */
    fun paths(prefix: String = ""): List<String> = nodes.keys.filter { it.isNotEmpty() && (prefix.isEmpty() || it == norm(prefix) || it.startsWith(norm(prefix) + "/")) }

    private fun childPath(dir: String, name: String) = if (dir.isEmpty()) name else "$dir/$name"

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
