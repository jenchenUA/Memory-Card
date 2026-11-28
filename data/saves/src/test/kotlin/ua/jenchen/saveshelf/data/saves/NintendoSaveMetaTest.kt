package ua.jenchen.saveshelf.data.saves

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.jenchen.saveshelf.data.saves.identify.NintendoSaveMeta
import java.io.ByteArrayInputStream

/** Layouts mirror real Dolphin saves from the Odin3 (Four Swords Adventures, NSMB Wii). */
class NintendoSaveMetaTest {

    private fun gci(gameCode: String, commentAddr: Int, name: ByteArray): ByteArray {
        val header = ByteArray(0x40)
        gameCode.toByteArray(Charsets.ISO_8859_1).copyInto(header)
        header[0x3C] = (commentAddr ushr 24).toByte(); header[0x3D] = (commentAddr ushr 16).toByte()
        header[0x3E] = (commentAddr ushr 8).toByte(); header[0x3F] = commentAddr.toByte()
        val data = ByteArray(commentAddr + 64)
        name.copyInto(data, commentAddr)
        return header + data
    }

    @Test
    fun `gci game name comes from the comment block`() {
        val bytes = gci("G4SE", 7168, "Four Swords Adventures".toByteArray() + ByteArray(10))
        assertEquals("Four Swords Adventures", NintendoSaveMeta.gciTitle(ByteArrayInputStream(bytes)))
    }

    @Test
    fun `japanese gci is decoded as shift-jis`() {
        val bytes = gci("GMSJ", 0, "スーパーマリオ".toByteArray(charset("Shift_JIS")))
        assertEquals("スーパーマリオ", NintendoSaveMeta.gciTitle(ByteArrayInputStream(bytes)))
    }

    @Test
    fun `truncated or empty gci gives no title`() {
        assertNull(NintendoSaveMeta.gciTitle(ByteArrayInputStream(ByteArray(10))))
        assertNull(NintendoSaveMeta.gciTitle(ByteArrayInputStream(gci("G4SE", 0, ByteArray(32)))))
    }

    @Test
    fun `wii banner title is utf-16`() {
        val bytes = ByteArray(0xA0)
        "WIBN".toByteArray().copyInto(bytes)
        "New Super Mario Bros. Wii".toByteArray(Charsets.UTF_16BE).copyInto(bytes, 0x20)
        assertEquals("New Super Mario Bros. Wii", NintendoSaveMeta.wiiBannerTitle(bytes))
        assertNull(NintendoSaveMeta.wiiBannerTitle(ByteArray(0xA0)))
    }
}
