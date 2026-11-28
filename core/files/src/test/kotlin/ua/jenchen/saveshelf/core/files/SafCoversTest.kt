package ua.jenchen.saveshelf.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafCoversTest {
    @Test
    fun `tree covers itself and descendants only`() {
        assertTrue(SafFileAccess.covers("primary:PSP", "primary:PSP"))
        assertTrue(SafFileAccess.covers("primary:PSP", "primary:PSP/SAVEDATA"))
        assertFalse(SafFileAccess.covers("primary:PSP", "primary:PSPX/SAVEDATA"))
        assertFalse(SafFileAccess.covers("primary:PSP/SAVEDATA", "primary:PSP"))
    }

    @Test
    fun `storage root tree covers everything`() {
        assertTrue(SafFileAccess.covers("primary:", "primary:RetroArch/saves"))
    }

    @Test
    fun `relative paths are normalized`() {
        run {
            assertTrue("/PSP//SAVEDATA/".normalizedRelativePath() == "PSP/SAVEDATA")
            assertTrue("RetroArch\\saves".normalizedRelativePath() == "RetroArch/saves")
        }
    }

    @Test
    fun `sd card trees are separate from primary storage`() {
        assertTrue(SafFileAccess.covers("7DFF-AB72:", "7DFF-AB72:Games /PSP /PSP/SAVEDATA"))
        assertTrue(SafFileAccess.covers("7DFF-AB72:Games ", "7DFF-AB72:Games /PSP "))
        assertFalse(SafFileAccess.covers("primary:", "7DFF-AB72:Games"))
        assertFalse(SafFileAccess.covers("7DFF-AB72:", "primary:PSP"))
    }

    @Test
    fun `doc ids keep trailing spaces in folder names`() {
        assertEquals("7DFF-AB72:Games /PSP /PSP/SAVEDATA", SafFileAccess.docIdOf("7DFF-AB72", "Games /PSP /PSP/SAVEDATA"))
        assertEquals("primary:PSP/SAVEDATA", SafFileAccess.docIdOf(null, "PSP/SAVEDATA"))
        assertEquals(TreeLocation("7DFF-AB72", "Games /PSP "), SafFileAccess.parseDocId("7DFF-AB72:Games /PSP "))
        assertEquals(TreeLocation(null, "PSP"), SafFileAccess.parseDocId("primary:PSP"))
        assertEquals(TreeLocation("7DFF-AB72", ""), SafFileAccess.parseDocId("7DFF-AB72:"))
    }
}
