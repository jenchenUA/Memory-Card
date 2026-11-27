package com.example.gamesaveshelf.data.emulators

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import com.example.gamesaveshelf.core.files.IoDispatcher
import com.example.gamesaveshelf.core.model.EmulatorProfile
import com.example.gamesaveshelf.core.model.InstalledEmulator
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import javax.inject.Inject
import javax.inject.Singleton

data class PackageMeta(val packageName: String, val versionName: String?, val versionCode: Long)

/** Thin wrapper around PackageManager so detection logic is testable. */
interface PackageLookup {
    fun find(packageName: String): PackageMeta?
}

class AndroidPackageLookup @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : PackageLookup {
    override fun find(packageName: String): PackageMeta? = try {
        val info = context.packageManager.getPackageInfo(packageName, 0)
        PackageMeta(packageName, info.versionName, PackageInfoCompat.getLongVersionCode(info))
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}

interface EmulatorDetector {
    /** Installed emulators; re-emits when packages are added/removed while collected. */
    fun observe(): Flow<List<InstalledEmulator>>

    suspend fun detectOnce(): List<InstalledEmulator>
}

/** Pure matching logic: one entry per installed package (RetroArch 32/64-bit may both be present). */
fun matchInstalled(profiles: List<EmulatorProfile>, lookup: PackageLookup): List<InstalledEmulator> =
    profiles.flatMap { profile ->
        profile.packages.mapNotNull { pkg ->
            lookup.find(pkg)?.let { InstalledEmulator(profile, it.packageName, it.versionName, it.versionCode) }
        }
    }

@Singleton
class AndroidEmulatorDetector @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val catalog: EmulatorCatalog,
    private val lookup: PackageLookup,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) : EmulatorDetector {

    override suspend fun detectOnce(): List<InstalledEmulator> = matchInstalled(catalog.profiles(), lookup)

    override fun observe(): Flow<List<InstalledEmulator>> = packageChanges()
        .onStart { emit(Unit) }
        .map { detectOnce() }
        .flowOn(io)

    private fun packageChanges(): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                trySend(Unit)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        awaitClose { context.unregisterReceiver(receiver) }
    }
}
