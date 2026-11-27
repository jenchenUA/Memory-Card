package com.example.gamesaveshelf.feature.spike.report

import android.content.Context
import androidx.core.content.FileProvider
import com.example.gamesaveshelf.core.files.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/** Content URIs (as strings) of the written report files, ready for ACTION_SEND_MULTIPLE. */
data class ExportedReport(val markdownUri: String, val jsonUri: String, val fileBaseName: String)

interface ReportExporter {
    suspend fun export(report: SpikeReport): ExportedReport
}

class FileProviderReportExporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) : ReportExporter {
    override suspend fun export(report: SpikeReport): ExportedReport = withContext(io) {
        val dir = File(context.cacheDir, "spike-reports").apply { mkdirs() }
        val base = ReportFormatter.fileBaseName(report)
        val md = File(dir, "$base.md").apply { writeText(ReportFormatter.toMarkdown(report)) }
        val json = File(dir, "$base.json").apply { writeText(ReportFormatter.toJson(report)) }
        val authority = "${context.packageName}.spike.reports"
        ExportedReport(
            markdownUri = FileProvider.getUriForFile(context, authority, md).toString(),
            jsonUri = FileProvider.getUriForFile(context, authority, json).toString(),
            fileBaseName = base,
        )
    }
}
