package com.example.chronovaultwms.dashboard.export

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.chronovaultwms.dashboard.model.ReportTable
import java.io.ByteArrayOutputStream
import java.io.File

data class ExportedCsvResult(
    val displayLocation: String,
    val fileName: String,
    val bytes: ByteArray
)

object ReportExportManager {
    fun buildCsvBytes(report: ReportTable): ByteArray {
        val buffer = ByteArrayOutputStream()
        buffer.bufferedWriter(Charsets.UTF_8).use { writer ->
            writeCsv(writer, report)
        }
        return buffer.toByteArray()
    }

    fun exportCsv(context: Context, report: ReportTable): ExportedCsvResult {
        val fileName = "ChronoVault_${report.type.name}_${report.period.from}_${report.period.to}.csv"
        val csvBytes = buildCsvBytes(report)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val directory = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "ChronoVault").apply { mkdirs() }
            val file = File(directory, fileName)
            file.writeBytes(csvBytes)
            return ExportedCsvResult(file.absolutePath, fileName, csvBytes)
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ChronoVault")
        }
        val uri = requireNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(csvBytes)
        } ?: error("Không thể mở luồng ghi tệp xuất báo cáo.")
        return ExportedCsvResult(fileName, fileName, csvBytes)
    }

    private fun writeCsv(writer: java.io.Writer, report: ReportTable) {
        writer.write("\uFEFF")
        writer.appendLine(report.title)
        writer.appendLine("Từ ngày,${report.period.from}")
        writer.appendLine("Đến ngày,${report.period.to}")
        writer.appendLine(report.headers.joinToString(",", transform = ::escape))
        report.rows.forEach { writer.appendLine(it.values.joinToString(",", transform = ::escape)) }
        writer.appendLine()
        writer.appendLine(escape(report.summary))
    }

    private fun escape(value: String) = "\"${value.replace("\"", "\"\"")}\""
}
