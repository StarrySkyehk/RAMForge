package com.starryskyehk.ramforge.reporting

import android.content.Context
import android.net.Uri
import com.starryskyehk.ramforge.models.TestReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class ReportStore(private val context: Context) {
    private val reportsDir: File = File(context.filesDir, "reports").apply { mkdirs() }
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val _reports = MutableStateFlow<List<TestReport>>(emptyList())
    val reports: StateFlow<List<TestReport>> = _reports.asStateFlow()

    init {
        loadAll()
    }

    fun loadAll() {
        val loaded = reportsDir.listFiles { f -> f.extension.equals("json", ignoreCase = true) }
            ?.mapNotNull { file ->
                runCatching { json.decodeFromString<TestReport>(file.readText()) }.getOrNull()
            }
            ?.sortedByDescending { it.startedAt }
            ?: emptyList()
        _reports.value = loaded
    }

    fun save(report: TestReport) {
        val file = File(reportsDir, "report_${report.id}.json")
        runCatching { file.writeText(json.encodeToString(report)) }

        val current = _reports.value.toMutableList()
        val idx = current.indexOfFirst { it.id == report.id }
        if (idx >= 0) current[idx] = report else current.add(0, report)
        current.sortByDescending { it.startedAt }
        _reports.value = current
    }

    fun delete(report: TestReport) {
        File(reportsDir, "report_${report.id}.json").delete()
        _reports.value = _reports.value.filterNot { it.id == report.id }
    }

    fun deleteAll() {
        reportsDir.listFiles()?.forEach { it.delete() }
        _reports.value = emptyList()
    }

    fun importReport(uri: Uri): Result<TestReport> = runCatching {
        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: error("Unable to open selected file")
        var decoded = json.decodeFromString<TestReport>(text)
        if (_reports.value.any { it.id == decoded.id }) {
            decoded = decoded.copy(
                id = UUID.randomUUID().toString(),
                title = "${decoded.title} (Imported)"
            )
        }
        save(decoded)
        decoded
    }
}
