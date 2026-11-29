package ua.jenchen.saveshelf.autosync

import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ua.jenchen.saveshelf.data.cloud.DriveConnection
import ua.jenchen.saveshelf.data.cloud.GoogleDriveAuth
import ua.jenchen.saveshelf.data.emulators.EmulatorDetector
import ua.jenchen.saveshelf.data.sync.SyncRepository
import javax.inject.Inject

/**
 * Watches which app is in front (Usage access) and runs an automatic sync shortly after an
 * emulator is left. A foreground service with a silent notification, so Android keeps it alive;
 * it polls usage events every few seconds while the screen is on and rarely while it is off.
 */
@AndroidEntryPoint
class EmulatorWatchService : Service() {
    @Inject lateinit var sync: SyncRepository
    @Inject lateinit var detector: EmulatorDetector
    @Inject lateinit var auth: GoogleDriveAuth

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notifier = AutoSyncNotifier(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, AutoSyncNotifier.ID_WATCH, notifier.watching(), type)
        if (!started) {
            started = true
            scope.launch { watch(notifier) }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun watch(notifier: AutoSyncNotifier) {
        val usage = getSystemService(UsageStatsManager::class.java)
        val power = getSystemService(PowerManager::class.java)
        var packages = emulatorPackages()
        val tracker = EmulatorExitTracker({ it in packages })
        val cursor = UsageEventCursor(System.currentTimeMillis())
        var lastPackageRefresh = System.currentTimeMillis()
        val event = UsageEvents.Event()
        while (scope.isActive) {
            val now = System.currentTimeMillis()
            if (now - lastPackageRefresh > PACKAGES_REFRESH_MS) {
                packages = emulatorPackages()
                lastPackageRefresh = now
            }
            val events = usage.queryEvents(cursor.from(now), now)
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (!cursor.isNew(event.timeStamp, event.eventType, event.packageName, event.className, now)) continue
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> tracker.onResumed(event.packageName, event.timeStamp)
                    UsageEvents.Event.ACTIVITY_PAUSED -> tracker.onPaused(event.packageName, event.timeStamp)
                }
            }
            tracker.due(now)?.let { pkg -> syncAfter(pkg, notifier) }
            delay(if (power.isInteractive) POLL_SCREEN_ON_MS else POLL_SCREEN_OFF_MS)
        }
    }

    private suspend fun syncAfter(pkg: String, notifier: AutoSyncNotifier) {
        if (auth.connection.value !is DriveConnection.Connected) return
        try {
            Log.i(TAG, "Emulator $pkg was left: syncing")
            notifier.result(sync.autoSync())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Automatic sync failed", e) // offline etc.: the next exit or app start tries again
        }
    }

    private suspend fun emulatorPackages(): Set<String> =
        runCatching { detector.detectOnce().map { it.packageName }.toSet() }.getOrDefault(emptySet())

    companion object {
        private const val TAG = "MemoryCardAutoSync"
        private const val POLL_SCREEN_ON_MS = 10_000L
        private const val POLL_SCREEN_OFF_MS = 60_000L
        private const val PACKAGES_REFRESH_MS = 30 * 60_000L

        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, EmulatorWatchService::class.java)) }
                .onFailure { Log.w(TAG, "Could not start watching emulators", it) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, EmulatorWatchService::class.java))
        }
    }
}
