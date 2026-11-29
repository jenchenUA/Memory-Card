package ua.jenchen.saveshelf.data.sync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decides whether a frequent scheduled run (every 15 minutes) should do a full sync. Most runs only
 * read the Drive changes feed — one small request — and stop when no other device uploaded anything
 * new; a full sync (which scans every save folder) runs on news, and at least once an hour anyway so
 * this device's own changes still go up.
 */
@Singleton
class CloudChangeWatch @Inject constructor(
    @ApplicationContext context: Context,
    private val engine: SyncEngine,
    private val clock: Clock,
) {
    private val prefs = context.getSharedPreferences("memorycard_changes", Context.MODE_PRIVATE)

    suspend fun shouldSync(): Boolean {
        val token = prefs.getString(TOKEN, null)
        if (token != null && clock.millis() - prefs.getLong(LAST_FULL, 0) < FULL_EVERY_MS) {
            val (news, next) = engine.cloudNews(token)
            prefs.edit().putString(TOKEN, next).apply()
            return news
        }
        if (token == null) prefs.edit().putString(TOKEN, engine.cloudNews(null).second).apply()
        return true
    }

    /** A full sync finished: the next hour can rely on the changes feed. */
    fun fullSyncDone() = prefs.edit().putLong(LAST_FULL, clock.millis()).apply()

    private companion object {
        const val TOKEN = "token"
        const val LAST_FULL = "last_full"
        const val FULL_EVERY_MS = 60 * 60_000L
    }
}
