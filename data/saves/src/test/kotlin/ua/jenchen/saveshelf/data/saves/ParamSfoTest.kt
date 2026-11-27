package ua.jenchen.saveshelf.data.saves

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.jenchen.saveshelf.data.saves.identify.ParamSfo
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ParamSfoTest {

    /** Builds a PARAM.SFO with utf8 string fields. */
    private fun sfo(vararg fields: Pair<String, String>): ByteArray {
        val keys = fields.map { it.first.toByteArray() + 0 }
        val values = fields.map { it.second.toByteArray() + 0 }
        val headerSize = 20 + 16 * fields.size
        val keyTableSize = keys.sumOf { it.size }.let { (it + 3) / 4 * 4 }
        val dataSize = values.sumOf { it.size }
        val b = ByteBuffer.allocate(headerSize + keyTableSize + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0x46535000).putInt(0x00000101).putInt(headerSize).putInt(headerSize + keyTableSize).putInt(fields.size)
        var keyOff = 0; var dataOff = 0
        fields.indices.forEach { i ->
            b.putShort(keyOff.toShort()).putShort(0x0204).putInt(values[i].size).putInt(values[i].size).putInt(dataOff)
            keyOff += keys[i].size; dataOff += values[i].size
        }
        keys.forEach { b.put(it) }
        b.position(headerSize + keyTableSize)
        values.forEach { b.put(it) }
        return b.array()
    }

    @Test
    fun `reads title fields`() {
        val bytes = sfo("SAVEDATA_DIRECTORY" to "ULUS10041DATA00", "TITLE" to "Lumines", "SAVEDATA_TITLE" to "System Data")
        val map = ParamSfo.parse(bytes)
        assertEquals("ULUS10041DATA00", map["SAVEDATA_DIRECTORY"])
        assertEquals("Lumines", ParamSfo.title(bytes))
    }

    @Test
    fun `falls back to save title and survives garbage`() {
        assertEquals("Slot 1", ParamSfo.title(sfo("SAVEDATA_TITLE" to "Slot 1")))
        assertTrue(ParamSfo.parse(ByteArray(40) { 7 }).isEmpty())
        assertNull(ParamSfo.title(ByteArray(3)))
    }
}
