package ua.jenchen.saveshelf.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import ua.jenchen.saveshelf.core.model.LibraryEntry

/** "Card Mcd001" for a game's save inside a memory card image. */
internal fun LibraryEntry.cardName(): String? =
    cardSave?.let { unit.relativePath.substringAfterLast('/').substringBeforeLast('.') }

/**
 * For a save inside a memory card: which card, how many other saves share it, and that sync and
 * deletion work on the whole card (Memory Card copies card files, it never edits them).
 */
@Composable
internal fun cardNote(entry: LibraryEntry): String? {
    val card = entry.cardName() ?: return null
    val others = (entry.unit.card?.saves?.size ?: 1) - 1
    return if (others <= 0) {
        stringResource(R.string.card_note_alone, card)
    } else {
        pluralStringResource(R.plurals.card_note_others, others, card, others)
    }
}
