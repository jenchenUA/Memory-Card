package ua.jenchen.saveshelf.data.saves.hash

import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.TimeZone

class DeterministicZipTest {
    private fun zip(): ByteArray {
        val out = ByteArrayOutputStream()
        DeterministicZip.write(
            listOf(
                DeterministicZip.Entry("data/banner.bin") { "banner".byteInputStream() },
                DeterministicZip.Entry("data/save.bin") { "save".byteInputStream() },
            ),
            out,
        )
        return out.toByteArray()
    }

    @Test
    fun `the same content gives the same bytes in any timezone`() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Kyiv"))
            val kyiv = zip()
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            val la = zip()
            assertArrayEquals(kyiv, la)
        } finally {
            TimeZone.setDefault(original)
        }
    }
}
