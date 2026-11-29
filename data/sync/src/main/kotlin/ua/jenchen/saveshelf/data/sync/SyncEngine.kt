package ua.jenchen.saveshelf.data.sync

import ua.jenchen.saveshelf.core.files.FileAccess
import ua.jenchen.saveshelf.core.files.FileRef
import ua.jenchen.saveshelf.core.files.Resolution
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.SaveUnit
import ua.jenchen.saveshelf.core.model.SyncStatus
import ua.jenchen.saveshelf.core.sync.CloudProvider
import ua.jenchen.saveshelf.core.sync.RemoteSave
import ua.jenchen.saveshelf.core.sync.SaveMeta
import ua.jenchen.saveshelf.core.sync.SyncAction
import ua.jenchen.saveshelf.core.sync.SyncBase
import ua.jenchen.saveshelf.core.sync.SyncDecider
import ua.jenchen.saveshelf.core.sync.VersionGraph
import ua.jenchen.saveshelf.core.sync.VersionMeta
import ua.jenchen.saveshelf.core.sync.matchKey
import ua.jenchen.saveshelf.data.saves.FolderView
import ua.jenchen.saveshelf.data.saves.FolderViews
import ua.jenchen.saveshelf.core.model.SaveFamily
import ua.jenchen.saveshelf.data.saves.IdGenerator
import ua.jenchen.saveshelf.data.saves.game
import ua.jenchen.saveshelf.data.saves.identify.key
import java.io.ByteArrayInputStream
import java.io.IOException
import java.time.Clock

/** One save and what syncing it would do. [unit] is null for a save that exists only in the cloud. */
data class SyncItem(
    val saveId: String,
    val unit: SaveUnit?,
    val remote: RemoteSave?,
    val action: SyncAction,
    /** For a cloud-only save: whether this device tracks a folder of that emulator and kind to put it in. */
    val hasTarget: Boolean = true,
    /** Synced before, but the cloud copy is deleted: nothing is transferred until the user resumes syncing. */
    val unsynced: Boolean = false,
    /** The cloud tombstone behind [unsynced], when the cloud still has it. */
    val tombstone: SaveMeta? = null,
) {
    val status: SyncStatus
        get() = if (unsynced) SyncStatus.UNSYNCED else when (action) {
            is SyncAction.InSync -> SyncStatus.SYNCED
            is SyncAction.Upload -> if (remote == null || remote.versions.isEmpty()) SyncStatus.LOCAL_ONLY else SyncStatus.LOCAL_AHEAD
            is SyncAction.Download -> if (unit == null || !unit.presentLocally) SyncStatus.CLOUD_ONLY else SyncStatus.REMOTE_AHEAD
            is SyncAction.Conflict -> SyncStatus.CONFLICT
            is SyncAction.LocalMissing, SyncAction.Nothing -> unit?.status ?: SyncStatus.CLOUD_ONLY
        }
}

/** [ItemResult.message] of a conflict the newer save's date settled automatically. */
const val RESOLVED_BY_DATE = "resolved by date"

enum class Outcome { UPLOADED, DOWNLOADED, MARKED_SYNCED, RESOLVED, DELETED, SKIPPED_CONFLICT, SKIPPED_BUSY, SKIPPED_NO_TARGET, FAILED }

data class ItemResult(val saveId: String, val outcome: Outcome, val message: String? = null)

data class SyncReport(val results: List<ItemResult>) {
    fun count(outcome: Outcome) = results.count { it.outcome == outcome }
}

/** How the user resolved a conflict (design §7). "Keep both" needs a slot naming scheme — later stage. */
sealed interface ConflictChoice {
    /** Upload the local content as a child of every cloud head. */
    data object KeepLocal : ConflictChoice

    /** Back up the local content, apply [versionId], and make it the only head. */
    data class KeepCloud(val versionId: String) : ConflictChoice
}

/** Design §11: where a save is deleted from. */
enum class DeleteMode {
    /** The local file goes to a backup and is removed; the cloud copy stays, Pull skips it here. */
    DEVICE,

    /** The cloud copy gets a tombstone; local files stay everywhere but are no longer synced. */
    CLOUD,

    /** Both: tombstone, local file to a backup; other devices remove their unchanged copies on Pull. */
    EVERYWHERE,
}

/** What [SyncEngine.delete] did, so [SyncEngine.undo] can put everything back. */
data class Deletion(
    val saveId: String,
    val mode: DeleteMode,
    val unit: SaveUnit?,
    val game: Game?,
    /** Copy of the local file taken before it was removed; null if nothing was removed locally. */
    val backup: Backup?,
    /** Cloud labels before the tombstone; null if the cloud was not touched. */
    val previousMeta: SaveMeta?,
)

/**
 * Executes [SyncDecider] decisions (design §7, §8). Push uploads local changes, pull applies cloud
 * changes; both skip conflicts, which only [resolve] handles. Safeguards: a backup before any local
 * overwrite, stability check before reading or writing, hash verification before replacing a file,
 * temp file + rename. Only [delete] (and Pull, for a save deleted everywhere) removes local files,
 * always after a backup; cloud copies only get tombstones, which the janitor clears much later.
 */
class SyncEngine(
    private val index: SyncIndex,
    private val cloud: CloudProvider,
    private val accesses: List<FileAccess>,
    private val packager: SavePackager,
    private val backups: BackupStore,
    private val stability: StabilityCheck,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val device: DeviceIdentity,
) {

    /**
     * The cheap "anything new?" for the 15-minute schedule: the Drive changes since [token], and
     * whether any of them is a version from another device this device has not seen (its own uploads
     * and versions it already downloaded don't count). No token yet: everything is news. Returns the
     * token for the next look, taken before any sync that follows, so nothing slips through.
     */
    suspend fun cloudNews(token: String?): Pair<Boolean, String> {
        val page = cloud.listChanges(token)
        if (token == null) return true to page.nextToken
        val me = device.deviceId()
        val news = page.saves.any { r -> r.versions.any { v -> v.deviceId != me && index.version(v.versionId) == null } }
        return news to page.nextToken
    }

    /** Current decision for every save, local and cloud-only; also stores the resulting badges. */
    suspend fun plan(): List<SyncItem> {
        val all = mergeDuplicates(cloud.listChanges(null).saves)
        val remote = all.filterNot { it.meta.tombstone }.associateBy { it.meta.saveId }
        val tombstones = all.filter { it.meta.tombstone }.associateBy { it.meta.saveId }
        followMerges(tombstones.values, remote)
        adoptCloudIds(remote)
        shareNames(remote)
        val units = index.units()
        val hidden = index.hiddenSaveIds()
        val items = units.map { unit -> itemFor(unit, remote[unit.saveId], tombstones[unit.saveId]?.meta) } +
            remote.values.filter { r -> r.meta.saveId !in hidden && units.none { it.saveId == r.meta.saveId } }.let { cloudOnly ->
                val sources = index.enabledSources()
                cloudOnly.map { r ->
                    val target = sources.any { SaveFamily.of(it.emulatorId) == SaveFamily.of(r.meta.emulatorId) && it.candidate.kind == r.meta.kind }
                    SyncItem(r.meta.saveId, null, r, SyncDecider.decide(null, null, r.versions), hasTarget = target)
                }
            }
        items.filter { it.unit != null && it.status != it.unit.status }
            .forEach { index.updateSync(it.saveId, it.unit!!.lastSyncedVersionId, it.status) }
        return items
    }

    /** "Push" (design §8): uploads local changes; records saves that already match. */
    suspend fun push(): SyncReport {
        val items = plan()
        val busy = busyAmong(items.filter { it.action is SyncAction.Upload })
        return SyncReport(items.mapNotNull { item -> pushItem(item, busy) })
    }

    private suspend fun pushItem(item: SyncItem, busy: Set<String>): ItemResult? =
        when (val a = item.action) {
            is SyncAction.Upload ->
                if (item.saveId in busy) ItemResult(item.saveId, Outcome.SKIPPED_BUSY, "The file is changing, try again later")
                else attempt(item) { upload(item.unit!!, item.remote, a.parents, stableChecked = true) }
            is SyncAction.InSync -> attempt(item) { markSynced(item.saveId, a.head) }
            // Upload settles a conflict only when this device has the newer save; Download does the reverse.
            is SyncAction.Conflict -> resolveByDate(item, wantLocal = true) ?: ItemResult(item.saveId, Outcome.SKIPPED_CONFLICT)
            else -> null
        }

    /** "Pull" (design §8): applies cloud changes with a backup; records saves that already match. */
    suspend fun pull(): SyncReport {
        // New saves of this device's own emulators first, then those of a family member: when both a
        // melonDS and a WatermelonDS save want the same file name, melonDS's own folder gets melonDS's.
        val exact = index.enabledSources().map { it.emulatorId to it.candidate.kind }.toSet()
        val items = plan().sortedBy { item ->
            val meta = item.remote?.meta
            if (item.unit == null && meta != null && (meta.emulatorId to meta.kind) !in exact) 1 else 0
        }
        val busy = busyAmong(items.filter { it.action is SyncAction.Download && it.unit?.presentLocally == true })
        return SyncReport(items.mapNotNull { item -> pullItem(item, busy) })
    }

    private suspend fun pullItem(item: SyncItem, busy: Set<String>): ItemResult? =
        if (item.unsynced) {
            if (item.tombstone?.deleteEverywhere != true) {
                null
            } else try {
                removeDeletedEverywhere(item.unit!!)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ItemResult(item.saveId, Outcome.FAILED, e.message ?: e::class.simpleName)
            }
        } else when (val a = item.action) {
            is SyncAction.Download ->
                if (item.saveId in busy) ItemResult(item.saveId, Outcome.SKIPPED_BUSY, "The file is changing, try again later")
                else attempt(item) { download(item, a.head, stableChecked = true) }
            is SyncAction.InSync -> attempt(item) { markSynced(item.saveId, a.head) }
            is SyncAction.Conflict -> resolveByDate(item, wantLocal = false) ?: ItemResult(item.saveId, Outcome.SKIPPED_CONFLICT)
            else -> null
        }

    /** Stability for a whole batch in one shared window (10 s total, not per save). */
    private suspend fun busyAmong(items: List<SyncItem>): Set<String> {
        val targets = items.mapNotNull { item ->
            val unit = item.unit ?: return@mapNotNull null
            val place = runCatching { locate(unit, create = false) }.getOrNull() ?: return@mapNotNull null
            if (place.existing == null) return@mapNotNull null
            StabilityCheck.Target(item.saveId, place.access, place.parent, place.name, unit.isFolder)
        }
        return stability.busyAmong(targets)
    }

    /** Resolves a conflict on one save so the cloud ends up with a single head. */
    suspend fun resolve(saveId: String, choice: ConflictChoice): ItemResult {
        val item = plan().firstOrNull { it.saveId == saveId } ?: return ItemResult(saveId, Outcome.FAILED, "Save not found")
        return resolveItem(item, choice)
    }

    /**
     * The newer save wins a conflict (by the saves' own dates; for memory cards game by game). Only
     * the side [wantLocal] asks for is applied here, so Upload never writes local files. Null when the
     * dates do not settle it: the conflict then waits for the user.
     */
    private suspend fun resolveByDate(item: SyncItem, wantLocal: Boolean): ItemResult? {
        val unit = item.unit ?: return null
        val heads = (item.action as? SyncAction.Conflict)?.heads ?: return null
        val winner = try {
            val card = unit.card
            if (card != null && card.formatted) {
                val head = heads.singleOrNull() ?: return null
                val cloudCard = cloudCardOf(item, head) ?: return null
                when (NewerSide.ofCards(card.saves, cloudCard.saves)) {
                    NewerSide.Side.LOCAL -> NewerSide.Winner.Local
                    NewerSide.Side.CLOUD -> NewerSide.Winner.Cloud(head)
                    null -> null
                }
            } else {
                NewerSide.ofFiles(unit.savedAt(), heads, unit.sizeBytes)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null // offline, damaged blob…: leave it to the user
        } ?: return null
        val choice = when (winner) {
            NewerSide.Winner.Local -> if (wantLocal) ConflictChoice.KeepLocal else return null
            is NewerSide.Winner.Cloud -> if (!wantLocal) ConflictChoice.KeepCloud(winner.head.versionId) else return null
        }
        val result = resolveItem(item, choice)
        return if (result.outcome == Outcome.RESOLVED) result.copy(message = RESOLVED_BY_DATE) else result
    }

    /** The games on the cloud copy of a memory card: the blob, verified, then read like a local card. */
    private suspend fun cloudCardOf(item: SyncItem, head: VersionMeta): ua.jenchen.saveshelf.core.model.CardContents? {
        val meta = item.remote?.meta ?: return null
        if (meta.isFolder) return null
        val bytes = cloud.download(meta.saveId, head.versionId).use { it.readBytes() }
        if (PackedSave(bytes, head.contentHash, false).blobSha256 != head.blobSha256) return null
        return ua.jenchen.saveshelf.data.saves.identify.MemoryCards.read(bytes)?.takeIf { it.formatted }
    }

    private suspend fun resolveItem(item: SyncItem, choice: ConflictChoice): ItemResult {
        val saveId = item.saveId
        val heads = VersionGraph(item.remote?.versions.orEmpty()).heads
        val result = attempt(item) {
            when (choice) {
                ConflictChoice.KeepLocal -> upload(item.unit ?: error("No local save"), item.remote, heads, force = true)
                is ConflictChoice.KeepCloud -> {
                    val chosen = heads.firstOrNull { it.versionId == choice.versionId } ?: error("The version is not among the heads")
                    val applied = download(item, chosen)
                    if (applied.outcome != Outcome.DOWNLOADED || heads.size == 1) {
                        applied
                    } else {
                        // Several heads: re-upload the chosen content as their common child.
                        upload(index.units().first { it.saveId == saveId }, item.remote, heads, force = true)
                    }
                }
            }
        }
        return if (result.outcome == Outcome.UPLOADED || result.outcome == Outcome.DOWNLOADED) result.copy(outcome = Outcome.RESOLVED) else result
    }

    // --- deleting (design §11) ---

    /** Deletes [saveId] from this device, the cloud, or both. Undo with [undo]. */
    suspend fun delete(saveId: String, mode: DeleteMode): Deletion {
        val unit = index.units().firstOrNull { it.saveId == saveId }
        val remote = if (mode == DeleteMode.DEVICE) {
            null
        } else {
            cloud.listChanges(null).saves.firstOrNull { it.meta.saveId == saveId && !it.meta.tombstone }
        }
        when (mode) {
            DeleteMode.DEVICE -> unit ?: error("This save is not on this device")
            DeleteMode.CLOUD -> remote ?: error("This save is not in the cloud")
            DeleteMode.EVERYWHERE -> if (unit == null && remote == null) error("Save not found")
        }
        val game = unit?.let { index.game(it.gameKey) }
        // The tombstone first: it is the reversible part, and it stops other devices syncing at once.
        remote?.let {
            cloud.putMeta(it.meta.copy(tombstone = true, deletedAt = clock.millis(), deleteEverywhere = mode == DeleteMode.EVERYWHERE))
        }
        var backup: Backup? = null
        if (unit != null) {
            if (mode == DeleteMode.CLOUD) {
                index.updateSync(saveId, unit.lastSyncedVersionId, SyncStatus.UNSYNCED)
            } else {
                backup = removeLocal(unit)
                // Only a save the cloud may still have needs hiding from Pull; a local-only one just goes.
                val maybeInCloud = unit.lastSyncedVersionId != null && unit.status != SyncStatus.UNSYNCED
                if (mode == DeleteMode.DEVICE && maybeInCloud) index.hide(saveId, clock.millis())
            }
        }
        return Deletion(saveId, mode, unit, game, backup, remote?.meta)
    }

    /** Puts back what [delete] did: the cloud labels, and the local file from its backup. */
    suspend fun undo(deletion: Deletion) {
        deletion.previousMeta?.let { cloud.putMeta(it) }
        val unit = deletion.unit ?: return
        if (deletion.mode == DeleteMode.CLOUD) {
            index.updateSync(unit.saveId, unit.lastSyncedVersionId, unit.status)
            return
        }
        index.insertUnit(unit, deletion.game ?: Game(unit.gameKey, ConsoleId.UNKNOWN, unit.gameKey))
        deletion.backup?.let { backup ->
            val place = locate(unit, create = true) ?: error("Source folder not found")
            packager.unpack(place.access, place.parent, place.name, backups.read(backup), place.view)
        }
        index.unhide(unit.saveId)
    }

    /** "Sync again" for an [SyncStatus.UNSYNCED] save: lifts its tombstone, or starts a new history. */
    suspend fun resumeSync(saveId: String) {
        val cloudSave = cloud.listChanges(null).saves.firstOrNull { it.meta.saveId == saveId }
        if (cloudSave != null) {
            cloud.putMeta(cloudSave.meta.copy(tombstone = false, deletedAt = null, deleteEverywhere = false))
        } else {
            index.updateSync(saveId, null, SyncStatus.LOCAL_ONLY)
        }
    }

    /** Saves removed from this device only; [unhideAll] lets the next Pull bring them back. */
    suspend fun hiddenCount(): Int = index.hiddenSaveIds().size

    suspend fun unhideAll() = index.unhideAll()

    /** Backs the local file up, deletes it and forgets the unit. Null backup: the file was already gone. */
    private suspend fun removeLocal(unit: SaveUnit): Backup? {
        val place = locate(unit, create = false)
        val backup = place?.existing?.let { existing ->
            backups.backup(unit.saveId, packager.pack(place.access, existing, unit.isFolder, place.view))
                .also { if (unit.isFolder) packager.delete(place.access, existing, place.view) else place.access.delete(existing) }
        }
        index.removeUnit(unit.saveId)
        return backup
    }

    /** Pull on another device after "delete everywhere": only a copy nobody changed since the last sync goes. */
    private suspend fun removeDeletedEverywhere(unit: SaveUnit): ItemResult? {
        val synced = unit.lastSyncedVersionId?.let { index.version(it) }?.contentHash
        if (!unit.presentLocally || synced == null || unit.localHash != synced) return null
        removeLocal(unit)
        return ItemResult(unit.saveId, Outcome.DELETED)
    }

    // --- planning ---

    private suspend fun itemFor(unit: SaveUnit, remote: RemoteSave?, tombstone: SaveMeta?): SyncItem {
        // Synced before and gone from the cloud (tombstone, janitor, a wiped Drive): never upload by itself.
        if (remote == null && (tombstone != null || unit.lastSyncedVersionId != null || unit.status == SyncStatus.UNSYNCED)) {
            return SyncItem(unit.saveId, unit, null, SyncAction.Nothing, unsynced = true, tombstone = tombstone)
        }
        // An unformatted memory card holds nothing: never upload it, and let a real copy from the cloud
        // replace it on Download (with a backup) instead of a conflict nobody can see — it is not shown.
        if (unit.card?.formatted == false) {
            val heads = VersionGraph(remote?.versions.orEmpty()).heads
            val action = when {
                heads.isEmpty() -> SyncAction.Nothing
                heads.size > 1 -> SyncAction.Conflict(heads, ua.jenchen.saveshelf.core.sync.ConflictReason.DIVERGED_CLOUD)
                heads.single().contentHash == unit.localHash -> SyncAction.InSync(heads.single())
                else -> SyncAction.Download(heads.single())
            }
            return SyncItem(unit.saveId, unit, remote, action)
        }
        val versions = remote?.versions.orEmpty()
        val base = unit.lastSyncedVersionId?.let { id -> index.version(id) ?: versions.firstOrNull { it.versionId == id } }
            ?.let { SyncBase(it.versionId, it.contentHash) }
        val localHash = unit.localHash.takeIf { unit.presentLocally }
        return SyncItem(unit.saveId, unit, remote, SyncDecider.decide(localHash, base, versions))
    }

    /**
     * A save this device never synced may already be in the cloud under another device's id. Match by
     * (emulator family, gameKey, kind, slot) and take over the cloud id, so both devices share one history.
     */
    private suspend fun adoptCloudIds(remote: Map<String, RemoteSave>) {
        val units = index.units()
        val taken = units.map { it.saveId }.toMutableSet()
        for (unit in units) {
            if (unit.lastSyncedVersionId != null || unit.saveId in remote) continue
            val key = matchKey(unit.emulatorId, unit.gameKey, unit.kind, unit.slotLabel)
            // The same emulator's save first, then a family member's (Citra's NSMB2 before Azahar's).
            val candidates = remote.values.filter { it.meta.matchKey == key && it.meta.saveId !in taken }
            val match = candidates.firstOrNull { it.meta.emulatorId == unit.emulatorId } ?: candidates.firstOrNull() ?: continue
            index.removeUnit(match.meta.saveId) // a switched-off folder's row may still hold the id
            index.reassignSaveId(unit.saveId, match.meta.saveId)
            index.unhide(match.meta.saveId) // played again after "delete from this device": sync it again
            taken -= unit.saveId
            taken += match.meta.saveId
        }
    }

    /**
     * One file of one game is one cloud save. Two emulators of a save family on one device (Citra and
     * Azahar both ticked, before only one could be) upload the same file twice. Every device picks the
     * same survivor — the copy with the newest version — and retires the others with [SaveMeta.mergedInto].
     * Saves of one game under different file names (USA and Europe dumps) are different saves and stay.
     */
    private suspend fun mergeDuplicates(all: List<RemoteSave>): List<RemoteSave> {
        val retired = mutableMapOf<String, RemoteSave>()
        all.filterNot { it.meta.tombstone }
            .groupBy { matchKey(it.meta.emulatorId, it.meta.gameKey, it.meta.kind, it.meta.slotLabel) + "|" + it.meta.relativePath?.lowercase() }
            .values.filter { it.size > 1 }
            .forEach { copies ->
                // A copy with data over an empty one, then the newest save date, then the newest upload.
                fun head(r: RemoteSave) = r.versions.maxByOrNull { it.createdAt }
                val keep = copies.maxWith(
                    compareBy<RemoteSave>({ (head(it)?.sizeBytes ?: 0L) > 0 }, { head(it)?.savedAt ?: 0L }, { head(it)?.createdAt ?: 0L })
                        .thenByDescending { it.meta.saveId },
                )
                copies.filter { it !== keep }.forEach { copy ->
                    val meta = copy.meta.copy(tombstone = true, deletedAt = clock.millis(), mergedInto = keep.meta.saveId)
                    if (runCatching { cloud.putMeta(meta) }.isSuccess) retired[meta.saveId] = copy.copy(meta = meta)
                }
            }
        return if (retired.isEmpty()) all else all.map { retired[it.meta.saveId] ?: it }
    }

    /**
     * A save this device synced was merged into another: the unit moves to the kept save with no base,
     * so the next decision compares the local file with it afresh (same content → in sync; different →
     * the newer save wins, or the user picks). Not when this device already has the kept save locally.
     */
    private suspend fun followMerges(tombstones: Collection<RemoteSave>, remote: Map<String, RemoteSave>) {
        val merged = tombstones.mapNotNull { t -> t.meta.mergedInto?.takeIf { it in remote }?.let { t.meta.saveId to it } }.toMap()
        if (merged.isEmpty()) return
        val local = index.units().map { it.saveId }.toMutableSet()
        for (unit in index.units()) {
            val keep = merged[unit.saveId] ?: continue
            if (keep in local) continue
            // The kept id may still belong to a row of a folder switched off here (Citra unticked for
            // Azahar): that row no longer syncs, so it gives the id up. Its files and versions stay.
            index.removeUnit(keep)
            index.reassignSaveId(unit.saveId, keep)
            index.updateSync(keep, null, SyncStatus.LOCAL_ONLY)
            local -= unit.saveId
            local += keep
        }
    }

    /**
     * Game names travel with the saves. A device that learned a real name (from a ROM, a save header)
     * for a save the cloud only knows by its ID writes it to the save's meta; a device that only knows
     * the ID takes the cloud's name. Only ID → name, never one name over another, so two devices with
     * different good names ("Fire Emblem - Awakening", "Fire Emblem: Awakening") don't trade them back
     * and forth. Best effort: a failed meta write is tried again next time.
     */
    private suspend fun shareNames(remote: Map<String, RemoteSave>) {
        val units = index.units().associateBy { it.saveId }
        for (r in remote.values) {
            val meta = r.meta
            var updated = meta
            val game = index.game(meta.gameKey)
            if (game != null) {
                val cloudBare = isBareName(meta.title, meta.gameKey)
                val localBare = isBareName(game.title, game.gameKey)
                when {
                    cloudBare && !localBare && meta.saveId in units -> updated = updated.copy(title = game.title)
                    !cloudBare && localBare -> index.renameGame(game.gameKey, meta.title!!)
                }
            }
            // Memory cards: names this device has from disc images go up for the devices without them.
            val discNames = units[meta.saveId]?.card?.saves.orEmpty()
                .filter { it.titleFromDisc && it.gameCode != null && !it.title.isNullOrBlank() }
                .associate { it.gameCode!! to it.title!! }
                .filterKeys { it !in meta.gameTitles }
            if (discNames.isNotEmpty() && !meta.tombstone) updated = updated.copy(gameTitles = meta.gameTitles + discNames)
            if (updated != meta) runCatching { cloud.putMeta(updated) }
        }
        takeCardNames(remote, units.values)
    }

    /**
     * Memory card games named only by their saves' labels ("Pandora Tomorrow SAM") take the disc name
     * another device shared for the same serial. The scanner keeps it (titleFromDisc).
     */
    private suspend fun takeCardNames(remote: Map<String, RemoteSave>, units: Collection<SaveUnit>) {
        val shared = remote.values.filter { !it.meta.tombstone }.flatMap { it.meta.gameTitles.entries }.associate { it.key to it.value }
        if (shared.isEmpty()) return
        for (unit in units) {
            val card = unit.card ?: continue
            val taken = card.saves.map { s ->
                val name = s.gameCode?.let { shared[it] }
                if (name != null && !s.titleFromDisc) s.copy(title = name, titleFromDisc = true) else s
            }
            if (taken == card.saves) continue
            index.updateCard(unit, card.copy(saves = taken))
            (taken - card.saves.toSet()).forEach { index.renameGame(it.game().gameKey, it.title!!) }
        }
    }

    // --- execution ---

    private suspend fun attempt(item: SyncItem, block: suspend () -> ItemResult): ItemResult =
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ItemResult(item.saveId, Outcome.FAILED, e.message ?: e::class.simpleName)
        }

    private suspend fun markSynced(saveId: String, head: VersionMeta): ItemResult {
        index.recordVersions(listOf(head))
        index.updateSync(saveId, head.versionId, SyncStatus.SYNCED)
        return ItemResult(saveId, Outcome.MARKED_SYNCED)
    }

    /** [force]: resolving a conflict — upload as a child of [parents] even though the decision is not Upload. */
    private suspend fun upload(
        unit: SaveUnit,
        remote: RemoteSave?,
        parents: List<VersionMeta>,
        force: Boolean = false,
        stableChecked: Boolean = false,
    ): ItemResult {
        val place = locate(unit, create = false) ?: return ItemResult(unit.saveId, Outcome.SKIPPED_NO_TARGET, "Source folder not found")
        val existing = place.existing ?: return ItemResult(unit.saveId, Outcome.FAILED, "The file is gone")
        if (!stableChecked && !stability.isStable(place.access, place.parent, place.name, unit.isFolder)) {
            return ItemResult(unit.saveId, Outcome.SKIPPED_BUSY, "The file is changing, try again later")
        }
        val packed = packager.pack(place.access, existing, unit.isFolder, place.view)
        var parents = parents
        if (!force && packed.contentHash != unit.localHash) {
            // Changed since the last scan: decide again with the fresh hash rather than upload blindly.
            val base = unit.lastSyncedVersionId?.let { index.version(it) }?.let { SyncBase(it.versionId, it.contentHash) }
            when (val again = SyncDecider.decide(packed.contentHash, base, remote?.versions.orEmpty())) {
                is SyncAction.InSync -> return markSynced(unit.saveId, again.head)
                is SyncAction.Upload -> parents = again.parents
                else -> return ItemResult(unit.saveId, Outcome.SKIPPED_CONFLICT)
            }
        }
        val game = index.game(unit.gameKey)
        if (remote == null) {
            cloud.putMeta(
                SaveMeta(
                    saveId = unit.saveId,
                    matchKey = matchKey(unit.emulatorId, unit.gameKey, unit.kind, unit.slotLabel),
                    emulatorId = unit.emulatorId,
                    gameKey = unit.gameKey,
                    kind = unit.kind,
                    slotLabel = unit.slotLabel,
                    title = game?.title,
                    isFolder = unit.isFolder,
                    relativePath = unit.relativePath,
                ),
            )
        }
        val version = VersionMeta(
            versionId = ids.newId(),
            saveId = unit.saveId,
            parentVersionIds = parents.map { it.versionId },
            contentHash = packed.contentHash,
            blobSha256 = packed.blobSha256,
            sizeBytes = packed.bytes.size.toLong(),
            deviceId = device.deviceId(),
            createdAt = clock.millis(),
            savedAt = unit.savedAt(),
        )
        cloud.upload(version, ByteArrayInputStream(packed.bytes))
        index.recordVersions(parents + version)
        index.updateSync(unit.saveId, version.versionId, SyncStatus.SYNCED, packed.contentHash)
        return ItemResult(unit.saveId, Outcome.UPLOADED)
    }

    private suspend fun download(item: SyncItem, head: VersionMeta, stableChecked: Boolean = false): ItemResult {
        val meta = item.remote?.meta ?: error("No metadata in the cloud")
        val unit = item.unit ?: newUnitFor(meta) ?: return ItemResult(item.saveId, Outcome.SKIPPED_NO_TARGET, "No folder for ${meta.emulatorId}")
        // A new save never lands on a file another save already owns (two cloud saves with one file
        // name, e.g. from melonDS and WatermelonDS on one device): that file stays as it is.
        if (item.unit == null && index.units().any {
                it.saveId != unit.saveId && it.sourceId == unit.sourceId && it.relativePath.equals(unit.relativePath, ignoreCase = true)
            }
        ) {
            return ItemResult(item.saveId, Outcome.SKIPPED_NO_TARGET, "Another save already uses ${unit.relativePath}")
        }
        val place = locate(unit, create = true) ?: return ItemResult(item.saveId, Outcome.SKIPPED_NO_TARGET, "Source folder not found")

        // Verify before touching anything local.
        val bytes = cloud.download(meta.saveId, head.versionId).use { it.readBytes() }
        val incoming = PackedSave(bytes, head.contentHash, meta.isFolder)
        if (incoming.blobSha256 != head.blobSha256 || packager.contentHashOf(bytes, meta.isFolder) != head.contentHash) {
            throw IOException("Downloaded data is damaged; the local file was not changed")
        }

        place.existing?.let { existing ->
            if (!stableChecked && !stability.isStable(place.access, place.parent, place.name, meta.isFolder)) {
                return ItemResult(item.saveId, Outcome.SKIPPED_BUSY, "The file is changing, try again later")
            }
            backups.backup(unit.saveId, packager.pack(place.access, existing, meta.isFolder, place.view))
        }
        packager.unpack(place.access, place.parent, place.name, incoming, place.view)

        if (item.unit == null) index.insertUnit(unit.copy(localHash = head.contentHash), gameFor(meta))
        index.recordVersions(listOf(head))
        index.updateSync(unit.saveId, head.versionId, SyncStatus.SYNCED, head.contentHash)
        return ItemResult(item.saveId, Outcome.DOWNLOADED)
    }

    // --- locating files ---

    private class Place(val access: FileAccess, val parent: FileRef, val name: String, val existing: FileRef?, val view: FolderView)

    private suspend fun locate(unit: SaveUnit, create: Boolean): Place? {
        val source = index.enabledSources().firstOrNull { it.id == unit.sourceId } ?: return null
        val access = accesses.firstOrNull { it.method == source.method } ?: return null
        val c = source.candidate
        var dir = (access.resolve(c.root, c.path, c.volume) as? Resolution.Found)?.ref ?: return null
        val segments = unit.relativePath.split('/').filter { it.isNotEmpty() }
        for (segment in segments.dropLast(1)) {
            dir = access.child(dir, segment)?.ref ?: if (create) access.createDir(dir, segment) else return null
        }
        val name = segments.last()
        return Place(access, dir, name, access.child(dir, name)?.ref, FolderViews.forSource(access, source.emulatorId, c))
    }

    /**
     * Where a cloud-only save goes on this device: the first enabled source of that kind for the same
     * emulator, else for one of its family (a melonDS save into WatermelonDS).
     */
    private suspend fun newUnitFor(meta: SaveMeta): SaveUnit? {
        val sources = index.enabledSources().filter { it.candidate.kind == meta.kind }
        val source = sources.firstOrNull { it.emulatorId == meta.emulatorId }
            ?: sources.firstOrNull { SaveFamily.of(it.emulatorId) == SaveFamily.of(meta.emulatorId) }
            ?: return null
        return SaveUnit(
            saveId = meta.saveId,
            gameKey = meta.gameKey,
            emulatorId = source.emulatorId,
            sourceId = source.id,
            kind = meta.kind,
            slotLabel = meta.slotLabel,
            relativePath = meta.relativePath ?: meta.saveId,
            isFolder = meta.isFolder,
            sizeBytes = 0,
            lastModified = 0,
            fileCount = 0,
            localHash = "",
            presentLocally = true,
            status = SyncStatus.CLOUD_ONLY,
            scannedAt = clock.millis(),
        )
    }

    private suspend fun gameFor(meta: SaveMeta): Game = index.game(meta.gameKey) ?: run {
        val console = ConsoleId.entries.firstOrNull { it.key == meta.gameKey.substringBefore(':') } ?: ConsoleId.UNKNOWN
        Game(meta.gameKey, console, meta.title ?: meta.gameKey.substringAfter(':'))
    }
}

/** A name that is only the game's ID ("0009F100" for "n3ds:0009F100"), or none at all. */
internal fun isBareName(title: String?, gameKey: String): Boolean =
    title.isNullOrBlank() || title.equals(gameKey.substringAfter(':'), ignoreCase = true)
