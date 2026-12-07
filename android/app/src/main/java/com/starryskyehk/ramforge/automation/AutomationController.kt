package com.starryskyehk.ramforge.automation

import android.content.Context
import android.content.Intent
import android.util.Log
import com.starryskyehk.ramforge.engine.MemoryStressEngine
import com.starryskyehk.ramforge.localization.LocalizationManager
import com.starryskyehk.ramforge.models.StressConfiguration
import com.starryskyehk.ramforge.models.TestReport
import com.starryskyehk.ramforge.reporting.ExportFormat
import com.starryskyehk.ramforge.reporting.ReportExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

class AutomationController(
    private val context: Context,
    private val engine: MemoryStressEngine,
    private val l10n: LocalizationManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var pendingFormat: ExportFormat? = null

    init {
        engine.onRunCompleted = { report -> onRunCompleted(report) }
    }

    fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        val url = data.toString()
        if (!url.lowercase(Locale.US).startsWith("ramforge://")) return

        if (data.host.equals("stop", ignoreCase = true)) {
            engine.stop("ADB / Deep Link Stop")
            return
        }

        val parsed = StressConfiguration.fromDeepLinkURL(url) ?: return
        pendingFormat = parsed.exportFormat?.let { fmt ->
            ExportFormat.entries.firstOrNull { it.ext.equals(fmt, ignoreCase = true) }
        }
        engine.updateConfiguration(parsed.config)

        if (parsed.autoStart) {
            scope.launch {
                if (engine.state.value.isActive) {
                    engine.stop("Replaced by Deep Link")
                    delay(300)
                }
                engine.start(parsed.config)
            }
        }
    }

    private fun onRunCompleted(report: TestReport) {
        val format = pendingFormat ?: ExportFormat.JSON
        pendingFormat = null

        val file = ReportExporter.writeExportFile(
            context = context,
            report = report,
            format = format,
            isChinese = l10n.isChinese
        )

        val payload = JSONObject().apply {
            put("reportId", report.id)
            put("mode", report.configuration.mode.rawValue)
            put("durationSeconds", report.durationSeconds)
            put("peakFootprintMB", report.summary.peakFootprintMB)
            put("minSysAvailableMB", report.summary.minSystemAvailableMB)
            put("averageFPS", report.summary.averageFPS)
            put("janks", report.summary.totalJankCount)
            put("warnings", report.summary.memoryWarningCount)
            put("terminatedByOOM", report.summary.terminatedByOOM)
            put("stopReason", report.summary.stopReason)
            put("exportPath", file?.absolutePath ?: "")
        }
        Log.i("RAMForgeAutomation", "[RAMFORGE_RESULT] $payload")
    }
}
