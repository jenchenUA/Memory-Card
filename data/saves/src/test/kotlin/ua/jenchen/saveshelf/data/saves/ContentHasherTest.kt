package ua.jenchen.saveshelf.data.saves

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import ua.jenchen.saveshelf.data.saves.hash.ContentHasher
import ua.jenchen.saveshelf.data.saves.hash.ContentHasher.TreeFile
import ua.jenchen.saveshelf.data.saves.hash.DeterministicZip
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class ContentHasherTest {
    @Test
    fun `sha256 of known input`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ContentHasher.sha256("abc".toByteArray()),
        )
    }

    @Test
    fun `tree hash ignores order and separators but not content`() {
        val a = listOf(TreeFile("DATA.BIN", 10, "aa"), TreeFile("sub/ICON0.PNG", 5, "bb"))
        val b = listOf(TreeFile("sub\\ICON0.PNG", 5, "bb"), TreeFile("/DATA.BIN", 10, "aa"))
        assertEquals(ContentHasher.treeHash(a), ContentHasher.treeHash(b))
        assertNotEquals(ContentHasher.treeHash(a), ContentHasher.treeHash(listOf(TreeFile("DATA.BIN", 10, "ab"), a[1])))
        assertNotEquals(ContentHasher.treeHash(a), ContentHasher.treeHash(listOf(TreeFile("DATA2.BIN", 10, "aa"), a[1])))
    }

    @Test
    fun `zip is byte-identical for the same content and round-trips`() {
        fun zip(order: List<String>): ByteArray = ByteArrayOutputStream().also { out ->
            DeterministicZip.write(order.map { p -> DeterministicZip.Entry(p) { ByteArrayInputStream("content of $p".toByteArray()) } }, out)
        }.toByteArray()
        val first = zip(listOf("b/2.bin", "a.bin"))
        val second = zip(listOf("a.bin", "b/2.bin"))
        assertArrayEquals(first, second)
        val names = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(first)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                names += e.name
                assertEquals("content of ${e.name}", z.readBytes().decodeToString())
            }
        }
        assertEquals(listOf("a.bin", "b/2.bin"), names)
    }
}
