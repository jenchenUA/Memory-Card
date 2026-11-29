package ua.jenchen.saveshelf.data.saves

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.GameIdStrategy
import ua.jenchen.saveshelf.data.saves.identify.GameIdentifier

/** Names below are real ones from the AYN Odin3 spike reports. */
class GameIdentifierTest {
    private val stem = GameIdStrategy("fileNameStem")

    @Test
    fun `retroarch srm with no-intro tags and translation patch`() {
        val r = GameIdentifier.identify(
            stem, ConsoleId.UNKNOWN,
            "Legend of Zelda, The - Oracle of Ages (E) [T+Rus1.0 ZELDA64RUS (5.6.2018)].srm", isFolder = false,
        )
        assertEquals("The Legend of Zelda - Oracle of Ages", r.game.title)
        assertEquals("unknown:thelegendofzeldaoracleofages", r.game.gameKey)
        assertEquals("Europe", r.game.region)
    }

    @Test
    fun `underscore in place of colon joins the same game`() {
        val a = GameIdentifier.identify(stem, ConsoleId.GBA, "Legend of Zelda, The_ Oracle of Ages.srm", false)
        val b = GameIdentifier.identify(stem, ConsoleId.GBA, "Legend of Zelda, The - Oracle of Ages (E).srm", false)
        assertEquals("The Legend of Zelda - Oracle of Ages", a.game.title)
        assertEquals(b.game.gameKey, a.game.gameKey)
    }

    @Test
    fun `same game with different tags maps to the same key`() {
        val a = GameIdentifier.identify(stem, ConsoleId.GBA, "Super Mario Advance 2 - Super Mario World (USA).srm", false)
        val b = GameIdentifier.identify(stem, ConsoleId.GBA, "Super Mario Advance 2 - Super Mario World (USA, Europe) [!].srm", false)
        assertEquals(a.game.gameKey, b.game.gameKey)
        assertEquals("USA", a.game.region)
    }

    @Test
    fun `retroarch core subfolder gives the console`() {
        val r = GameIdentifier.identify(stem, ConsoleId.UNKNOWN, "mGBA/Mother 3 (Japan).srm", false)
        assertEquals(ConsoleId.GBA, r.game.console)
        assertEquals("gba:mother3", r.game.gameKey)
        assertEquals("Japan", r.game.region)
    }

    @Test
    fun `dolphin gci file`() {
        val r = GameIdentifier.identify(GameIdStrategy("gciFile"), ConsoleId.GAMECUBE, "01-GMSE-super_mario_sunshine.gci", false)
        assertEquals("gamecube:GMSE", r.game.gameKey)
        assertEquals("GMSE", r.game.titleId)
        assertEquals("super mario sunshine", r.game.title)
        assertEquals("USA", r.game.region)
        assertEquals("super mario sunshine", r.slotLabel)
    }

    @Test
    fun `dolphin raw memory card`() {
        val r = GameIdentifier.identify(GameIdStrategy("gciFile"), ConsoleId.GAMECUBE, "MemoryCardA.USA.raw", false)
        assertEquals("gamecube:memorycard-USA", r.game.gameKey)
        assertEquals("Slot A", r.slotLabel)
    }

    @Test
    fun `dolphin wii hex title folder`() {
        val r = GameIdentifier.identify(GameIdStrategy("titleIdFolder", "^[0-9a-fA-F]{8}$"), ConsoleId.WII, "52334d45", true)
        assertEquals("wii:R3ME", r.game.gameKey)
        assertEquals("USA", r.game.region)
        assertEquals("R3ME", GameIdentifier.hexToPrintableAscii("52334d45"))
        assertNull(GameIdentifier.hexToPrintableAscii("00010002"))
    }

    @Test
    fun `ppsspp folder prefix with slot and sfo title`() {
        val r = GameIdentifier.identify(
            GameIdStrategy("folderNamePrefix", "^[A-Z]{4}\\d{5}"), ConsoleId.PSP, "ULUS10041DATA00", true,
            metadataTitle = "Lumines",
        )
        assertEquals("psp:ULUS10041", r.game.gameKey)
        assertEquals("DATA00", r.slotLabel)
        assertEquals("Lumines", r.game.title)
        assertEquals("USA", r.game.region)
    }

    @Test
    fun `clean title handles articles and underscores`() {
        assertEquals("A Boy and His Blob", GameIdentifier.cleanTitle("Boy and His Blob, A (USA)"))
        assertEquals("Final Fantasy VI Advance", GameIdentifier.cleanTitle("Final_Fantasy_VI_Advance (USA)"))
    }

    @Test
    fun `scene ds names get a clean title but keep their key`() {
        // Real names from melonDS's ROM folder on the AYN Thor.
        val kh = GameIdentifier.identify(stem, ConsoleId.NDS, "4225 - Kingdom Hearts - 358-2 Days (US)(M2)(XenoPhobia).sav", false)
        assertEquals("Kingdom Hearts - 358-2 Days", kh.game.title)
        assertEquals("nds:4225kingdomhearts3582days", kh.game.gameKey) // unchanged: matches other devices
        assertEquals("Bubble Bobble Double Shot", GameIdentifier.identify(stem, ConsoleId.NDS, "Bubble+Bobble+Double+Shot.sav", false).game.title)
        assertEquals(
            "Castlevania - Order of Ecclesia",
            GameIdentifier.identify(stem, ConsoleId.NDS, "2809 - Castlevania - Order of Ecclesia (U)(Venom).sav", false).game.title,
        )
        assertEquals("Final Fantasy XII - Revenant Wings", GameIdentifier.identify(stem, ConsoleId.NDS, "Final Fantasy XII_ Revenant Wings.sav", false).game.title)
    }

    @Test
    fun `a number that is part of the title stays`() {
        assertEquals("1943 - The Battle of Midway", GameIdentifier.identify(stem, ConsoleId.NES, "1943 - The Battle of Midway (USA).srm", false).game.title)
        assertEquals("Sonic + Knuckles", GameIdentifier.identify(stem, ConsoleId.GENESIS, "Sonic + Knuckles (World).srm", false).game.title)
    }
}
