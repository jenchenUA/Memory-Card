package ua.jenchen.saveshelf.data.saves.hash

import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Packs a save folder into a zip with sorted entries and fixed timestamps (design §5, §13), so the
 * same content on one device always yields the same bytes. Cloud comparisons still use
 * [ContentHasher.treeHash], not zip bytes, because zlib output may differ between Android versions.
 */
object DeterministicZip {
    private val FIXED_TIME: LocalDateTime = LocalDateTime.of(1980, 1, 1, 0, 0)

    class Entry(val relativePath: String, val open: () -> InputStream)

    fun write(entries: List<Entry>, out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            zip.setLevel(9)
            entries.sortedBy { it.relativePath }.forEach { e ->
                val ze = ZipEntry(e.relativePath.replace('\\', '/').trim('/')).apply { timeLocal = FIXED_TIME }
                zip.putNextEntry(ze)
                e.open().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}
