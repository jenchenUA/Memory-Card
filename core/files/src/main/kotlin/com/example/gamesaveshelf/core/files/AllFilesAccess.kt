package com.example.gamesaveshelf.core.files

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.gamesaveshelf.core.model.AccessMethod
import com.example.gamesaveshelf.core.model.StorageRoot
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Direct java.io access to shared storage. Needs MANAGE_EXTERNAL_STORAGE on Android 11+
 * (declared only in the `sideload` flavor) or READ_EXTERNAL_STORAGE + legacy storage on Android 10.
 */
@Singleton
class AllFilesAccess @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) : FileAccess, AllFilesPermission {

    override val method = AccessMethod.ALL_FILES

    private val storageRoot: File get() = Environment.getExternalStorageDirectory()

    /** Whether this build declares the permission at all (false in the `play` flavor). */
    val isDeclared: Boolean by lazy {
        val wanted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Manifest.permission.MANAGE_EXTERNAL_STORAGE
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        info.requestedPermissions?.contains(wanted) == true
    }

    private fun isGranted(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    override suspend fun availability(): Availability = when {
        !isDeclared -> Availability.Unsupported("Недоступно в цій збірці (flavor play)")
        isGranted() -> Availability.Available
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Availability.NeedsPermission("Надайте «Доступ до всіх файлів»")
        else -> Availability.NeedsPermission("Надайте дозвіл на читання сховища")
    }

    /**
     * Intent for the system screen on Android 11+. On Android 10 this is null — the caller requests
     * READ_EXTERNAL_STORAGE as a runtime permission instead.
     */
    override fun permissionIntent(): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
        } else {
            null
        }

    override suspend fun resolve(root: StorageRoot, relativePath: String): Resolution = withContext(io) {
        when (val a = availability()) {
            is Availability.Unsupported -> return@withContext Resolution.Unsupported(a.reason)
            is Availability.NeedsPermission -> return@withContext Resolution.NoPermission(a.hint)
            Availability.Available -> Unit
        }
        // We deliberately try APP_SPECIFIC_EXTERNAL too: the spike's job is to measure what really works.
        val file = File(storageRoot, relativePath.normalizedRelativePath())
        try {
            when {
                !file.exists() -> {
                    val hiddenByScopedStorage = root == StorageRoot.APP_SPECIFIC_EXTERNAL &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    if (hiddenByScopedStorage) {
                        Resolution.NoPermission("Не видно: Android/data закрита для інших застосунків на Android 11+")
                    } else {
                        Resolution.NotFound
                    }
                }
                !file.canRead() -> Resolution.NoPermission("Немає права читання")
                else -> Resolution.Found(FileRef(method, file.absolutePath), file.isDirectory)
            }
        } catch (e: SecurityException) {
            Resolution.NoPermission(e.message ?: "SecurityException")
        }
    }

    override suspend fun list(dir: FileRef): List<FileEntry> = withContext(io) {
        File(dir.id).listFiles().orEmpty().map { f ->
            FileEntry(
                name = f.name,
                isDirectory = f.isDirectory,
                sizeBytes = if (f.isFile) f.length() else 0,
                lastModified = f.lastModified(),
                ref = FileRef(method, f.absolutePath),
            )
        }
    }

    override fun walk(dir: FileRef, maxDepth: Int): Flow<FileEntry> = walkByListing(dir, maxDepth).flowOn(io)

    override suspend fun openRead(file: FileRef): InputStream = withContext(io) { FileInputStream(File(file.id)) }
}
