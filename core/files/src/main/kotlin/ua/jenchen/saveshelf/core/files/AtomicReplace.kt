package ua.jenchen.saveshelf.core.files

import java.io.OutputStream

/** Hidden sibling names used while replacing; leftovers from an interrupted run are cleaned up next time. */
fun tempNameFor(name: String) = ".$name.saveshelf-tmp"
fun oldNameFor(name: String) = ".$name.saveshelf-old"

/**
 * Writes a new [name] in [dir] through a temporary sibling, and swaps it in only after [write]
 * finished (design §7: temp file + rename). If [write] throws, the existing file is untouched.
 * The caller makes the backup before calling this.
 */
suspend fun FileAccess.replaceFile(dir: FileRef, name: String, write: suspend (OutputStream) -> Unit): FileRef {
    val tmpName = tempNameFor(name)
    child(dir, tmpName)?.let { delete(it.ref) }
    val tmp = createFile(dir, tmpName)
    try {
        openWrite(tmp).use { write(it) }
    } catch (e: Throwable) {
        runCatching { delete(tmp) }
        throw e
    }
    return swapIn(dir, name, tmp)
}

/** Folder version of [replaceFile]: [fill] populates a temporary folder that then replaces [name]. */
suspend fun FileAccess.replaceDir(dir: FileRef, name: String, fill: suspend (FileRef) -> Unit): FileRef {
    val tmpName = tempNameFor(name)
    child(dir, tmpName)?.let { delete(it.ref) }
    val tmp = createDir(dir, tmpName)
    try {
        fill(tmp)
    } catch (e: Throwable) {
        runCatching { delete(tmp) }
        throw e
    }
    return swapIn(dir, name, tmp)
}

/**
 * Moves the current [name] aside, renames [tmp] to [name], then drops the old copy. Storage access
 * offers no atomic replace, so the window where [name] is missing is kept to two renames, and the
 * old copy is only deleted after the new one is in place.
 */
private suspend fun FileAccess.swapIn(dir: FileRef, name: String, tmp: FileRef): FileRef {
    val oldName = oldNameFor(name)
    child(dir, oldName)?.let { delete(it.ref) }
    val current = child(dir, name)
    val parked = current?.let { rename(it.ref, oldName) }
    val result = try {
        rename(tmp, name)
    } catch (e: Throwable) {
        parked?.let { runCatching { rename(it, name) } }
        throw e
    }
    parked?.let { runCatching { delete(it) } }
    return result
}
