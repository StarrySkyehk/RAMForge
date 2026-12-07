package com.starryskyehk.ramforge.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starryskyehk.ramforge.localization.LocalizationManager
import com.starryskyehk.ramforge.models.EventCategory
import com.starryskyehk.ramforge.models.EventSeverity
import com.starryskyehk.ramforge.models.MetricSample
import com.starryskyehk.ramforge.models.PlannedCurvePoint
import com.starryskyehk.ramforge.models.TimelineEvent
import com.starryskyehk.ramforge.ui.theme.AmberAccent
import com.starryskyehk.ramforge.ui.theme.CoralRed
import com.starryskyehk.ramforge.ui.theme.CyanAccent
import com.starryskyehk.ramforge.ui.theme.EmeraldAccent
import com.starryskyehk.ramforge.ui.theme.IndigoAccent
import com.starryskyehk.ramforge.ui.theme.PinkAccent
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

@Composable
fun TelemetryChartsSection(
    samples: List<MetricSample>,
    events: List<TimelineEvent>,
    showExtendedCharts: Boolean,
    l10n: LocalizationManager
) {
    var showFootprint by remember { mutableStateOf(true) }
    var showTarget by remember { mutableStateOf(true) }
    var showSysAvail by remember { mutableStateOf(true) }
    var showRSS by remember { mutableStateOf(false) }
    var showSwap by remember { mutableStateOf(false) }

    val markerEvents = remember(events) {
        events.filter {
            it.category == EventCategory.warning ||
                it.category == EventCategory.pressure ||
                it.category == EventCategory.oom ||
                (it.category == EventCategory.lifecycle && it.title.contains("Safety"))
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Chart 1: Memory & System Response Overlay
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        l10n.t("dashboard.charts.overlay"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    samples.lastOrNull()?.let { last ->
                        Text(
                            String.format(Locale.US, "%.0fs", last.elapsedSeconds),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SeriesChip(l10n.t("dashboard.charts.series.footprint"), CyanAccent, showFootprint) { showFootprint = !showFootprint }
                    SeriesChip(l10n.t("dashboard.charts.series.target"), AmberAccent, showTarget) { showTarget = !showTarget }
                    SeriesChip(l10n.t("dashboard.charts.series.sys_avail"), EmeraldAccent, showSysAvail) { showSysAvail = !showSysAvail }
                    SeriesChip(l10n.t("dashboard.charts.series.rss"), IndigoAccent, showRSS) { showRSS = !showRSS }
                    SeriesChip(l10n.t("dashboard.charts.series.swap_comp"), PinkAccent, showSwap) { showSwap = !showSwap }
                }

                if (samples.size < 2) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Collecting Telemetry...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    val seriesList = buildList {
                        if (showTarget) add(ChartSeries("Target", AmberAccent, dashed = true) { it.targetMB })
                        if (showSysAvail) add(ChartSeries("SysAvail", EmeraldAccent) { it.sysAvailableMB })
                        if (showRSS) add(ChartSeries("RSS", IndigoAccent) { it.rssMB })
                        if (showSwap) add(ChartSeries("Swap", PinkAccent) { it.swapUsedMB + it.appCompressedMB })
                        if (showFootprint) add(ChartSeries("PSS", CyanAccent, strokeWidth = 4.5f) { it.footprintMB })
                    }
                    MultiSeriesCanvasChart(
                        samples = samples,
                        series = seriesList,
                        markerEvents = markerEvents,
                        unitLabel = "MB",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                    )
                }
            }
        }

        if (showExtendedCharts && samples.size >= 2) {
            // Chart 2: zRAM / Swap & Bandwidth
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        l10n.t("dashboard.charts.swap_bw"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    MultiSeriesCanvasChart(
                        samples = samples,
                        series = listOf(
                            ChartSeries("SwapUsed", PinkAccent) { it.swapUsedMB },
                            ChartSeries("SwapPSS", IndigoAccent) { it.appCompressedMB }
                        ),
                        markerEvents = emptyList(),
                        unitLabel = "MB",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LegendItem("zRAM / Swap (MB)", PinkAccent)
                            LegendItem("SwapPss (MB)", IndigoAccent)
                        }
                        val last = samples.last()
                        if (last.bandwidthMBps > 0) {
                            Text(
                                String.format(Locale.US, "%.0f MB/s · %.0f ns", last.bandwidthMBps, last.latencyNs),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = CyanAccent
                            )
                        }
                    }
                }
            }

            // Chart 3: CPU, FPS & Thermal
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        l10n.t("dashboard.charts.cpu_fps_thermal"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    MultiSeriesCanvasChart(
                        samples = samples,
                        series = listOf(
                            ChartSeries("FPS", EmeraldAccent) { it.fps },
                            ChartSeries("AppCPU", AmberAccent) { min(120.0, it.appCPUPercent) },
                            ChartSeries("Thermal", CoralRed, dashed = true) { it.thermalLevel * 30.0 }
                        ),
                        markerEvents = emptyList(),
                        fixedMaxY = 144.0,
                        unitLabel = "",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LegendItem(l10n.t("dashboard.charts.series.fps"), EmeraldAccent)
                        LegendItem(l10n.t("dashboard.charts.series.cpu"), AmberAccent)
                        LegendItem("Thermal (0-90)", CoralRed)
                    }
                }
            }
        }
    }
}

data class ChartSeries(
    val name: String,
    val color: Color,
    val strokeWidth: Float = 3.2f,
    val dashed: Boolean = false,
    val extractor: (MetricSample) -> Double
)

@Composable
fun MultiSeriesCanvasChart(
    samples: List<MetricSample>,
    series: List<ChartSeries>,
    markerEvents: List<TimelineEvent>,
    fixedMaxY: Double? = null,
    unitLabel: String = "MB",
    modifier: Modifier = Modifier
) {
    if (samples.size < 2) return
    val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    val minT = samples.first().elapsedSeconds
    val maxT = max(minT + 1.0, samples.last().elapsedSeconds)
    val maxY = fixedMaxY ?: max(
        64.0,
        series.flatMap { ser -> samples.map(ser.extractor) }.maxOrNull() ?: 256.0
    ) * 1.08

    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                String.format(Locale.US, "%.0f %s", maxY, unitLabel),
                fontSize = 10.sp,
                color = labelColor
            )
            Text(
                String.format(Locale.US, "%.0f s → %.0f s", minT, maxT),
                fontSize = 10.sp,
                color = labelColor
            )
        }
        Spacer(Modifier.height(4.dp))
        Canvas(modifier = modifier) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            for (step in 0..4) {
                val y = h - (step / 4f) * h
                drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            }

            // Event RuleMarks
            for (ev in markerEvents) {
                val fracX = ((ev.elapsedSeconds - minT) / (maxT - minT)).toFloat().coerceIn(0f, 1f)
                val x = fracX * w
                val col = if (ev.severity == EventSeverity.critical) CoralRed else AmberAccent
                drawLine(
                    color = col,
                    start = Offset(x, 0f),
                    end = Offset(x, h),
                    strokeWidth = 2.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                )
            }

            for (ser in series) {
                val path = Path()
                samples.forEachIndexed { idx, s ->
                    val x = (((s.elapsedSeconds - minT) / (maxT - minT)).toFloat().coerceIn(0f, 1f)) * w
                    val valY = ser.extractor(s).coerceIn(0.0, maxY)
                    val y = h - ((valY / maxY).toFloat() * h)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = ser.color,
                    style = Stroke(
                        width = ser.strokeWidth,
                        cap = StrokeCap.Round,
                        pathEffect = if (ser.dashed) PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f) else null
                    )
                )
            }
        }
    }
}

@Composable
fun ComparisonOverlayChart(
    baselineSamples: List<MetricSample>,
    candidateSamples: List<MetricSample>,
    modifier: Modifier = Modifier
) {
    if (baselineSamples.size < 2 && candidateSamples.size < 2) return
    val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
    val maxT = max(
        1.0,
        max(baselineSamples.lastOrNull()?.elapsedSeconds ?: 1.0, candidateSamples.lastOrNull()?.elapsedSeconds ?: 1.0)
    )
    val maxY = max(
        100.0,
        max(
            baselineSamples.maxOfOrNull { it.footprintMB } ?: 100.0,
            candidateSamples.maxOfOrNull { it.footprintMB } ?: 100.0
        ) * 1.1
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        for (step in 0..4) {
            val y = h - (step / 4f) * h
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }

        fun drawRun(list: List<MetricSample>, col: Color) {
            if (list.size < 2) return
            val path = Path()
            list.forEachIndexed { idx, s ->
                val x = ((s.elapsedSeconds / maxT).toFloat().coerceIn(0f, 1f)) * w
                val y = h - ((s.footprintMB / maxY).toFloat().coerceIn(0f, 1f)) * h
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, col, style = Stroke(width = 4f, cap = StrokeCap.Round))
        }

        drawRun(baselineSamples, CyanAccent)
        drawRun(candidateSamples, AmberAccent)
    }
}

@Composable
fun ScriptPreviewChart(points: List<PlannedCurvePoint>, modifier: Modifier = Modifier) {
    if (points.size < 2) return
    val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
    val maxT = max(1.0, points.last().timeSeconds)
    val maxMB = max(64.0, (points.maxOfOrNull { it.plannedMB } ?: 128.0) * 1.1)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        for (step in 0..3) {
            val y = h - (step / 3f) * h
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }
        val linePath = Path()
        val fillPath = Path()
        points.forEachIndexed { idx, pt ->
            val x = ((pt.timeSeconds / maxT).toFloat().coerceIn(0f, 1f)) * w
            val y = h - ((pt.plannedMB / maxMB).toFloat().coerceIn(0f, 1f)) * h
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (idx == points.lastIndex) {
                fillPath.lineTo(x, h)
                fillPath.close()
            }
        }
        drawPath(fillPath, CyanAccent.copy(alpha = 0.18f))
        drawPath(linePath, CyanAccent, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
    }
}

@Composable
private fun SeriesChip(title: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(color)
                )
                Spacer(Modifier.width(5.dp))
                Text(title, fontSize = 11.sp)
            }
        }
    )
}

@Composable
private fun LegendItem(title: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(title, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
