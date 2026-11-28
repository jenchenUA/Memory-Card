package ua.jenchen.saveshelf.feature.library

import android.content.Context
import androidx.annotation.StringRes

/** Text for the user decided in a ViewModel and resolved in the UI, in the current language. */
sealed interface UiText {
    /** Text from elsewhere (an error message, a file path) shown as is. */
    data class Raw(val text: String) : UiText

    data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText

    /** Several parts joined with " · ". */
    data class Joined(val parts: List<UiText>) : UiText

    fun resolve(context: Context): String = when (this) {
        is Raw -> text
        is Res -> context.getString(id, *args.map { if (it is UiText) it.resolve(context) else it }.toTypedArray())
        is Joined -> parts.joinToString(" · ") { it.resolve(context) }
    }
}

fun text(@StringRes id: Int, vararg args: Any): UiText = UiText.Res(id, args.toList())
