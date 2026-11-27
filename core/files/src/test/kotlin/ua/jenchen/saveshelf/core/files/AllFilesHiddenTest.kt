package ua.jenchen.saveshelf.core.files

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AllFilesHiddenTest {
    @Test
    fun `android data is hidden only when no other package is visible`() {
        assertTrue(AllFilesAccess.isHiddenAppData("Android/data/org.ppsspp.ppsspp/files", visibleOtherPackages = 0))
        // AYN Odin3 / Android 15: other packages visible → the folder is just absent.
        assertFalse(AllFilesAccess.isHiddenAppData("Android/data/org.ppsspp.ppsspp/files", visibleOtherPackages = 12))
    }

    @Test
    fun `shared storage paths are never hidden`() {
        assertFalse(AllFilesAccess.isHiddenAppData("PSP/SAVEDATA", visibleOtherPackages = 0))
    }
}
