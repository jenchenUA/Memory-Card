package ua.jenchen.saveshelf.data.saves.identify

/**
 * The title ID inside a 3DS ROM, read from its first 0x200 bytes — a header that stays readable
 * even in encrypted dumps. Cartridge images (.3ds/.cci) are NCSD: "NCSD" at 0x100, media ID (= the
 * title ID) at 0x108; a bare NCCH (.cxi) has "NCCH" at 0x100 and the program ID at 0x118.
 * Little-endian. The save folder is named after the low half: 000400000009F100 → "0009f100".
 */
object ThreeDsRom {
    const val HEADER_BYTES = 0x200
    val EXTENSIONS = setOf("3ds", "cci", "cxi")
    private const val GAME = 0x00040000L

    /** The low 32 bits in lowercase hex, as the save folder spells them; null for anything else. */
    fun titleFolder(bytes: ByteArray): String? {
        if (bytes.size < HEADER_BYTES) return null
        val at = when (String(bytes, 0x100, 4, Charsets.ISO_8859_1)) {
            "NCSD" -> 0x108
            "NCCH" -> 0x118
            else -> return null
        }
        var id = 0L
        for (i in 7 downTo 0) id = (id shl 8) or (bytes[at + i].toLong() and 0xFF)
        if (id ushr 32 != GAME) return null // updates, DLC, system titles have no game save
        return "%08x".format(id and 0xFFFFFFFFL)
    }
}
