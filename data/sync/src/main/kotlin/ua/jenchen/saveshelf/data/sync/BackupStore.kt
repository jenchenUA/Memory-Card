package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock

data class Backup(val saveId: String, val createdAt: Long, val contentHash: String, val isFolder: Boolean, val sizeBytes: Long)

/** How many backups to keep per save and for how long (the newest one is always kept). */
data class BackupPolicy(val keepCount: Int = 5, val maxAgeDays: Int = 30) {
    val maxAgeMs: Long get() = maxAgeDays * 24L * 60 * 60 * 1000
}

data class BackupUsage(val count: Int, val bytes: Long)

/** Copies of local saves taken before anything overwrites them (design §7 safeguards). */
interface BackupStore {
    /** Stores [packed] unless the newest backup of [saveId] already has the same content. */
    suspend fun backup(saveId: String, packed: PackedSave): Backup

    /** Newest first. */
    suspend fun list(saveId: String): List<Backup>

    suspend fun read(backup: Backup): PackedSave

    /** All backups on this device. */
    suspend fun usage(): BackupUsage

    /** Applies the current policy to every save now (after the user changed it). */
    suspend fun pruneAll()
}

/**
 * Backups as plain files in the app's private storage: `<root>/<saveId>/<createdAt>_<hash>.<bin|zip>`.
 * Keeps the newest [BackupPolicy.keepCount] per save and drops older ones past [BackupPolicy.maxAgeMs]
 * — but never the newest, which may be the only copy of a deleted save.
 */
class FileBackupStore(
    private val root: File,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    private val policy: () -> BackupPolicy = { BackupPolicy() },
) : BackupStore {

    override suspend fun backup(saveId: String, packed: PackedSave): Backup = withContext(io) {
        entries(saveId).firstOrNull()?.takeIf { it.contentHash == packed.contentHash }?.let { return@withContext it }
        val dir = File(root, safe(saveId)).apply { mkdirs() }
        var createdAt = clock.millis()
        while (dir.listFiles().orEmpty().any { it.name.startsWith("${createdAt}_") }) createdAt++
        val ext = if (packed.isFolder) "zip" else "bin"
        val file = File(dir, "${createdAt}_${packed.contentHash}.$ext")
        val tmp = File(dir, file.name + ".tmp")
        tmp.writeBytes(packed.bytes)
        check(tmp.renameTo(file)) { "Не вдалося зберегти резервну копію ${file.path}" }
        prune(saveId)
        Backup(saveId, createdAt, packed.contentHash, packed.isFolder, packed.bytes.size.toLong())
    }

    override suspend fun list(saveId: String): List<Backup> = withContext(io) { entries(saveId) }

    override suspend fun read(backup: Backup): PackedSave = withContext(io) {
        PackedSave(fileOf(backup).readBytes(), backup.contentHash, backup.isFolder)
    }

    override suspend fun usage(): BackupUsage = withContext(io) {
        val all = root.listFiles().orEmpty().filter { it.isDirectory }.flatMap { dir -> dir.listFiles().orEmpty().filter { NAME.matches(it.name) } }
        BackupUsage(all.size, all.sumOf { it.length() })
    }

    override suspend fun pruneAll() = withContext(io) {
        root.listFiles().orEmpty().filter { it.isDirectory }.forEach { dir -> pruneDir(dir.name) }
    }

    private fun prune(saveId: String) = pruneDir(safe(saveId))

    private fun pruneDir(dirName: String) {
        val now = clock.millis()
        val p = policy()
        File(root, dirName).listFiles().orEmpty().mapNotNull { f -> NAME.matchEntire(f.name)?.let { f to it.groupValues[1].toLong() } }
            .sortedByDescending { it.second }
            .drop(1)
            .forEachIndexed { i, (file, createdAt) ->
                if (i + 1 >= p.keepCount || now - createdAt > p.maxAgeMs) file.delete()
            }
    }

    private fun entries(saveId: String): List<Backup> =
        File(root, safe(saveId)).listFiles().orEmpty().mapNotNull { parse(saveId, it) }.sortedByDescending { it.createdAt }

    private fun fileOf(b: Backup) = File(File(root, safe(b.saveId)), "${b.createdAt}_${b.contentHash}.${if (b.isFolder) "zip" else "bin"}")

    private fun parse(saveId: String, f: File): Backup? {
        val m = NAME.matchEntire(f.name) ?: return null
        return Backup(saveId, m.groupValues[1].toLong(), m.groupValues[2], m.groupValues[3] == "zip", f.length())
    }

    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private companion object {
        val NAME = Regex("""(\d+)_([0-9a-f]+)\.(bin|zip)""")
    }
}
