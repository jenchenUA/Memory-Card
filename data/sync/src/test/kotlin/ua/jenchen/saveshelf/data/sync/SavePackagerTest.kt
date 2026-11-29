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

    @Test
    fun `a cemu save moves between accounts and leaves other accounts alone`() = runTest {
        // The Thor plays as 80000002 …
        val thor = FakeFileAccess().addFile("save/10143500/meta/meta.xml", "m").addFile("save/10143500/user/80000002/cking.sav", "new")
            .addFile("save/10143500/user/80000001/cking.sav", "other profile")
        val packed = packager.pack(thor, thor.ref("save/10143500"), isFolder = true, view = ua.jenchen.saveshelf.data.saves.CemuAccountView("80000002"))

        // … the Odin3 as 80000001, with an older save of its own and a third profile.
        val odin = FakeFileAccess().addFile("save/10143500/user/80000001/cking.sav", "old").addFile("save/10143500/user/80000003/x.sav", "keep me")
        val view = ua.jenchen.saveshelf.data.saves.CemuAccountView("80000001")
        packager.unpack(odin, odin.ref("save"), "10143500", packed, view)

        assertEquals("new", odin.read("save/10143500/user/80000001/cking.sav")!!.toString(Charsets.UTF_8))
        assertEquals("keep me", odin.read("save/10143500/user/80000003/x.sav")!!.toString(Charsets.UTF_8))
        assertNull(odin.read("save/10143500/user/80000002/cking.sav"))
        assertEquals(packed.contentHash, packager.pack(odin, odin.ref("save/10143500"), isFolder = true, view = view).contentHash)

        packager.delete(odin, odin.ref("save/10143500"), view) // "delete from this device": only the synced part
        assertNull(odin.read("save/10143500/user/80000001/cking.sav"))
        assertEquals("keep me", odin.read("save/10143500/user/80000003/x.sav")!!.toString(Charsets.UTF_8))
    }
}
