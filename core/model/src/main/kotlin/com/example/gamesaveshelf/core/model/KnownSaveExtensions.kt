package com.example.gamesaveshelf.core.model

/** Extensions that commonly hold emulator saves. Used for validation and the "any folder" scan. */
object KnownSaveExtensions {
    val battery = setOf("srm", "sav", "sa1", "eep", "fla", "sra", "dsv", "rtc")
    val memoryCard = setOf("mcd", "mcr", "mc", "ps2", "gci", "raw", "vmp", "vmu")
    val state = setOf("state", "st0", "st1", "st2", "st3", "st4", "st5", "st6", "st7", "st8", "st9", "ppst", "sstate", "p2s", "dst", "ml1", "ml2")

    val all: Set<String> = battery + memoryCard + state

    fun kindOf(extension: String): SaveKind? = when (extension.lowercase()) {
        in battery -> SaveKind.BATTERY
        in memoryCard -> SaveKind.MEMORY_CARD
        in state -> SaveKind.STATE
        else -> if (extension.lowercase().matches(Regex("state\\d+"))) SaveKind.STATE else null
    }
}
