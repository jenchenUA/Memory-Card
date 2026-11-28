package ua.jenchen.saveshelf.data.cloud

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.sync.SaveMeta
import ua.jenchen.saveshelf.core.sync.VersionMeta
import java.io.ByteArrayInputStream
import java.security.MessageDigest

class DriveCloudProviderTest {
    private val drive = FakeDrive()
    private val tokens = object : DriveTokenProvider {
        var current = "token-1"
        var invalidated = 0
        override suspend fun token() = current
        override suspend fun invalidate(token: String) { invalidated++; current = "token-2" }
    }
    private val provider = DriveCloudProvider(drive, tokens, baseUrl = "https://drive.test")

    private fun meta(id: String) = SaveMeta(id, "retroarch|gba:metroid|BATTERY|", "retroarch", "gba:metroid", SaveKind.BATTERY, title = "Metroid", relativePath = "mGBA/Metroid.srm")
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun version(save: String, id: String, bytes: ByteArray, vararg parents: String) =
        VersionMeta(id, save, parents.toList(), "content-$id", sha(bytes), bytes.size.toLong(), "6f1c2a9e-3b7d-4e8f-9a0b-1c2d3e4f5a6b", 1_700_000_000_000)

    @Test
    fun `meta and versions round trip through a full listing`() = runTest {
        provider.putMeta(meta("s1"))
        val v1 = version("s1", "11111111-1111-1111-1111-111111111111", "one".toByteArray())
        val v2 = version("s1", "22222222-2222-2222-2222-222222222222", "two".toByteArray(), v1.versionId)
        provider.upload(v1, ByteArrayInputStream("one".toByteArray()))
        provider.upload(v2, ByteArrayInputStream("two".toByteArray()))

        val fresh = DriveCloudProvider(drive, tokens, baseUrl = "https://drive.test") // no cached ids
        val save = fresh.listChanges(null).saves.single()
        assertEquals(meta("s1"), save.meta)
        assertEquals(setOf(v1, v2), save.versions.toSet())
        assertArrayEquals("two".toByteArray(), fresh.download("s1", v2.versionId).readBytes())
    }

    @Test
    fun `merge version with two parents fits appProperties limits`() = runTest {
        provider.putMeta(meta("s1"))
        val a = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
        val b = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"
        val merged = version("s1", "cccccccc-cccc-cccc-cccc-cccccccccccc", "m".toByteArray(), a, b)
        provider.upload(merged, ByteArrayInputStream("m".toByteArray()))
        assertEquals(listOf(a, b), provider.listChanges(null).saves.single().versions.single().parentVersionIds)
    }

    @Test
    fun `putMeta updates the existing meta file instead of creating another`() = runTest {
        provider.putMeta(meta("s1"))
        provider.putMeta(meta("s1").copy(tombstone = true))
        assertEquals(1, drive.files.values.count { it.appProperties["type"] == "meta" })
        assertTrue(provider.listChanges(null).saves.single().meta.tombstone)
    }

    @Test
    fun `incremental listing returns only saves changed since the token`() = runTest {
        provider.putMeta(meta("s1"))
        provider.putMeta(meta("s2"))
        val token = provider.listChanges(null).nextToken
        val v = version("s2", "33333333-3333-3333-3333-333333333333", "x".toByteArray())
        provider.upload(v, ByteArrayInputStream("x".toByteArray()))

        val page = provider.listChanges(token)
        assertEquals(listOf("s2"), page.saves.map { it.meta.saveId })
        assertEquals(listOf(v), page.saves.single().versions)
        assertTrue(provider.listChanges(page.nextToken).saves.isEmpty())
    }

    @Test
    fun `listing pages through many files`() = runTest {
        repeat(5) { provider.putMeta(meta("s$it")) }
        assertEquals(5, provider.listChanges(null).saves.size)
    }

    @Test
    fun `expired token is refreshed once and the call retried`() = runTest {
        drive.validToken = "token-2"
        provider.putMeta(meta("s1"))
        assertEquals(1, tokens.invalidated)
        assertEquals(1, provider.listChanges(null).saves.size)
    }

    @Test(expected = DriveAuthException::class)
    fun `persistent 401 becomes an auth error`() = runTest {
        drive.validToken = "nobody"
        provider.listChanges(null)
    }

    @Test
    fun `version without meta is ignored as a half-finished upload`() = runTest {
        drive.validToken = "token-1"
        drive.files["orphan"] = FakeDrive.File("orphan", "x", null, mapOf("type" to "version", "saveId" to "ghost", "versionId" to "v"))
        assertTrue(provider.listChanges(null).saves.isEmpty())
    }

    @Test
    fun `disabled Drive API gives a setup hint, not raw JSON`() = runTest {
        val disabled = HttpTransport {
            HttpResponse(403, emptyMap(), """{"error":{"code":403,"message":"Google Drive API has not been used in project 1 before or it is disabled.","errors":[{"reason":"accessNotConfigured"}],"status":"PERMISSION_DENIED"}}""".toByteArray())
        }
        val e = runCatching { DriveCloudProvider(disabled, tokens, "https://drive.test").listChanges(null) }.exceptionOrNull()!!
        assertTrue(e.message!!, e.message!!.startsWith("Google Drive API is not enabled"))
    }

    @Test
    fun `janitor deletes remove versions and whole saves for good`() = runTest {
        provider.putMeta(meta("s1"))
        val v1 = version("s1", "11111111-1111-1111-1111-111111111111", "one".toByteArray())
        val v2 = version("s1", "22222222-2222-2222-2222-222222222222", "two".toByteArray())
        provider.upload(v1, "one".byteInputStream())
        provider.upload(v2, "two".byteInputStream())
        provider.putMeta(meta("s2"))

        provider.deleteVersion("s1", v1.versionId)
        provider.deleteVersion("s1", v1.versionId) // already gone: fine
        assertEquals(listOf(v2.versionId), provider.listChanges(null).saves.first { it.meta.saveId == "s1" }.versions.map { it.versionId })

        provider.deleteSave("s1")
        assertEquals(listOf("s2"), provider.listChanges(null).saves.map { it.meta.saveId })
        assertEquals(1, drive.files.size)
    }
}
