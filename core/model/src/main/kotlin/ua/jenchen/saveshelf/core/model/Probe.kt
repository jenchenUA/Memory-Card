package ua.jenchen.saveshelf.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ProbeOutcome { OK, EMPTY, NOT_FOUND, PERMISSION_DENIED, UNSUPPORTED, ERROR }

/** Result of trying to reach one save candidate with one access method. */
@Serializable
data class ProbeResult(
    val emulatorId: String,
    val candidate: SaveCandidate,
    val method: AccessMethod,
    val outcome: ProbeOutcome,
    val filesMatched: Int = 0,
    val totalBytes: Long = 0,
    val sampleNames: List<String> = emptyList(),
    /** True when the walk hit the depth/entry limit, so the counts are a lower bound. */
    val truncated: Boolean = false,
    val durationMs: Long = 0,
    val error: String? = null,
)

@Serializable
data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
)

@Serializable
data class AppBuildInfo(
    val versionName: String,
    val flavor: String,
    val debug: Boolean = false,
)
