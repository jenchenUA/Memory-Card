package com.example.gamesaveshelf.core.files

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
}
