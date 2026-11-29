package ua.jenchen.saveshelf.data.saves.identify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Ps2MemoryCardTest {
    /** A tiny but well-formed card: one game folder with an icon.sys, optionally with ECC bytes per page. */
    private fun card(ecc: Boolean, title: String = "Ａｐｅ　Ｅｓｃａｐｅ　２"): ByteArray {
        val pageLen = 512
        val ppc = 2
        val clusters = 8192
        val rawPage = if (ecc) 528 else 512
        val img = ByteArray(clusters * ppc * rawPage) { 0xFF.toByte() }
        val cluster = pageLen * ppc
        fun put(c: Int, data: ByteArray) {
            for (p in 0 until ppc) {
                val from = p * pageLen
                if (from >= data.size) break
                System.arraycopy(data, from, img, (c * ppc + p) * rawPage, minOf(pageLen, data.size - from))
            }
        }
        val alloc = 41
        val sb = ByteBuffer.allocate(cluster).order(ByteOrder.LITTLE_ENDIAN)
        sb.put("Sony PS2 Memory Card Format ".toByteArray())
        sb.putShort(0x28, pageLen.toShort()).putShort(0x2A, ppc.toShort()).putShort(0x2C, 16)
        sb.putInt(0x30, clusters).putInt(0x34, alloc).putInt(0x38, clusters - 100).putInt(0x3C, 0)
        sb.putInt(0x50, 8) // indirect FAT cluster
        put(0, sb.array())
        val indirect = ByteBuffer.allocate(cluster).order(ByteOrder.LITTLE_ENDIAN).putInt(9).array()
        for (i in 4 until indirect.size) indirect[i] = 0xFF.toByte()
        put(8, indirect)
        val fat = ByteBuffer.allocate(cluster).order(ByteOrder.LITTLE_ENDIAN)
        // root dir 0 → 3, game dir 1 → 4, icon.sys 2
        fat.putInt(0, (0x80000000L or 3).toInt()).putInt(4, (0x80000000L or 4).toInt()).putInt(8, -1).putInt(12, -1).putInt(16, -1)
        put(9, fat.array())
        fun entry(mode: Int, length: Int, clusterNo: Int, name: String): ByteArray = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0, mode.toShort()); putInt(4, length); putInt(0x10, clusterNo)
            // modified: 2026-11-29 19:19:00 Japan time
            put(0x19, 0); put(0x1A, 19); put(0x1B, 19); put(0x1C, 29); put(0x1D, 11); putShort(0x1E, 2026)
            position(0x40); put(name.toByteArray())
        }.array()
        val root = entry(0x8427, 3, 0, ".") + entry(0x8427, 0, 0, "..") + entry(0x8427, 3, 1, "BASLUS-20685AE2") + ByteArray(512)
        put(alloc + 0, root.copyOfRange(0, cluster)); put(alloc + 3, root.copyOfRange(cluster, 2 * cluster))
        val icon = ByteArray(964)
        "PS2D".toByteArray().copyInto(icon, 0)
        title.toByteArray(charset("Shift_JIS")).copyInto(icon, 0xC0)
        val game = entry(0x8427, 3, 1, ".") + entry(0x8427, 0, 0, "..") + entry(0x8497, icon.size, 2, "icon.sys") + ByteArray(512)
        put(alloc + 1, game.copyOfRange(0, cluster)); put(alloc + 4, game.copyOfRange(cluster, 2 * cluster))
        put(alloc + 2, icon)
        return img
    }

    @Test
    fun `reads the games on a card, with and without ECC`() {
        for (ecc in listOf(true, false)) {
            val contents = Ps2MemoryCard.read(card(ecc))!!
            assertTrue(contents.formatted)
            val save = contents.saves.single()
            assertEquals("BASLUS-20685AE2", save.folder)
            assertEquals("Ape Escape 2", save.title) // full-width Shift-JIS normalised
            assertEquals("SLUS-20685", save.gameCode)
            assertEquals(964L, save.sizeBytes)
            assertEquals(1_795_947_540_000L, save.modified) // 2026-11-29 19:19 JST
        }
    }

    @Test
    fun `a minus sign from shift-jis becomes a dash, also when glued to a word`() {
        val save = Ps2MemoryCard.read(card(ecc = false, title = "Black Hawk Down− Team Sabre"))!!.saves.single()
        assertEquals("Black Hawk Down - Team Sabre", save.title)
    }

    @Test
    fun `an unformatted card is a card with nothing on it`() {
        val contents = Ps2MemoryCard.read(ByteArray(8_650_752) { 0xFF.toByte() })!!
        assertFalse(contents.formatted)
        assertTrue(contents.saves.isEmpty())
    }

    @Test
    fun `other files are not cards`() {
        assertNull(Ps2MemoryCard.read(ByteArray(1024)))
    }
}
