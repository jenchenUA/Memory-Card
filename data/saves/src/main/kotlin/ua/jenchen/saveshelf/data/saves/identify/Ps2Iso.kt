package ua.jenchen.saveshelf.data.saves.identify

import java.io.InputStream

/**
 * The serial of a PS2 disc image (.iso, ISO 9660), read from its SYSTEM.CNF
 * ("BOOT2 = cdrom0:\SLUS_206.22;1" → "SLUS-20622") — the same serial a memory card save is filed
 * under. Only a few sectors are read: the volume descriptor, the root directory and SYSTEM.CNF.
 * [open] gives a fresh stream at the start of the image (one per read; seeks are skips).
 */
object Ps2Iso {
    private const val SECTOR = 2048
    private val BOOT = Regex("""cdrom0?:\\?\\?([A-Z]{4})_(\d{3})\.(\d{2})""", RegexOption.IGNORE_CASE)

    suspend fun serial(open: suspend () -> InputStream): String? = runCatching {
        suspend fun read(offset: Long, length: Int): ByteArray = open().use { it.skipFully(offset); it.readUpTo(length) }
        val pvd = read(16L * SECTOR, SECTOR)
        if (pvd.size < 190 || pvd[0].toInt() != 1 || String(pvd, 1, 5, Charsets.ISO_8859_1) != "CD001") return@runCatching null
        val rootLba = u32(pvd, 156 + 2)
        val rootSize = u32(pvd, 156 + 10).coerceAtMost(64L * 1024).toInt()
        val root = read(rootLba * SECTOR, rootSize)
        var at = 0
        while (at < root.size) {
            val len = root[at].toInt() and 0xFF
            if (len == 0) { at = (at / SECTOR + 1) * SECTOR; continue } // records never cross a sector
            if (at + 33 > root.size) break
            val nameLen = root[at + 32].toInt() and 0xFF
            val name = String(root, at + 33, minOf(nameLen, root.size - at - 33), Charsets.ISO_8859_1)
            if (name.substringBefore(';').equals("SYSTEM.CNF", ignoreCase = true)) {
                val cnf = read(u32(root, at + 2) * SECTOR, u32(root, at + 10).coerceAtMost(4096).toInt())
                val m = BOOT.find(String(cnf, Charsets.ISO_8859_1)) ?: return@runCatching null
                return@runCatching "${m.groupValues[1].uppercase()}-${m.groupValues[2]}${m.groupValues[3]}"
            }
            at += len
        }
        null
    }.getOrNull()

    private fun u32(b: ByteArray, at: Int): Long =
        (b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8) or ((b[at + 2].toLong() and 0xFF) shl 16) or ((b[at + 3].toLong() and 0xFF) shl 24)
}
