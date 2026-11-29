package ua.jenchen.saveshelf.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.jenchen.saveshelf.core.model.CardSave
import ua.jenchen.saveshelf.core.sync.VersionMeta

class NewerSideTest {
    private fun head(id: String, savedAt: Long) = VersionMeta(id, "s", emptyList(), "h$id", "b$id", 1, "d", 0, savedAt)

    @Test
    fun `plain saves - the strictly newer side wins`() {
        assertEquals(NewerSide.Winner.Local, NewerSide.ofFiles(200, listOf(head("a", 100))))
        assertEquals(NewerSide.Winner.Cloud(head("a", 300)), NewerSide.ofFiles(200, listOf(head("a", 300))))
        assertEquals(NewerSide.Winner.Cloud(head("b", 400)), NewerSide.ofFiles(200, listOf(head("a", 300), head("b", 400))))
    }

    @Test
    fun `plain saves - ties and unknown dates decide nothing`() {
        assertNull(NewerSide.ofFiles(200, listOf(head("a", 200))))
        assertNull(NewerSide.ofFiles(200, listOf(head("a", 0)))) // uploaded before dates were recorded
        assertNull(NewerSide.ofFiles(0, listOf(head("a", 100))))
        assertNull(NewerSide.ofFiles(100, listOf(head("a", 300), head("b", 300))))
    }

    private fun save(folder: String, modified: Long) = CardSave(folder, modified = modified)

    @Test
    fun `cards - every differing game must point the same way`() {
        val local = listOf(save("APE", 200), save("GTA", 100))
        assertEquals(NewerSide.Side.LOCAL, NewerSide.ofCards(local, listOf(save("APE", 150), save("GTA", 100))))
        assertEquals(NewerSide.Side.CLOUD, NewerSide.ofCards(local, listOf(save("APE", 200), save("GTA", 300))))
        assertNull(NewerSide.ofCards(local, listOf(save("APE", 150), save("GTA", 300)))) // mixed: cannot split a card
        assertNull(NewerSide.ofCards(local, local)) // same games, same dates: nothing to go by
    }

    @Test
    fun `cards - a game only on one side counts for that side`() {
        assertEquals(NewerSide.Side.CLOUD, NewerSide.ofCards(listOf(save("APE", 200)), listOf(save("APE", 200), save("SOTC", 50))))
    }
}
