package ua.jenchen.saveshelf.autosync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import ua.jenchen.saveshelf.data.cloud.DriveConnection
import ua.jenchen.saveshelf.data.cloud.GoogleDriveAuth
import ua.jenchen.saveshelf.data.sync.AutoSyncSettings
import ua.jenchen.saveshelf.feature.library.autosync.UsageAccess
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs the emulator watcher exactly when it can do something (setting on, Usage access granted, Drive
 * connected), and keeps the scheduled sync in step with its setting.
 */
@Singleton
class AutoSyncController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: AutoSyncSettings,
    private val auth: GoogleDriveAuth,
) {
    fun update() {
        val wanted = settings.state.value.afterEmulator &&
            UsageAccess.granted(context) &&
            auth.connection.value is DriveConnection.Connected
        if (wanted) EmulatorWatchService.start(context) else EmulatorWatchService.stop(context)
        val minutes = settings.state.value.intervalMinutes.takeIf { auth.connection.value is DriveConnection.Connected } ?: 0
        if (minutes != scheduledMinutes) {
            PeriodicSyncWorker.schedule(context, minutes)
            scheduledMinutes = minutes
        }
    }

    /** What this process last asked WorkManager for; -1 = not yet, so the first update always applies it. */
    private var scheduledMinutes = -1
}
