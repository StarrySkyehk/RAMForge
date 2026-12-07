package com.starryskyehk.ramforge.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.starryskyehk.ramforge.engine.MemoryStressEngine
import com.starryskyehk.ramforge.localization.LocalizationManager
import com.starryskyehk.ramforge.models.TestReport
import com.starryskyehk.ramforge.reporting.ExportFormat
import com.starryskyehk.ramforge.reporting.ReportExporter
import com.starryskyehk.ramforge.ui.components.ComparisonOverlayChart
import com.starryskyehk.ramforge.ui.components.TelemetryChartsSection
import com.starryskyehk.ramforge.ui.theme.AmberAccent
import com.starryskyehk.ramforge.ui.theme.CoralRed
import com.starryskyehk.ramforge.ui.theme.CyanAccent
import com.starryskyehk.ramforge.ui.theme.EmeraldAccent
import java.util.Locale
import kotlin.math.abs

@Composable
fun ReportsScreen(
    engine: MemoryStressEngine,
    l10n: LocalizationManager,
    externalSelectedReport: TestReport?,
    onClearExternalSelected: () -> Unit,
    onRerunStarted: () -> Unit
) {
    val context = LocalContext.current
    val reports by engine.reportStore.reports.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var compareMode by remember { mutableStateOf(false) }
    var selectedCompareIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var showComparison by remember { mutableStateOf(false) }
    var detailReport by remember(externalSelectedReport) { mutableStateOf(externalSelectedReport) }
    var importFeedback by remember { mutableStateOf<String?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val res = engine.reportStore.importReport(uri)
            importFeedback = res.fold(
                onSuccess = { "Imported: ${it.title}" },
                onFailure = { "Import failed: ${it.message}" }
            )
        }
    }

    val filtered = remember(reports, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) reports
        else reports.filter {
            it.title.lowercase().contains(q) ||
                it.device.modelDisplayName.lowercase().contains(q) ||
                it.device.systemVersion.lowercase().contains(q) ||
                it.configuration.mode.rawValue.lowercase().contains(q)
        }
    }

    val comparePair = remember(selectedCompareIds, reports) {
        if (selectedCompareIds.size == 2) {
            val a = reports.firstOrNull { it.id == selectedCompareIds[0] }
            val b = reports.firstOrNull { it.id == selectedCompareIds[1] }
            if (a != null && b != null) a to b else null
        } else null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(l10n.t("reports.title"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) {
                    Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(l10n.t("common.import"), fontSize = 12.sp)
                }
                if (reports.size >= 2) {
                    OutlinedButton(onClick = {
                        compareMode = !compareMode
                        selectedCompareIds = emptyList()
                    }) {
                        Icon(Icons.Filled.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (compareMode) l10n.t("common.done") else l10n.t("reports.compare"), fontSize = 12.sp)
                    }
                }
            }
        }

        importFeedback?.let {
            Text(it, fontSize = 12.sp, color = CyanAccent)
        }

        if (compareMode) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CyanAccent.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(l10n.f("reports.compare_pick", selectedCompareIds.size), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Button(enabled = comparePair != null, onClick = { showComparison = true }) {
                        Text(l10n.t("reports.compare_action"), fontSize = 12.sp)
                    }
                }
            }
        }

        if (reports.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(l10n.t("reports.empty.title"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(l10n.t("reports.empty.body"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(l10n.t("common.search"), fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            filtered.forEach { report ->
                val checked = selectedCompareIds.contains(report.id)
                Surface(
                    onClick = {
                        if (compareMode) {
                            selectedCompareIds = if (checked) {
                                selectedCompareIds - report.id
                            } else {
                                (selectedCompareIds + report.id).takeLast(2)
                            }
                        } else {
                            detailReport = report
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (compareMode) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selectedCompareIds = if (checked) {
                                        selectedCompareIds - report.id
                                    } else {
                                        (selectedCompareIds + report.id).takeLast(2)
                                    }
                                }
                            )
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(report.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (report.summary.terminatedByOOM) {
                                        Text(
                                            "OOM",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = CoralRed,
                                            modifier = Modifier
                                                .background(CoralRed.copy(alpha = 0.16f), RoundedCornerShape(50))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(String.format(Locale.US, "%.0f MB", report.summary.peakFootprintMB), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CyanAccent)
                                }
                            }
                            Text(
                                "${report.device.modelDisplayName} · ${report.device.systemName} ${report.device.systemVersion}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                String.format(Locale.US, "%s · %s · %.0f FPS · Warn %d", report.configuration.mode.rawValue, report.formattedDuration, report.summary.averageFPS, report.summary.memoryWarningCount),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (!compareMode) {
                            IconButton(onClick = { engine.reportStore.delete(report) }) {
                                Icon(Icons.Filled.Delete, contentDescription = l10n.t("common.delete"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    detailReport?.let { rep ->
        ReportDetailDialog(
            report = rep,
            engine = engine,
            l10n = l10n,
            onShare = { fmt ->
                ReportExporter.writeExportFile(context, rep, fmt, isChinese = l10n.isChinese)?.let { f ->
                    ReportExporter.shareFile(context, f, fmt)
                }
            },
            onRerun = {
                engine.updateConfiguration(rep.configuration)
                if (!engine.state.value.isActive) engine.start(rep.configuration)
                detailReport = null
                onClearExternalSelected()
                onRerunStarted()
            },
            onDismiss = {
                detailReport = null
                onClearExternalSelected()
            }
        )
    }

    if (showComparison && comparePair != null) {
        ComparisonDialog(
            baseline = comparePair.first,
            candidate = comparePair.second,
            l10n = l10n,
            onDismiss = { showComparison = false }
        )
    }
}

@Composable
private fun ReportDetailDialog(
    report: TestReport,
    engine: MemoryStressEngine,
    l10n: LocalizationManager,
    onShare: (ExportFormat) -> Unit,
    onRerun: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var copyNote by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(l10n.t("reports.detail.title"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onDismiss) { Text(l10n.t("common.done"), fontWeight = FontWeight.Bold) }
                }

                SectionCard(title = report.title) {
                    Text("${report.device.modelDisplayName} · ${report.device.systemName} ${report.device.systemVersion} · ${report.formattedDuration}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Stop: ${report.summary.stopReason}", fontSize = 12.sp, color = CyanAccent, fontWeight = FontWeight.SemiBold)
                }

                SectionCard(title = l10n.t("reports.detail.export_share")) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onShare(ExportFormat.PDF) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("PDF", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = { onShare(ExportFormat.CSV) }, modifier = Modifier.weight(1f)) {
                            Text("CSV", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = { onShare(ExportFormat.JSON) }, modifier = Modifier.weight(1f)) {
                            Text("JSON", fontSize = 12.sp)
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                copyText(context, "Config", report.configuration.toPrettyJSON())
                                copyNote = l10n.t("common.copied")
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(l10n.t("stress.copy_json"), fontSize = 11.sp) }

                        OutlinedButton(
                            onClick = {
                                copyText(context, "Link", report.configuration.toDeepLinkURL(true))
                                copyNote = l10n.t("common.copied")
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(l10n.t("stress.copy_deeplink"), fontSize = 11.sp) }

                        Button(
                            onClick = onRerun,
                            enabled = !engine.state.collectAsState().value.isActive,
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color(0xFF04222B))
                        ) { Text(l10n.t("common.rerun"), fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    }
                    copyNote?.let { Text(it, fontSize = 11.sp, color = EmeraldAccent) }
                }

                KVSection(
                    title = l10n.t("reports.detail.summary"),
                    rows = listOf(
                        l10n.t("metric.peak_footprint") to String.format(Locale.US, "%.1f MB", report.summary.peakFootprintMB),
                        l10n.t("metric.avg_footprint") to String.format(Locale.US, "%.1f MB", report.summary.averageFootprintMB),
                        "Peak RSS / VSZ" to String.format(Locale.US, "%.0f / %.0f MB", report.summary.peakRSSMB, report.summary.peakVSZMB),
                        l10n.t("metric.min_available") to String.format(Locale.US, "%.1f MB", report.summary.minSystemAvailableMB),
                        l10n.t("metric.avg_fps") to String.format(Locale.US, "%.1f FPS (min %.1f)", report.summary.averageFPS, report.summary.minFPS),
                        l10n.t("metric.janks") to "${report.summary.totalJankCount} janks / ${report.summary.totalDroppedFrames} drops",
                        l10n.t("metric.bandwidth") to String.format(Locale.US, "%.1f MB/s", report.summary.peakBandwidthMBps),
                        l10n.t("metric.latency") to String.format(Locale.US, "%.1f ns", report.summary.averageLatencyNs),
                        l10n.t("metric.warnings") to "${report.summary.memoryWarningCount}",
                        "Peak Swap" to String.format(Locale.US, "%.1f MB", report.summary.peakSwapUsedMB)
                    )
                )

                report.leakAnalysis?.let { leak ->
                    KVSection(
                        title = l10n.t("reports.detail.leak_analysis"),
                        rows = listOf(
                            "Verdict" to l10n.t(leak.verdict.localizationKey),
                            "Slope" to String.format(Locale.US, "%.3f MB/cycle", leak.slopeMBPerCycle),
                            "R²" to String.format(Locale.US, "%.3f", leak.rSquared),
                            "Net Delta" to String.format(Locale.US, "%.2f MB", leak.netDeltaMB)
                        )
                    )
                }

                report.fragmentationAnalysis?.let { frag ->
                    KVSection(
                        title = l10n.t("reports.detail.frag_analysis"),
                        rows = listOf(
                            "Rounds" to "${frag.rounds}",
                            "Attempts / Failures" to "${frag.totalAttempts} / ${frag.failedAttempts}",
                            "Failure Rate" to String.format(Locale.US, "%.2f%%", frag.failureRatePercent),
                            "Max Contiguous" to "${frag.maxContiguousProbeMB} MB"
                        )
                    )
                }

                report.oomAnalysis?.let { oom ->
                    KVSection(
                        title = l10n.t("reports.detail.oom_analysis"),
                        rows = listOf(
                            "Safe Mode" to if (oom.safeModeUsed) l10n.t("common.yes") else l10n.t("common.no"),
                            "Est. Ceiling" to String.format(Locale.US, "%.1f MB", oom.estimatedCeilingMB),
                            "Confirmed Crash" to (oom.confirmedCrashFootprintMB?.let { String.format(Locale.US, "%.1f MB", it) } ?: "N/A"),
                            "Warnings Received" to "${oom.memoryWarningsReceived}"
                        )
                    )
                }

                if (report.samples.size >= 2) {
                    TelemetryChartsSection(samples = report.samples, events = report.events, showExtendedCharts = true, l10n = l10n)
                }

                if (report.events.isNotEmpty()) {
                    EventTimelineCard(events = report.events, l10n = l10n)
                }
            }
        }
    }
}

@Composable
private fun ComparisonDialog(
    baseline: TestReport,
    candidate: TestReport,
    l10n: LocalizationManager,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(l10n.t("reports.comparison.title"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onDismiss) { Text(l10n.t("common.done"), fontWeight = FontWeight.Bold) }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompareHeaderCard("A", l10n.t("reports.comparison.baseline"), baseline, CyanAccent, Modifier.weight(1f))
                    CompareHeaderCard("B", l10n.t("reports.comparison.candidate"), candidate, AmberAccent, Modifier.weight(1f))
                }

                SectionCard(title = l10n.t("reports.comparison.overlay")) {
                    ComparisonOverlayChart(
                        baselineSamples = baseline.samples,
                        candidateSamples = candidate.samples,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(CyanAccent))
                            Spacer(Modifier.width(4.dp))
                            Text("A: ${baseline.device.modelDisplayName}", fontSize = 11.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(AmberAccent))
                            Spacer(Modifier.width(4.dp))
                            Text("B: ${candidate.device.modelDisplayName}", fontSize = 11.sp)
                        }
                    }
                }

                SectionCard(title = "Delta Matrix") {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text("Metric", fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("A", fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(60.dp))
                        Text("B", fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(60.dp))
                        Text(l10n.t("reports.comparison.delta"), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(65.dp))
                    }
                    HorizontalDivider()
                    DeltaRow(l10n.t("metric.peak_footprint"), baseline.summary.peakFootprintMB, candidate.summary.peakFootprintMB, higherBetter = true)
                    DeltaRow(l10n.t("metric.min_available"), baseline.summary.minSystemAvailableMB, candidate.summary.minSystemAvailableMB, higherBetter = true)
                    DeltaRow(l10n.t("metric.avg_fps"), baseline.summary.averageFPS, candidate.summary.averageFPS, higherBetter = true)
                    DeltaRow(l10n.t("metric.janks"), baseline.summary.totalJankCount.toDouble(), candidate.summary.totalJankCount.toDouble(), higherBetter = false, decimals = 0)
                    DeltaRow(l10n.t("metric.bandwidth"), baseline.summary.peakBandwidthMBps, candidate.summary.peakBandwidthMBps, higherBetter = true, decimals = 0)
                    DeltaRow(l10n.t("metric.latency"), baseline.summary.averageLatencyNs, candidate.summary.averageLatencyNs, higherBetter = false)
                    DeltaRow(l10n.t("metric.warnings"), baseline.summary.memoryWarningCount.toDouble(), candidate.summary.memoryWarningCount.toDouble(), higherBetter = false, decimals = 0)
                }
            }
        }
    }
}

@Composable
private fun CompareHeaderCard(badge: String, label: String, report: TestReport, tint: Color, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, modifier = modifier) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("$badge · $label", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = tint)
            Text(report.title, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${report.device.modelDisplayName} (${report.device.systemName} ${report.device.systemVersion})", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

@Composable
private fun DeltaRow(label: String, a: Double, b: Double, higherBetter: Boolean, decimals: Int = 1) {
    val d = b - a
    val col = when {
        abs(d) < 0.05 -> MaterialTheme.colorScheme.onSurfaceVariant
        (if (higherBetter) d > 0 else d < 0) -> EmeraldAccent
        else -> CoralRed
    }
    val fmt = "%.${decimals}f"
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(String.format(Locale.US, fmt, a), fontSize = 11.sp, modifier = Modifier.width(60.dp))
        Text(String.format(Locale.US, fmt, b), fontSize = 11.sp, modifier = Modifier.width(60.dp))
        Text("${if (d > 0) "+" else ""}${String.format(Locale.US, fmt, d)}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = col, modifier = Modifier.width(65.dp))
    }
}

@Composable
private fun KVSection(title: String, rows: List<Pair<String, String>>) {
    SectionCard(title = title) {
        rows.forEach { (k, v) ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(k, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(v, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
