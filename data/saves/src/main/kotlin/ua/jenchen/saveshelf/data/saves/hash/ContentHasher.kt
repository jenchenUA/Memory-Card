package ua.jenchen.saveshelf.data.saves.hash

import java.io.InputStream
import java.security.MessageDigest

/**
 * Content hashes used to compare saves across devices (design §7: hashes, not mtime).
 * A folder's hash is computed over a canonical listing — sorted "path\0size\0sha256\n" lines —
 * so it does not depend on zip byte layout or zlib version (ADR-011).
 */
object ContentHasher {

    fun sha256(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        input.use { s ->
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().toHex()
    }

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    data class TreeFile(val relativePath: String, val sizeBytes: Long, val sha256: String)

    fun treeHash(files: List<TreeFile>): String {
        val listing = files
            .map { it.copy(relativePath = it.relativePath.replace('\\', '/').trim('/')) }
            .sortedBy { it.relativePath }
            .joinToString(separator = "") { "${it.relativePath}\u0000${it.sizeBytes}\u0000${it.sha256}\n" }
        return sha256(listing.toByteArray(Charsets.UTF_8))
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
