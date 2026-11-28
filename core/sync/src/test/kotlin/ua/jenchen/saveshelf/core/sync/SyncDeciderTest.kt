package ua.jenchen.saveshelf.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncDeciderTest {

    private var t = 0L
    private fun v(id: String, hash: String, vararg parents: String) =
        VersionMeta(id, "save", parents.toList(), hash, "blob-$hash", 1, "dev", ++t)

    private val v1 = v("v1", "A")
    private val v2 = v("v2", "B", "v1")
    private val base1 = SyncBase("v1", "A")

    @Test
    fun `local equals remote head - in sync`() {
        assertEquals(SyncAction.InSync(v2), SyncDecider.decide("B", base1, listOf(v1, v2)))
    }

    @Test
    fun `local changed, remote is base - upload as child of base`() {
        assertEquals(SyncAction.Upload(listOf(v1)), SyncDecider.decide("X", base1, listOf(v1)))
    }

    @Test
    fun `local is base, remote moved on - download head`() {
        assertEquals(SyncAction.Download(v2), SyncDecider.decide("A", base1, listOf(v1, v2)))
    }

    @Test
    fun `both changed - conflict, never silent`() {
        val a = SyncDecider.decide("X", base1, listOf(v1, v2))
        assertEquals(SyncAction.Conflict(listOf(v2), ConflictReason.BOTH_CHANGED), a)
    }

    @Test
    fun `two heads in the cloud - conflict even if local matches one of them`() {
        val v3 = v("v3", "C", "v1")
        val a = SyncDecider.decide("B", SyncBase("v2", "B"), listOf(v1, v2, v3))
        assertEquals(SyncAction.Conflict(listOf(v2, v3), ConflictReason.DIVERGED_CLOUD), a)
    }

    @Test
    fun `new device - download the only head`() {
        assertEquals(SyncAction.Download(v2), SyncDecider.decide(null, null, listOf(v1, v2)))
    }

    @Test
    fun `local only - first upload has no parents`() {
        assertEquals(SyncAction.Upload(emptyList()), SyncDecider.decide("A", null, emptyList()))
    }

    @Test
    fun `synced file disappeared locally - ask, never delete the cloud`() {
        assertEquals(SyncAction.LocalMissing(v2), SyncDecider.decide(null, base1, listOf(v1, v2)))
    }

    @Test
    fun `first sync with different content already in the cloud - conflict`() {
        val a = SyncDecider.decide("X", null, listOf(v1))
        assertEquals(SyncAction.Conflict(listOf(v1), ConflictReason.UNRELATED_HISTORY), a)
    }

    @Test
    fun `first sync with the same content already in the cloud - in sync`() {
        assertEquals(SyncAction.InSync(v1), SyncDecider.decide("A", null, listOf(v1)))
    }

    @Test
    fun `base unknown to the cloud is treated as no base`() {
        val a = SyncDecider.decide("X", SyncBase("gone", "Z"), listOf(v1))
        assertEquals(SyncAction.Conflict(listOf(v1), ConflictReason.UNRELATED_HISTORY), a)
    }

    @Test
    fun `nothing anywhere`() {
        assertEquals(SyncAction.Nothing, SyncDecider.decide(null, null, emptyList()))
    }

    @Test
    fun `resolution version with two parents leaves a single head`() {
        val v3 = v("v3", "C", "v1")
        val merged = v("v4", "B", "v2", "v3")
        val graph = VersionGraph(listOf(v1, v2, v3, merged))
        assertEquals(listOf(merged), graph.heads)
        assertTrue(graph.isAncestor("v1", "v4"))
        assertTrue(graph.isAncestor("v3", "v4"))
        assertFalse(graph.isAncestor("v4", "v1"))
        assertEquals(SyncAction.InSync(merged), SyncDecider.decide("B", SyncBase("v2", "B"), graph.heads + listOf(v1, v2, v3)))
    }
}
