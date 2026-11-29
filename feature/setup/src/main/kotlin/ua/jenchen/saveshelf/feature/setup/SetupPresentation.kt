package ua.jenchen.saveshelf.feature.setup

import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind

/**
 * What the folder list shows up front: folders that are ticked, exist, or only wait for access.
 * Everything else — places where the emulator's folder doesn't exist on this device, save states —
 * goes under "Other places", so a card isn't a wall of "not reachable" rows.
 */
internal fun SetupEmulator.mainRows(): List<SetupRow> = rows.filter { it.isMain() }

internal fun SetupEmulator.otherRows(): List<SetupRow> = rows.filterNot { it.isMain() }

private fun SetupRow.isMain(): Boolean =
    selected || needsSafGrant || (method != null && candidate.kind != SaveKind.STATE)

/** Saves in the ticked folders of a card. */
internal fun SetupEmulator.selectedSaves(): Int = rows.filter { it.selected }.sumOf { it.savesFound }

private val LONG_ID = Regex("^[0-9a-fA-F]{32}$")

/**
 * The path as people read it: no leading slash, trailing spaces of folder names trimmed, and runs
 * of 32-character IDs (3DS: Nintendo 3DS/000…000/000…000/title) folded into "…".
 */
internal fun SaveCandidate.shortPath(): String {
    val out = mutableListOf<String>()
    for (segment in path.split('/').filter { it.isNotBlank() }.map { it.trim() }) {
        if (LONG_ID.matches(segment)) {
            if (out.lastOrNull() != "…") out += "…"
        } else {
            out += segment
        }
    }
    return out.joinToString("/")
}
