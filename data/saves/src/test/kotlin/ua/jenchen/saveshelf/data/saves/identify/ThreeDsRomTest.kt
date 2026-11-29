package ua.jenchen.saveshelf.data.saves.identify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A ROM's first 0x200 bytes: [magic] at 0x100 and a little-endian title ID at [at]. */
fun threeDsHeader(titleId: Long, magic: String = "NCSD", at: Int = 0x108): ByteArray = ByteArray(0x200).also { b ->
    magic.toByteArray().copyInto(b, 0x100)
    for (i in 0 until 8) b[at + i] = (titleId ushr (8 * i)).toByte()
}

class ThreeDsRomTest {
    @Test
    fun `cartridge and ncch headers give the save folder name`() {
        // Real header of "Fire Emblem - Awakening (Europe)" on the AYN Thor: 00 f1 09 00 00 00 04 00 at 0x108.
        assertEquals("0009f100", ThreeDsRom.titleFolder(threeDsHeader(0x000400000009F100)))
        assertEquals("0007af00", ThreeDsRom.titleFolder(threeDsHeader(0x000400000007AF00, "NCCH", 0x118)))
    }

    @Test
    fun `updates, dlc and other files are not games`() {
        assertNull(ThreeDsRom.titleFolder(threeDsHeader(0x0004000E0009F100))) // update
        assertNull(ThreeDsRom.titleFolder(ByteArray(0x200)))
        assertNull(ThreeDsRom.titleFolder(ByteArray(16)))
    }
}
