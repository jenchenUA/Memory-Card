package com.example.gamesaveshelf.feature.spike.report

import com.example.gamesaveshelf.core.model.AccessMethod
import com.example.gamesaveshelf.core.model.AppBuildInfo
import com.example.gamesaveshelf.core.model.DeviceInfo
import com.example.gamesaveshelf.core.model.ProbeResult
import kotlinx.serialization.Serializable

/** One row of the "emulator × Android × access method" matrix (design §14, Phase 0). */
@Serializable
data class SpikeReport(
    val reportVersion: Int = 1,
    val generatedAt: String,
    val device: DeviceInfo,
    val build: AppBuildInfo,
    val accesses: List<AccessStatus>,
    val installed: List<InstalledSummary>,
    val results: List<ProbeResult>,
)

@Serializable
data class AccessStatus(val method: AccessMethod, val state: String, val detail: String? = null)

@Serializable
data class InstalledSummary(
    val emulatorId: String,
    val displayName: String,
    val packageName: String,
    val versionName: String?,
    val versionCode: Long,
)
