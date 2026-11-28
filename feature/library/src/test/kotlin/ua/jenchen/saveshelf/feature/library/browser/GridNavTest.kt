package ua.jenchen.saveshelf.feature.library.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.jenchen.saveshelf.feature.library.browser.GridNav.Dir

class GridNavTest {
    // Shelves of 3 (SNES), 7 (GBA) and 2 (PSP) saves in 3 columns:
    //  0 1 2 | 3 4 5 / 6 7 8 / 9 | 10 11
    private val nav = GridNav(listOf(3, 7, 2), columns = 3)

    @Test
    fun `left and right stay within a row`() {
        assertEquals(4, nav.move(3, Dir.RIGHT))
        assertNull(nav.move(5, Dir.RIGHT))
        assertNull(nav.move(3, Dir.LEFT))
    }

    @Test
    fun `down keeps the column and clamps on short rows, across shelves`() {
        assertEquals(4, nav.move(1, Dir.DOWN))   // SNES → first GBA row
        assertEquals(9, nav.move(8, Dir.DOWN))   // last GBA row has one save
        assertEquals(11, nav.move(9, Dir.DOWN).let { nav.move(it!!, Dir.RIGHT) })
        assertNull(nav.move(11, Dir.DOWN))
    }

    @Test
    fun `up from the first row leaves the grid`() {
        assertNull(nav.move(2, Dir.UP))
        assertEquals(2, nav.move(5, Dir.UP))
    }
}
