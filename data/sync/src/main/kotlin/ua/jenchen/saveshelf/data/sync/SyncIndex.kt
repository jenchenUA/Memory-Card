package ua.jenchen.saveshelf.data.sync

import ua.jenchen.saveshelf.core.model.CardContents
import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.SaveSource
import ua.jenchen.saveshelf.core.model.SaveUnit
import ua.jenchen.saveshelf.core.model.SyncStatus
import ua.jenchen.saveshelf.core.sync.VersionMeta

/** Local state the sync engine reads and writes. Room in production, in-memory in tests. */
interface SyncIndex {
    suspend fun enabledSources(): List<SaveSource>

    /** Units of enabled sources, including ones whose file is currently missing. */
    suspend fun units(): List<SaveUnit>

    suspend fun game(gameKey: String): Game?

    /** A cloud version this device has seen (it may be gone from the cloud listing later). */
    suspend fun version(versionId: String): VersionMeta?

    suspend fun recordVersions(versions: List<VersionMeta>)

    /** After a sync step: the new base, status and — when the engine changed the file — its hash. */
    suspend fun updateSync(saveId: String, lastSyncedVersionId: String?, status: SyncStatus, localHash: String? = null)

    /** Adopts the cloud id for a save another device uploaded first (matched by matchKey). */
    suspend fun reassignSaveId(oldId: String, newId: String)

    /** A better name for a game this device only knew by its ID (from the cloud); its cover is looked up again. */
    suspend fun renameGame(gameKey: String, title: String)

    /** Replaces what a memory card unit lists (names shared through the cloud). */
    suspend fun updateCard(unit: SaveUnit, card: CardContents)

    /** A save downloaded to this device for the first time. */
    suspend fun insertUnit(unit: SaveUnit, game: Game)

    /** Forgets a save whose local file was deleted (its seen cloud versions stay recorded). */
    suspend fun removeUnit(saveId: String)

    /** Saves removed from this device only: Pull leaves their cloud copies alone. */
    suspend fun hiddenSaveIds(): Set<String>

    suspend fun hide(saveId: String, at: Long)

    suspend fun unhide(saveId: String)

    suspend fun unhideAll()
}

/** Stable id of this installation, recorded in every uploaded version (design §5 SaveVersion.deviceId). */
fun interface DeviceIdentity {
    fun deviceId(): String
}
