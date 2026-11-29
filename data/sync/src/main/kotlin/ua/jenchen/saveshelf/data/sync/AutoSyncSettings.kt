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
    /**
     * Upload and download in the background every this many minutes, on a network; 0 = off. Every 15
     * minutes most runs only ask Drive what changed (see CloudChangeWatch); longer ones sync fully.
     */
    val intervalMinutes: Int = 0,
) {
    val any: Boolean get() = onAppOpen || afterEmulator || intervalMinutes > 0

    companion object {
        /** The choices offered; 15 minutes is the shortest periodic work Android allows. */
        val INTERVALS = listOf(0, 15, 60, 180, 360, 720, 1440)
    }
}

@Singleton
class AutoSyncSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("memorycard_autosync", Context.MODE_PRIVATE)
    private val _prefs = MutableStateFlow(
        AutoSyncPrefs(
            prefs.getBoolean(ON_OPEN, false),
            prefs.getBoolean(AFTER_EMULATOR, false),
            // 0.9.0 stored hours; read them once as minutes.
            if (prefs.contains(INTERVAL_MINUTES)) prefs.getInt(INTERVAL_MINUTES, 0) else prefs.getInt(INTERVAL_HOURS, 0) * 60,
        ),
    )
    val state: StateFlow<AutoSyncPrefs> = _prefs.asStateFlow()

    fun set(value: AutoSyncPrefs) {
        prefs.edit().putBoolean(ON_OPEN, value.onAppOpen).putBoolean(AFTER_EMULATOR, value.afterEmulator)
            .putInt(INTERVAL_MINUTES, value.intervalMinutes).remove(INTERVAL_HOURS).apply()
        _prefs.value = value
    }

    private companion object {
        const val ON_OPEN = "on_app_open"
        const val AFTER_EMULATOR = "after_emulator"
        const val INTERVAL_HOURS = "interval_hours"
        const val INTERVAL_MINUTES = "interval_minutes"
    }
}
