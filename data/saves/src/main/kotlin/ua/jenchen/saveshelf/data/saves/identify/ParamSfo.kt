package ua.jenchen.saveshelf.data.saves.identify

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Minimal reader for Sony PARAM.SFO (PSP save folders). Returns string fields such as TITLE,
 * SAVEDATA_TITLE, SAVEDATA_DIRECTORY. Malformed input → empty map (never throws).
 */
object ParamSfo {
    private const val MAGIC = 0x46535000 // "\0PSF" little-endian
    private const val FMT_UTF8_S = 0x0004
    private const val FMT_UTF8 = 0x0204
    private const val MAX_SIZE = 64 * 1024

    fun parse(bytes: ByteArray): Map<String, String> = runCatching {
        if (bytes.size < 20 || bytes.size > MAX_SIZE) return emptyMap()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (b.getInt(0) != MAGIC) return emptyMap()
        val keyTable = b.getInt(8)
        val dataTable = b.getInt(12)
        val count = b.getInt(16)
        if (count !in 0..256) return emptyMap()
        buildMap {
            for (i in 0 until count) {
                val e = 20 + i * 16
                val keyOff = b.getShort(e).toInt() and 0xFFFF
                val fmt = b.getShort(e + 2).toInt() and 0xFFFF
                val len = b.getInt(e + 4)
                val dataOff = b.getInt(e + 12)
                if (fmt != FMT_UTF8 && fmt != FMT_UTF8_S) continue
                val key = readCString(bytes, keyTable + keyOff)
                val start = dataTable + dataOff
                val raw = bytes.copyOfRange(start, (start + len).coerceAtMost(bytes.size))
                put(key, raw.decodeToString().trimEnd('\u0000').trim())
            }
        }
    }.getOrDefault(emptyMap())

    /** Best human title of a PSP save: game title, else save title. */
    fun title(bytes: ByteArray): String? {
        val m = parse(bytes)
        return m["TITLE"]?.takeIf { it.isNotBlank() } ?: m["SAVEDATA_TITLE"]?.takeIf { it.isNotBlank() }
    }

    private fun readCString(bytes: ByteArray, start: Int): String {
        var end = start
        while (end < bytes.size && bytes[end] != 0.toByte()) end++
        return bytes.copyOfRange(start, end).decodeToString()
    }
}
