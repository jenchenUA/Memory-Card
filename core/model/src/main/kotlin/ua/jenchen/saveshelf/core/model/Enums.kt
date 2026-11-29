package ua.jenchen.saveshelf.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ConsoleId {
    @SerialName("nes") NES,
    @SerialName("snes") SNES,
    @SerialName("genesis") GENESIS,
    @SerialName("gb") GB,
    @SerialName("gbc") GBC,
    @SerialName("gba") GBA,
    @SerialName("n64") N64,
    @SerialName("nds") NDS,
    @SerialName("n3ds") N3DS,
    @SerialName("gamecube") GAMECUBE,
    @SerialName("wii") WII,
    @SerialName("wiiu") WIIU,
    @SerialName("switch") SWITCH,
    @SerialName("ps1") PS1,
    @SerialName("ps2") PS2,
    @SerialName("psp") PSP,
    @SerialName("dreamcast") DREAMCAST,
    @SerialName("unknown") UNKNOWN,
}

@Serializable
enum class SaveKind {
    /** Battery / SRAM save: .srm, .sav… */
    @SerialName("battery") BATTERY,
    /** Emulator save state — tied to emulator version. */
    @SerialName("state") STATE,
    /** Memory card image: .mcd, .mcr, .ps2… */
    @SerialName("memoryCard") MEMORY_CARD,
    /** A folder per game (PPSSPP SAVEDATA, 3DS/Switch title dirs) — packed into zip later. */
    @SerialName("folder") FOLDER,
}

/**
 * Category of the location. Paths in [SaveCandidate.path] are ALWAYS relative to the root of the
 * primary shared storage (/storage/emulated/0); the root only says which access rules apply.
 */
@Serializable
enum class StorageRoot {
    /** /sdcard/<anything except Android/data|obb> — reachable via SAF or All files access. */
    @SerialName("sharedStorage") SHARED_STORAGE,
    /** /sdcard/Android/data/<pkg>/… — closed for other apps on Android 11+. */
    @SerialName("appSpecificExternal") APP_SPECIFIC_EXTERNAL,
}

/** What the profile author believes is needed to reach the path. */
@Serializable
enum class AccessRequirement {
    @SerialName("none") NONE,
    @SerialName("saf") SAF,
    @SerialName("allFiles") ALL_FILES,
    @SerialName("shizuku") SHIZUKU,
    @SerialName("root") ROOT,
}

@Serializable
enum class VerificationStatus {
    @SerialName("verified") VERIFIED,
    @SerialName("unverified") UNVERIFIED,
}

/** Where a candidate path came from. */
@Serializable
enum class CandidateOrigin {
    @SerialName("profile") PROFILE,
    @SerialName("config") CONFIG,
    @SerialName("user") USER,
}

/** Concrete mechanism the app uses to read files. */
@Serializable
enum class AccessMethod {
    @SerialName("saf") SAF,
    @SerialName("allFiles") ALL_FILES,
    @SerialName("shizuku") SHIZUKU,
}
