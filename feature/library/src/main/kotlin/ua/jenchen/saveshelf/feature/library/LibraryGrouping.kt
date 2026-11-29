package ua.jenchen.saveshelf.feature.library

import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.LibraryEntry

/** One game on a console shelf, with all its save units (slots, memory card files…). */
data class GameGroup(val game: Game, val entries: List<LibraryEntry>) {
    val totalBytes: Long get() = entries.sumOf { it.unit.sizeBytes }
    val missingLocally: Boolean get() = entries.all { !it.unit.presentLocally }
}

data class ConsoleShelf(val console: ConsoleId, val games: List<GameGroup>)

/** Pure grouping: console shelves in a fixed order (unknown last), games by title. */
object LibraryGrouping {
    private val ORDER = listOf(
        ConsoleId.NES, ConsoleId.SNES, ConsoleId.GENESIS, ConsoleId.GB, ConsoleId.GBC, ConsoleId.GBA, ConsoleId.N64,
        ConsoleId.NDS, ConsoleId.N3DS, ConsoleId.GAMECUBE, ConsoleId.WII, ConsoleId.WIIU, ConsoleId.SWITCH,
        ConsoleId.PS1, ConsoleId.PS2, ConsoleId.PSP, ConsoleId.DREAMCAST, ConsoleId.UNKNOWN,
    )

    fun group(entries: List<LibraryEntry>): List<ConsoleShelf> =
        entries.groupBy { it.game.console }
            .map { (console, list) ->
                ConsoleShelf(
                    console,
                    list.groupBy { it.game.gameKey }
                        .map { (_, units) -> GameGroup(units.first().game, units.sortedBy { it.unit.slotLabel ?: "" }) }
                        .sortedBy { it.game.title.lowercase() },
                )
            }
            .sortedBy { ORDER.indexOf(it.console).let { i -> if (i < 0) Int.MAX_VALUE else i } }
}

@androidx.compose.runtime.Composable
fun ConsoleId.displayName(): String = when (this) {
    ConsoleId.NES -> "NES"
    ConsoleId.SNES -> "Super Nintendo"
    ConsoleId.GENESIS -> "Sega Genesis / Mega Drive"
    ConsoleId.GB -> "Game Boy"
    ConsoleId.GBC -> "Game Boy Color"
    ConsoleId.GBA -> "Game Boy Advance"
    ConsoleId.N64 -> "Nintendo 64"
    ConsoleId.NDS -> "Nintendo DS"
    ConsoleId.N3DS -> "Nintendo 3DS"
    ConsoleId.GAMECUBE -> "GameCube"
    ConsoleId.WII -> "Wii"
    ConsoleId.WIIU -> "Wii U"
    ConsoleId.SWITCH -> "Nintendo Switch"
    ConsoleId.PS1 -> "PlayStation"
    ConsoleId.PS2 -> "PlayStation 2"
    ConsoleId.PSP -> "PSP"
    ConsoleId.DREAMCAST -> "Dreamcast"
    ConsoleId.UNKNOWN -> androidx.compose.ui.res.stringResource(R.string.console_other)
}
