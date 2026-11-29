package ua.jenchen.saveshelf.data.saves.identify

import ua.jenchen.saveshelf.core.model.CardContents
import ua.jenchen.saveshelf.core.model.CardSave
import ua.jenchen.saveshelf.core.model.ConsoleId
import java.text.Normalizer

/**
 * Reads the game list of a raw PS1 memory card image (128 KiB: .mcd, .mcr, RetroArch .srm, as
 * DuckStation, ePSXe and the Beetle/SwanStation cores write it), read-only. Block 0 holds a header
 * frame ("MC") and 15 directory frames of 128 bytes, one per data block; a save starts in a block
 * marked "first" whose name carries the serial ("BASLUS-00067…"), and its first frame ("SC") holds
 * the title in Shift-JIS. PS1 cards keep no dates, so [CardSave.modified] is 0.
 */
object Ps1MemoryCard {
    const val SIZE = 131_072
    private const val BLOCK = 8_192
    private const val FRAME = 128
    private const val FIRST_BLOCK = 0x51
    private val SERIAL = Regex("""^B[AEIJ]([A-Z]{4})-?(\d{3,5})""")

    /**
     * Null when [bytes] is not a PS1 card. A 128 KiB file is also a common GBA save size, so the
     * header and every directory frame must carry a valid checksum before it counts as a card.
     */
    fun read(bytes: ByteArray): CardContents? {
        if (bytes.size != SIZE || bytes[0] != 'M'.code.toByte() || bytes[1] != 'C'.code.toByte()) return null
        if ((0..15).any { !checksumOk(bytes, it * FRAME) }) return null
        val saves = (1..15).mapNotNull { block ->
            val at = block * FRAME
            if (u32(bytes, at) != FIRST_BLOCK.toLong()) return@mapNotNull null
            val name = String(bytes, at + 0x0A, 20, Charsets.ISO_8859_1).substringBefore('\u0000').trim()
            if (name.isEmpty()) return@mapNotNull null
            val serial = SERIAL.find(name)?.let { "${it.groupValues[1]}-${it.groupValues[2]}" }
            val size = u32(bytes, at + 4).takeIf { it > 0 } ?: BLOCK.toLong()
            CardSave(name, title(bytes, block * BLOCK), serial, modified = 0, sizeBytes = size, console = ConsoleId.PS1)
        }
        return CardContents(formatted = true, saves = saves)
    }

    /** "SC" frame: the title is 64 bytes of Shift-JIS at offset 4 (often full-width, so normalised). */
    private fun title(b: ByteArray, at: Int): String? {
        if (b[at] != 'S'.code.toByte() || b[at + 1] != 'C'.code.toByte()) return null
        val field = b.copyOfRange(at + 4, at + 4 + 64)
        val end = field.indexOfFirst { it.toInt() == 0 }.takeIf { it >= 0 } ?: field.size // SJIS never has a 0 inside a character
        val text = Normalizer.normalize(String(field, 0, end, charset("Shift_JIS")), Normalizer.Form.NFKC)
            .replace('\u2212', '-') // SJIS 0x817C, the dash in titles
            .replace('\u0000', ' ').replace(Regex("\\s+"), " ").trim()
        return text.takeIf { it.isNotEmpty() }
    }

    /** Byte 127 of a frame is the XOR of the first 127. */
    private fun checksumOk(b: ByteArray, at: Int): Boolean {
        var x = 0
        for (i in 0 until FRAME - 1) x = x xor (b[at + i].toInt() and 0xFF)
        return x == (b[at + FRAME - 1].toInt() and 0xFF)
    }

    private fun u32(b: ByteArray, at: Int): Long =
        (b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8) or ((b[at + 2].toLong() and 0xFF) shl 16) or ((b[at + 3].toLong() and 0xFF) shl 24)
}

/** Memory card images Memory Card can look inside: PS2 (.ps2) and raw PS1 cards. */
object MemoryCards {
    /** Whether a file could be a card worth reading, judged by name and size before opening it. */
    fun mightBeCard(name: String, size: Long): Boolean =
        name.endsWith(".ps2", ignoreCase = true) || size == Ps1MemoryCard.SIZE.toLong()

    /** The card's contents, or null when [bytes] is not a card image we know. */
    fun read(bytes: ByteArray): CardContents? =
        if (bytes.size == Ps1MemoryCard.SIZE) Ps1MemoryCard.read(bytes) else Ps2MemoryCard.read(bytes)

    private val GENERIC_CARD = Regex("""^(shared_?card|mcd|memcard|memorycard|card|epsxe|slot|mc)[ _-]*\d*$""", RegexOption.IGNORE_CASE)
    private val CARD_SLOT = Regex("""_\d+$""")

    /**
     * A PS1 save title names the save, not the game ("CASTLEVANIA-1 ALUCARD 200.6%"). A per-game card
     * (DuckStation's "Castlevania - Symphony of the Night (USA)_1.mcd") is named after the game, which
     * also finds its cover: when every save on the card is that one game, the file name is the title.
     */
    fun CardContents.namedAfter(fileName: String): CardContents {
        if (saves.isEmpty() || saves.any { it.console != ConsoleId.PS1 }) return this
        if (saves.map { it.gameCode ?: it.folder }.distinct().size != 1) return this
        val stem = fileName.substringBeforeLast('.').replace(CARD_SLOT, "").trim()
        if (stem.isEmpty() || GENERIC_CARD.matches(stem)) return this
        return copy(saves = saves.map { it.copy(title = stem) })
    }
}
