package ua.jenchen.saveshelf.core.files.di

import ua.jenchen.saveshelf.core.files.AllFilesAccess
import ua.jenchen.saveshelf.core.files.AllFilesPermission
import ua.jenchen.saveshelf.core.files.FileAccess
import ua.jenchen.saveshelf.core.files.IoDispatcher
import ua.jenchen.saveshelf.core.files.SafFileAccess
import ua.jenchen.saveshelf.core.files.SafTreeGrants
import ua.jenchen.saveshelf.core.files.ShizukuFileAccess
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.time.Clock

@Module
@InstallIn(SingletonComponent::class)
abstract class FilesModule {

    @Binds
    abstract fun safTreeGrants(impl: SafFileAccess): SafTreeGrants

    @Binds
    abstract fun allFilesPermission(impl: AllFilesAccess): AllFilesPermission

    companion object {
        @Provides
        fun clock(): Clock = Clock.systemDefaultZone()

        @Provides
        @IoDispatcher
        fun ioDispatcher(): CoroutineDispatcher = Dispatchers.IO

        /** All access methods, in the order the UI shows them. */
        @Provides
        fun fileAccesses(saf: SafFileAccess, allFiles: AllFilesAccess, shizuku: ShizukuFileAccess): List<FileAccess> =
            listOf(saf, allFiles, shizuku)
    }
}
