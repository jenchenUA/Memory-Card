package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.toList
import ua.jenchen.saveshelf.core.files.FileAccess
import ua.jenchen.saveshelf.core.files.FileRef
import ua.jenchen.saveshelf.core.files.replaceDir
import ua.jenchen.saveshelf.core.files.replaceFile
import ua.jenchen.saveshelf.data.saves.FolderView
import ua.jenchen.saveshelf.data.saves.hash.ContentHasher
import ua.jenchen.saveshelf.data.saves.hash.DeterministicZip
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream

/**
 * A save as bytes ready for the cloud: the raw file, or a deterministic zip of a folder (design §5).
 * [contentHash] matches what the scanner stores as SaveUnit.localHash (file SHA-256 or tree hash).
 */
class PackedSave(val bytes: ByteArray, val contentHash: String, val isFolder: Boolean) {
    val blobSha256: String by lazy { ContentHasher.sha256(bytes) }
}

/**
 * Converts between local save files and [PackedSave] blobs. Saves are small (KB to a few MB), so a
 * blob is held in memory; save states — the large ones — are off by default (design §7).
 */
class SavePackager(private val folderDepth: Int = 8) {

    /** [view]: which files of a folder belong to the save, and under which cloud paths (see FolderView). */
    suspend fun pack(access: FileAccess, ref: FileRef, isFolder: Boolean, view: FolderView = FolderView.Identity): PackedSave {
        if (!isFolder) {
            val bytes = access.openRead(ref).use { it.readBytes() }
            return PackedSave(bytes, ContentHasher.sha256(bytes), isFolder = false)
        }
        val files = access.walk(ref, folderDepth).filter { !it.isDirectory }.toList()
        val contents = files.mapNotNull { f -> view.toCloud(f.relativePath)?.let { it to f } }
            .associate { (cloudPath, f) -> cloudPath to access.openRead(f.ref).use { s -> s.readBytes() } }
        val out = ByteArrayOutputStream()
        DeterministicZip.write(contents.map { (path, bytes) -> DeterministicZip.Entry(path) { ByteArrayInputStream(bytes) } }, out)
        return PackedSave(out.toByteArray(), treeHash(contents), isFolder = true)
    }

    /** Content hash of a blob as it would be after unpacking — used to verify a download. */
    fun contentHashOf(bytes: ByteArray, isFolder: Boolean): String =
        if (isFolder) treeHash(unzip(bytes)) else ContentHasher.sha256(bytes)

    /**
     * Writes [packed] as [name] inside [parent], replacing the existing file/folder atomically. With a
     * [view], cloud paths go to their local places, and the folder's files outside the view (another
     * Cemu account's) are carried over unchanged.
     */
    suspend fun unpack(access: FileAccess, parent: FileRef, name: String, packed: PackedSave, view: FolderView = FolderView.Identity): FileRef {
        if (!packed.isFolder) return access.replaceFile(parent, name) { it.write(packed.bytes) }
        val kept = if (view === FolderView.Identity) emptyMap() else access.child(parent, name)?.takeIf { it.isDirectory }?.let { old ->
            access.walk(old.ref, folderDepth).filter { !it.isDirectory && view.toCloud(it.relativePath) == null }.toList()
                .associate { it.relativePath to access.openRead(it.ref).use { s -> s.readBytes() } }
        }.orEmpty()
        val entries = unzip(packed.bytes).mapKeys { (cloudPath, _) -> view.toLocal(cloudPath) } + kept
        return access.replaceDir(parent, name) { tmp ->
            val dirs = HashMap<String, FileRef>().apply { put("", tmp) }
            suspend fun dirFor(path: String): FileRef = dirs[path] ?: run {
                val parentPath = path.substringBeforeLast('/', "")
                access.createDir(dirFor(parentPath), path.substringAfterLast('/')).also { dirs[path] = it }
            }
            for ((path, bytes) in entries.toSortedMap()) {
                val dir = dirFor(path.substringBeforeLast('/', ""))
                val file = access.createFile(dir, path.substringAfterLast('/'))
                access.openWrite(file).use { it.write(bytes) }
            }
        }
    }

    /** Deletes a folder save: the whole folder, or with a [view] only its files (others stay). */
    suspend fun delete(access: FileAccess, ref: FileRef, view: FolderView = FolderView.Identity) {
        if (view === FolderView.Identity) return access.delete(ref)
        access.walk(ref, folderDepth).filter { !it.isDirectory && view.toCloud(it.relativePath) != null }.toList().forEach { access.delete(it.ref) }
    }

    private fun treeHash(contents: Map<String, ByteArray>): String =
        ContentHasher.treeHash(contents.map { (path, bytes) -> ContentHasher.TreeFile(path, bytes.size.toLong(), ContentHasher.sha256(bytes)) })

    /** Entry path → bytes. Rejects paths that could escape the target folder (zip slip). */
    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val result = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val path = entry.name.replace('\\', '/')
                if (path.startsWith("/") || path.split('/').any { it == ".." || it.isEmpty() }) {
                    throw IOException("Unsafe path in archive: ${entry.name}")
                }
                result[path] = zip.readBytes()
            }
        }
        return result
    }
}
