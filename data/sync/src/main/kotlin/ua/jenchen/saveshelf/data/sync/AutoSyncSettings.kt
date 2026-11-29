package ua.jenchen.saveshelf.data.sync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** When Memory Card syncs on its own (design §8 automatic modes). Both are off until the user turns them on. */
data class AutoSyncPrefs(
    /** Upload and download every time the library opens. */
    val onAppOpen: Boolean = false,
    /** Upload and download shortly after an emulator leaves the screen (needs Usage access). */
    val afterEmulator: Boolean = false,
    /** Upload and download in the background every this many hours, on a network; 0 = off. */
    val intervalHours: Int = 0,
) {
    val any: Boolean get() = onAppOpen || afterEmulator || intervalHours > 0

    companion object {
        /** The choices offered; Android runs periodic work at most every 15 minutes, hours suit saves. */
        val INTERVALS = listOf(0, 1, 3, 6, 12, 24)
    }
}

@Singleton
class AutoSyncSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("memorycard_autosync", Context.MODE_PRIVATE)
    private val _prefs = MutableStateFlow(
        AutoSyncPrefs(prefs.getBoolean(ON_OPEN, false), prefs.getBoolean(AFTER_EMULATOR, false), prefs.getInt(INTERVAL_HOURS, 0)),
    )
    val state: StateFlow<AutoSyncPrefs> = _prefs.asStateFlow()

    fun set(value: AutoSyncPrefs) {
        prefs.edit().putBoolean(ON_OPEN, value.onAppOpen).putBoolean(AFTER_EMULATOR, value.afterEmulator)
            .putInt(INTERVAL_HOURS, value.intervalHours).apply()
        _prefs.value = value
    }

    private companion object {
        const val ON_OPEN = "on_app_open"
        const val AFTER_EMULATOR = "after_emulator"
        const val INTERVAL_HOURS = "interval_hours"
    }
}
