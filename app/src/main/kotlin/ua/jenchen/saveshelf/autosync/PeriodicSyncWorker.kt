package ua.jenchen.saveshelf.autosync

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import ua.jenchen.saveshelf.data.cloud.DriveConnection
import ua.jenchen.saveshelf.data.cloud.GoogleDriveAuth
import ua.jenchen.saveshelf.data.sync.AutoSyncSettings
import ua.jenchen.saveshelf.data.sync.CloudChangeWatch
import ua.jenchen.saveshelf.data.sync.SyncRepository
import java.util.concurrent.TimeUnit

/**
 * "On a schedule": the same automatic sync as after an emulator closes, every few hours, run by
 * WorkManager — only with a network and enough battery, and it survives reboots. Results show up as
 * the usual auto-sync notification; a failure (offline, Drive hiccup) is simply tried next time.
 */
class PeriodicSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun sync(): SyncRepository
        fun auth(): GoogleDriveAuth
        fun settings(): AutoSyncSettings
        fun changes(): CloudChangeWatch
    }

    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
        if (deps.auth().connection.value !is DriveConnection.Connected) return Result.success()
        return try {
            val frequent = deps.settings().state.value.intervalMinutes in 1 until 60
            if (frequent && !deps.changes().shouldSync()) {
                Log.i(TAG, "Scheduled check: nothing new in the cloud")
                return Result.success()
            }
            Log.i(TAG, "Scheduled sync")
            AutoSyncNotifier(applicationContext).result(deps.sync().autoSync())
            deps.changes().fullSyncDone()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Scheduled sync failed", e)
            Result.success() // the next period tries again; no retry storm while offline
        }
    }

    companion object {
        private const val TAG = "MemoryCardAutoSync"
        private const val WORK = "memorycard_periodic_sync"

        private const val PREFS = "memorycard_autosync_schedule"
        private const val SCHEDULED_MINUTES = "scheduled_minutes"

        /**
         * Runs every [minutes] minutes (0 cancels), the first time soon after it is turned on. The same interval as before keeps the running schedule —
         * the app calls this on every start, and restarting the countdown each time would mean a sync
         * "every 6 hours" never comes for someone who opens the app often. A new interval replaces it.
         */
        fun schedule(context: Context, minutes: Int) {
            val work = WorkManager.getInstance(context)
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (minutes <= 0) {
                work.cancelUniqueWork(WORK)
                prefs.edit().remove(SCHEDULED_MINUTES).apply()
                return
            }
            val policy = if (prefs.getInt(SCHEDULED_MINUTES, 0) == minutes) ExistingPeriodicWorkPolicy.KEEP else ExistingPeriodicWorkPolicy.UPDATE
            val request = PeriodicWorkRequestBuilder<PeriodicSyncWorker>(minutes.toLong(), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
                .build()
            work.enqueueUniquePeriodicWork(WORK, policy, request)
            prefs.edit().putInt(SCHEDULED_MINUTES, minutes).apply()
        }
    }
}
