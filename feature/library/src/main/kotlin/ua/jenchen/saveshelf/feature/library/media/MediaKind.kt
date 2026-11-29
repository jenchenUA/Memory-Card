package ua.jenchen.saveshelf.feature.library.media

import ua.jenchen.saveshelf.core.model.ConsoleId

/** The physical medium a console's games came on — each save is drawn as one (see [MediaIcon]). */
enum class MediaKind(val aspect: Float) {
    /** Tall ribbed grey cartridge (NES). */
    CARTRIDGE_TALL(0.78f),
    /** Wide grey cartridge with a label and grip ridges (SNES). */
    CARTRIDGE_WIDE(1.25f),
    /** Black cartridge with a top label (Genesis / Mega Drive). */
    CARTRIDGE_BLACK(0.95f),
    /** Small cartridge with a cut corner (Game Boy / Color). */
    CARTRIDGE_POCKET(0.88f),
    /** Short wide cartridge with a rounded top (Game Boy Advance). */
    CARTRIDGE_SHORT(1.45f),
    /** Grey cartridge with a trapezoid shoulder (Nintendo 64). */
    CARTRIDGE_TRAPEZOID(1.05f),
    /** Small flat game card (DS / 3DS / Switch). */
    GAME_CARD(0.85f),
    /** CD in a square jewel case (PlayStation, Dreamcast). */
    JEWEL_CASE(1.0f),
    /** Tall black DVD keep case (PlayStation 2). */
    DVD_CASE(0.72f),
    /** Small 8 cm optical disc (GameCube). */
    MINI_DISC(1.0f),
    /** White DVD keep case (Wii). */
    DVD_CASE_WHITE(0.72f),
    /** Blue keep case (Wii U). */
    DVD_CASE_BLUE(0.72f),
    /** UMD: disc in a shell with a rounded top (PSP). */
    UMD(0.92f),
    /** No known medium: a neutral data block. */
    GENERIC(1.0f),
}

fun ConsoleId.media(): MediaKind = when (this) {
    ConsoleId.NES -> MediaKind.CARTRIDGE_TALL
    ConsoleId.SNES -> MediaKind.CARTRIDGE_WIDE
    ConsoleId.GENESIS -> MediaKind.CARTRIDGE_BLACK
    ConsoleId.GB, ConsoleId.GBC -> MediaKind.CARTRIDGE_POCKET
    ConsoleId.GBA -> MediaKind.CARTRIDGE_SHORT
    ConsoleId.N64 -> MediaKind.CARTRIDGE_TRAPEZOID
    ConsoleId.NDS, ConsoleId.N3DS, ConsoleId.SWITCH -> MediaKind.GAME_CARD
    ConsoleId.PS1, ConsoleId.DREAMCAST -> MediaKind.JEWEL_CASE
    ConsoleId.PS2 -> MediaKind.DVD_CASE
    ConsoleId.GAMECUBE -> MediaKind.MINI_DISC
    ConsoleId.WII -> MediaKind.DVD_CASE_WHITE
    ConsoleId.WIIU -> MediaKind.DVD_CASE_BLUE
    ConsoleId.PSP -> MediaKind.UMD
    ConsoleId.UNKNOWN -> MediaKind.GENERIC
}
