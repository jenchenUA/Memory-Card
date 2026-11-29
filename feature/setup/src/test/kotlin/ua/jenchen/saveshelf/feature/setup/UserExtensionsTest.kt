package ua.jenchen.saveshelf.feature.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.EmulatorProfile
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind

class UserExtensionsTest {
    private val melonDs = EmulatorProfile(
        "melonds", "melonDS", listOf("me.magnum.melonds"), listOf(ConsoleId.NDS),
        listOf(SaveCandidate("melonDS/saves", kind = SaveKind.BATTERY, extensions = listOf("sav", "dsv"))),
    )

    @Test
    fun `a hand-picked rom folder takes only the emulator's own save files`() {
        assertEquals(listOf("sav", "dsv"), userExtensions(SaveKind.BATTERY, melonDs))
    }

    @Test
    fun `without the emulator's own list, only saves of that kind, never states`() {
        val cards = userExtensions(SaveKind.MEMORY_CARD, melonDs)
        assertTrue("mcd" in cards)
        assertFalse(cards.any { it == "ml1" || it == "state" || it == "nds" })
        assertTrue(userExtensions(SaveKind.FOLDER, melonDs).isEmpty())
    }
}
