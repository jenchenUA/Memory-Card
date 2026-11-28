package ua.jenchen.saveshelf.core.model

import kotlinx.serialization.Serializable

@Serializable
data class SaveCandidate(
    /** Relative to the primary shared storage root, e.g. "PSP/SAVEDATA". No leading slash. */
    val path: String,
    val root: StorageRoot = StorageRoot.SHARED_STORAGE,
    val kind: SaveKind,
    /** Expected file extensions without the dot (lowercase). Empty = use the known-extension list. */
    val extensions: List<String> = emptyList(),
    /** File names (case-insensitive) that match [extensions] but are not game saves, e.g. Dolphin's SRAM.raw. */
    val excludeFiles: List<String> = emptyList(),
    val needs: AccessRequirement = AccessRequirement.NONE,
    val verification: VerificationStatus = VerificationStatus.UNVERIFIED,
    val origin: CandidateOrigin = CandidateOrigin.PROFILE,
    val note: String? = null,
    /** Console for this location when the profile covers several (Dolphin: GameCube vs Wii). */
    val console: ConsoleId? = null,
    /** Overrides [EmulatorProfile.gameId] for this location (Dolphin GC uses .gci names, Wii uses title folders). */
    val gameId: GameIdStrategy? = null,
    /**
     * Storage volume UUID (e.g. "7DFF-AB72" for an SD card); null = primary shared storage.
     * [path] is then relative to that volume's root. Only user-added folders set it.
     */
    val volume: String? = null,
)

/** A key inside an emulator config file that points to a save directory. */
@Serializable
data class ConfigKey(val key: String, val kind: SaveKind)

@Serializable
data class ConfigHint(
    /** Relative to the primary shared storage root. */
    val path: String,
    val root: StorageRoot = StorageRoot.SHARED_STORAGE,
    /** Parser to use. Supported: "retroarchCfg". */
    val format: String,
    val keys: List<ConfigKey>,
)

@Serializable
data class GameIdStrategy(
    /** folderNamePrefix | fileNameStem | titleIdFolder | gciFile */
    val strategy: String,
    /** Regex, applied to the folder name (folderNamePrefix/titleIdFolder) or file stem. */
    val pattern: String? = null,
)

@Serializable
data class EmulatorProfile(
    val id: String,
    val displayName: String,
    val packages: List<String>,
    val consoles: List<ConsoleId>,
    val saveCandidates: List<SaveCandidate>,
    val configFiles: List<ConfigHint> = emptyList(),
    val gameId: GameIdStrategy = GameIdStrategy("fileNameStem"),
    val notes: String? = null,
)

@Serializable
data class EmulatorCatalogFile(
    val schemaVersion: Int,
    val profiles: List<EmulatorProfile>,
)

@Serializable
data class InstalledEmulator(
    val profile: EmulatorProfile,
    val packageName: String,
    val versionName: String?,
    val versionCode: Long,
)
