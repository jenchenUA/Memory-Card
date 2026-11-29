package ua.jenchen.saveshelf.autosync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import ua.jenchen.saveshelf.MainActivity
import ua.jenchen.saveshelf.R
import ua.jenchen.saveshelf.data.sync.Outcome
import ua.jenchen.saveshelf.data.sync.RESOLVED_BY_DATE
import ua.jenchen.saveshelf.data.sync.SyncReport
import ua.jenchen.saveshelf.feature.library.R as LibR

/** Notifications of automatic sync: the quiet "watching" one, and results worth knowing. */
class AutoSyncNotifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun createChannels() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_WATCH, context.getString(LibR.string.autosync_channel_watch), NotificationManager.IMPORTANCE_MIN),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULT, context.getString(LibR.string.autosync_channel_result), NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun watching() = NotificationCompat.Builder(context, CHANNEL_WATCH)
        .setSmallIcon(R.drawable.ic_stat_sync)
        .setContentTitle(context.getString(LibR.string.autosync_watching))
        .setContentIntent(openApp())
        .setOngoing(true)
        .setShowWhen(false)
        .build()

    /** Shows what an automatic sync did; nothing for a sync that found everything in place. */
    @android.annotation.SuppressLint("MissingPermission") // checked by areNotificationsEnabled
    fun result(report: SyncReport) {
        val up = report.count(Outcome.UPLOADED)
        val down = report.count(Outcome.DOWNLOADED)
        val conflicts = report.count(Outcome.SKIPPED_CONFLICT)
        val byDate = report.results.count { it.message == RESOLVED_BY_DATE }
        val problems = report.count(Outcome.FAILED) + report.count(Outcome.SKIPPED_BUSY)
        if (up + down + byDate + conflicts + problems == 0 || !manager.areNotificationsEnabled()) return
        val text = buildList {
            if (up > 0) add(context.getString(LibR.string.msg_pushed, up))
            if (down > 0) add(context.getString(LibR.string.msg_pulled, down))
            if (byDate > 0) add(context.getString(LibR.string.msg_report_by_date, byDate))
            if (conflicts > 0) add(context.getString(LibR.string.msg_report_conflicts, conflicts))
            if (problems > 0) add(context.getString(LibR.string.msg_report_failed, problems))
        }.joinToString(" · ")
        val title = context.getString(if (conflicts + problems > 0) LibR.string.autosync_attention else LibR.string.autosync_done)
        manager.notify(
            ID_RESULT,
            NotificationCompat.Builder(context, CHANNEL_RESULT)
                .setSmallIcon(R.drawable.ic_stat_sync)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val CHANNEL_WATCH = "autosync_watch"
        const val CHANNEL_RESULT = "autosync_result"
        const val ID_WATCH = 1
        const val ID_RESULT = 2
    }
}
