package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.jenchen.saveshelf.core.files.FileRef
import ua.jenchen.saveshelf.core.files.Resolution
import ua.jenchen.saveshelf.core.model.StorageRoot
import ua.jenchen.saveshelf.core.testing.FakeFileAccess
import ua.jenchen.saveshelf.data.saves.hash.ContentHasher
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SavePackagerTest {
    private val packager = SavePackager()

    private suspend fun FakeFileAccess.ref(path: String): FileRef = (resolve(StorageRoot.SHARED_STORAGE, path) as Resolution.Found).ref

    @Test
    fun `file round trip keeps bytes and hash`() = runTest {
        val a = FakeFileAccess().addFile("saves/Game.srm", "battery")
        val packed = packager.pack(a, a.ref("saves/Game.srm"), isFolder = false)
        assertEquals(ContentHasher.sha256("battery".toByteArray()), packed.contentHash)

        val b = FakeFileAccess().addDir("other")
        packager.unpack(b, b.ref("other"), "Game.srm", packed)
        assertArrayEquals("battery".toByteArray(), b.read("other/Game.srm"))
    }

    @Test
    fun `folder round trip reproduces the tree and the same content hash`() = runTest {
        val a = FakeFileAccess()
            .addFile("SAVEDATA/ULUS10041DATA00/DATA.BIN", "data")
            .addFile("SAVEDATA/ULUS10041DATA00/sub/ICON0.PNG", "icon")
        val packed = packager.pack(a, a.ref("SAVEDATA/ULUS10041DATA00"), isFolder = true)
        assertEquals(packed.contentHash, packager.contentHashOf(packed.bytes, isFolder = true))

        val b = FakeFileAccess().addFile("SAVEDATA/ULUS10041DATA00/OLD.BIN", "stale")
        packager.unpack(b, b.ref("SAVEDATA"), "ULUS10041DATA00", packed)
        assertArrayEquals("data".toByteArray(), b.read("SAVEDATA/ULUS10041DATA00/DATA.BIN"))
        assertArrayEquals("icon".toByteArray(), b.read("SAVEDATA/ULUS10041DATA00/sub/ICON0.PNG"))
        assertNull(b.read("SAVEDATA/ULUS10041DATA00/OLD.BIN"))
        assertEquals(packed.contentHash, packager.pack(b, b.ref("SAVEDATA/ULUS10041DATA00"), isFolder = true).contentHash)
    }

    @Test
    fun `same folder content packs to the same bytes`() = runTest {
        val a = FakeFileAccess().addFile("d/x", "1", lastModified = 5).addFile("d/y", "2", lastModified = 9)
        val b = FakeFileAccess().addFile("d/y", "2", lastModified = 1).addFile("d/x", "1", lastModified = 2)
        assertArrayEquals(packager.pack(a, a.ref("d"), true).bytes, packager.pack(b, b.ref("d"), true).bytes)
    }

    @Test(expected = IOException::class)
    fun `zip slip entries are rejected`() = runTest {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { it.putNextEntry(ZipEntry("../evil")); it.write(1); it.closeEntry() }
        val fs = FakeFileAccess().addDir("SAVEDATA")
        packager.unpack(fs, fs.ref("SAVEDATA"), "X", PackedSave(out.toByteArray(), "h", isFolder = true))
    }
}
