package ua.jenchen.saveshelf.feature.library.display

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserLayoutTest {
    @Test
    fun `wide screens get the side column`() {
        assertEquals(BrowserLayout.SIDE, BrowserLayout.of(960, 540, companion = false)) // Odin3, Thor top
        assertEquals(BrowserLayout.SIDE, BrowserLayout.of(915, 412, companion = false)) // phone in landscape
    }

    @Test
    fun `near-square and tall screens stack`() {
        assertEquals(BrowserLayout.STACKED, BrowserLayout.of(620, 540, companion = false)) // Thor bottom
        assertEquals(BrowserLayout.STACKED, BrowserLayout.of(412, 915, companion = false))
        assertEquals(BrowserLayout.STACKED, BrowserLayout.of(560, 320, companion = false)) // too narrow for a column
    }

    @Test
    fun `a second screen leaves only the grid`() {
        assertEquals(BrowserLayout.GRID_ONLY, BrowserLayout.of(960, 540, companion = true))
    }
}
