package ua.jenchen.saveshelf.autosync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmulatorExitTrackerTest {
    private val tracker = EmulatorExitTracker({ it.startsWith("emu.") }, settleMs = 15_000)

    @Test
    fun `leaving an emulator for another app is an exit after the settle time`() {
        tracker.onResumed("emu.retroarch", 0)
        tracker.onPaused("emu.retroarch", 1_000)
        tracker.onResumed("launcher", 1_100)
        assertNull(tracker.due(10_000))
        assertEquals("emu.retroarch", tracker.due(16_000))
        assertNull(tracker.due(30_000)) // reported once
    }

    @Test
    fun `coming back quickly is not an exit`() {
        tracker.onResumed("emu.retroarch", 0)
        tracker.onPaused("emu.retroarch", 1_000)
        tracker.onResumed("emu.retroarch", 5_000)
        assertNull(tracker.due(60_000))
    }

    @Test
    fun `screen off while playing counts as leaving`() {
        tracker.onResumed("emu.ppsspp", 0)
        tracker.onPaused("emu.ppsspp", 2_000)
        assertEquals("emu.ppsspp", tracker.due(20_000))
    }

    @Test
    fun `an app resuming on the second screen while the game runs is not an exit`() {
        tracker.onResumed("emu.ppsspp", 0)
        tracker.onResumed("launcher", 5_000) // AYN Thor: the bottom screen's launcher was touched
        tracker.onPaused("launcher", 9_000)
        assertNull(tracker.due(60_000))
    }

    @Test
    fun `moving between the emulator's own screens is not an exit`() {
        tracker.onResumed("emu.retroarch", 0)
        tracker.onPaused("emu.retroarch", 1_000) // menu activity → game activity
        tracker.onResumed("emu.retroarch", 1_050)
        assertNull(tracker.due(60_000))
    }

    @Test
    fun `switching straight to another emulator reports the first one`() {
        tracker.onResumed("emu.retroarch", 0)
        tracker.onPaused("emu.retroarch", 1_000)
        tracker.onResumed("emu.dolphin", 1_100)
        assertEquals("emu.retroarch", tracker.due(17_000))
    }
}
