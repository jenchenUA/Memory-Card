package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
}
