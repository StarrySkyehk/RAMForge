package com.starryskyehk.ramforge.reporting

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.starryskyehk.ramforge.models.MetricSample
import com.starryskyehk.ramforge.models.TestReport
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

enum class ExportFormat(val ext: String) {
    PDF("pdf"),
    CSV("csv"),
    JSON("json");

    val mimeType: String
        get() = when (this) {
            PDF -> "application/pdf"
            CSV -> "text/csv"
            JSON -> "application/json"
        }
}

object ReportExporter {
    private val prettyJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun exportJSON(report: TestReport): String = prettyJson.encodeToString(report)

    fun exportCSV(report: TestReport): String {
        val sb = StringBuilder()
        sb.appendLine("# RAMForge Memory Stress Report")
        sb.appendLine("# Title,${csvEscape(report.title)}")
        sb.appendLine(
            String.format(
                Locale.US,
                "# Device,%s,OS,%s %s,RAM_GB,%.2f",
                csvEscape(report.device.modelDisplayName),
                csvEscape(report.device.systemName),
                csvEscape(report.device.systemVersion),
                report.device.physicalMemoryGB
            )
        )
        sb.appendLine(
            String.format(
                Locale.US,
                "# Mode,%s,Target_MB,%d,Duration_s,%.2f,Peak_PSS_MB,%.2f,OOM,%s",
                report.configuration.mode.rawValue,
                report.configuration.targetMB,
                report.durationSeconds,
                report.summary.peakFootprintMB,
                report.summary.terminatedByOOM
            )
        )
        sb.appendLine("timestamp,elapsed_s,target_mb,allocated_mb,pss_mb,rss_mb,vsz_mb,swap_pss_mb,proc_avail_mb,sys_avail_mb,sys_cached_mb,swap_used_mb,pageouts_delta,app_cpu_pct,sys_cpu_pct,fps,frame_time_ms,dropped_frames,jank_count,thermal_level,temp_c,battery_pct,bandwidth_mbps,latency_ns")

        for (s in report.samples) {
            sb.appendLine(
                listOf(
                    csvEscape(s.timestamp),
                    String.format(Locale.US, "%.3f", s.elapsedSeconds),
                    String.format(Locale.US, "%.2f", s.targetMB),
                    String.format(Locale.US, "%.2f", s.allocatedMB),
                    String.format(Locale.US, "%.2f", s.footprintMB),
                    String.format(Locale.US, "%.2f", s.rssMB),
                    String.format(Locale.US, "%.2f", s.vszMB),
                    String.format(Locale.US, "%.2f", s.appCompressedMB),
                    String.format(Locale.US, "%.2f", s.procAvailableMB),
                    String.format(Locale.US, "%.2f", s.sysAvailableMB),
                    String.format(Locale.US, "%.2f", s.sysCompressedMB),
                    String.format(Locale.US, "%.2f", s.swapUsedMB),
                    s.pageoutsDelta.toString(),
                    String.format(Locale.US, "%.2f", s.appCPUPercent),
                    String.format(Locale.US, "%.2f", s.sysCPUPercent),
                    String.format(Locale.US, "%.2f", s.fps),
                    String.format(Locale.US, "%.2f", s.frameTimeMs),
                    s.droppedFramesDelta.toString(),
                    s.jankCountDelta.toString(),
                    s.thermalLevel.toString(),
                    String.format(Locale.US, "%.1f", s.temperatureC),
                    String.format(Locale.US, "%.1f", s.batteryPercent),
                    String.format(Locale.US, "%.2f", s.bandwidthMBps),
                    String.format(Locale.US, "%.2f", s.latencyNs)
                ).joinToString(",")
            )
        }

        if (report.events.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("# Event Timeline")
            sb.appendLine("event_timestamp,elapsed_s,category,severity,title,detail")
            for (ev in report.events) {
                sb.appendLine(
                    listOf(
                        csvEscape(ev.timestamp),
                        String.format(Locale.US, "%.2f", ev.elapsedSeconds),
                        csvEscape(ev.category.rawValue),
                        csvEscape(ev.severity.rawValue),
                        csvEscape(ev.title),
                        csvEscape(ev.detail)
                    ).joinToString(",")
                )
            }
        }
        return sb.toString()
    }

    fun exportPDF(report: TestReport, isChinese: Boolean = false): ByteArray {
        val doc = PdfDocument()
        val pageWidth = 612
        val pageHeight = 792
        val margin = 36f
        val contentWidth = pageWidth - margin * 2f

        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas = page.canvas
        var y = 0f

        val headerBg = Paint().apply { color = Color.rgb(15, 25, 46); style = Paint.Style.FILL }
        val headerTitle = Paint().apply {
            color = Color.WHITE; textSize = 17f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val headerSub = Paint().apply {
            color = Color.rgb(142, 199, 245); textSize = 10f; isAntiAlias = true
        }
        val sectionPaint = Paint().apply {
            color = Color.rgb(23, 64, 115); textSize = 13f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val rulePaint = Paint().apply { color = Color.rgb(215, 215, 215); strokeWidth = 1f }
        val labelPaint = Paint().apply {
            color = Color.DKGRAY; textSize = 9.5f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val valuePaint = Paint().apply {
            color = Color.BLACK; textSize = 10f; typeface = Typeface.MONOSPACE; isAntiAlias = true
        }

        fun drawHeader(subtitle: String) {
            canvas.drawRect(0f, 0f, pageWidth.toFloat(), 64f, headerBg)
            canvas.drawText(subtitle, margin, 28f, headerTitle)
            canvas.drawText(
                "RAMForge · ${report.device.modelDisplayName} · ${report.device.systemName} ${report.device.systemVersion}",
                margin,
                47f,
                headerSub
            )
            y = 84f
        }

        fun nextPage(subtitle: String) {
            doc.finishPage(page)
            pageNumber++
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            canvas = page.canvas
            drawHeader(subtitle)
        }

        fun drawHeading(title: String) {
            if (y > pageHeight - 90f) nextPage(report.title)
            canvas.drawText(title, margin, y, sectionPaint)
            y += 6f
            canvas.drawLine(margin, y, margin + contentWidth, y, rulePaint)
            y += 14f
        }

        fun drawGrid(items: List<Pair<String, String>>, columns: Int = 2) {
            val colW = contentWidth / columns.toFloat()
            val rows = ceil(items.size / columns.toDouble()).toInt()
            for (r in 0 until rows) {
                if (y > pageHeight - 44f) nextPage(report.title)
                for (c in 0 until columns) {
                    val idx = r * columns + c
                    if (idx >= items.size) continue
                    val x = margin + c * colW
                    val (k, v) = items[idx]
                    canvas.drawText(k.take(24), x, y, labelPaint)
                    canvas.drawText(v.take(28), x + colW * 0.46f, y, valuePaint)
                }
                y += 16f
            }
            y += 8f
        }

        drawHeader(report.title)
        drawHeading(if (isChinese) "设备信息与测试摘要" else "Device & Executive Summary")
        drawGrid(
            listOf(
                (if (isChinese) "设备型号" else "Model") to report.device.modelDisplayName,
                (if (isChinese) "系统版本" else "OS Version") to "${report.device.systemName} ${report.device.systemVersion}",
                (if (isChinese) "物理内存" else "Physical RAM") to String.format(Locale.US, "%.2f GB", report.device.physicalMemoryGB),
                "GPU" to report.device.gpuName,
                (if (isChinese) "开始时间" else "Started") to report.startedAt.take(19).replace('T', ' '),
                (if (isChinese) "测试耗时" else "Duration") to report.formattedDuration,
                (if (isChinese) "峰值 PSS" else "Peak PSS") to String.format(Locale.US, "%.1f MB", report.summary.peakFootprintMB),
                (if (isChinese) "平均 PSS" else "Avg PSS") to String.format(Locale.US, "%.1f MB", report.summary.averageFootprintMB),
                "Peak RSS / VSZ" to String.format(Locale.US, "%.0f / %.0f MB", report.summary.peakRSSMB, report.summary.peakVSZMB),
                (if (isChinese) "最低系统可用" else "Min Sys Avail") to String.format(Locale.US, "%.1f MB", report.summary.minSystemAvailableMB),
                "Avg / Min FPS" to String.format(Locale.US, "%.1f / %.1f", report.summary.averageFPS, report.summary.minFPS),
                (if (isChinese) "卡顿 / 掉帧" else "Janks / Drops") to "${report.summary.totalJankCount} / ${report.summary.totalDroppedFrames}",
                (if (isChinese) "峰值带宽" else "Peak Bandwidth") to String.format(Locale.US, "%.1f MB/s", report.summary.peakBandwidthMBps),
                (if (isChinese) "平均延迟" else "Avg Latency") to String.format(Locale.US, "%.1f ns", report.summary.averageLatencyNs),
                (if (isChinese) "内存警告" else "Trim Warnings") to "${report.summary.memoryWarningCount}",
                "OOM Killed" to if (report.summary.terminatedByOOM) "YES" else "NO",
                (if (isChinese) "最高温度" else "Peak Temp") to if (report.summary.peakTemperatureC > 0) String.format(Locale.US, "%.1f C", report.summary.peakTemperatureC) else "Lvl ${report.summary.peakThermalLevel}",
                (if (isChinese) "停止原因" else "Stop Reason") to report.summary.stopReason
            )
        )

        drawHeading(if (isChinese) "测试参数配置" else "Test Configuration")
        val cfg = report.configuration
        drawGrid(
            listOf(
                (if (isChinese) "模式" else "Mode") to cfg.mode.rawValue,
                (if (isChinese) "目标占用" else "Target MB") to "${cfg.targetMB} MB",
                (if (isChinese) "分配块策略" else "Block Size") to cfg.blockSizeStrategy.rawValue,
                (if (isChinese) "底层分配器" else "Allocator") to cfg.allocator.rawValue,
                "Touch Pages" to cfg.touchStrategy.rawValue,
                (if (isChinese) "并发线程" else "Threads") to "${cfg.threadCount}",
                (if (isChinese) "读写模式" else "R/W Pattern") to cfg.accessPattern.rawValue,
                "CPU / GPU" to "${if (cfg.enableCPUStress) "${cfg.cpuIntensityPercent}%" else "Off"} / ${if (cfg.enableGPUStress) "${cfg.gpuIntensityPercent}%" else "Off"}"
            )
        )

        if (report.samples.size >= 2) {
            drawHeading(if (isChinese) "PSS 足迹与系统可用曲线" else "PSS Footprint & System Response Curve")
            val chartRect = RectF(margin, y, margin + contentWidth, y + 165f)
            drawVectorChart(canvas, report.samples, chartRect)
            y += 180f
        }

        report.leakAnalysis?.let { leak ->
            drawHeading(if (isChinese) "内存泄漏线性回归分析" else "Leak Linear Regression Analysis")
            drawGrid(
                listOf(
                    "Slope (MB/cycle)" to String.format(Locale.US, "%.3f", leak.slopeMBPerCycle),
                    "R^2" to String.format(Locale.US, "%.3f", leak.rSquared),
                    "Net Delta" to String.format(Locale.US, "%.2f MB", leak.netDeltaMB),
                    "Verdict" to leak.verdict.rawValue
                )
            )
        }

        report.fragmentationAnalysis?.let { frag ->
            drawHeading(if (isChinese) "内存碎片化统计" else "Memory Fragmentation Analysis")
            drawGrid(
                listOf(
                    "Rounds" to "${frag.rounds}",
                    "Attempts / Fails" to "${frag.totalAttempts} / ${frag.failedAttempts}",
                    "Failure Rate" to String.format(Locale.US, "%.2f%%", frag.failureRatePercent),
                    "Max Contiguous" to "${frag.maxContiguousProbeMB} MB"
                )
            )
        }

        report.oomAnalysis?.let { oom ->
            drawHeading(if (isChinese) "OOM 边界分析" else "OOM Boundary Analysis")
            drawGrid(
                listOf(
                    "Safe Mode" to if (oom.safeModeUsed) "Enabled" else "Disabled",
                    "Est. Ceiling" to String.format(Locale.US, "%.1f MB", oom.estimatedCeilingMB),
                    "Confirmed Crash" to (oom.confirmedCrashFootprintMB?.let { String.format(Locale.US, "%.1f MB", it) } ?: "N/A"),
                    "Warnings Received" to "${oom.memoryWarningsReceived}"
                )
            )
        }

        if (report.events.isNotEmpty()) {
            drawHeading(if (isChinese) "事件时间线" else "Event Timeline")
            val evPaint = Paint().apply {
                color = Color.DKGRAY; textSize = 8.5f; typeface = Typeface.MONOSPACE; isAntiAlias = true
            }
            for (ev in report.events) {
                if (y > pageHeight - 36f) nextPage("${report.title} (Events)")
                val line = String.format(
                    Locale.US,
                    "[+%6.1fs] [%-9s] %s — %s",
                    ev.elapsedSeconds,
                    ev.category.rawValue,
                    ev.title,
                    ev.detail
                )
                canvas.drawText(line.take(92), margin, y, evPaint)
                y += 13f
            }
        }

        doc.finishPage(page)
        val out = ByteArrayOutputStream()
        doc.writeTo(out)
        doc.close()
        return out.toByteArray()
    }

    private fun drawVectorChart(canvas: Canvas, samples: List<MetricSample>, rect: RectF) {
        val bg = Paint().apply { color = Color.rgb(247, 249, 252); style = Paint.Style.FILL }
        val border = Paint().apply { color = Color.rgb(200, 205, 215); style = Paint.Style.STROKE; strokeWidth = 1f }
        canvas.drawRect(rect, bg)
        canvas.drawRect(rect, border)

        val plot = RectF(rect.left + 40f, rect.top + 20f, rect.right - 12f, rect.bottom - 14f)
        val maxT = max(1.0, samples.last().elapsedSeconds)
        val maxMB = max(100.0, samples.maxOf { max(it.targetMB, max(it.footprintMB, it.sysAvailableMB)) })

        val gridPaint = Paint().apply { color = Color.rgb(225, 228, 234); strokeWidth = 0.7f }
        val axisText = Paint().apply { color = Color.GRAY; textSize = 7.5f; isAntiAlias = true }
        for (i in 0..4) {
            val frac = i / 4f
            val gy = plot.bottom - frac * plot.height()
            canvas.drawLine(plot.left, gy, plot.right, gy, gridPaint)
            canvas.drawText(String.format(Locale.US, "%.0f", maxMB * frac), rect.left + 4f, gy + 3f, axisText)
        }

        fun drawLine(extractor: (MetricSample) -> Double, lineColor: Int, dashed: Boolean = false) {
            val paint = Paint().apply {
                color = lineColor
                style = Paint.Style.STROKE
                strokeWidth = 1.8f
                isAntiAlias = true
                if (dashed) pathEffect = DashPathEffect(floatArrayOf(6f, 4f), 0f)
            }
            val path = Path()
            samples.forEachIndexed { idx, s ->
                val px = plot.left + ((s.elapsedSeconds / maxT).toFloat() * plot.width())
                val py = plot.bottom - ((min(maxMB, max(0.0, extractor(s))) / maxMB).toFloat() * plot.height())
                if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            canvas.drawPath(path, paint)
        }

        drawLine({ it.targetMB }, Color.GRAY, dashed = true)
        drawLine({ it.sysAvailableMB }, Color.rgb(22, 163, 74))
        drawLine({ it.footprintMB }, Color.rgb(2, 132, 199))

        val legPaint = Paint().apply { textSize = 8f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true }
        legPaint.color = Color.rgb(2, 132, 199)
        canvas.drawText("— App PSS (MB)", plot.left, rect.top + 13f, legPaint)
        legPaint.color = Color.rgb(22, 163, 74)
        canvas.drawText("— Sys Avail (MB)", plot.left + 95f, rect.top + 13f, legPaint)
        legPaint.color = Color.GRAY
        canvas.drawText("-- Target (MB)", plot.left + 195f, rect.top + 13f, legPaint)
    }

    fun writeExportFile(
        context: Context,
        report: TestReport,
        format: ExportFormat,
        filename: String? = null,
        isChinese: Boolean = false
    ): File? {
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val extDir = context.getExternalFilesDir("exports")?.apply { mkdirs() }

        val baseName = (filename ?: "RAMForge_${report.configuration.mode.rawValue}_${report.id.take(8)}")
            .replace(Regex("[^A-Za-z0-9_\\-]"), "_")
        val fullName = if (baseName.endsWith(".${format.ext}", ignoreCase = true)) baseName else "$baseName.${format.ext}"

        val bytes: ByteArray = when (format) {
            ExportFormat.JSON -> exportJSON(report).toByteArray(Charsets.UTF_8)
            ExportFormat.CSV -> exportCSV(report).toByteArray(Charsets.UTF_8)
            ExportFormat.PDF -> exportPDF(report, isChinese)
        }

        val internalFile = File(dir, fullName)
        return runCatching {
            internalFile.writeBytes(bytes)
            extDir?.let { File(it, fullName).writeBytes(bytes) }
            internalFile
        }.getOrNull()
    }

    fun shareFile(context: Context, file: File, format: ExportFormat) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Share ${format.ext.uppercase()}")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    fun csvEscape(value: String): String {
        return if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
    }
}
