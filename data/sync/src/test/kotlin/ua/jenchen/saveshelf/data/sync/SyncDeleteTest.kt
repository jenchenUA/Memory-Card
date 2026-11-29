package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.jenchen.saveshelf.core.model.SyncStatus
import ua.jenchen.saveshelf.core.testing.FakeCloudProvider

class SyncDeleteTest {
    private val cloud = FakeCloudProvider()
    private val clock = TestClock()
    private val a = Device("A", cloud, clock)
    private val b = Device("B", cloud, clock)
    private val srm = "RetroArch/saves/Metroid.srm"

    private suspend fun syncedOnBoth(): String {
        a.write(srm, "a1"); a.push(); b.pull()
        return a.index.units.keys.single()
    }

    @Test
    fun `delete from this device backs up, removes the file, and Pull does not bring it back`() = runTest {
        val id = syncedOnBoth()
        val deletion = a.engine.delete(id, DeleteMode.DEVICE)

        assertNull(a.read(srm))
        assertEquals("a1", a.backups.read(deletion.backup!!).bytes.toString(Charsets.UTF_8))
        assertEquals(0, a.pull().count(Outcome.DOWNLOADED))
        assertNull(a.read(srm))
        assertEquals(1, a.engine.hiddenCount())
        assertEquals("a1", b.read(srm)) // other devices keep theirs
        assertEquals(1, cloud.saves().count { !it.meta.tombstone })
    }

    @Test
    fun `hidden saves come back after unhiding`() = runTest {
        val id = syncedOnBoth()
        a.engine.delete(id, DeleteMode.DEVICE)
        a.engine.unhideAll()
        assertEquals(1, a.pull().count(Outcome.DOWNLOADED))
        assertEquals("a1", a.read(srm))
    }

    @Test
    fun `delete from the cloud keeps local files and stops syncing on every device`() = runTest {
        val id = syncedOnBoth()
        a.engine.delete(id, DeleteMode.CLOUD)
        a.write(srm, "a2"); b.write(srm, "b2")

        assertEquals(0, a.push().count(Outcome.UPLOADED))
        assertEquals(0, b.push().count(Outcome.UPLOADED))
        assertEquals(0, b.pull().count(Outcome.DOWNLOADED))
        assertEquals("b2", b.read(srm))
        assertEquals(SyncStatus.UNSYNCED, a.index.units.getValue(id).status)
        assertEquals(SyncStatus.UNSYNCED, b.index.units.getValue(id).status)
        assertTrue(cloud.saves().single().meta.tombstone)
    }

    @Test
    fun `a save gone from the cloud entirely is not re-uploaded by itself`() = runTest {
        val id = syncedOnBoth()
        cloud.forget(id) // e.g. the janitor removed it, or Drive was wiped
        assertEquals(0, b.push().count(Outcome.UPLOADED))
        assertEquals(SyncStatus.UNSYNCED, b.index.units.getValue(id).status)
    }

    @Test
    fun `resuming sync lifts the tombstone`() = runTest {
        val id = syncedOnBoth()
        a.engine.delete(id, DeleteMode.CLOUD)
        a.engine.resumeSync(id)
        a.write(srm, "a2")
        assertEquals(1, a.push().count(Outcome.UPLOADED))
        b.pull()
        assertEquals("a2", b.read(srm))
    }

    @Test
    fun `delete everywhere removes unchanged copies on other devices at Pull, with a backup`() = runTest {
        val id = syncedOnBoth()
        a.engine.delete(id, DeleteMode.EVERYWHERE)
        assertNull(a.read(srm))

        assertEquals(1, b.pull().count(Outcome.DELETED))
        assertNull(b.read(srm))
        assertTrue(b.backups.all.any { it.second.bytes.toString(Charsets.UTF_8) == "a1" })
        assertTrue(b.index.units.isEmpty())
    }

    @Test
    fun `delete everywhere keeps a copy that was changed since the last sync`() = runTest {
        val id = syncedOnBoth()
        b.write(srm, "b2")
        a.engine.delete(id, DeleteMode.EVERYWHERE)

        assertEquals(0, b.pull().count(Outcome.DELETED))
        assertEquals("b2", b.read(srm))
        assertEquals(SyncStatus.UNSYNCED, b.index.units.getValue(id).status)
    }

    @Test
    fun `undo puts the file and the cloud copy back`() = runTest {
        val id = syncedOnBoth()
        val deletion = a.engine.delete(id, DeleteMode.EVERYWHERE)
        a.engine.undo(deletion)

        assertEquals("a1", a.read(srm))
        assertTrue(cloud.saves().none { it.meta.tombstone })
        a.scan()
        assertEquals(SyncStatus.SYNCED, a.engine.plan().single().status)
        assertEquals(0, b.pull().count(Outcome.DELETED))
        assertEquals("a1", b.read(srm))
    }

    @Test
    fun `playing again after deleting from this device links back to the cloud history`() = runTest {
        val id = syncedOnBoth()
        a.engine.delete(id, DeleteMode.DEVICE)
        a.write(srm, "a1")
        a.push()
        assertEquals(setOf(id), a.index.units.keys)
        assertEquals(0, a.engine.hiddenCount())
    }

    @Test
    fun `deleting a never-synced save from this device hides nothing`() = runTest {
        a.write(srm, "local"); a.scan()
        a.engine.delete(a.index.units.keys.single(), DeleteMode.DEVICE)
        assertNull(a.read(srm))
        assertEquals(0, a.engine.hiddenCount())
    }

    private fun blank(d: Device, path: String) {
        val u = d.index.units.values.single { it.relativePath == path }
        d.index.units[u.saveId] = u.copy(card = ua.jenchen.saveshelf.core.model.CardContents(formatted = false))
    }

    @Test
    fun `an unformatted card is never uploaded`() = runTest {
        a.write(card, "blank"); a.scan(); blank(a, "Mcd002.srm")
        assertEquals(0, a.engine.push().count(Outcome.UPLOADED))
        assertTrue(cloud.saves().isEmpty())
    }

    @Test
    fun `a real card in the cloud replaces an unformatted one on Download`() = runTest {
        b.write(card, "games"); b.push()
        a.write(card, "blank"); a.scan(); blank(a, "Mcd002.srm")
        assertEquals(1, a.engine.pull().count(Outcome.DOWNLOADED))
        assertEquals("games", a.read(card))
        assertTrue(a.backups.all.any { it.second.bytes.toString(Charsets.UTF_8) == "blank" })
    }

    private val card = "RetroArch/saves/Mcd002.srm"
}
