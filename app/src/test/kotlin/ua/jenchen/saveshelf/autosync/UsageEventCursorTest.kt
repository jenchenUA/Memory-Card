package ua.jenchen.saveshelf.autosync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageEventCursorTest {
    private val paused = 2

    @Test
    fun `an event recorded late is still seen on the next poll, once`() {
        val c = UsageEventCursor(startedAt = 0)
        // Poll at 100 s sees nothing yet; the exit stamped 99.5 s shows up only after that poll.
        assertEquals(40_000L, c.from(100_000))
        assertTrue(c.isNew(99_500, paused, "me.magnum.melondualds", "RomListActivity", now = 110_000))
        assertFalse(c.isNew(99_500, paused, "me.magnum.melondualds", "RomListActivity", now = 120_000))
    }

    @Test
    fun `events from before the watcher started are ignored`() {
        val c = UsageEventCursor(startedAt = 50_000)
        assertEquals(50_000L, c.from(60_000))
        assertFalse(c.isNew(49_000, paused, "org.ppsspp.ppsspp", null, now = 60_000))
    }
}
