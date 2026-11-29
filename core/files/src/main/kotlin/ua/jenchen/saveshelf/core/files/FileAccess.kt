package ua.jenchen.saveshelf.core.files

import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.StorageRoot
import kotlinx.coroutines.flow.Flow
import java.io.InputStream
import java.io.OutputStream

/**
 * Opaque handle to a file or folder. [id] is interpreted only by the [FileAccess] that created it
 * (an absolute path for All files access, a tree document URI for SAF, a fake path in tests).
 */
data class FileRef(val method: AccessMethod, val id: String)

data class FileEntry(
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    /** Epoch millis, 0 when unknown. Never used for sync decisions (design §7). */
    val lastModified: Long,
    val ref: FileRef,
    /** Path relative to the folder passed to [FileAccess.list]/[FileAccess.walk]; equals [name] for list(). */
    val relativePath: String = name,
)

sealed interface Availability {
    data object Available : Availability
    /** Could work after the user grants something; [hint] is shown in UI. */
    data class NeedsPermission(val hint: String) : Availability
    data class Unsupported(val reason: String) : Availability
}

sealed interface Resolution {
    data class Found(val ref: FileRef, val isDirectory: Boolean) : Resolution
    data object NotFound : Resolution
    data class NoPermission(val reason: String) : Resolution
    data class Unsupported(val reason: String) : Resolution
}

/**
 * Access to emulator files (design §3, §4.2). Reading is used everywhere; the write primitives exist
 * only for applying a cloud version locally — always after a backup, through [replaceFile] /
 * [replaceDir] — and never delete a save as a side effect of syncing (design §11).
 * Implementations: [SafFileAccess], [AllFilesAccess], [ShizukuFileAccess] (stub).
 */
interface FileAccess {
    val method: AccessMethod

    suspend fun availability(): Availability

    /**
     * [relativePath] is relative to the root of [volume] — a storage volume UUID such as an SD card's
     * "7DFF-AB72", or null for the primary shared storage (see [StorageRoot]).
     */
    suspend fun resolve(root: StorageRoot, relativePath: String, volume: String? = null): Resolution

    /** Storage volumes this access can read: null for the primary shared storage, then UUIDs (SD cards). */
    suspend fun volumes(): List<String?> = listOf(null)

    suspend fun list(dir: FileRef): List<FileEntry>

    /**
     * Breadth-first walk below [dir] (excluding [dir] itself), at most [maxDepth] levels deep.
     * Emits every entry; the caller filters and limits.
     */
    fun walk(dir: FileRef, maxDepth: Int): Flow<FileEntry>

    suspend fun openRead(file: FileRef): InputStream

    /** Creates an empty file [name] in [dir]. Fails if something with that name exists. */
    suspend fun createFile(dir: FileRef, name: String): FileRef

    /** Creates a folder [name] in [dir]. Fails if something with that name exists. */
    suspend fun createDir(dir: FileRef, name: String): FileRef

    /** Opens [file] for writing from the start, truncating it. */
    suspend fun openWrite(file: FileRef): OutputStream

    /** Renames within the same folder. Fails if [newName] exists. Returns the ref under the new name. */
    suspend fun rename(ref: FileRef, newName: String): FileRef

    /** Deletes a file, or a folder with everything inside. */
    suspend fun delete(ref: FileRef)

    /** Direct child of [dir] called [name], or null. */
    suspend fun child(dir: FileRef, name: String): FileEntry? = list(dir).firstOrNull { it.name == name }
}

/** Entry point to the system "All files access" screen; implemented by [AllFilesAccess]. */
interface AllFilesPermission {
    /** Settings intent on Android 11+, null on Android 10 (request READ_EXTERNAL_STORAGE instead). */
    fun permissionIntent(): android.content.Intent?
}
