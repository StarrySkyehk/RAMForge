package com.starryskyehk.ramforge.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starryskyehk.ramforge.engine.MemoryStressEngine
import com.starryskyehk.ramforge.localization.LocalizationManager
import com.starryskyehk.ramforge.models.DashboardDensity
import com.starryskyehk.ramforge.models.DeviceSnapshot
import com.starryskyehk.ramforge.models.EventCategory
import com.starryskyehk.ramforge.models.EventSeverity
import com.starryskyehk.ramforge.models.MetricSample
import com.starryskyehk.ramforge.models.StressPreset
import com.starryskyehk.ramforge.models.TestReport
import com.starryskyehk.ramforge.ui.components.TelemetryChartsSection
import com.starryskyehk.ramforge.ui.theme.AmberAccent
import com.starryskyehk.ramforge.ui.theme.CoralRed
import com.starryskyehk.ramforge.ui.theme.CyanAccent
import com.starryskyehk.ramforge.ui.theme.EmeraldAccent
import com.starryskyehk.ramforge.ui.theme.IndigoAccent
import com.starryskyehk.ramforge.ui.theme.PinkAccent
import java.util.Locale
import kotlin.math.max

@Composable
fun DashboardScreen(
    engine: MemoryStressEngine,
    l10n: LocalizationManager,
    onOpenStress: () -> Unit,
    onViewReport: (TestReport) -> Unit
) {
    val sample by engine.monitor.latestSample.collectAsState()
    val samples by engine.monitor.liveSamples.collectAsState()
    val device by engine.monitor.deviceSnapshot.collectAsState()
    val engineState by engine.state.collectAsState()
    val events by engine.liveEvents.collectAsState()
    val density by engine.settings.dashboardDensity.collectAsState()
    val oomCount by engine.settings.cumulativeOOMCount.collectAsState()
    val lastOomMB by engine.settings.lastOOMFootprintMB.collectAsState()
    val recoveredOOM by engine.recoveredOOMReport.collectAsState()

    val isSimple = density == DashboardDensity.SIMPLE

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Density Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                l10n.t("dashboard.title"),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )

            SingleChoiceSegmentedButtonRow {
                DashboardDensity.entries.forEachIndexed { idx, mode ->
                    SegmentedButton(
                        selected = density == mode,
                        onClick = { engine.settings.setDashboardDensity(mode) },
                        shape = SegmentedButtonDefaults.itemShape(idx, DashboardDensity.entries.size)
                    ) {
                        Text(l10n.t(mode.localizationKey), fontSize = 12.sp)
                    }
                }
            }
        }

        // OOM Recovery Banner
        recoveredOOM?.let { oomReport ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = CoralRed.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = CoralRed, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            l10n.t("dashboard.oom_banner.title"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = CoralRed
                        )
                    }
                    Text(
                        l10n.f("dashboard.oom_banner.body", oomReport.summary.peakFootprintMB, oomReport.summary.peakAllocatedMB),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onViewReport(oomReport) },
                            colors = ButtonDefaults.buttonColors(containerColor = CoralRed)
                        ) {
                            Text(l10n.t("dashboard.oom_banner.view_report"), fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = { engine.dismissRecoveredOOM() }) {
                            Text(l10n.t("dashboard.oom_banner.dismiss"), fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Pressure Ring Header
        PressureRingCard(
            sample = sample,
            device = device,
            isActive = engineState.isActive,
            l10n = l10n,
            onStart = { engine.start() },
            onEmergencyStop = { engine.emergencyReleaseAll() },
            onOpenStress = onOpenStress
        )

        // Quick Presets Strip
        Text(
            l10n.t("dashboard.quick_actions"),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StressPreset.entries.forEach { preset ->
                Surface(
                    onClick = {
                        engine.loadPreset(preset)
                        if (!engineState.isActive) engine.start(preset.configuration)
                    },
                    enabled = !engineState.isActive,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                        Text(l10n.t(preset.localizationKey), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(preset.badgeText, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // KPI Cards Grid (2 columns)
        val cards = buildList {
            add(KpiData(l10n.t("metric.footprint"), fmtMB(sample?.footprintMB), String.format(Locale.US, "Alloc: %.0f MB", sample?.allocatedMB ?: 0.0), CyanAccent))
            add(KpiData(l10n.t("metric.sys_avail"), fmtMB(sample?.sysAvailableMB), String.format(Locale.US, "Total: %.1f GB", device.physicalMemoryGB), EmeraldAccent))
            add(KpiData(l10n.t("metric.fps"), String.format(Locale.US, "%.0f FPS", sample?.fps ?: 60.0), String.format(Locale.US, "%.1f ms · %d janks", sample?.frameTimeMs ?: 16.7, sample?.jankCountDelta ?: 0), EmeraldAccent))
            add(KpiData(l10n.t("metric.thermal"), thermalLabel(sample?.thermalLevel ?: 0, l10n), String.format(Locale.US, "Warn: %d · OOM: %d", engine.monitor.memoryWarningCount, oomCount), thermalColor(sample?.thermalLevel ?: 0)))

            if (!isSimple) {
                add(KpiData(l10n.t("metric.rss"), fmtMB(sample?.rssMB), "Resident Set Size", IndigoAccent))
                add(KpiData(l10n.t("metric.vsz"), fmtMB(sample?.vszMB), "Virtual Address Space", IndigoAccent))
                add(KpiData(l10n.t("metric.compressed"), fmtMB(sample?.appCompressedMB), String.format(Locale.US, "zRAM Cached: %.0f MB", sample?.sysCompressedMB ?: 0.0), CyanAccent))
                add(KpiData(l10n.t("metric.swap_used"), fmtMB(sample?.swapUsedMB), "zRAM / Linux Swap", PinkAccent))
                add(KpiData(l10n.t("metric.app_cpu"), String.format(Locale.US, "%.1f%%", sample?.appCPUPercent ?: 0.0), String.format(Locale.US, "Sys CPU: %.1f%%", sample?.sysCPUPercent ?: 0.0), AmberAccent))
                add(KpiData(l10n.t("metric.bandwidth"), if ((sample?.bandwidthMBps ?: 0.0) > 0.0) String.format(Locale.US, "%.0f MB/s", sample?.bandwidthMBps ?: 0.0) else "—", if ((sample?.latencyNs ?: 0.0) > 0.0) String.format(Locale.US, "Lat: %.1f ns", sample?.latencyNs ?: 0.0) else "Idle / No RW", CyanAccent))
                val tempStr = if ((sample?.temperatureC ?: -1.0) > 0) String.format(Locale.US, " · %.1f°C", sample?.temperatureC ?: 0.0) else ""
                add(KpiData(l10n.t("metric.battery"), if ((sample?.batteryPercent ?: -1.0) >= 0) String.format(Locale.US, "%.0f%%%s", sample?.batteryPercent ?: 0.0, tempStr) else "N/A", if (sample?.batteryCharging == true) "Charging" else "Discharging", EmeraldAccent))
                add(KpiData(l10n.t("metric.oom_count"), "$oomCount", if (lastOomMB > 0) String.format(Locale.US, "Last: %.0f MB", lastOomMB) else "No crash recorded", if (oomCount > 0) CoralRed else MaterialTheme.colorScheme.onSurfaceVariant))
            }
        }

        cards.chunked(2).forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { card ->
                    KpiCard(card, modifier = Modifier.weight(1f))
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        // Real-Time Charts
        TelemetryChartsSection(
            samples = samples,
            events = events,
            showExtendedCharts = !isSimple,
            l10n = l10n
        )

        // Event Timeline (Full mode)
        if (!isSimple) {
            EventTimelineCard(events = events, l10n = l10n)
        }
    }
}

private data class KpiData(
    val title: String,
    val value: String,
    val subtitle: String,
    val accent: Color
)

@Composable
private fun KpiCard(data: KpiData, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(data.title, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(data.value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = data.accent, maxLines = 1)
            Text(data.subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PressureRingCard(
    sample: MetricSample?,
    device: DeviceSnapshot,
    isActive: Boolean,
    l10n: LocalizationManager,
    onStart: () -> Unit,
    onEmergencyStop: () -> Unit,
    onOpenStress: () -> Unit
) {
    val totalMB = max(1024.0, device.physicalMemoryGB * 1024.0)
    val pssMB = sample?.footprintMB ?: 0.0
    val ratio = (pssMB / totalMB).toFloat().coerceIn(0f, 1f)
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(modifier = Modifier.size(86.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = 20f
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = stroke)
                    )
                    drawArc(
                        brush = Brush.sweepGradient(listOf(CyanAccent, AmberAccent, CoralRed)),
                        startAngle = -90f,
                        sweepAngle = 360f * ratio,
                        useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(String.format(Locale.US, "%.0f", pssMB), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = CyanAccent)
                    Text("MB PSS", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(device.modelDisplayName, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "${device.systemName} ${device.systemVersion.substringBefore(" ")}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = CyanAccent,
                        modifier = Modifier
                            .background(CyanAccent.copy(alpha = 0.15f), RoundedCornerShape(50))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Text(
                    String.format(Locale.US, "%s: %.1f GB · Page %dKB · %dHz", l10n.t("dashboard.gauge.ceiling"), device.physicalMemoryGB, device.osPageSizeBytes / 1024, device.maxRefreshRateHz),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isActive) {
                        Button(
                            onClick = onEmergencyStop,
                            colors = ButtonDefaults.buttonColors(containerColor = CoralRed)
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(l10n.t("common.emergency_release"), fontSize = 12.sp)
                        }
                    } else {
                        Button(onClick = onStart) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(l10n.t("common.start"), fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = onOpenStress) {
                            Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(l10n.t("tab.stress"), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EventTimelineCard(events: List<com.starryskyehk.ramforge.models.TimelineEvent>, l10n: LocalizationManager) {
    var selectedCategory by remember { mutableStateOf<EventCategory?>(null) }
    val filtered = remember(events, selectedCategory) {
        if (selectedCategory == null) events else events.filter { it.category == selectedCategory }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(l10n.t("dashboard.timeline.title"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("${filtered.size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text(l10n.t("dashboard.timeline.filter.all"), fontSize = 11.sp) }
                )
                EventCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat.label, fontSize = 11.sp) }
                    )
                }
            }

            if (filtered.isEmpty()) {
                Text(l10n.t("dashboard.timeline.empty"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                filtered.take(60).forEach { ev ->
                    val tint = when (ev.severity) {
                        EventSeverity.info -> CyanAccent
                        EventSeverity.warning -> AmberAccent
                        EventSeverity.critical -> CoralRed
                        EventSeverity.success -> EmeraldAccent
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(9.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(ev.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = tint)
                                Text(String.format(Locale.US, "+%.1fs", ev.elapsedSeconds), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (ev.detail.isNotEmpty()) {
                                Text(ev.detail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun fmtMB(valMB: Double?): String {
    if (valMB == null) return "—"
    return if (valMB >= 1024.0) String.format(Locale.US, "%.2f GB", valMB / 1024.0)
    else String.format(Locale.US, "%.1f MB", valMB)
}

private fun thermalLabel(level: Int, l10n: LocalizationManager): String = when (level) {
    0 -> l10n.t("thermal.nominal")
    1 -> l10n.t("thermal.fair")
    2 -> l10n.t("thermal.serious")
    else -> l10n.t("thermal.critical")
}

private fun thermalColor(level: Int): Color = when (level) {
    0 -> EmeraldAccent
    1 -> AmberAccent
    2 -> AmberAccent
    else -> CoralRed
}
