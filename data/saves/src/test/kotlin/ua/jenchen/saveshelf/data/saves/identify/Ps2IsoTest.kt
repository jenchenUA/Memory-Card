package ua.jenchen.saveshelf.data.saves.identify

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A minimal ISO 9660 image laid out like a PS2 disc: volume descriptor at sector 16, root directory
 * at sector 20 (".", "..", another file, SYSTEM.CNF), SYSTEM.CNF at sector 21.
 */
fun ps2Iso(systemCnf: String?): ByteArray {
    val sector = 2048
    val img = ByteArray(24 * sector)
    fun u32(at: Int, v: Int) { for (i in 0 until 4) img[at + i] = (v ushr (8 * i)).toByte() }
    val pvd = 16 * sector
    img[pvd] = 1; "CD001".toByteArray().copyInto(img, pvd + 1)
    u32(pvd + 156 + 2, 20); u32(pvd + 156 + 10, sector)
    var at = 20 * sector
    fun record(name: String, lba: Int, size: Int) {
        val n = name.toByteArray(Charsets.ISO_8859_1)
        val len = 33 + n.size + (if (n.size % 2 == 0) 1 else 0)
        img[at] = len.toByte(); u32(at + 2, lba); u32(at + 10, size); img[at + 32] = n.size.toByte()
        n.copyInto(img, at + 33)
        at += len
    }
    record("\u0000", 20, sector); record("\u0001", 20, sector)
    record("SLUS_206.22;1", 22, 4)
    if (systemCnf != null) {
        record("SYSTEM.CNF;1", 21, systemCnf.length)
        systemCnf.toByteArray().copyInto(img, 21 * sector)
    }
    return img
}

class Ps2IsoTest {
    @Test
    fun `the serial comes from system cnf, as on the real Silent Hill 3 disc`() = runTest {
        val iso = ps2Iso("BOOT2 = cdrom0:\\SLUS_206.22;1\r\nVER = 1.00\r\nVMODE = NTSC\r\n")
        assertEquals("SLUS-20622", Ps2Iso.serial { iso.inputStream() })
    }

    @Test
    fun `an image without system cnf or not iso 9660 has no serial`() = runTest {
        val none = ps2Iso(null)
        assertNull(Ps2Iso.serial { none.inputStream() })
        val junk = ByteArray(40 * 2048)
        assertNull(Ps2Iso.serial { junk.inputStream() })
    }
}
