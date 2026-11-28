package ua.jenchen.saveshelf.feature.spike.report

import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.ProbeOutcome
import ua.jenchen.saveshelf.core.model.ProbeResult
import kotlinx.serialization.json.Json

object ReportFormatter {

    private val json = Json { prettyPrint = true; encodeDefaults = true }

    fun toJson(report: SpikeReport): String = json.encodeToString(SpikeReport.serializer(), report)

    fun fileBaseName(report: SpikeReport): String {
        val device = "${report.device.manufacturer}-${report.device.model}".replace(Regex("[^A-Za-z0-9]+"), "_").trim('_')
        val stamp = report.generatedAt.take(16).replace(Regex("[^0-9]"), "")
        return "spike-report-$device-api${report.device.sdkInt}-$stamp"
    }

    fun toMarkdown(report: SpikeReport): String = buildString {
        val d = report.device
        appendLine("# Memory Card: save access spike report")
        appendLine()
        appendLine("- **Device:** ${d.manufacturer} ${d.model}")
        appendLine("- **Android:** ${d.androidRelease} (API ${d.sdkInt})")
        appendLine("- **Build:** ${report.build.versionName} (${report.build.flavor})")
        appendLine("- **Generated:** ${report.generatedAt}")
        appendLine()
        appendLine("## Access methods")
        appendLine()
        appendLine("| Method | State | Details |")
        appendLine("|---|---|---|")
        report.accesses.forEach { appendLine("| ${it.method.label()} | ${it.state} | ${it.detail.cell()} |") }
        appendLine()
        appendLine("## Installed emulators")
        appendLine()
        if (report.installed.isEmpty()) {
            appendLine("_No emulator from the catalog was found._")
        } else {
            appendLine("| Emulator | Package | Version |")
            appendLine("|---|---|---|")
            report.installed.forEach { appendLine("| ${it.displayName} | `${it.packageName}` | ${it.versionName.cell()} (${it.versionCode}) |") }
        }
        appendLine()
        appendLine("## Results")
        appendLine()
        appendLine("| Emulator | Version | Path | Root | Source | Checked | Method | Result | Files | Size |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|")
        val versions = report.installed.associate { it.emulatorId to it.versionName }
        report.results.forEach { r ->
            val c = r.candidate
            appendLine(
                "| ${r.emulatorId} | ${versions[r.emulatorId].cell()} | `${c.path}` | ${c.root.name} | ${c.origin.name} | " +
                    "${c.verification.name} | ${r.method.label()} | ${r.outcomeCell()} | ${r.filesCell()} | ${formatBytes(r.totalBytes)} |",
            )
        }
        appendLine()
        appendLine("<sub>Files for kind=FOLDER is the number of game folders. "+" means the walk hit its limit.</sub>")
    }

    fun formatBytes(bytes: Long): String = when {
        bytes <= 0 -> "—"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(java.util.Locale.ROOT, bytes / 1024.0)
        else -> "%.1f MB".format(java.util.Locale.ROOT, bytes / (1024.0 * 1024))
    }

    private fun ProbeResult.outcomeCell(): String {
        val icon = when (outcome) {
            ProbeOutcome.OK -> "✅ OK"
            ProbeOutcome.EMPTY -> "⚪ empty"
            ProbeOutcome.NOT_FOUND -> "➖ none"
            ProbeOutcome.PERMISSION_DENIED -> "🔒 no access"
            ProbeOutcome.UNSUPPORTED -> "🚫 unsupported"
            ProbeOutcome.ERROR -> "❌ error"
        }
        return if (error != null) "$icon: ${error.cell()}" else icon
    }

    private fun ProbeResult.filesCell(): String = when (outcome) {
        ProbeOutcome.OK, ProbeOutcome.EMPTY -> "$filesMatched${if (truncated) "+" else ""}"
        else -> "—"
    }

    private fun AccessMethod.label() = when (this) {
        AccessMethod.SAF -> "SAF"
        AccessMethod.ALL_FILES -> "All files"
        AccessMethod.SHIZUKU -> "Shizuku"
    }

    private fun String?.cell(): String = this?.replace("|", "\\|")?.replace("\n", " ") ?: "—"
}
