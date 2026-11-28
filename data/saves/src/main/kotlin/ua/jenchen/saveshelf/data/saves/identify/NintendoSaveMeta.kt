package ua.jenchen.saveshelf.data.saves.identify

import java.io.InputStream
import java.nio.charset.Charset

/**
 * Game titles stored inside Nintendo save files — better than the file names Dolphin uses
 * ("gc4sword" → "Four Swords Adventures", "534d4e45" → "New Super Mario Bros. Wii").
 * Malformed input → null, never throws.
 */
object NintendoSaveMeta {
    private const val GCI_HEADER = 0x40
    private const val GCI_COMMENT_ADDR = 0x3C
    private const val MAX_COMMENT_OFFSET = 8 * 1024 * 1024

    /**
     * GameCube .gci: a 0x40-byte directory entry, then the save data. The entry's big-endian
     * "comment address" points at two 32-byte strings in the data: the game name and a comment.
     */
    fun gciTitle(input: InputStream): String? = runCatching {
        input.use { s ->
            val header = s.readNBytes(GCI_HEADER)
            if (header.size < GCI_HEADER) return null
            val gameCode = String(header, 0, 4, Charsets.ISO_8859_1)
            val commentAddr = readIntBE(header, GCI_COMMENT_ADDR)
            if (commentAddr < 0 || commentAddr > MAX_COMMENT_OFFSET) return null
            s.skipNBytes(commentAddr.toLong())
            val name = s.readNBytes(32)
            decode(name, if (gameCode.getOrNull(3) == 'J') Charset.forName("Shift_JIS") else Charsets.ISO_8859_1)
        }
    }.getOrNull()

    /** Wii save banner.bin: magic "WIBN", then the title as UTF-16BE at 0x20 (32 characters). */
    fun wiiBannerTitle(bytes: ByteArray): String? = runCatching {
        if (bytes.size < 0x60 || String(bytes, 0, 4, Charsets.ISO_8859_1) != "WIBN") return null
        decode(bytes.copyOfRange(0x20, 0x60), Charsets.UTF_16BE)
    }.getOrNull()

    private fun decode(raw: ByteArray, charset: Charset): String? {
        val text = String(raw, charset).substringBefore('\u0000').trim()
        return text.takeIf { it.isNotEmpty() && it.all { c -> !c.isISOControl() } }
    }

    private fun readIntBE(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or
            ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)
}
