package ua.jenchen.saveshelf.data.sync.di

import android.content.Context
import android.os.Build
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import ua.jenchen.saveshelf.core.files.FileAccess
import ua.jenchen.saveshelf.core.files.IoDispatcher
import ua.jenchen.saveshelf.core.sync.CloudProvider
import ua.jenchen.saveshelf.data.saves.IdGenerator
import ua.jenchen.saveshelf.data.sync.SyncEngine
import ua.jenchen.saveshelf.data.sync.BackupSettings
import ua.jenchen.saveshelf.data.sync.BackupStore
import ua.jenchen.saveshelf.data.sync.DeviceIdentity
import ua.jenchen.saveshelf.data.sync.FileBackupStore
import ua.jenchen.saveshelf.data.sync.Janitor
import ua.jenchen.saveshelf.data.sync.JanitorSchedule
import ua.jenchen.saveshelf.data.sync.RoomSyncIndex
import ua.jenchen.saveshelf.data.sync.SavePackager
import ua.jenchen.saveshelf.data.sync.StabilityCheck
import ua.jenchen.saveshelf.data.sync.SyncIndex
import java.io.File
import java.time.Clock
import java.util.UUID
import javax.inject.Singleton

/** Sync building blocks; the CloudProvider binding comes from :data:cloud (Google Drive). */
@Module
@InstallIn(SingletonComponent::class)
abstract class SyncModule {
    @Binds abstract fun syncIndex(impl: RoomSyncIndex): SyncIndex

    companion object {
        @Provides
        @Singleton
        fun backupStore(
            @ApplicationContext context: Context,
            clock: Clock,
            @IoDispatcher io: CoroutineDispatcher,
            settings: BackupSettings,
        ): BackupStore = FileBackupStore(File(context.filesDir, "backups"), clock, io) { settings.policy.value }

        /**
         * "AYN Odin3 · 1a2b3c4d": readable in the conflict dialog, unique per installation (a random
         * suffix kept in private prefs; a reinstall is a new device).
         */
        @Provides
        @Singleton
        fun deviceIdentity(@ApplicationContext context: Context): DeviceIdentity {
            val prefs = context.getSharedPreferences("saveshelf_device", Context.MODE_PRIVATE)
            val id = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
                prefs.edit().putString("device_id", it).apply()
            }
            val model = listOf(Build.MANUFACTURER, Build.MODEL).distinct().joinToString(" ").take(40)
            return DeviceIdentity { "$model · ${id.take(8)}" }
        }

        @Provides
        @Singleton
        fun syncEngine(
            index: SyncIndex,
            cloud: CloudProvider,
            accesses: List<@JvmSuppressWildcards FileAccess>,
            packager: SavePackager,
            backups: BackupStore,
            stability: StabilityCheck,
            clock: Clock,
            ids: IdGenerator,
            device: DeviceIdentity,
        ): SyncEngine = SyncEngine(index, cloud, accesses, packager, backups, stability, clock, ids, device)

        @Provides fun janitor(cloud: CloudProvider, clock: Clock): Janitor = Janitor(cloud, clock)

        @Provides
        @Singleton
        fun janitorSchedule(@ApplicationContext context: Context): JanitorSchedule {
            val prefs = context.getSharedPreferences("memorycard_janitor", Context.MODE_PRIVATE)
            return object : JanitorSchedule {
                override fun lastRun(): Long = prefs.getLong("last_run", 0)
                override fun markRun(at: Long) = prefs.edit().putLong("last_run", at).apply()
            }
        }

        @Provides fun packager(): SavePackager = SavePackager()

        @Provides fun stability(): StabilityCheck = StabilityCheck()
    }
}
