package com.example.gamesaveshelf.core.files.di

import com.example.gamesaveshelf.core.files.AllFilesAccess
import com.example.gamesaveshelf.core.files.AllFilesPermission
import com.example.gamesaveshelf.core.files.FileAccess
import com.example.gamesaveshelf.core.files.IoDispatcher
import com.example.gamesaveshelf.core.files.SafFileAccess
import com.example.gamesaveshelf.core.files.SafTreeGrants
import com.example.gamesaveshelf.core.files.ShizukuFileAccess
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

@Module
@InstallIn(SingletonComponent::class)
abstract class FilesModule {

    @Binds
    abstract fun safTreeGrants(impl: SafFileAccess): SafTreeGrants

    @Binds
    abstract fun allFilesPermission(impl: AllFilesAccess): AllFilesPermission

    companion object {
        @Provides
        @IoDispatcher
        fun ioDispatcher(): CoroutineDispatcher = Dispatchers.IO

        /** All access methods, in the order the UI shows them. */
        @Provides
        fun fileAccesses(saf: SafFileAccess, allFiles: AllFilesAccess, shizuku: ShizukuFileAccess): List<FileAccess> =
            listOf(saf, allFiles, shizuku)
    }
}
