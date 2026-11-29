package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.toList
import ua.jenchen.saveshelf.core.files.Resolution
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.model.SaveSource
import ua.jenchen.saveshelf.core.model.SaveUnit
import ua.jenchen.saveshelf.core.model.SyncStatus
import ua.jenchen.saveshelf.core.sync.VersionMeta
import ua.jenchen.saveshelf.core.testing.FakeCloudProvider
import ua.jenchen.saveshelf.core.testing.FakeFileAccess
import ua.jenchen.saveshelf.data.saves.hash.ContentHasher
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** Counter-based clock shared by all simulated devices. */
class TestClock(var now: Long = 1_000) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?) = this
    override fun instant(): Instant = Instant.ofEpochMilli(now++)
}

class MemoryBackups : BackupStore {
    val all = mutableListOf<Pair<Backup, PackedSave>>()
    override suspend fun backup(saveId: String, packed: PackedSave): Backup =
        Backup(saveId, all.size.toLong(), packed.contentHash, packed.isFolder, packed.bytes.size.toLong()).also { all += it to packed }
    override suspend fun list(saveId: String) = all.map { it.first }.filter { it.saveId == saveId }.reversed()
    override suspend fun read(backup: Backup) = all.first { it.first == backup }.second
    override suspend fun usage() = BackupUsage(all.size, all.sumOf { it.second.bytes.size.toLong() })
    override suspend fun pruneAll() = Unit
}

/**
 * One simulated device: its own storage, index and backups, sharing [cloud] with the others.
 * Tracks one RetroArch-like source of `.srm` files and one PSP-like source of save folders.
 */
class Device(val name: String, val cloud: FakeCloudProvider, clock: TestClock) {
    val fs = FakeFileAccess(AccessMethod.ALL_FILES).addDir("RetroArch/saves").addDir("PSP/SAVEDATA")
    val backups = MemoryBackups()
    private var nextId = 0
    val index = MemoryIndex()
    val engine = SyncEngine(
        index, cloud, listOf(fs), SavePackager(), backups, StabilityCheck(windowMs = 10_000), clock,
        { "$name-${++nextId}" }, { name },
    )

    fun write(path: String, text: String, modified: Long = 0) = fs.addFile(path, text, lastModified = modified)

    fun read(path: String): String? = fs.read(path)?.toString(Charsets.UTF_8)

    /** Minimal scanner: what SaveScanner does, without game identification beyond the file stem. */
    suspend fun scan() {
        val known = index.units.values.associateBy { it.sourceId to it.relativePath }
        val seen = mutableSetOf<Pair<Long, String>>()
        for (source in index.sources.filter { it.enabled }) {
            val root = (fs.resolve(source.candidate.root, source.candidate.path) as Resolution.Found).ref
            val entries = if (source.candidate.kind == SaveKind.FOLDER) {
                fs.list(root).filter { it.isDirectory }
            } else {
                fs.walk(root, 3).filter { !it.isDirectory && !it.name.startsWith(".") }.toList()
            }
            for (e in entries) {
                val isFolder = e.isDirectory
                val hash = if (isFolder) {
                    val files = fs.walk(e.ref, 8).filter { !it.isDirectory }.toList()
                    ContentHasher.treeHash(files.map { ContentHasher.TreeFile(it.relativePath, it.sizeBytes, ContentHasher.sha256(fs.openRead(it.ref))) })
                } else {
                    ContentHasher.sha256(fs.openRead(e.ref))
                }
                val key = source.id to e.relativePath
                seen += key
                val previous = known[key]
                val gameKey = "${if (isFolder) "psp" else "gba"}:${e.relativePath.substringBeforeLast('.').lowercase()}"
                index.games.putIfAbsent(gameKey, Game(gameKey, if (isFolder) ConsoleId.PSP else ConsoleId.GBA, e.relativePath))
                val unit = SaveUnit(
                    saveId = previous?.saveId ?: "$name-local-${++nextId}",
                    gameKey = gameKey, emulatorId = source.emulatorId, sourceId = source.id, kind = source.candidate.kind,
                    slotLabel = null, relativePath = e.relativePath, isFolder = isFolder, sizeBytes = e.sizeBytes,
                    lastModified = e.lastModified, fileCount = 1, localHash = hash, presentLocally = true,
                    lastSyncedVersionId = previous?.lastSyncedVersionId, status = previous?.status ?: SyncStatus.LOCAL_ONLY, scannedAt = 0,
                    card = previous?.card, // tests set card contents by hand
                )
                index.units[unit.saveId] = unit
            }
        }
        index.units.values.filter { (it.sourceId to it.relativePath) !in seen }.forEach { index.units[it.saveId] = it.copy(presentLocally = false) }
    }

    suspend fun push() = scan().let { engine.push() }
    suspend fun pull() = scan().let { engine.pull() }

    class MemoryIndex : SyncIndex {
        val sources = mutableListOf(
            SaveSource(1, "retroarch", SaveCandidate("RetroArch/saves", kind = SaveKind.BATTERY), AccessMethod.ALL_FILES),
            SaveSource(2, "ppsspp", SaveCandidate("PSP/SAVEDATA", kind = SaveKind.FOLDER), AccessMethod.ALL_FILES),
        )
        val units = linkedMapOf<String, SaveUnit>()
        val games = linkedMapOf<String, Game>()
        val versions = linkedMapOf<String, VersionMeta>()

        override suspend fun enabledSources() = sources.filter { it.enabled }
        /** Like Room: only units of enabled sources, though the rows of switched-off ones stay. */
        override suspend fun units() = units.values.filter { u -> sources.any { it.id == u.sourceId && it.enabled } }
        override suspend fun game(gameKey: String) = games[gameKey]
        override suspend fun version(versionId: String) = versions[versionId]
        override suspend fun recordVersions(versions: List<VersionMeta>) { versions.forEach { this.versions[it.versionId] = it } }
        override suspend fun updateSync(saveId: String, lastSyncedVersionId: String?, status: SyncStatus, localHash: String?) {
            val u = units.getValue(saveId)
            units[saveId] = u.copy(lastSyncedVersionId = lastSyncedVersionId, status = status, localHash = localHash ?: u.localHash)
        }
        override suspend fun reassignSaveId(oldId: String, newId: String) {
            check(newId !in units) { "saveId $newId is taken (primary key)" }
            val u = units.remove(oldId) ?: return
            units[newId] = u.copy(saveId = newId)
        }
        override suspend fun renameGame(gameKey: String, title: String) {
            games[gameKey]?.let { games[gameKey] = it.copy(title = title) }
        }

        override suspend fun updateCard(unit: SaveUnit, card: ua.jenchen.saveshelf.core.model.CardContents) {
            units[unit.saveId]?.let { units[unit.saveId] = it.copy(card = card) }
        }

        override suspend fun insertUnit(unit: SaveUnit, game: Game) {
            units[unit.saveId] = unit
            games.putIfAbsent(game.gameKey, game)
        }
        val hidden = linkedSetOf<String>()
        override suspend fun removeUnit(saveId: String) { units.remove(saveId) }
        override suspend fun hiddenSaveIds() = hidden.toSet()
        override suspend fun hide(saveId: String, at: Long) { hidden += saveId }
        override suspend fun unhide(saveId: String) { hidden -= saveId }
        override suspend fun unhideAll() = hidden.clear()
    }
}
