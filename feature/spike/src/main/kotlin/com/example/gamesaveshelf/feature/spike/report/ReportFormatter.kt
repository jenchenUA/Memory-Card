package com.example.gamesaveshelf.feature.spike.report

import com.example.gamesaveshelf.core.model.AccessMethod
import com.example.gamesaveshelf.core.model.ProbeOutcome
import com.example.gamesaveshelf.core.model.ProbeResult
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
        appendLine("# SaveShelf — звіт spike доступу до збережень")
        appendLine()
        appendLine("- **Пристрій:** ${d.manufacturer} ${d.model}")
        appendLine("- **Android:** ${d.androidRelease} (API ${d.sdkInt})")
        appendLine("- **Збірка:** ${report.build.versionName} (${report.build.flavor})")
        appendLine("- **Згенеровано:** ${report.generatedAt}")
        appendLine()
        appendLine("## Способи доступу")
        appendLine()
        appendLine("| Метод | Стан | Деталі |")
        appendLine("|---|---|---|")
        report.accesses.forEach { appendLine("| ${it.method.label()} | ${it.state} | ${it.detail.cell()} |") }
        appendLine()
        appendLine("## Встановлені емулятори")
        appendLine()
        if (report.installed.isEmpty()) {
            appendLine("_Жодного емулятора з каталогу не знайдено._")
        } else {
            appendLine("| Емулятор | Пакет | Версія |")
            appendLine("|---|---|---|")
            report.installed.forEach { appendLine("| ${it.displayName} | `${it.packageName}` | ${it.versionName.cell()} (${it.versionCode}) |") }
        }
        appendLine()
        appendLine("## Результати")
        appendLine()
        appendLine("| Емулятор | Версія | Шлях | Root | Джерело | Перевірено | Метод | Результат | Файлів | Розмір |")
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
        appendLine("<sub>Файлів для kind=FOLDER — кількість тек ігор. «+» — обхід обрізано лімітом.</sub>")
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
            ProbeOutcome.EMPTY -> "⚪ порожньо"
            ProbeOutcome.NOT_FOUND -> "➖ нема"
            ProbeOutcome.PERMISSION_DENIED -> "🔒 немає доступу"
            ProbeOutcome.UNSUPPORTED -> "🚫 не підтримується"
            ProbeOutcome.ERROR -> "❌ помилка"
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
