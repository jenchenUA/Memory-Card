package ua.jenchen.saveshelf.core.sync

import kotlinx.serialization.Serializable
import ua.jenchen.saveshelf.core.model.SaveFamily
import ua.jenchen.saveshelf.core.model.SaveKind
import java.io.InputStream

/**
 * One immutable version of a save in the cloud (design §6: versions are created, never overwritten).
 *
 * [contentHash] is what devices compare (a file's SHA-256, or a folder's tree hash — ADR-011), so it
 * is equal for equal content regardless of packaging. [blobSha256] is the SHA-256 of the uploaded
 * bytes and is only used to verify a download before it replaces anything locally.
 */
@Serializable
data class VersionMeta(
    val versionId: String,
    val saveId: String,
    /** Empty for the first version; two entries for a version that resolves a conflict between two heads. */
    val parentVersionIds: List<String>,
    val contentHash: String,
    val blobSha256: String,
    val sizeBytes: Long,
    val deviceId: String,
    val createdAt: Long,
    /**
     * When the save itself was last written (file mtime; for a memory card, its newest game save),
     * by the uploading device's clock. 0 for versions uploaded before this existed. Used only to pick
     * the newer side of a conflict, never to decide whether there is one.
     */
    val savedAt: Long = 0,
)

/**
 * Labels for a cloud save (design §6 meta.json). [matchKey] lets a device that scanned the same save
 * under a different local id find it: (emulatorId, gameKey, kind, slot) — design §5.
 */
@Serializable
data class SaveMeta(
    val saveId: String,
    val matchKey: String,
    val emulatorId: String,
    val gameKey: String,
    val kind: SaveKind,
    val slotLabel: String? = null,
    val title: String? = null,
    /** True for a folder unit: blobs are deterministic zips that must be unpacked. */
    val isFolder: Boolean = false,
    /** Path inside the emulator's save folder ("mGBA/Game.srm", "ULUS10041DATA00"): where a new device puts it. */
    val relativePath: String? = null,
    /** Deleted "from the cloud" (design §11); blobs are kept until the janitor removes them. */
    val tombstone: Boolean = false,
    /** When the tombstone was set; the janitor removes the save some time after. */
    val deletedAt: Long? = null,
    /** Deleted "everywhere": other devices remove their local copy on Pull, if they did not change it. */
    val deleteEverywhere: Boolean = false,
    /**
     * Retired because it was a second copy of the same save ([mergedInto] is the one kept), e.g. one
     * game's file uploaded from Citra and from Azahar. Devices that synced it move to the kept save.
     */
    val mergedInto: String? = null,
    /**
     * Memory cards: game serial → name of its disc image ("SLUS-20622" → "Silent Hill 3"), from the
     * devices that have the discs, so the others don't show the saves' own labels.
     */
    val gameTitles: Map<String, String> = emptyMap(),
)

data class RemoteSave(val meta: SaveMeta, val versions: List<VersionMeta>)

/** Saves changed since the token passed to [CloudProvider.listChanges]; [nextToken] is used next time. */
data class ChangePage(val saves: List<RemoteSave>, val nextToken: String)

/** Cloud storage behind an interface (design §3, §6): Drive in production, a fake in tests. */
interface CloudProvider {
    /** Full listing when [token] is null, otherwise only saves changed since then. */
    suspend fun listChanges(token: String?): ChangePage

    /** Writes meta.json (labels, tombstone). Creates the save folder if needed. */
    suspend fun putMeta(meta: SaveMeta)

    /**
     * Stores a new immutable version. Fails if [version] with this id already exists — versions are
     * never overwritten. [data] must hash to [VersionMeta.blobSha256]; the provider may verify it.
     */
    suspend fun upload(version: VersionMeta, data: InputStream)

    /** Opens the blob of [versionId]. The caller verifies [VersionMeta.blobSha256]. */
    suspend fun download(saveId: String, versionId: String): InputStream

    /** Removes one old version for good. Only the janitor calls this; a missing version is fine. */
    suspend fun deleteVersion(saveId: String, versionId: String)

    /** Removes a save — every version, then its meta — for good. Only the janitor calls this. */
    suspend fun deleteSave(saveId: String)
}

/**
 * (emulator family, gameKey, kind, slot) as one string, see [SaveMeta.matchKey]. The family keeps the
 * key of an emulator that has none ("melonds|…") and gives its forks the same one ([SaveFamily]).
 */
fun matchKey(emulatorId: String, gameKey: String, kind: SaveKind, slotLabel: String?): String =
    listOf(SaveFamily.of(emulatorId), gameKey, kind.name, slotLabel.orEmpty()).joinToString("|")
