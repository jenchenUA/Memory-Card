package ua.jenchen.saveshelf

import android.app.Activity
import android.app.Application
import android.os.Bundle
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import ua.jenchen.saveshelf.autosync.AutoSyncController
import ua.jenchen.saveshelf.autosync.AutoSyncNotifier
import ua.jenchen.saveshelf.data.cloud.GoogleDriveAuth
import ua.jenchen.saveshelf.data.sync.AutoSyncSettings
import javax.inject.Inject

@HiltAndroidApp
class SaveShelfApp : Application() {
    @Inject lateinit var autoSync: AutoSyncController
    @Inject lateinit var autoSyncSettings: AutoSyncSettings
    @Inject lateinit var auth: GoogleDriveAuth

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        AutoSyncNotifier(this).createChannels()
        // Start or stop the emulator watcher whenever the setting or the Drive connection changes…
        scope.launch { combine(autoSyncSettings.state, auth.connection) { _, _ -> }.collect { autoSync.update() } }
        // …and when the user comes back from system settings, where Usage access is granted.
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = autoSync.update()
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
