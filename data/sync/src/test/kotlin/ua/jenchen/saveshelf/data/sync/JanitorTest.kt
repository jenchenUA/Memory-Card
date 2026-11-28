package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.sync.RemoteSave
import ua.jenchen.saveshelf.core.sync.SaveMeta
import ua.jenchen.saveshelf.core.sync.VersionMeta
import ua.jenchen.saveshelf.core.testing.FakeCloudProvider
import ua.jenchen.saveshelf.data.sync.Janitor.Companion.DAY

class JanitorTest {
    private val now = 1_000 * DAY
    private val clock = TestClock(now)
    private val janitor = Janitor(FakeCloudProvider(), clock, keepVersions = 2)

    private fun meta(id: String, tombstone: Boolean = false, deletedAt: Long? = null) =
        SaveMeta(id, "k", "retroarch", "gba:x", SaveKind.BATTERY, tombstone = tombstone, deletedAt = deletedAt)

    /** A straight chain v1 → v2 → … with the given ages in days. */
    private fun chain(id: String, vararg ageDays: Int): List<VersionMeta> =
        ageDays.mapIndexed { i, age -> VersionMeta("$id-v${i + 1}", id, if (i == 0) emptyList() else listOf("$id-v$i"), "h$i", "b$i", 1, "d", now - age * DAY) }

    @Test
    fun `tombstones go only after 30 days`() {
        val plan = janitor.plan(
            listOf(
                RemoteSave(meta("old", tombstone = true, deletedAt = now - 31 * DAY), emptyList()),
                RemoteSave(meta("fresh", tombstone = true, deletedAt = now - 2 * DAY), emptyList()),
                RemoteSave(meta("live"), emptyList()),
            ),
            now,
        )
        assertEquals(listOf("old"), plan.saves)
    }

    @Test
    fun `old versions go, but the newest, the young and the heads stay`() {
        val versions = chain("s", 400, 300, 200, 100, 5) // v1..v5, v5 is the head
        val plan = janitor.plan(listOf(RemoteSave(meta("s"), versions)), now)
        // newest two (v5, v4) stay; v1–v3 are older than 90 days
        assertEquals(listOf("s-v3", "s-v2", "s-v1"), plan.versions.map { it.second })
    }

    @Test
    fun `a diverged head is never removed however old`() {
        val versions = chain("s", 400, 300, 200) + VersionMeta("s-side", "s", listOf("s-v1"), "x", "x", 1, "d", now - 350 * DAY)
        val plan = janitor.plan(listOf(RemoteSave(meta("s"), versions)), now)
        assertTrue("s-side" !in plan.versions.map { it.second })
    }

    @Test
    fun `run deletes from the cloud`() = runTest {
        val cloud = FakeCloudProvider()
        cloud.putMeta(meta("gone", tombstone = true, deletedAt = now - 40 * DAY))
        cloud.putMeta(meta("kept"))
        val result = Janitor(cloud, clock).run()
        assertEquals(1, result.savesRemoved)
        assertEquals(listOf("kept"), cloud.saves().map { it.meta.saveId })
    }
}
