package ua.jenchen.saveshelf.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.model.SyncStatus

@Entity(tableName = "save_sources")
data class SaveSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val emulatorId: String,
    /** SaveCandidate as JSON (snapshot taken in the setup wizard). */
    val candidateJson: String,
    val method: AccessMethod,
    val enabled: Boolean,
    val createdAt: Long,
)

@Entity(tableName = "games")
data class GameEntity(
    @PrimaryKey val gameKey: String,
    val console: ConsoleId,
    val title: String,
    val region: String?,
    val titleId: String?,
    /** Local art cache path (stage 5). */
    val artPath: String? = null,
)

@Entity(
    tableName = "save_units",
    foreignKeys = [
        ForeignKey(entity = SaveSourceEntity::class, parentColumns = ["id"], childColumns = ["sourceId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["sourceId", "relativePath"], unique = true),
        // Cross-device matching key (design §5), used by sync in stage 3.
        Index(value = ["emulatorId", "gameKey", "kind", "slotLabel"]),
        Index(value = ["gameKey"]),
    ],
)
data class SaveUnitEntity(
    @PrimaryKey val saveId: String,
    val gameKey: String,
    val emulatorId: String,
    val sourceId: Long,
    val kind: SaveKind,
    val slotLabel: String?,
    val relativePath: String,
    val isFolder: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val fileCount: Int,
    val localHash: String,
    val presentLocally: Boolean,
    val lastSyncedVersionId: String?,
    val status: SyncStatus,
    val scannedAt: Long,
    /** CardContents as JSON for a memory card image (stage 7); null for other saves. */
    val cardJson: String? = null,
)

/**
 * Cloud versions this device has seen (design §6): the version graph and, through
 * SaveUnit.lastSyncedVersionId, the sync base B. Schema v2 (stage 3) replaced the v1 placeholder.
 */
@Entity(tableName = "save_versions", indices = [Index("saveId")])
data class SaveVersionEntity(
    @PrimaryKey val versionId: String,
    val saveId: String,
    /** Comma-separated parent ids (ids are UUIDs); empty for a first version. */
    val parentVersionIds: String,
    /** File SHA-256 or folder tree hash — what devices compare. */
    val contentHash: String,
    /** SHA-256 of the uploaded blob, verified on download. */
    val blobSha256: String,
    val sizeBytes: Long,
    val deviceId: String,
    val createdAt: Long,
)

/** A save removed from this device only (design §11): Pull does not bring it back until un-hidden. */
@Entity(tableName = "hidden_saves")
data class HiddenSaveEntity(
    @PrimaryKey val saveId: String,
    val hiddenAt: Long,
)
