package ua.jenchen.saveshelf.data.sync.di

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import ua.jenchen.saveshelf.core.files.IoDispatcher
import ua.jenchen.saveshelf.data.sync.BackupStore
import ua.jenchen.saveshelf.data.sync.DeviceIdentity
import ua.jenchen.saveshelf.data.sync.FileBackupStore
import ua.jenchen.saveshelf.data.sync.RoomSyncIndex
import ua.jenchen.saveshelf.data.sync.SavePackager
import ua.jenchen.saveshelf.data.sync.StabilityCheck
import ua.jenchen.saveshelf.data.sync.SyncIndex
import java.io.File
import java.time.Clock
import java.util.UUID
import javax.inject.Singleton

/**
 * Sync building blocks. SyncEngine itself is wired in stage 4, together with the Drive CloudProvider.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class SyncModule {
    @Binds abstract fun syncIndex(impl: RoomSyncIndex): SyncIndex

    companion object {
        @Provides
        @Singleton
        fun backupStore(@ApplicationContext context: Context, clock: Clock, @IoDispatcher io: CoroutineDispatcher): BackupStore =
            FileBackupStore(File(context.filesDir, "backups"), clock, io)

        /** Random id generated on first use and kept in private prefs; a reinstall is a new device. */
        @Provides
        @Singleton
        fun deviceIdentity(@ApplicationContext context: Context): DeviceIdentity {
            val prefs = context.getSharedPreferences("saveshelf_device", Context.MODE_PRIVATE)
            val id = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
                prefs.edit().putString("device_id", it).apply()
            }
            return DeviceIdentity { id }
        }

        @Provides fun packager(): SavePackager = SavePackager()

        @Provides fun stability(): StabilityCheck = StabilityCheck()
    }
}
