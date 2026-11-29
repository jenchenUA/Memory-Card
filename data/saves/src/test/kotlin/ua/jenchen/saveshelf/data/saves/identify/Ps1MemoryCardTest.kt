package ua.jenchen.saveshelf.data.saves.identify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.data.saves.identify.MemoryCards.namedAfter

/** A raw 128 KiB PS1 card with the given saves (name on the card, title, blocks), checksums included. */
fun ps1Card(vararg saves: Triple<String, String, Int>): ByteArray {
    val img = ByteArray(Ps1MemoryCard.SIZE)
    fun frame(i: Int) = i * 128
    fun seal(at: Int) {
        var x = 0
        for (k in 0 until 127) x = x xor (img[at + k].toInt() and 0xFF)
        img[at + 127] = x.toByte()
    }
    img[0] = 'M'.code.toByte(); img[1] = 'C'.code.toByte(); seal(0)
    var block = 1
    for (i in 1..15) { img[frame(i)] = 0xA0.toByte(); img[frame(i) + 8] = 0xFF.toByte(); img[frame(i) + 9] = 0xFF.toByte() }
    saves.forEach { (name, title, blocks) ->
        for (b in 0 until blocks) {
            val at = frame(block + b)
            img[at] = when {
                b == 0 && blocks == 1 -> 0x51
                b == 0 -> 0x51
                b == blocks - 1 -> 0x53
                else -> 0x52
            }.toByte()
            if (b == 0) {
                val size = blocks * 8192
                img[at + 4] = size.toByte(); img[at + 5] = (size shr 8).toByte(); img[at + 6] = (size shr 16).toByte()
                name.toByteArray(Charsets.ISO_8859_1).copyInto(img, at + 0x0A)
            }
        }
        val data = block * 8192
        img[data] = 'S'.code.toByte(); img[data + 1] = 'C'.code.toByte()
        title.toByteArray(charset("Shift_JIS")).copyInto(img, data + 4)
        block += blocks
    }
    for (i in 1..15) seal(frame(i))
    return img
}

class Ps1MemoryCardTest {
    @Test
    fun `reads the saves on a card with their serials and titles`() {
        val card = Ps1MemoryCard.read(
            ps1Card(
                Triple("BASLUS-00067DRAX00", "ＣＡＳＴＬＥＶＡＮＩＡ−１　ＡＬＵＣＡＲＤ", 1),
                Triple("BASCUS-94163FF7", "FINAL FANTASY VII", 2),
            ),
        )!!
        assertTrue(card.formatted)
        assertEquals(listOf("BASLUS-00067DRAX00", "BASCUS-94163FF7"), card.saves.map { it.folder })
        assertEquals(listOf("SLUS-00067", "SCUS-94163"), card.saves.map { it.gameCode })
        assertEquals("CASTLEVANIA-1 ALUCARD", card.saves[0].title) // full-width Shift-JIS normalised
        assertEquals(16_384L, card.saves[1].sizeBytes)
        assertTrue(card.saves.all { it.console == ConsoleId.PS1 && it.modified == 0L })
    }

    @Test
    fun `a formatted card without saves is empty`() {
        assertTrue(Ps1MemoryCard.read(ps1Card())!!.saves.isEmpty())
    }

    @Test
    fun `a 128 KiB file that is not a card is not read as one`() {
        assertNull(Ps1MemoryCard.read(ByteArray(Ps1MemoryCard.SIZE))) // e.g. a GBA flash save
        val broken = ps1Card(Triple("BASLUS-00067DRAX00", "X", 1)).also { it[0x80 + 0x0A] = 'C'.code.toByte() } // bad checksum
        assertNull(Ps1MemoryCard.read(broken))
        assertNull(MemoryCards.read(ByteArray(Ps1MemoryCard.SIZE)))
    }

    @Test
    fun `a per-game card is titled after its file, a shared one keeps the save titles`() {
        val one = Ps1MemoryCard.read(ps1Card(Triple("BASLUS-00067DRAX00", "CASTLEVANIA-1", 1), Triple("BASLUS-00067DRAX01", "CASTLEVANIA-2", 1)))!!
        assertEquals(
            listOf("Castlevania - Symphony of the Night (USA)"),
            one.namedAfter("Castlevania - Symphony of the Night (USA)_1.mcd").saves.map { it.title }.distinct(),
        )
        assertEquals(listOf("CASTLEVANIA-1", "CASTLEVANIA-2"), one.namedAfter("shared_card_1.mcd").saves.map { it.title })
        val mixed = Ps1MemoryCard.read(ps1Card(Triple("BASLUS-00067DRAX00", "CASTLEVANIA-1", 1), Triple("BASCUS-94163FF7", "FF7", 1)))!!
        assertEquals(listOf("CASTLEVANIA-1", "FF7"), mixed.namedAfter("Some Game_1.mcd").saves.map { it.title })
    }
}
