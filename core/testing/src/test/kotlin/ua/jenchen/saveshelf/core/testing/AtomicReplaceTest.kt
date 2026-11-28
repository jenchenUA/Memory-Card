package ua.jenchen.saveshelf.core.testing

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.jenchen.saveshelf.core.files.FileRef
import ua.jenchen.saveshelf.core.files.Resolution
import ua.jenchen.saveshelf.core.files.replaceDir
import ua.jenchen.saveshelf.core.files.replaceFile
import ua.jenchen.saveshelf.core.model.StorageRoot
import java.io.IOException

class AtomicReplaceTest {
    private val fs = FakeFileAccess()

    private suspend fun dir(path: String): FileRef =
        (fs.resolve(StorageRoot.SHARED_STORAGE, path) as Resolution.Found).ref

    @Test
    fun `replaces an existing file and leaves no temp files`() = runTest {
        fs.addFile("saves/Game.srm", "old")
        fs.replaceFile(dir("saves"), "Game.srm") { it.write("new".toByteArray()) }
        assertArrayEquals("new".toByteArray(), fs.read("saves/Game.srm"))
        assertEquals(listOf("saves", "saves/Game.srm"), fs.paths())
    }

    @Test
    fun `creates the file when it did not exist`() = runTest {
        fs.addDir("saves")
        fs.replaceFile(dir("saves"), "New.srm") { it.write("x".toByteArray()) }
        assertArrayEquals("x".toByteArray(), fs.read("saves/New.srm"))
    }

    @Test
    fun `failure while writing keeps the original untouched`() = runTest {
        fs.addFile("saves/Game.srm", "old")
        runCatching { fs.replaceFile(dir("saves"), "Game.srm") { throw IOException("disk full") } }
        assertArrayEquals("old".toByteArray(), fs.read("saves/Game.srm"))
        assertEquals(listOf("saves", "saves/Game.srm"), fs.paths())
    }

    @Test
    fun `leftover temp file from an interrupted run is cleaned up`() = runTest {
        fs.addFile("saves/Game.srm", "old").addFile("saves/.Game.srm.saveshelf-tmp", "half")
        fs.replaceFile(dir("saves"), "Game.srm") { it.write("new".toByteArray()) }
        assertEquals(listOf("saves", "saves/Game.srm"), fs.paths())
    }

    @Test
    fun `replaces a whole folder`() = runTest {
        fs.addFile("SAVEDATA/ULUS10041DATA00/DATA.BIN", "old").addFile("SAVEDATA/ULUS10041DATA00/STALE.BIN", "x")
        fs.replaceDir(dir("SAVEDATA"), "ULUS10041DATA00") { tmp ->
            val f = fs.createFile(tmp, "DATA.BIN")
            fs.openWrite(f).use { it.write("new".toByteArray()) }
        }
        assertArrayEquals("new".toByteArray(), fs.read("SAVEDATA/ULUS10041DATA00/DATA.BIN"))
        assertNull(fs.read("SAVEDATA/ULUS10041DATA00/STALE.BIN"))
        assertTrue(fs.paths().none { it.contains("saveshelf-") })
    }

    @Test
    fun `failure while filling a folder keeps the original folder`() = runTest {
        fs.addFile("SAVEDATA/ULUS10041DATA00/DATA.BIN", "old")
        runCatching {
            fs.replaceDir(dir("SAVEDATA"), "ULUS10041DATA00") { tmp ->
                fs.createFile(tmp, "DATA.BIN")
                throw IOException("interrupted")
            }
        }
        assertArrayEquals("old".toByteArray(), fs.read("SAVEDATA/ULUS10041DATA00/DATA.BIN"))
        assertTrue(fs.paths().none { it.contains("saveshelf-") })
    }
}
