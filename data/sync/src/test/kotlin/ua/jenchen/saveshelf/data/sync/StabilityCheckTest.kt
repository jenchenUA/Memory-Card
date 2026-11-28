package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.jenchen.saveshelf.core.files.Resolution
import ua.jenchen.saveshelf.core.model.StorageRoot
import ua.jenchen.saveshelf.core.testing.FakeFileAccess

class StabilityCheckTest {
    private val fs = FakeFileAccess().addFile("saves/Game.srm", "a", lastModified = 1)
    private val check = StabilityCheck(windowMs = 10_000)

    @Test
    fun `untouched file is stable after the window`() = runTest {
        val dir = (fs.resolve(StorageRoot.SHARED_STORAGE, "saves") as Resolution.Found).ref
        assertTrue(check.isStable(fs, dir, "Game.srm", isFolder = false))
    }

    @Test
    fun `file written during the window is not stable`() = runTest {
        val dir = (fs.resolve(StorageRoot.SHARED_STORAGE, "saves") as Resolution.Found).ref
        val result = async { check.isStable(fs, dir, "Game.srm", isFolder = false) }
        advanceTimeBy(5_000)
        fs.addFile("saves/Game.srm", "ab", lastModified = 2)
        assertFalse(result.await())
    }
}
