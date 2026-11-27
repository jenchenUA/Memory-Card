package com.example.gamesaveshelf.data.emulators

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetroArchConfigParserTest {
    private val cfg = """
        # comment line
        savefile_directory = "/storage/emulated/0/RetroArch/saves"
        savestate_directory="/sdcard/RetroArch/states/"
        system_directory = "default"
        libretro_directory = ":/cores"
        rgui_browser_directory = "~/roms"
        video_driver = "vulkan"
    """.trimIndent()

    @Test
    fun `parses quoted and unquoted values`() {
        val map = RetroArchConfigParser.parse(cfg)
        assertEquals("/storage/emulated/0/RetroArch/saves", map["savefile_directory"])
        assertEquals("/sdcard/RetroArch/states/", map["savestate_directory"])
        assertEquals("vulkan", map["video_driver"])
    }

    @Test
    fun `converts absolute storage paths to relative`() {
        assertEquals("RetroArch/saves", RetroArchConfigParser.toRelativeStoragePath("/storage/emulated/0/RetroArch/saves"))
        assertEquals("RetroArch/states", RetroArchConfigParser.toRelativeStoragePath("/sdcard/RetroArch/states/"))
        assertEquals("Saves", RetroArchConfigParser.toRelativeStoragePath("\"/storage/self/primary/Saves\""))
    }

    @Test
    fun `unresolvable values return null`() {
        assertNull(RetroArchConfigParser.toRelativeStoragePath("default"))
        assertNull(RetroArchConfigParser.toRelativeStoragePath(""))
        assertNull(RetroArchConfigParser.toRelativeStoragePath(":/saves"))
        assertNull(RetroArchConfigParser.toRelativeStoragePath("~/saves"))
        assertNull(RetroArchConfigParser.toRelativeStoragePath("/storage/1234-ABCD/saves"))
        assertNull(RetroArchConfigParser.toRelativeStoragePath("/data/data/com.retroarch/saves"))
    }
}
