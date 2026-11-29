package ua.jenchen.saveshelf.core.files

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.StorageRoot
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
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
        !isDeclared -> Availability.Unsupported("Not available in this build (play flavor)")
        isGranted() -> Availability.Available
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Availability.NeedsPermission("Grant \"All files access\"")
        else -> Availability.NeedsPermission("Grant storage read permission")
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

    override suspend fun volumes(): List<String?> = withContext(io) {
        val sm = context.getSystemService(StorageManager::class.java)
        listOf<String?>(null) + runCatching { sm.storageVolumes.filter { !it.isPrimary }.mapNotNull { it.uuid } }.getOrDefault(emptyList())
    }

    /** Root directory of a storage volume by UUID; null volume = primary shared storage. */
    private fun volumeRoot(volume: String?): File? {
        if (volume == null) return storageRoot
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sm = context.getSystemService(StorageManager::class.java)
            sm.storageVolumes.firstOrNull { it.uuid.equals(volume, ignoreCase = true) }?.directory?.let { return it }
        }
        return File("/storage/$volume").takeIf { it.isDirectory }
    }

    override suspend fun resolve(root: StorageRoot, relativePath: String, volume: String?): Resolution = withContext(io) {
        when (val a = availability()) {
            is Availability.Unsupported -> return@withContext Resolution.Unsupported(a.reason)
            is Availability.NeedsPermission -> return@withContext Resolution.NoPermission(a.hint)
            Availability.Available -> Unit
        }
        // We deliberately try APP_SPECIFIC_EXTERNAL too: the spike's job is to measure what really works.
        val base = volumeRoot(volume) ?: return@withContext Resolution.NotFound
        val file = File(base, relativePath.normalizedRelativePath())
        try {
            when {
                !file.exists() -> {
                    // Spike on AYN Odin3 (Android 15) showed Android/data of other apps CAN be readable,
                    // so "missing" must not be reported as "hidden" blindly — look at what we can see.
                    val androidData = File(storageRoot, "Android/data")
                    val visibleOtherPackages = androidData.list()?.count { it != context.packageName } ?: 0
                    if (volume == null && isHiddenAppData(relativePath, visibleOtherPackages)) {
                        Resolution.NoPermission("Not visible: other apps' Android/data is closed on this device")
                    } else {
                        Resolution.NotFound
                    }
                }
                !file.canRead() -> Resolution.NoPermission("No read permission")
                else -> Resolution.Found(FileRef(method, file.absolutePath), file.isDirectory)
            }
        } catch (e: SecurityException) {
            Resolution.NoPermission(e.message ?: "SecurityException")
        }
    }

    companion object {
        /**
         * A missing path under Android/data counts as hidden only when we can't see any other app's
         * folder there. If other packages are visible, the emulator's folder simply doesn't exist.
         */
        fun isHiddenAppData(relativePath: String, visibleOtherPackages: Int): Boolean =
            relativePath.normalizedRelativePath().startsWith("Android/data/", ignoreCase = true) &&
                visibleOtherPackages == 0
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

    override suspend fun createFile(dir: FileRef, name: String): FileRef = withContext(io) {
        val f = File(dir.id, name)
        if (!f.createNewFile()) throw IOException("Could not create ${f.path}")
        FileRef(method, f.absolutePath)
    }

    override suspend fun createDir(dir: FileRef, name: String): FileRef = withContext(io) {
        val f = File(dir.id, name)
        if (!f.mkdir()) throw IOException("Could not create folder ${f.path}")
        FileRef(method, f.absolutePath)
    }

    override suspend fun openWrite(file: FileRef): OutputStream = withContext(io) { FileOutputStream(File(file.id), false) }

    override suspend fun rename(ref: FileRef, newName: String): FileRef = withContext(io) {
        val from = File(ref.id)
        val to = File(from.parentFile, newName)
        if (to.exists() || !from.renameTo(to)) throw IOException("Could not rename ${from.path} → $newName")
        FileRef(method, to.absolutePath)
    }

    override suspend fun delete(ref: FileRef): Unit = withContext(io) {
        val f = File(ref.id)
        if (f.exists() && !f.deleteRecursively()) throw IOException("Could not delete ${f.path}")
    }
}
