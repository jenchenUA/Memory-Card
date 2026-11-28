package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ua.jenchen.saveshelf.data.saves.hash.ContentHasher
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class BackupStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 1_000_000L
    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant(): Instant = Instant.ofEpochMilli(now)
    }
    private var policy = BackupPolicy(keepCount = 3, maxAgeDays = 1)
    private val day = 24L * 60 * 60 * 1000
    private fun store() = FileBackupStore(tmp.root, clock, Dispatchers.Unconfined) { policy }
    private fun packed(s: String) = PackedSave(s.toByteArray(), ContentHasher.sha256(s.toByteArray()), isFolder = false)

    @Test
    fun `backup round trip, newest first`() = runTest {
        val store = store()
        store.backup("s1", packed("a")); now += 1
        store.backup("s1", packed("b"))
        val list = store.list("s1")
        assertEquals(listOf(packed("b").contentHash, packed("a").contentHash), list.map { it.contentHash })
        assertArrayEquals("a".toByteArray(), store.read(list[1]).bytes)
    }

    @Test
    fun `same content as the newest backup is not stored twice`() = runTest {
        val store = store()
        store.backup("s1", packed("a")); now += 1
        store.backup("s1", packed("a"))
        assertEquals(1, store.list("s1").size)
    }

    @Test
    fun `keeps only the newest N and drops old ones but never the newest`() = runTest {
        val store = store()
        listOf("a", "b", "c", "d").forEach { store.backup("s1", packed(it)); now += 1 }
        assertEquals(listOf("d", "c", "b").map { packed(it).contentHash }, store.list("s1").map { it.contentHash })

        now += 2 * day
        store.backup("s2", packed("only"))
        now += 2 * day
        store.backup("s1", packed("e"))
        assertEquals(listOf(packed("e").contentHash), store.list("s1").map { it.contentHash })
        assertEquals(1, store.list("s2").size)
    }

    @Test
    fun `a stricter policy applies to every save at once`() = runTest {
        val store = store()
        listOf("a", "b", "c").forEach { store.backup("s1", packed(it)); now += 1 }
        listOf("x", "y").forEach { store.backup("s2", packed(it)); now += 1 }
        assertEquals(5, store.usage().count)

        policy = BackupPolicy(keepCount = 1, maxAgeDays = 30)
        store.pruneAll()
        assertEquals(listOf(packed("c").contentHash), store.list("s1").map { it.contentHash })
        assertEquals(listOf(packed("y").contentHash), store.list("s2").map { it.contentHash })
        assertEquals(2, store.usage().count)
    }
}
