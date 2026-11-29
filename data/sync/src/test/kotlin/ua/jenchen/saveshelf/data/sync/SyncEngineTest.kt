package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.Game
import org.junit.Test
import ua.jenchen.saveshelf.core.model.SyncStatus
import ua.jenchen.saveshelf.core.sync.VersionGraph
import ua.jenchen.saveshelf.core.testing.FakeCloudProvider

class SyncEngineTest {
    private val cloud = FakeCloudProvider()
    private val clock = TestClock()
    private val a = Device("A", cloud, clock)
    private val b = Device("B", cloud, clock)

    private val srm = "RetroArch/saves/Metroid.srm"

    @Test
    fun `push then pull brings a save to a new device`() = runTest {
        a.write(srm, "a1")
        assertEquals(1, a.push().count(Outcome.UPLOADED))

        val report = b.pull()
        assertEquals(1, report.count(Outcome.DOWNLOADED))
        assertEquals("a1", b.read(srm))
        assertEquals(SyncStatus.SYNCED, b.index.units.values.single().status)
        assertTrue(b.backups.all.isEmpty()) // nothing local was overwritten
    }

    @Test
    fun `a change made on one device reaches the other, with a backup of the old local copy`() = runTest {
        a.write(srm, "a1"); a.push(); b.pull()
        b.write(srm, "b2"); b.push()

        assertEquals(1, a.pull().count(Outcome.DOWNLOADED))
        assertEquals("b2", a.read(srm))
        assertEquals(listOf("a1"), a.backups.all.map { it.second.bytes.toString(Charsets.UTF_8) })
    }

    @Test
    fun `the same save scanned on both devices first shares one cloud history`() = runTest {
        a.write(srm, "same"); b.write(srm, "same")
        a.push()
        val report = b.push()
        assertEquals(1, report.count(Outcome.MARKED_SYNCED))
        assertEquals(1, cloud.saves().size)
        assertEquals(a.index.units.keys, b.index.units.keys)
    }

    @Test
    fun `both devices changed the save - conflict is reported and nothing is overwritten`() = runTest {
        a.write(srm, "a1"); a.push(); b.pull()
        a.write(srm, "a2"); a.push()
        b.write(srm, "b2")

        assertEquals(1, b.pull().count(Outcome.SKIPPED_CONFLICT))
        assertEquals(1, b.push().count(Outcome.SKIPPED_CONFLICT))
        assertEquals("b2", b.read(srm))
        assertEquals(SyncStatus.CONFLICT, b.index.units.values.single().status)
    }

    @Test
    fun `keep local resolves the conflict with a single head`() = runTest {
        a.write(srm, "a1"); a.push(); b.pull()
        a.write(srm, "a2"); a.push()
        b.write(srm, "b2"); b.scan()

        val saveId = b.index.units.keys.single()
        assertEquals(Outcome.RESOLVED, b.engine.resolve(saveId, ConflictChoice.KeepLocal).outcome)
        val versions = cloud.saves().single().versions
        assertEquals(1, VersionGraph(versions).heads.size)

        a.pull()
        assertEquals("b2", a.read(srm))
    }

    @Test
    fun `keep cloud applies the cloud version and backs up the local one`() = runTest {
        a.write(srm, "a1"); a.push(); b.pull()
        a.write(srm, "a2"); a.push()
        b.write(srm, "b2"); b.scan()

        val saveId = b.index.units.keys.single()
        val head = VersionGraph(cloud.saves().single().versions).heads.single()
        assertEquals(Outcome.RESOLVED, b.engine.resolve(saveId, ConflictChoice.KeepCloud(head.versionId)).outcome)
        assertEquals("a2", b.read(srm))
        assertTrue(b.backups.all.any { it.second.bytes.toString(Charsets.UTF_8) == "b2" })
        assertEquals(SyncStatus.SYNCED, b.index.units.values.single().status)
    }

    @Test
    fun `corrupted download never replaces the local file`() = runTest {
        a.write(srm, "a1"); a.push(); b.pull()
        cloud.corruptNextUpload = true
        a.write(srm, "a2"); a.push()

        val report = b.pull()
        assertEquals(1, report.count(Outcome.FAILED))
        assertEquals("a1", b.read(srm))
    }

    @Test
    fun `a melonDS save goes into WatermelonDS on another device and back, as one save`() = runTest {
        val wm = "Android/data/me.magnum.melondualds/files/saves"
        a.fs.addDir("Games/NDS")
        a.index.sources += ua.jenchen.saveshelf.core.model.SaveSource(
            3, "melonds", ua.jenchen.saveshelf.core.model.SaveCandidate("Games/NDS", kind = ua.jenchen.saveshelf.core.model.SaveKind.BATTERY),
            ua.jenchen.saveshelf.core.model.AccessMethod.ALL_FILES,
        )
        b.fs.addDir(wm)
        b.index.sources += ua.jenchen.saveshelf.core.model.SaveSource(
            3, "watermelonds",
            ua.jenchen.saveshelf.core.model.SaveCandidate(wm, ua.jenchen.saveshelf.core.model.StorageRoot.APP_SPECIFIC_EXTERNAL, ua.jenchen.saveshelf.core.model.SaveKind.BATTERY),
            ua.jenchen.saveshelf.core.model.AccessMethod.ALL_FILES,
        )
        a.write("Games/NDS/Chrono Trigger.sav", "c1"); a.push()

        assertEquals(1, b.pull().count(Outcome.DOWNLOADED))
        assertEquals("c1", b.read("$wm/Chrono Trigger.sav"))
        assertEquals("watermelonds", b.index.units.values.single { it.relativePath == "Chrono Trigger.sav" }.emulatorId)

        b.write("$wm/Chrono Trigger.sav", "c2"); b.push()
        a.pull()
        assertEquals("c2", a.read("Games/NDS/Chrono Trigger.sav"))
        assertEquals(1, cloud.saves().size)
    }

    @Test
    fun `two cloud saves with one file name never overwrite each other on a device with one folder`() = runTest {
        val wm = "Android/data/me.magnum.melondualds/files/saves"
        val nds = ua.jenchen.saveshelf.core.model.SaveCandidate("Games/NDS", kind = ua.jenchen.saveshelf.core.model.SaveKind.BATTERY)
        a.fs.addDir("Games/NDS").addDir(wm)
        a.index.sources += ua.jenchen.saveshelf.core.model.SaveSource(3, "melonds", nds, ua.jenchen.saveshelf.core.model.AccessMethod.ALL_FILES)
        a.index.sources += ua.jenchen.saveshelf.core.model.SaveSource(
            4, "watermelonds",
            ua.jenchen.saveshelf.core.model.SaveCandidate(wm, ua.jenchen.saveshelf.core.model.StorageRoot.APP_SPECIFIC_EXTERNAL, ua.jenchen.saveshelf.core.model.SaveKind.BATTERY),
            ua.jenchen.saveshelf.core.model.AccessMethod.ALL_FILES,
        )
        // Device A has the game in both emulators: two cloud saves, one file name (the WatermelonDS one empty).
        a.write("$wm/Spirit Tracks.sav", "")
        a.write("Games/NDS/Spirit Tracks.sav", "real save")
        a.push()
        assertEquals(2, cloud.saves().size)

        b.fs.addDir("Games/NDS")
        b.index.sources += ua.jenchen.saveshelf.core.model.SaveSource(3, "melonds", nds, ua.jenchen.saveshelf.core.model.AccessMethod.ALL_FILES)
        val report = b.pull()

        assertEquals("real save", b.read("Games/NDS/Spirit Tracks.sav")) // melonDS's own save, never the empty one
        assertEquals(1, report.count(Outcome.DOWNLOADED))
        // The empty copy of the same file was merged into the real one, so nothing else wants that name.
        assertEquals(1, cloud.saves().count { !it.meta.tombstone })
        b.pull()
        assertEquals("real save", b.read("Games/NDS/Spirit Tracks.sav"))
    }

    @Test
    fun `a new save joins its own emulator's cloud save before a family member's`() = runTest {
        val wm = "Android/data/me.magnum.melondualds/files/saves"
        val nds = ua.jenchen.saveshelf.core.model.SaveCandidate("Games/NDS", kind = ua.jenchen.saveshelf.core.model.SaveKind.BATTERY)
        val wmCandidate = ua.jenchen.saveshelf.core.model.SaveCandidate(wm, ua.jenchen.saveshelf.core.model.StorageRoot.APP_SPECIFIC_EXTERNAL, ua.jenchen.saveshelf.core.model.SaveKind.BATTERY)
        a.fs.addDir(wm).addDir("Games/NDS")
        a.index.sources += ua.jenchen.saveshelf.core.model.SaveSource(3, "watermelonds", wmCandidate, ua.jenchen.saveshelf.core.model.AccessMethod.ALL_FILES)
        a.index.sources += ua.jenchen.saveshelf.core.model.SaveSource(4, "melonds", nds, ua.jenchen.saveshelf.core.model.AccessMethod.ALL_FILES)
        a.write("$wm/Chrono.sav", "watermelon"); a.write("Games/NDS/Chrono.sav", "melon"); a.push()
        val melonId = a.index.units.values.single { it.emulatorId == "melonds" }.saveId

        b.fs.addDir("Games/NDS")
        b.index.sources += ua.jenchen.saveshelf.core.model.SaveSource(4, "melonds", nds, ua.jenchen.saveshelf.core.model.AccessMethod.ALL_FILES)
        b.write("Games/NDS/Chrono.sav", "melon")
        b.push()

        assertEquals(melonId, b.index.units.values.single { it.relativePath == "Chrono.sav" }.saveId)
        assertEquals(2, cloud.saves().size)
    }

    @Test
    fun `a real name learned later reaches the cloud and replaces a bare id on other devices`() = runTest {
        a.write(srm, "a1"); a.push()
        val key = a.index.units.values.single().gameKey
        // Both devices first know the game only by its id (as with a 3DS save before its ROM was found).
        a.index.games[key] = a.index.games.getValue(key).copy(title = key.substringAfter(':'))
        b.pull()
        b.index.games[key] = b.index.games.getValue(key).copy(title = key.substringAfter(':'))
        cloud.putMeta(cloud.saves().single().meta.copy(title = key.substringAfter(':')))

        a.index.games[key] = a.index.games.getValue(key).copy(title = "Metroid Fusion") // A found the ROM
        a.push()
        assertEquals("Metroid Fusion", cloud.saves().single().meta.title)
        b.pull()
        assertEquals("Metroid Fusion", b.index.games.getValue(key).title)

        // A different good name elsewhere is never pushed over it.
        b.index.games[key] = b.index.games.getValue(key).copy(title = "Metroid: Fusion")
        b.push()
        assertEquals("Metroid Fusion", cloud.saves().single().meta.title)
    }

    @Test
    fun `memory card games take disc names shared by a device that has the discs`() = runTest {
        a.write(srm, "card"); a.push()
        b.pull()
        val saveId = a.index.units.values.single().saveId
        fun card(title: String, fromDisc: Boolean) = ua.jenchen.saveshelf.core.model.CardContents(
            formatted = true,
            saves = listOf(ua.jenchen.saveshelf.core.model.CardSave("BASLUS-20622File", title, "SLUS-20622", titleFromDisc = fromDisc)),
        )
        val key = "ps2:SLUS-20622"
        // A has the disc; B knows the game only by the save's own label.
        a.index.units[saveId] = a.index.units.getValue(saveId).copy(card = card("Silent Hill 3", fromDisc = true))
        b.index.units[saveId] = b.index.units.getValue(saveId).copy(card = card("SILENT HILL 3 File", fromDisc = false))
        b.index.games[key] = Game(key, ConsoleId.PS2, "SILENT HILL 3 File", titleId = "SLUS-20622")

        a.push()
        assertEquals(mapOf("SLUS-20622" to "Silent Hill 3"), cloud.saves().single().meta.gameTitles)
        b.pull()
        val save = b.index.units.getValue(saveId).card!!.saves.single()
        assertEquals("Silent Hill 3", save.title)
        assertTrue(save.titleFromDisc)
        assertEquals("Silent Hill 3", b.index.games.getValue(key).title)

        // A label never goes up, and a name already in the cloud is not replaced.
        b.index.units[saveId] = b.index.units.getValue(saveId).copy(card = card("Silent Hill 3 (USA) (En,Ja)", fromDisc = true))
        b.push()
        assertEquals(mapOf("SLUS-20622" to "Silent Hill 3"), cloud.saves().single().meta.gameTitles)
    }

    @Test
    fun `two cloud copies of one file from one family are merged and every device follows the kept one`() = runTest {
        val wm = "Android/data/me.magnum.melondualds/files/saves"
        val nds = ua.jenchen.saveshelf.core.model.SaveCandidate("Games/NDS", kind = ua.jenchen.saveshelf.core.model.SaveKind.BATTERY)
        val wmCandidate = ua.jenchen.saveshelf.core.model.SaveCandidate(wm, ua.jenchen.saveshelf.core.model.StorageRoot.APP_SPECIFIC_EXTERNAL, ua.jenchen.saveshelf.core.model.SaveKind.BATTERY)
        // B syncs melonDS first; A then uploads the same game from WatermelonDS as well (the duplicate).
        b.fs.addDir("Games/NDS")
        b.index.sources += ua.jenchen.saveshelf.core.model.SaveSource(4, "melonds", nds, ua.jenchen.saveshelf.core.model.AccessMethod.ALL_FILES)
        b.write("Games/NDS/Spirit.sav", "melon", modified = 1_000); b.push()
        a.fs.addDir(wm)
        a.index.sources += ua.jenchen.saveshelf.core.model.SaveSource(3, "watermelonds", wmCandidate, ua.jenchen.saveshelf.core.model.AccessMethod.ALL_FILES)
        a.write("$wm/Spirit.sav", "water", modified = 2_000) // newer
        a.index.units.clear()
        cloud.putMeta(cloud.saves().single().meta.copy(matchKey = "old")) // A can't join it: simulate the old duplicate upload
        a.push()
        cloud.saves().forEach { cloud.putMeta(it.meta.copy(matchKey = ua.jenchen.saveshelf.core.sync.matchKey(it.meta.emulatorId, it.meta.gameKey, it.meta.kind, it.meta.slotLabel))) }
        assertEquals(2, cloud.saves().count { !it.meta.tombstone })

        a.pull() // any device's next sync merges them
        val live = cloud.saves().filter { !it.meta.tombstone }
        assertEquals(1, live.size)
        val retired = cloud.saves().single { it.meta.tombstone }
        assertEquals(live.single().meta.saveId, retired.meta.mergedInto)

        b.push(); b.pull(); a.push(); a.pull() // B follows to the kept save; the newer copy wins
        assertEquals(live.single().meta.saveId, b.index.units.values.single { it.relativePath == "Spirit.sav" }.saveId)
        assertEquals(b.read("Games/NDS/Spirit.sav"), a.read("$wm/Spirit.sav"))
        assertEquals(1, cloud.saves().count { !it.meta.tombstone })
    }

    @Test
    fun `a unit follows a merge even when a switched-off folder's row holds the kept id`() = runTest {
        val wm = "Android/data/me.magnum.melondualds/files/saves"
        val nds = ua.jenchen.saveshelf.core.model.SaveCandidate("Games/NDS", kind = ua.jenchen.saveshelf.core.model.SaveKind.BATTERY)
        val wmCandidate = ua.jenchen.saveshelf.core.model.SaveCandidate(wm, ua.jenchen.saveshelf.core.model.StorageRoot.APP_SPECIFIC_EXTERNAL, ua.jenchen.saveshelf.core.model.SaveKind.BATTERY)
        a.fs.addDir("Games/NDS").addDir(wm)
        val melon = ua.jenchen.saveshelf.core.model.SaveSource(4, "melonds", nds, ua.jenchen.saveshelf.core.model.AccessMethod.ALL_FILES)
        a.index.sources += melon
        a.write("Games/NDS/Spirit.sav", "real", modified = 1_000); a.push()
        val keep = cloud.saves().single().meta
        // WatermelonDS uploaded an empty copy of the same file earlier (simulated), then melonDS was switched off.
        a.index.sources += ua.jenchen.saveshelf.core.model.SaveSource(3, "watermelonds", wmCandidate, ua.jenchen.saveshelf.core.model.AccessMethod.ALL_FILES)
        cloud.putMeta(keep.copy(matchKey = "old")); a.write("$wm/Spirit.sav", "", modified = 2_000); a.push()
        cloud.putMeta(keep)
        a.index.sources.replaceAll { if (it.id == 4L) it.copy(enabled = false) else it }

        a.push(); a.pull()

        val unit = a.index.units.values.single { it.sourceId == 3L }
        assertEquals(keep.saveId, unit.saveId)
        assertEquals("real", a.read("$wm/Spirit.sav")) // the real save, never the empty copy
    }

    @Test
    fun `the quick check sees another device's new version, not its own uploads or what it already has`() = runTest {
        a.write(srm, "a1"); a.push()
        b.pull()
        val (first, t1) = b.engine.cloudNews(null)
        assertTrue(first) // no token yet: sync once to start

        val (quiet, t2) = b.engine.cloudNews(t1)
        assertEquals(false, quiet)

        b.write(srm, "b2"); b.push() // B's own upload
        val (own, t3) = b.engine.cloudNews(t2)
        assertEquals(false, own)

        a.pull(); a.write(srm, "a3"); a.push() // A uploads something new
        val (news, t4) = b.engine.cloudNews(t3)
        assertTrue(news)

        b.pull() // B takes it; the same change is no longer news
        assertEquals(false, b.engine.cloudNews(t3).first)
        assertEquals(false, b.engine.cloudNews(t4).first)
    }

    @Test
    fun `folder saves sync as a whole`() = runTest {
        a.write("PSP/SAVEDATA/ULUS10041DATA00/DATA.BIN", "d1")
        a.write("PSP/SAVEDATA/ULUS10041DATA00/ICON0.PNG", "i1")
        a.push()
        b.pull()
        assertEquals("d1", b.read("PSP/SAVEDATA/ULUS10041DATA00/DATA.BIN"))
        assertEquals("i1", b.read("PSP/SAVEDATA/ULUS10041DATA00/ICON0.PNG"))

        b.write("PSP/SAVEDATA/ULUS10041DATA00/DATA.BIN", "d2"); b.push()
        a.pull()
        assertEquals("d2", a.read("PSP/SAVEDATA/ULUS10041DATA00/DATA.BIN"))
    }

    @Test
    fun `a synced file deleted locally is never deleted from the cloud`() = runTest {
        a.write(srm, "a1"); a.push()
        a.fs.remove(srm)
        a.push(); a.pull()
        assertNull(a.read(srm))
        assertEquals(1, cloud.saves().single().versions.size)
    }

    @Test
    fun `nested file in a core folder lands in the same folder on the other device`() = runTest {
        a.write("RetroArch/saves/mGBA/Mother 3.srm", "m")
        a.push(); b.pull()
        assertEquals("m", b.read("RetroArch/saves/mGBA/Mother 3.srm"))
    }

    @Test
    fun `one shared stability window - a file written meanwhile is skipped, others go`() = runTest {
        a.write(srm, "a1"); a.write("RetroArch/saves/Zelda.srm", "z1")
        a.scan()
        val push = async { a.engine.push() }
        advanceTimeBy(5_000)
        a.fs.addFile(srm, "a1-still-writing", lastModified = 99)
        val report = push.await()
        assertEquals(1, report.count(Outcome.UPLOADED))
        assertEquals(1, report.count(Outcome.SKIPPED_BUSY))
        assertEquals(10_000L, currentTime) // one window for the whole batch, not one per save
    }

    @Test
    fun `a conflict where this device has the newer save is settled by Upload`() = runTest {
        a.write(srm, "a1", modified = 100); a.push(); b.pull()
        b.write(srm, "b2", modified = 1_000); b.push()
        a.write(srm, "a2", modified = 2_000)

        val r = a.push().results.single()
        assertEquals(Outcome.RESOLVED, r.outcome)
        assertEquals(RESOLVED_BY_DATE, r.message)
        b.pull()
        assertEquals("a2", b.read(srm))
    }

    @Test
    fun `a conflict where the cloud has the newer save waits for Download, which takes it with a backup`() = runTest {
        a.write(srm, "a1", modified = 100); a.push(); b.pull()
        a.write(srm, "a2", modified = 3_000); a.push()
        b.write(srm, "b2", modified = 1_000)

        assertEquals(Outcome.SKIPPED_CONFLICT, b.push().results.single().outcome) // Upload never takes the cloud side
        assertEquals("b2", b.read(srm))
        assertEquals(Outcome.RESOLVED, b.pull().results.single().outcome)
        assertEquals("a2", b.read(srm))
        assertTrue(b.backups.all.any { it.second.bytes.toString(Charsets.UTF_8) == "b2" })
    }

    @Test
    fun `equal or unknown dates leave the conflict to the user`() = runTest {
        a.write(srm, "a1", modified = 100); a.push(); b.pull()
        a.write(srm, "a2", modified = 500); a.push()
        b.write(srm, "b2", modified = 500)
        assertEquals(Outcome.SKIPPED_CONFLICT, b.pull().results.single().outcome)
        assertEquals(Outcome.SKIPPED_CONFLICT, b.push().results.single().outcome)
    }
}
