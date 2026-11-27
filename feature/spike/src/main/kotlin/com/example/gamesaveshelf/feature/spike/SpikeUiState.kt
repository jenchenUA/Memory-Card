package com.example.gamesaveshelf.feature.spike

import com.example.gamesaveshelf.core.files.Availability
import com.example.gamesaveshelf.core.model.AccessMethod
import com.example.gamesaveshelf.core.model.AppBuildInfo
import com.example.gamesaveshelf.core.model.DeviceInfo
import com.example.gamesaveshelf.core.model.EmulatorProfile
import com.example.gamesaveshelf.core.model.InstalledEmulator
import com.example.gamesaveshelf.core.model.ProbeResult
import com.example.gamesaveshelf.core.model.SaveCandidate
import com.example.gamesaveshelf.data.emulators.FolderScanner

data class AccessUi(val method: AccessMethod, val availability: Availability)

data class CandidateUi(
    val candidate: SaveCandidate,
    /** Per access method; a missing key means the probe is still running. */
    val results: Map<AccessMethod, ProbeResult>,
)

data class EmulatorUi(
    val installed: InstalledEmulator,
    val candidates: List<CandidateUi>,
    /** Config files that were found and read (e.g. RetroArch/retroarch.cfg). */
    val configsRead: List<String>,
)

data class CustomScanUi(val folderLabel: String, val result: FolderScanner.Result?, val error: String? = null)

data class SpikeUiState(
    val device: DeviceInfo,
    val build: AppBuildInfo,
    val accesses: List<AccessUi> = emptyList(),
    val emulators: List<EmulatorUi> = emptyList(),
    val notInstalled: List<EmulatorProfile> = emptyList(),
    val grantedSafPaths: List<String> = emptyList(),
    val isScanning: Boolean = true,
    val customScan: CustomScanUi? = null,
    val error: String? = null,
)
