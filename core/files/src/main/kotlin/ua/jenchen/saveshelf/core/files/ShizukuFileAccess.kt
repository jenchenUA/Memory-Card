package ua.jenchen.saveshelf.core.files

import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.StorageRoot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Placeholder: Shizuku mode for Android/data is planned for Phase 3 (design §14). */
@Singleton
class ShizukuFileAccess @Inject constructor() : FileAccess {
    override val method = AccessMethod.SHIZUKU

    override suspend fun availability(): Availability = Availability.Unsupported(REASON)

    override suspend fun resolve(root: StorageRoot, relativePath: String, volume: String?): Resolution = Resolution.Unsupported(REASON)

    override suspend fun list(dir: FileRef): List<FileEntry> = emptyList()

    override fun walk(dir: FileRef, maxDepth: Int): Flow<FileEntry> = emptyFlow()

    override suspend fun openRead(file: FileRef): InputStream = throw UnsupportedOperationException(REASON)

    private companion object {
        const val REASON = "Shizuku-режим буде у Фазі 3"
    }
}
