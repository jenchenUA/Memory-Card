package ua.jenchen.saveshelf.core.testing

import ua.jenchen.saveshelf.core.sync.ChangePage
import ua.jenchen.saveshelf.core.sync.CloudProvider
import ua.jenchen.saveshelf.core.sync.RemoteSave
import ua.jenchen.saveshelf.core.sync.SaveMeta
import ua.jenchen.saveshelf.core.sync.VersionMeta
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest

/** In-memory cloud shared by several simulated devices. Enforces "versions are never overwritten". */
class FakeCloudProvider : CloudProvider {
    private val metas = linkedMapOf<String, SaveMeta>()
    private val versions = linkedMapOf<String, MutableMap<String, VersionMeta>>()
    private val blobs = hashMapOf<Pair<String, String>, ByteArray>()
    private var revision = 0
    private val changedAt = hashMapOf<String, Int>()

    /** When set, the next upload stores corrupted bytes — to test download verification. */
    var corruptNextUpload = false

    override suspend fun listChanges(token: String?): ChangePage {
        val since = token?.toInt() ?: -1
        val saves = changedAt.filterValues { it > since }.keys.mapNotNull { id ->
            metas[id]?.let { RemoteSave(it, versions[id].orEmpty().values.toList()) }
        }
        return ChangePage(saves, revision.toString())
    }

    override suspend fun putMeta(meta: SaveMeta) {
        metas[meta.saveId] = meta
        touch(meta.saveId)
    }

    override suspend fun upload(version: VersionMeta, data: InputStream) {
        check(version.saveId in metas) { "fake: putMeta before upload" }
        val forSave = versions.getOrPut(version.saveId) { linkedMapOf() }
        check(version.versionId !in forSave) { "fake: version ${version.versionId} already exists" }
        val bytes = data.readBytes()
        check(sha256(bytes) == version.blobSha256) { "fake: blob hash mismatch" }
        forSave[version.versionId] = version
        blobs[version.saveId to version.versionId] = if (corruptNextUpload) {
            corruptNextUpload = false
            bytes + 0x42
        } else {
            bytes
        }
        touch(version.saveId)
    }

    override suspend fun download(saveId: String, versionId: String): InputStream =
        ByteArrayInputStream(blobs[saveId to versionId] ?: throw FileNotFoundException("$saveId/$versionId"))

    override suspend fun deleteVersion(saveId: String, versionId: String) {
        versions[saveId]?.remove(versionId)
        blobs.remove(saveId to versionId)
        touch(saveId)
    }

    override suspend fun deleteSave(saveId: String) = forget(saveId)

    /** Removes a save and its versions entirely, as the janitor or a wiped Drive would. */
    fun forget(saveId: String) {
        metas.remove(saveId); versions.remove(saveId); changedAt.remove(saveId)
        blobs.keys.removeAll { it.first == saveId }
    }

    fun saves(): List<RemoteSave> = metas.values.map { RemoteSave(it, versions[it.saveId].orEmpty().values.toList()) }

    fun allContentHashes(): Set<String> = versions.values.flatMap { it.values }.map { it.contentHash }.toSet()

    private fun touch(saveId: String) {
        changedAt[saveId] = ++revision
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
