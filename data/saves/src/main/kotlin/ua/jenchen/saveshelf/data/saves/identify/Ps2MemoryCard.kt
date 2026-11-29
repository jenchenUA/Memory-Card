package ua.jenchen.saveshelf.data.saves.identify

import ua.jenchen.saveshelf.core.model.CardContents
import ua.jenchen.saveshelf.core.model.CardSave
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Reads the game list of a PS2 memory card image (.ps2, as NetherSX2/AetherSX2/PCSX2 write it),
 * read-only. Layout: superblock in page 0 ("Sony PS2 Memory Card Format"), clusters of pages, a FAT
 * reached through an indirect list, a root directory of game folders, and per folder an icon.sys
 * with the title in Shift-JIS. Pages may carry 16 ECC bytes each (8 650 752-byte images).
 */
object Ps2MemoryCard {
    private const val MAGIC = "Sony PS2 Memory Card Format "
    private const val ENTRY = 512
    private const val MODE_EXISTS = 0x8000
    private const val MODE_DIR = 0x0020
    private const val MODE_FILE = 0x0010
    private const val END = 0xFFFFFFFFL
    private const val ALLOCATED = 0x80000000L
    private val CARD_SIZES = setOf(8_388_608, 8_650_752)
    private val SERIAL = Regex("""^B[AEIJ]([A-Z]{4})-?(\d{5})""")
    private val PS2_ZONE = ZoneOffset.ofHours(9) // the PS2 clock runs on Japan time

    /** Null when [bytes] is not a PS2 card image; an unformatted card is `formatted = false`. */
    fun read(bytes: ByteArray): CardContents? {
        if (String(bytes, 0, minOf(MAGIC.length, bytes.size), Charsets.ISO_8859_1) != MAGIC) {
            return if (bytes.size in CARD_SIZES) CardContents(formatted = false) else null
        }
        return runCatching { Card(bytes).contents() }.getOrNull()
    }

    private class Card(private val raw: ByteArray) {
        private val sb = ByteBuffer.wrap(raw, 0, 0x154).order(ByteOrder.LITTLE_ENDIAN)
        private val pageLen = sb.getShort(0x28).toInt() and 0xFFFF
        private val pagesPerCluster = sb.getShort(0x2A).toInt() and 0xFFFF
        private val clustersPerCard = sb.getInt(0x30)
        private val allocOffset = sb.getInt(0x34)
        private val rootDir = sb.getInt(0x3C)
        private val rawPage = raw.size / (clustersPerCard * pagesPerCluster) // 512 or 528 (with ECC)
        private val clusterSize = pageLen * pagesPerCluster
        private val fat: LongArray = readFat()

        fun contents(): CardContents {
            val rootCount = u32(read(rootDir, ENTRY.toLong()), 4).toInt()
            val saves = entries(rootDir, rootCount)
                .filter { it.exists && it.isDir && it.name != "." && it.name != ".." }
                .map { dir ->
                    val files = entries(dir.cluster, dir.length.toInt()).filter { it.exists && it.isFile }
                    val title = files.firstOrNull { it.name == "icon.sys" }?.let { iconTitle(read(it.cluster, it.length)) }
                    val serial = SERIAL.find(dir.name)?.let { "${it.groupValues[1]}-${it.groupValues[2]}" }
                    CardSave(dir.name, title, serial, dir.modified, files.sumOf { it.length })
                }
            return CardContents(formatted = true, saves = saves)
        }

        private class Entry(val mode: Int, val length: Long, val cluster: Int, val modified: Long, val name: String) {
            val exists get() = mode and MODE_EXISTS != 0
            val isDir get() = mode and MODE_DIR != 0
            val isFile get() = mode and MODE_FILE != 0
        }

        private fun entries(start: Int, count: Int): List<Entry> {
            val data = read(start, count.toLong() * ENTRY)
            return (0 until count).mapNotNull { i ->
                val at = i * ENTRY
                if (at + ENTRY > data.size) return@mapNotNull null
                val name = String(data, at + 0x40, 32, Charsets.ISO_8859_1).substringBefore('\u0000')
                Entry(u16(data, at), u32(data, at + 4), u32(data, at + 0x10).toInt(), time(data, at + 0x18), name)
            }
        }

        private fun time(b: ByteArray, at: Int): Long = runCatching {
            val year = u16(b, at + 6)
            LocalDateTime.of(year, b[at + 5].toInt(), b[at + 4].toInt(), b[at + 3].toInt(), b[at + 2].toInt(), b[at + 1].toInt())
                .toInstant(PS2_ZONE).toEpochMilli()
        }.getOrDefault(0)

        /** icon.sys: magic "PS2D", title at 0xC0 (68 bytes Shift-JIS), its second line starting at the byte in 0x06. */
        private fun iconTitle(b: ByteArray): String? {
            if (b.size < 0xC0 + 68 || String(b, 0, 4, Charsets.ISO_8859_1) != "PS2D") return null
            val field = b.copyOfRange(0xC0, 0xC0 + 68)
            val end = (0 until field.size - 1 step 2).firstOrNull { field[it].toInt() == 0 && field[it + 1].toInt() == 0 } ?: field.size
            val split = u16(b, 0x06).coerceIn(0, end)
            val sjis = charset("Shift_JIS")
            val lines = listOf(String(field, 0, split, sjis), String(field, split, end - split, sjis))
            val text = Normalizer.normalize(lines.joinToString(" "), Normalizer.Form.NFKC)
                .replace('\u2212', '-') // SJIS 0x817C, the dash in titles ("Delta Force − Black Hawk Down")
                .replace(Regex("\\s+"), " ").replace(Regex("""(\S)-\s"""), "$1 - ").trim()
            return text.takeIf { it.isNotEmpty() }
        }

        private fun read(start: Int, length: Long): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            var c = start
            var guard = 0
            while (out.size() < length && guard++ < clustersPerCard) {
                out.write(cluster(allocOffset + c))
                val next = fat.getOrElse(c) { END }
                if (next == END || next and ALLOCATED == 0L) break
                c = (next and 0x7FFFFFFF).toInt()
            }
            val all = out.toByteArray()
            return if (all.size > length) all.copyOf(length.toInt()) else all
        }

        private fun readFat(): LongArray {
            val result = ArrayList<Long>()
            for (i in 0 until 32) {
                val indirect = sb.getInt(0x50 + i * 4)
                if (indirect == 0) break
                val ind = cluster(indirect)
                for (j in 0 until clusterSize / 4) {
                    val fatCluster = u32(ind, j * 4)
                    if (fatCluster == END || fatCluster == 0L) continue
                    val f = cluster(fatCluster.toInt())
                    for (k in 0 until clusterSize / 4) result += u32(f, k * 4)
                    if (result.size >= clustersPerCard) return result.toLongArray()
                }
            }
            return result.toLongArray()
        }

        private fun cluster(c: Int): ByteArray {
            val out = ByteArray(clusterSize)
            for (p in 0 until pagesPerCluster) {
                val from = (c * pagesPerCluster + p) * rawPage
                if (from + pageLen <= raw.size) System.arraycopy(raw, from, out, p * pageLen, pageLen)
            }
            return out
        }

        private fun u16(b: ByteArray, at: Int) = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)
        private fun u32(b: ByteArray, at: Int): Long =
            (b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8) or ((b[at + 2].toLong() and 0xFF) shl 16) or ((b[at + 3].toLong() and 0xFF) shl 24)
    }
}
