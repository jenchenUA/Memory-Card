package ua.jenchen.saveshelf.core.model

/**
 * Emulators whose save files are the same format and can stand in for each other. A save matches
 * its cloud copy by family, not by emulator, so a DS save made in melonDS on one device and in
 * WatermelonDS (a melonDS fork, `me.magnum.melondualds`) on another is one save with one history;
 * so is a 3DS save from Citra and from Azahar, and a PS2 memory card from NetherSX2 and from ARMSX2.
 */
object SaveFamily {
    private val families = mapOf(
        "watermelonds" to "melonds",
        // Azahar continues Citra: same save folders and files (data/00000001 + 00000001.metadata).
        "azahar" to "citra",
        // ARMSX2 is a PCSX2 fork: the same .ps2 memory card images as NetherSX2/AetherSX2.
        "armsx2" to "nethersx2",
    )

    fun of(emulatorId: String): String = families[emulatorId] ?: emulatorId
}
