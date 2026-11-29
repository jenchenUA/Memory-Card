package ua.jenchen.saveshelf.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import ua.jenchen.saveshelf.core.model.SaveKind

class MatchKeyTest {
    @Test
    fun `a fork shares the key of its emulator, others keep theirs`() {
        assertEquals(
            matchKey("melonds", "nds:chronotrigger", SaveKind.BATTERY, null),
            matchKey("watermelonds", "nds:chronotrigger", SaveKind.BATTERY, null),
        )
        assertEquals(
            matchKey("citra", "n3ds:0007AF00", SaveKind.FOLDER, null),
            matchKey("azahar", "n3ds:0007AF00", SaveKind.FOLDER, null),
        )
        assertEquals(
            matchKey("nethersx2", "ps2:mcd001", SaveKind.MEMORY_CARD, null),
            matchKey("armsx2", "ps2:mcd001", SaveKind.MEMORY_CARD, null),
        )
        assertEquals("melonds|nds:chronotrigger|BATTERY|", matchKey("melonds", "nds:chronotrigger", SaveKind.BATTERY, null))
        assertNotEquals(
            matchKey("retroarch", "nds:chronotrigger", SaveKind.BATTERY, null),
            matchKey("melonds", "nds:chronotrigger", SaveKind.BATTERY, null),
        )
    }
}
