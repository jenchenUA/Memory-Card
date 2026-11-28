package ua.jenchen.saveshelf.data.sync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** The user's backup policy (design §12 settings), kept in private preferences. */
@Singleton
class BackupSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("memorycard_backups", Context.MODE_PRIVATE)
    private val _policy = MutableStateFlow(
        BackupPolicy(prefs.getInt(KEEP, BackupPolicy().keepCount), prefs.getInt(DAYS, BackupPolicy().maxAgeDays)),
    )
    val policy: StateFlow<BackupPolicy> = _policy.asStateFlow()

    fun set(policy: BackupPolicy) {
        prefs.edit().putInt(KEEP, policy.keepCount).putInt(DAYS, policy.maxAgeDays).apply()
        _policy.value = policy
    }

    private companion object {
        const val KEEP = "keep_count"
        const val DAYS = "max_age_days"
    }
}
