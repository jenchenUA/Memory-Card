package ua.jenchen.saveshelf.feature.library.display

import android.app.Presentation
import android.content.Context
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.savedstate.compose.LocalSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * The second screen of a dual-screen device (AYN Thor: 1920×1080 on top, 1240×1080 below), or
 * null. Only when we run on the main display — started on the small screen, the app keeps to it.
 * Follows displays being added, removed or switched off.
 */
@Composable
fun rememberCompanionDisplay(): Display? {
    val context = LocalContext.current
    val view = LocalView.current
    val displays = remember(context) { context.getSystemService(DisplayManager::class.java) }
    var displayId by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(displays, view) {
        fun pick() {
            displayId = companionFor(view.display, displays.displays.toList())?.displayId
        }
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) = pick()
            override fun onDisplayRemoved(id: Int) = pick()
            override fun onDisplayChanged(id: Int) = pick()
        }
        pick()
        displays.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { displays.unregisterDisplayListener(listener) }
    }
    return displayId?.let(displays::getDisplay)
}

/**
 * Any display that allows presentations. Not DISPLAY_CATEGORY_PRESENTATION: that list keeps only
 * external, wireless and virtual displays, and the Thor's lower screen is a built-in one.
 */
private fun companionFor(current: Display?, candidates: List<Display>): Display? {
    if (current == null || current.displayId != Display.DEFAULT_DISPLAY) return null
    return candidates.firstOrNull {
        it.displayId != current.displayId &&
            it.flags and Display.FLAG_PRESENTATION != 0 &&
            it.flags and Display.FLAG_PRIVATE == 0 &&
            it.state != Display.STATE_OFF
    }
}

/**
 * Shows [content] on [display] while the screen is started. The window never takes focus, so the
 * gamepad keeps driving the main screen; touches on the second screen still work.
 * [onUnavailable] is called when the system refuses the display.
 */
@Composable
fun CompanionScreen(display: Display, onUnavailable: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val savedStateOwner = LocalSavedStateRegistryOwner.current
    val viewModelOwner = LocalViewModelStoreOwner.current
    val currentContent = rememberUpdatedState(content)
    val currentOnUnavailable = rememberUpdatedState(onUnavailable)
    val started by lifecycleOwner.lifecycle.currentStateAsState()
    if (!started.isAtLeast(Lifecycle.State.STARTED)) return
    DisposableEffect(display.displayId) {
        val presentation = CompanionPresentation(context, display)
        val view = ComposeView(withLocalesOf(context, presentation.context)).apply { setContent { currentContent.value() } }
        presentation.setContentView(view)
        presentation.window?.decorView?.apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(savedStateOwner)
            viewModelOwner?.let { setViewTreeViewModelStoreOwner(it) }
        }
        presentation.window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        val shown = runCatching { presentation.show() }.isSuccess
        if (!shown) currentOnUnavailable.value()
        onDispose { if (shown) presentation.dismiss() }
    }
}

private class CompanionPresentation(context: Context, display: Display) : Presentation(context, display)

/**
 * [display]'s context in the app's languages: a presentation's display context starts from the
 * system configuration, so a language picked for the app alone (Android 13+) would be lost there.
 */
private fun withLocalesOf(app: Context, display: Context): Context {
    val config = Configuration(display.resources.configuration).apply { setLocales(app.resources.configuration.locales) }
    return ContextThemeWrapper(display, display.theme).apply { applyOverrideConfiguration(config) }
}
