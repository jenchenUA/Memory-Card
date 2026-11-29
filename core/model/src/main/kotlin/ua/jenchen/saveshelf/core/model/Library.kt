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
    /** For a memory card image: the game saves inside it (PS1, PS2). Null for other saves or unknown formats. */
    val card: CardContents? = null,
)

/** One game's save inside a memory card image (a PS2 card folder, a PS1 card file). */
@kotlinx.serialization.Serializable
data class CardSave(
    /** The save's name on the card, e.g. "BASLUS-20685AE2"; unique on one card. */
    val folder: String,
    /** From the save's own header, normalised ("Ape Escape 2"); null when it has no readable title. */
    val title: String? = null,
    /** Serial derived from the folder ("SLUS-20685"), when it looks like one. */
    val gameCode: String? = null,
    val modified: Long = 0,
    val sizeBytes: Long = 0,
    /** Which console's card this is; PS2 for cards read before PS1 cards were. */
    val console: ConsoleId = ConsoleId.PS2,
    /**
     * [title] is a disc image's name (here or, through the cloud, on another device) rather than the
     * save's own label ("SILENT HILL 3 File"): it is kept when the card is read again.
     */
    val titleFromDisc: Boolean = false,
)

/** What a memory card image holds. An unformatted card (never used by the emulator) holds nothing. */
@kotlinx.serialization.Serializable
data class CardContents(val formatted: Boolean, val saves: List<CardSave> = emptyList())

/**
 * What the library screen shows per tile: a save, or one game's save inside a memory card ([cardSave]).
 * Several entries can share one [unit] (one card file); [key] tells them apart.
 */
data class LibraryEntry(val unit: SaveUnit, val game: Game, val cardSave: CardSave? = null) {
    val key: String get() = cardSave?.let { "${unit.saveId}/${it.folder}" } ?: unit.saveId
}
