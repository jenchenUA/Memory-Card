package ua.jenchen.saveshelf.autosync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import ua.jenchen.saveshelf.data.cloud.DriveConnection
import ua.jenchen.saveshelf.data.cloud.GoogleDriveAuth
import ua.jenchen.saveshelf.data.sync.AutoSyncSettings
import ua.jenchen.saveshelf.feature.library.autosync.UsageAccess
import javax.inject.Inject
import javax.inject.Singleton

/** Runs the emulator watcher exactly when it can do something: setting on, Usage access granted, Drive connected. */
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
    }
}
