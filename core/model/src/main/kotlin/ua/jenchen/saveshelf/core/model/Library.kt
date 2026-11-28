package ua.jenchen.saveshelf.core.model

import kotlinx.serialization.Serializable

/** Sync state of one save unit (design §5). Stage 2 only produces LOCAL_ONLY. */
@Serializable
enum class SyncStatus {
    SYNCED, LOCAL_AHEAD, REMOTE_AHEAD, CONFLICT, LOCAL_ONLY, CLOUD_ONLY,

    /** Was synced, but its cloud copy was deleted (design §11): kept here, never uploaded by itself. */
    UNSYNCED,
}

/**
 * A folder the user chose to track in the setup wizard: one emulator location + how to read it.
 * [candidate] is a snapshot, so later catalog changes don't silently move a user's source.
 */
data class SaveSource(
    val id: Long = 0,
    val emulatorId: String,
    val candidate: SaveCandidate,
    val method: AccessMethod,
    val enabled: Boolean = true,
)

data class Game(
    /** consoleId:titleId or consoleId:normalizedName (design §5). */
    val gameKey: String,
    val console: ConsoleId,
    val title: String,
    val region: String? = null,
    /** Serial / title ID when known (ULUS10041, GMSE, R3ME…). */
    val titleId: String? = null,
    /** Box art URL (libretro-thumbnails), when one was found. */
    val artUrl: String? = null,
)

data class SaveUnit(
    /** Stable UUID; becomes the cloud folder name in stage 4. */
    val saveId: String,
    val gameKey: String,
    val emulatorId: String,
    val sourceId: Long,
    val kind: SaveKind,
    val slotLabel: String?,
    /** Path inside the source folder, '/'-separated. Local identity of the unit. */
    val relativePath: String,
    val isFolder: Boolean,
    val sizeBytes: Long,
    /** Max mtime of the file(s). Only a cache key for hashing — never a sync decision (design §7). */
    val lastModified: Long,
    val fileCount: Int,
    /** SHA-256 of the file, or of the canonical tree listing for folders (ADR-011). */
    val localHash: String,
    val presentLocally: Boolean = true,
    val lastSyncedVersionId: String? = null,
    val status: SyncStatus = SyncStatus.LOCAL_ONLY,
    val scannedAt: Long,
)

/** What the library screen shows per save. */
data class LibraryEntry(val unit: SaveUnit, val game: Game)
