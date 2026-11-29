package ua.jenchen.saveshelf.data.saves

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.EmulatorProfile
import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.GameIdStrategy
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.model.SaveSource
import ua.jenchen.saveshelf.core.model.SaveUnit
import ua.jenchen.saveshelf.core.model.StorageRoot
import ua.jenchen.saveshelf.core.testing.FakeFileAccess
import ua.jenchen.saveshelf.data.emulators.EmulatorCatalog
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class SaveScannerTest {

    class FakeIndex(val sources: MutableList<SaveSource>) : SaveIndex {
        val units = linkedMapOf<String, SaveUnit>()
        val games = linkedMapOf<String, Game>()
        override suspend fun enabledSources() = sources.filter { it.enabled }
        override suspend fun unitsOf(sourceId: Long) = units.values.filter { it.sourceId == sourceId }
        override suspend fun game(gameKey: String) = games[gameKey]
        override suspend fun upsertGame(game: Game) { games[game.gameKey] = game }
        override suspend fun upsertUnit(unit: SaveUnit) { units[unit.saveId] = unit }
        override suspend fun markMissing(saveIds: List<String>) {
            saveIds.forEach { id -> units[id] = units.getValue(id).copy(presentLocally = false) }
        }
    }

    private val retroarch = EmulatorProfile(
        "retroarch", "RetroArch", listOf("com.retroarch.aarch64"), listOf(ConsoleId.GBA, ConsoleId.SNES),
        listOf(SaveCandidate("RetroArch/saves", kind = SaveKind.BATTERY, extensions = listOf("srm"))),
    )
    private val dolphin = EmulatorProfile(
        "dolphin", "Dolphin", listOf("org.dolphinemu.dolphinemu"), listOf(ConsoleId.GAMECUBE, ConsoleId.WII), emptyList(),
    )
    private val ppsspp = EmulatorProfile(
        "ppsspp", "PPSSPP", listOf("org.ppsspp.ppsspp"), listOf(ConsoleId.PSP), emptyList(),
        gameId = GameIdStrategy("folderNamePrefix", "^[A-Z]{4}\\d{5}"),
    )
    private val catalog = object : EmulatorCatalog { override suspend fun profiles() = listOf(retroarch, dolphin, ppsspp) }

    private val fs = FakeFileAccess(AccessMethod.ALL_FILES)
    private var n = 0
    private fun scanner(index: SaveIndex) = SaveScanner(
        index, catalog, listOf(fs), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), { "id-${++n}" }, ScanLimits(),
    )

    private val raSource = SaveSource(1, "retroarch", retroarch.saveCandidates.single(), AccessMethod.ALL_FILES)
    private val gcSource = SaveSource(
        2, "dolphin",
        SaveCandidate(
            "Android/data/org.dolphinemu.dolphinemu/files/GC", StorageRoot.APP_SPECIFIC_EXTERNAL, SaveKind.MEMORY_CARD,
            extensions = listOf("gci", "raw"), excludeFiles = listOf("SRAM.raw"),
            console = ConsoleId.GAMECUBE, gameId = GameIdStrategy("gciFile"),
        ),
        AccessMethod.ALL_FILES,
    )
    private val wiiSource = SaveSource(
        3, "dolphin",
        SaveCandidate(
            "Android/data/org.dolphinemu.dolphinemu/files/Wii/title/00010000", StorageRoot.APP_SPECIFIC_EXTERNAL, SaveKind.FOLDER,
            console = ConsoleId.WII, gameId = GameIdStrategy("titleIdFolder", "^[0-9a-fA-F]{8}$"),
        ),
        AccessMethod.ALL_FILES,
    )
    private val pspSource = SaveSource(4, "ppsspp", SaveCandidate("PSP/SAVEDATA", kind = SaveKind.FOLDER), AccessMethod.ALL_FILES)

    @Test
    fun `scans files and folders from all supported layouts`() = runTest {
        fs.addFile("RetroArch/saves/Mother 3 (Japan).srm", "m3")
            .addFile("RetroArch/saves/Final Fantasy VI Advance (USA).srm", "ff6")
            .addFile("RetroArch/saves/readme.txt", "x")
            .addFile("Android/data/org.dolphinemu.dolphinemu/files/GC/SRAM.raw", "ipl")
            .addFile("Android/data/org.dolphinemu.dolphinemu/files/GC/USA/Card A/01-GMSE-super_mario_sunshine.gci", "sms")
            .addFile("Android/data/org.dolphinemu.dolphinemu/files/Wii/title/00010000/52334d45/data/banner.bin", "b")
            .addFile("Android/data/org.dolphinemu.dolphinemu/files/Wii/title/00010000/52334d45/data/save.bin", "s")
            .addFile("PSP/SAVEDATA/ULUS10041DATA00/DATA.BIN", "d")
            .addFile("PSP/SAVEDATA/ULUS10041DATA01/DATA.BIN", "d2")
        val index = FakeIndex(mutableListOf(raSource, gcSource, wiiSource, pspSource))

        val report = scanner(index).scan()

        assertEquals(listOf(2, 1, 1, 2), report.sources.map { it.found })
        assertTrue(report.errors.isEmpty())
        val keys = index.units.values.map { it.gameKey }.toSet()
        assertEquals(setOf("unknown:mother3", "unknown:finalfantasyviadvance", "gamecube:GMSE", "wii:R3ME", "psp:ULUS10041"), keys)
        val wii = index.units.values.single { it.gameKey == "wii:R3ME" }
        assertTrue(wii.isFolder)
        assertEquals(2, wii.fileCount)
        assertEquals(setOf("DATA00", "DATA01"), index.units.values.filter { it.gameKey == "psp:ULUS10041" }.map { it.slotLabel }.toSet())
    }

    @Test
    fun `rescan keeps save ids, detects changes and missing files`() = runTest {
        fs.addFile("RetroArch/saves/A (USA).srm", "a1", lastModified = 1).addFile("RetroArch/saves/B (USA).srm", "b1", lastModified = 1)
        val index = FakeIndex(mutableListOf(raSource))
        scanner(index).scan()
        val before = index.units.values.associateBy { it.relativePath }

        fs.addFile("RetroArch/saves/A (USA).srm", "a2-longer", lastModified = 2).remove("RetroArch/saves/B (USA).srm")
        val report = scanner(index).scan()

        val a = index.units.values.single { it.relativePath == "A (USA).srm" }
        assertEquals(before.getValue("A (USA).srm").saveId, a.saveId)
        assertNotEquals(before.getValue("A (USA).srm").localHash, a.localHash)
        assertFalse(index.units.values.single { it.relativePath == "B (USA).srm" }.presentLocally)
        assertEquals(1, report.changed)
        assertEquals(1, report.missing)
        assertEquals(0, report.added)
    }

    @Test
    fun `game first known from the cloud without a region gets it from the scanned file`() = runTest {
        fs.addFile("RetroArch/saves/Metroid (USA).srm", "u")
        val index = FakeIndex(mutableListOf(raSource))
        // As SyncEngine creates it for a downloaded save: from cloud metadata, no region.
        index.games["unknown:metroid"] = Game("unknown:metroid", ConsoleId.UNKNOWN, "Metroid")
        scanner(index).scan()
        assertEquals("USA", index.games.getValue("unknown:metroid").region)
    }

    @Test
    fun `saves of one game from different regions leave the game without a region`() = runTest {
        fs.addFile("RetroArch/saves/Metroid (USA).srm", "u").addFile("RetroArch/saves/Metroid (Europe).srm", "e")
        val index = FakeIndex(mutableListOf(raSource))
        scanner(index).scan()
        assertNull(index.games.values.single().region)
        scanner(index).scan()
        assertNull(index.games.values.single().region)
    }

    @Test
    fun `psp saves on an sd card folder with trailing spaces`() = runTest {
        fs.addFile("volumes/7DFF-AB72/Games /PSP /PSP/SAVEDATA/UCES01264PROFILE/DATA.BIN", "p")
            .addFile("volumes/7DFF-AB72/Games /PSP /PSP/SAVEDATA/UCES01264INSTALL/DATA.BIN", "i")
        val sd = SaveSource(
            5, "ppsspp",
            SaveCandidate("Games /PSP /PSP/SAVEDATA", kind = SaveKind.FOLDER, volume = "7DFF-AB72"),
            AccessMethod.ALL_FILES,
        )
        val index = FakeIndex(mutableListOf(sd))
        val report = scanner(index).scan()
        assertEquals(2, report.sources.single().found)
        assertEquals(setOf("psp:UCES01264"), index.units.values.map { it.gameKey }.toSet())
    }

    @Test
    fun `unchanged fingerprint reuses hash without reading the file`() = runTest {
        fs.addFile("RetroArch/saves/A (USA).srm", "a1", lastModified = 5)
        val index = FakeIndex(mutableListOf(raSource))
        scanner(index).scan()
        val first = index.units.values.single()
        index.units[first.saveId] = first.copy(localHash = "cached")
        val report = scanner(index).scan()
        assertEquals("cached", index.units.values.single().localHash)
        assertEquals(0, report.changed)
    }

    @Test
    fun `sfo title beats bare serial and survives later scans`() = runTest {
        // PARAM.SFO with TITLE=Lumines (see ParamSfoTest for the format).
        val sfo = java.nio.ByteBuffer.allocate(20 + 16 + 8 + 8).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x46535000).putInt(0x101).putInt(36).putInt(44).putInt(1)
            putShort(0).putShort(0x0204).putInt(8).putInt(8).putInt(0)
            put("TITLE".toByteArray()); put(ByteArray(3)); put("Lumines".toByteArray()); put(0)
        }.array()
        fs.addFile("PSP/SAVEDATA/ULUS10041DATA00/PARAM.SFO", sfo)
        val index = FakeIndex(mutableListOf(pspSource))
        scanner(index).scan()
        assertEquals("Lumines", index.games.getValue("psp:ULUS10041").title)
    }

    @Test
    fun `missing folder or method is reported per source, others still scan`() = runTest {
        fs.addFile("RetroArch/saves/A (USA).srm", "a")
        val broken = pspSource.copy(id = 9, method = AccessMethod.SAF)
        val index = FakeIndex(mutableListOf(raSource, broken, gcSource))
        val report = scanner(index).scan()
        assertEquals(1, report.sources.first { it.sourceId == 1L }.found)
        assertTrue(report.sources.first { it.sourceId == 9L }.error!!.contains("SAF"))
        assertEquals("Folder not found", report.sources.first { it.sourceId == 2L }.error)
    }

    @Test
    fun `a file Android won't open is skipped and counted, the rest still scans and nothing goes missing`() = runTest {
        fs.addFile("RetroArch/saves/A (USA).srm", "a", lastModified = 1).addFile("RetroArch/saves/B (USA).srm", "b", lastModified = 1)
        val index = FakeIndex(mutableListOf(raSource))
        scanner(index).scan()
        fs.unreadablePaths += "RetroArch/saves/B (USA).srm"
        fs.addFile("RetroArch/saves/B (USA).srm", "b2", lastModified = 2) // changed, so it must be read again

        val result = scanner(index).scan().sources.single()

        assertNull(result.error)
        assertEquals(1, result.found)
        assertEquals(1, result.unreadable)
        assertEquals(0, result.missing)
        assertEquals("RetroArch", result.emulatorName)
        assertTrue(index.units.values.all { it.presentLocally })
    }

    @Test
    fun `a citra save folder is one game per title id, named from its extra data`() = runTest {
        val z = "00000000000000000000000000000000"
        val base = "citra-emu/sdmc/Nintendo 3DS/$z/$z"
        val icon = ByteArray(0x36C0).also { b ->
            "SMDH".toByteArray().copyInto(b, 0)
            "New SUPER MARIO BROS. 2".toByteArray(Charsets.UTF_16LE).copyInto(b, 8 + 0x200) // English short title
        }
        fs.addFile("$base/title/00040000/0007af00/data/00000001/BigRedSave.dat", "save")
            .addFile("$base/title/00040000/0007af00/data/00000001.metadata", "m")
            .addFile("$base/title/00040000/00175e00/data/00000001/main", "other") // no extra data: shown by title id
            .addFile("$base/extdata/00000000/000007AF/icon", icon)
        val citra = SaveSource(
            6, "citra",
            SaveCandidate("$base/title/00040000", kind = SaveKind.FOLDER, console = ConsoleId.N3DS, gameId = GameIdStrategy("titleIdFolder", "^[0-9a-fA-F]{8}$")),
            AccessMethod.ALL_FILES,
        )
        val index = FakeIndex(mutableListOf(citra))
        scanner(index).scan()
        assertEquals(2, index.units.size)
        val mario = index.units.values.single { it.relativePath == "0007af00" }
        assertEquals(2, mario.fileCount)
        assertEquals("New SUPER MARIO BROS. 2", index.games.getValue(mario.gameKey).title)
        assertEquals("00175E00", index.games.getValue(index.units.values.single { it.relativePath == "00175e00" }.gameKey).title)
    }

    @Test
    fun `3ds saves are named after the rom with the same title id, from the user folder or citra's game list`() = runTest {
        val z = "00000000000000000000000000000000"
        val gameId = GameIdStrategy("titleIdFolder", "^[0-9a-fA-F]{8}$")
        fs.addFile("Games/3DS/sdmc/Nintendo 3DS/$z/$z/title/00040000/0009f100/data/00000001/Global", "fe")
            .addFile("Games/3DS/Apps/Fire Emblem - Awakening (Europe) (En,Fr,De,Es,It).3ds", ua.jenchen.saveshelf.data.saves.identify.threeDsHeader(0x000400000009F100))
            .addFile("citra-emu/sdmc/Nintendo 3DS/$z/$z/title/00040000/0004d200/data/00000001/save", "cs")
            .addFile("Roms/3DS/Cave Story 3D (Europe).3ds", ua.jenchen.saveshelf.data.saves.identify.threeDsHeader(0x000400000004D200))
        val list = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.GZIPOutputStream(out).use { it.write("/storage/emulated/0/Roms/3DS/Cave Story 3D (Europe).3ds;".toByteArray()) }
        }.toByteArray()
        fs.addFile("citra-emu/gamelist.bin", list)
        val azahar = SaveSource(10, "azahar", SaveCandidate("Games/3DS/sdmc/Nintendo 3DS/$z/$z/title/00040000", kind = SaveKind.FOLDER, console = ConsoleId.N3DS, gameId = gameId), AccessMethod.ALL_FILES)
        val citra = SaveSource(11, "citra", SaveCandidate("citra-emu/sdmc/Nintendo 3DS/$z/$z/title/00040000", kind = SaveKind.FOLDER, console = ConsoleId.N3DS, gameId = gameId), AccessMethod.ALL_FILES)
        val index = FakeIndex(mutableListOf(azahar, citra))
        scanner(index).scan()
        fun titleOf(folder: String) = index.games.getValue(index.units.values.single { it.relativePath == folder }.gameKey).title
        assertEquals("Fire Emblem - Awakening", titleOf("0009f100"))
        assertEquals("Cave Story 3D", titleOf("0004d200"))
        assertEquals("n3ds:0009F100", index.units.values.single { it.relativePath == "0009f100" }.gameKey) // key stays the title id
    }

    @Test
    fun `a folder two emulators point at is read once, by the older source`() = runTest {
        fs.addFile("Games/NDS/Chrono Trigger.sav", "c").addFile("Games/NDS/Chrono Trigger.nds", "rom")
        val nds = SaveCandidate("Games/NDS", kind = SaveKind.BATTERY, extensions = listOf("sav", "dsv"))
        val index = FakeIndex(mutableListOf(SaveSource(8, "watermelonds", nds, AccessMethod.ALL_FILES), SaveSource(7, "melonds", nds, AccessMethod.ALL_FILES)))
        val report = scanner(index).scan()
        assertEquals(listOf("melonds"), report.sources.map { it.emulatorId })
        assertEquals(listOf("melonds"), index.units.values.map { it.emulatorId })
    }

    @Test
    fun `folders of an emulator hidden in this build are not scanned`() = runTest {
        fs.addFile("RetroArch/saves/A (USA).srm", "a")
        val index = FakeIndex(mutableListOf(raSource))
        val hiding = object : EmulatorCatalog {
            override suspend fun profiles() = listOf(dolphin, ppsspp)
            override val hidden = setOf("retroarch")
        }
        val report = SaveScanner(index, hiding, listOf(fs), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), { "id-${++n}" }, ScanLimits()).scan()
        assertTrue(report.sources.isEmpty())
        assertTrue(index.units.isEmpty())
    }

    @Test
    fun `a ps1 memory card lists its games, by serial`() = runTest {
        fs.addFile(
            "RetroArch/saves/Castlevania - Symphony of the Night (USA).srm",
            ua.jenchen.saveshelf.data.saves.identify.ps1Card(Triple("BASLUS-00067DRAX00", "CASTLEVANIA-1", 1)),
        )
        val index = FakeIndex(mutableListOf(raSource))
        scanner(index).scan()
        val save = index.units.values.single().card!!.saves.single()
        assertEquals("SLUS-00067", save.gameCode)
        assertEquals("Castlevania - Symphony of the Night (USA)", save.title)
        assertEquals(ConsoleId.PS1, save.console)
        assertEquals(ConsoleId.PS1, index.games.getValue("ps1:SLUS-00067").console)
    }

    @Test
    fun `a gci is named from inside the save even when the source carries another rule`() = runTest {
        // A GC folder whose stored candidate has no gameId (added by hand, or an older catalog) and a
        // profile-wide Wii rule: the .gci must still be "gamecube:G4SE" titled from its comment.
        val header = ByteArray(0x40).also {
            "G4SE01".toByteArray().copyInto(it, 0)
            it[0x3F] = 0x10 // comment address: 0x10 into the data
        }
        val name = "Four Swords Adventures".toByteArray().copyOf(32)
        fs.addFile("Android/data/org.dolphinemu.dolphinemu/files/GC/USA/Card A/01-G4SE-gc4sword.gci", header + ByteArray(0x10) + name + ByteArray(32))
        val handAdded = SaveSource(
            5, "dolphin",
            SaveCandidate("Android/data/org.dolphinemu.dolphinemu/files/GC", StorageRoot.APP_SPECIFIC_EXTERNAL, SaveKind.MEMORY_CARD, extensions = listOf("gci")),
            AccessMethod.ALL_FILES,
        )
        val index = FakeIndex(mutableListOf(handAdded))
        val wiiRuleCatalog = object : EmulatorCatalog {
            override suspend fun profiles() = listOf(dolphin.copy(gameId = GameIdStrategy("titleIdFolder", "^[0-9a-fA-F]{8}$")))
        }
        SaveScanner(index, wiiRuleCatalog, listOf(fs), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), { "id-${++n}" }, ScanLimits()).scan()

        val unit = index.units.values.single()
        assertEquals("gamecube:G4SE", unit.gameKey)
        assertEquals("Four Swords Adventures", index.games.getValue("gamecube:G4SE").title)
    }

    @Test
    fun `ps2 card games are named after disc images on an sd card, also in a folder with a stray space`() = runTest {
        // Odin3: the images sit in "Games /PS2" on the SD card and no tracked folder is on that card.
        val armsx2 = EmulatorProfile("armsx2", "ARMSX2", listOf("com.armsx2"), listOf(ConsoleId.PS2), emptyList())
        val cards = SaveCandidate("Android/data/com.armsx2/files/memcards", StorageRoot.APP_SPECIFIC_EXTERNAL, SaveKind.MEMORY_CARD, extensions = listOf("ps2"))
        fs.addFile("Android/data/com.armsx2/files/memcards/Mcd001.ps2", ua.jenchen.saveshelf.data.saves.identify.ps2Card(title = "AE2 File"))
        fs.addFile(
            "volumes/7DFF-AB72/Games /PS2/Ape Escape 2 (USA).iso",
            ua.jenchen.saveshelf.data.saves.identify.ps2Iso("BOOT2 = cdrom0:\\SLUS_206.85;1\r\n"),
        )
        val index = FakeIndex(mutableListOf(SaveSource(9, "armsx2", cards, AccessMethod.ALL_FILES)))
        val ps2Catalog = object : EmulatorCatalog { override suspend fun profiles() = listOf(armsx2) }
        SaveScanner(index, ps2Catalog, listOf(fs), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), { "id-${++n}" }, ScanLimits()).scan()

        val save = index.units.values.single().card!!.saves.single()
        assertEquals("SLUS-20685", save.gameCode)
        assertEquals("Ape Escape 2", save.title) // not the save label "AE2 File"
    }

    @Test
    fun `a disc name shared through the cloud stays when the card is read again`() = runTest {
        val armsx2 = EmulatorProfile("armsx2", "ARMSX2", listOf("com.armsx2"), listOf(ConsoleId.PS2), emptyList())
        val cards = SaveCandidate("Android/data/com.armsx2/files/memcards", StorageRoot.APP_SPECIFIC_EXTERNAL, SaveKind.MEMORY_CARD, extensions = listOf("ps2"))
        val path = "Android/data/com.armsx2/files/memcards/Mcd001.ps2"
        fs.addFile(path, ua.jenchen.saveshelf.data.saves.identify.ps2Card(title = "AE2 File"), lastModified = 1)
        val index = FakeIndex(mutableListOf(SaveSource(9, "armsx2", cards, AccessMethod.ALL_FILES)))
        val ps2Catalog = object : EmulatorCatalog { override suspend fun profiles() = listOf(armsx2) }
        fun scanner() = SaveScanner(index, ps2Catalog, listOf(fs), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), { "id-${++n}" }, ScanLimits())
        scanner().scan()
        assertEquals("AE2 File", index.units.values.single().card!!.saves.single().title) // no disc here

        // Sync took "Ape Escape 2" from another device; then the game saved again (the card changed).
        val unit = index.units.values.single()
        index.units[unit.saveId] = unit.copy(card = unit.card!!.copy(saves = unit.card!!.saves.map { it.copy(title = "Ape Escape 2", titleFromDisc = true) }))
        fs.addFile(path, ua.jenchen.saveshelf.data.saves.identify.ps2Card(ecc = true, title = "AE2 File"), lastModified = 2)
        scanner().scan()

        assertEquals("Ape Escape 2", index.units.values.single().card!!.saves.single().title)
        assertEquals("Ape Escape 2", index.games.getValue("ps2:SLUS-20685").title)
    }
}
