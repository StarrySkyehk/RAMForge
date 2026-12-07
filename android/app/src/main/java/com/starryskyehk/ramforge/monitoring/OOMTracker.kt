package com.starryskyehk.ramforge.monitoring

import android.content.Context
import com.starryskyehk.ramforge.models.AppSettings
import com.starryskyehk.ramforge.models.DeviceSnapshot
import com.starryskyehk.ramforge.models.EventCategory
import com.starryskyehk.ramforge.models.EventSeverity
import com.starryskyehk.ramforge.models.MetricSample
import com.starryskyehk.ramforge.models.OOMAnalysis
import com.starryskyehk.ramforge.models.ReportSummary
import com.starryskyehk.ramforge.models.StressConfiguration
import com.starryskyehk.ramforge.models.TestReport
import com.starryskyehk.ramforge.models.TimelineEvent
import com.starryskyehk.ramforge.reporting.ReportStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.util.Locale

@Serializable
data class OOMCheckpoint(
    val sessionId: String,
    val title: String,
    val startedAtEpochMs: Long,
    val lastUpdatedAtEpochMs: Long,
    val configuration: StressConfiguration,
    val device: DeviceSnapshot,
    val lastTargetMB: Double,
    val lastAllocatedMB: Double,
    val lastFootprintMB: Double,
    val peakFootprintMB: Double,
    val peakAllocatedMB: Double,
    val peakRSSMB: Double,
    val minSysAvailableMB: Double,
    val memoryWarningCount: Int,
    val criticalPressureCount: Int,
    val endedNormally: Boolean,
    val recentSamples: List<MetricSample>,
    val events: List<TimelineEvent>
)

class OOMTracker(context: Context) {
    private val checkpointFile: File
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    init {
        val dir = File(context.filesDir, "ramforge")
        dir.mkdirs()
        checkpointFile = File(dir, "active_session.json")
    }

    fun startSession(
        sessionId: String,
        title: String,
        configuration: StressConfiguration,
        device: DeviceSnapshot
    ) {
        val now = System.currentTimeMillis()
        val cp = OOMCheckpoint(
            sessionId = sessionId,
            title = title,
            startedAtEpochMs = now,
            lastUpdatedAtEpochMs = now,
            configuration = configuration,
            device = device,
            lastTargetMB = 0.0,
            lastAllocatedMB = 0.0,
            lastFootprintMB = 0.0,
            peakFootprintMB = 0.0,
            peakAllocatedMB = 0.0,
            peakRSSMB = 0.0,
            minSysAvailableMB = Double.MAX_VALUE,
            memoryWarningCount = 0,
            criticalPressureCount = 0,
            endedNormally = false,
            recentSamples = emptyList(),
            events = emptyList()
        )
        writeAtomic(cp)
    }

    fun updateCheckpoint(
        sessionId: String,
        targetMB: Double,
        allocatedMB: Double,
        latestSample: MetricSample?,
        peakFootprintMB: Double,
        peakAllocatedMB: Double,
        peakRSSMB: Double,
        minSysAvailableMB: Double,
        memoryWarningCount: Int,
        criticalPressureCount: Int,
        samples: List<MetricSample>,
        events: List<TimelineEvent>
    ) {
        val prev = readCheckpoint() ?: return
        if (prev.sessionId != sessionId) return
        val updated = prev.copy(
            lastUpdatedAtEpochMs = System.currentTimeMillis(),
            lastTargetMB = targetMB,
            lastAllocatedMB = allocatedMB,
            lastFootprintMB = latestSample?.footprintMB ?: prev.lastFootprintMB,
            peakFootprintMB = maxOf(prev.peakFootprintMB, peakFootprintMB),
            peakAllocatedMB = maxOf(prev.peakAllocatedMB, peakAllocatedMB),
            peakRSSMB = maxOf(prev.peakRSSMB, peakRSSMB),
            minSysAvailableMB = minOf(prev.minSysAvailableMB, minSysAvailableMB),
            memoryWarningCount = memoryWarningCount,
            criticalPressureCount = criticalPressureCount,
            recentSamples = samples.takeLast(240),
            events = events.takeLast(120)
        )
        writeAtomic(updated)
    }

    fun markEndedNormally(sessionId: String) {
        val prev = readCheckpoint()
        if (prev != null && prev.sessionId == sessionId) {
            writeAtomic(prev.copy(endedNormally = true, lastUpdatedAtEpochMs = System.currentTimeMillis()))
        }
        clearCheckpoint()
    }

    fun clearCheckpoint() {
        runCatching { checkpointFile.delete() }
    }

    fun recoverIfNeeded(reportStore: ReportStore, settings: AppSettings): TestReport? {
        val cp = readCheckpoint() ?: return null
        if (cp.endedNormally) return null

        val duration = ((cp.lastUpdatedAtEpochMs - cp.startedAtEpochMs) / 1000.0).coerceAtLeast(0.5)
        val crashEvent = TimelineEvent(
            timestamp = Instant.ofEpochMilli(cp.lastUpdatedAtEpochMs).toString(),
            elapsedSeconds = duration,
            category = EventCategory.oom,
            severity = EventSeverity.critical,
            title = "Android lmkd / OOM Termination Detected",
            detail = String.format(
                Locale.US,
                "Process killed at %.1f MB PSS (allocated %.1f MB, target %.0f MB).",
                cp.peakFootprintMB, cp.peakAllocatedMB, cp.lastTargetMB
            )
        )

        val samples = cp.recentSamples
        val count = samples.size.coerceAtLeast(1).toDouble()
        val avgFootprint = if (samples.isEmpty()) cp.peakFootprintMB else samples.sumOf { it.footprintMB } / count
        val avgFPS = if (samples.isEmpty()) 60.0 else samples.sumOf { it.fps } / count
        val minFPS = samples.minOfOrNull { it.fps } ?: avgFPS

        val summary = ReportSummary(
            peakAllocatedMB = cp.peakAllocatedMB,
            peakFootprintMB = cp.peakFootprintMB,
            averageFootprintMB = avgFootprint,
            peakRSSMB = cp.peakRSSMB,
            peakVSZMB = samples.maxOfOrNull { it.vszMB } ?: cp.peakFootprintMB,
            peakCompressedMB = samples.maxOfOrNull { it.appCompressedMB } ?: 0.0,
            minSystemAvailableMB = if (cp.minSysAvailableMB == Double.MAX_VALUE) 0.0 else cp.minSysAvailableMB,
            minProcAvailableMB = samples.minOfOrNull { it.procAvailableMB } ?: 0.0,
            peakSwapUsedMB = samples.maxOfOrNull { it.swapUsedMB } ?: 0.0,
            totalPageouts = samples.sumOf { it.pageoutsDelta },
            averageAppCPUPercent = if (samples.isEmpty()) 0.0 else samples.sumOf { it.appCPUPercent } / count,
            peakAppCPUPercent = samples.maxOfOrNull { it.appCPUPercent } ?: 0.0,
            averageFPS = avgFPS,
            minFPS = minFPS,
            totalDroppedFrames = samples.sumOf { it.droppedFramesDelta },
            totalJankCount = samples.sumOf { it.jankCountDelta },
            peakBandwidthMBps = samples.maxOfOrNull { it.bandwidthMBps } ?: 0.0,
            averageBandwidthMBps = if (samples.isEmpty()) 0.0 else samples.sumOf { it.bandwidthMBps } / count,
            averageLatencyNs = if (samples.isEmpty()) 0.0 else samples.sumOf { it.latencyNs } / count,
            peakThermalLevel = samples.maxOfOrNull { it.thermalLevel } ?: 0,
            peakTemperatureC = samples.maxOfOrNull { it.temperatureC } ?: -1.0,
            startBatteryPercent = samples.firstOrNull()?.batteryPercent ?: -1.0,
            endBatteryPercent = samples.lastOrNull()?.batteryPercent ?: -1.0,
            memoryWarningCount = cp.memoryWarningCount,
            criticalPressureCount = cp.criticalPressureCount,
            terminatedByOOM = true,
            stopReason = "Android OOM / lmkd Termination"
        )

        val report = TestReport(
            id = cp.sessionId,
            title = "${cp.title} [OOM]",
            startedAt = Instant.ofEpochMilli(cp.startedAtEpochMs).toString(),
            endedAt = Instant.ofEpochMilli(cp.lastUpdatedAtEpochMs).toString(),
            durationSeconds = duration,
            configuration = cp.configuration,
            device = cp.device,
            summary = summary,
            oomAnalysis = OOMAnalysis(
                safeModeUsed = cp.configuration.oomSafeMode,
                estimatedCeilingMB = cp.peakFootprintMB,
                confirmedCrashFootprintMB = cp.peakFootprintMB,
                memoryWarningsReceived = cp.memoryWarningCount
            ),
            samples = samples,
            events = cp.events + crashEvent
        )

        reportStore.save(report)
        settings.recordOOMCrash(cp.peakFootprintMB)
        clearCheckpoint()
        return report
    }

    private fun readCheckpoint(): OOMCheckpoint? = runCatching {
        if (!checkpointFile.exists()) return null
        json.decodeFromString<OOMCheckpoint>(checkpointFile.readText())
    }.getOrNull()

    private fun writeAtomic(cp: OOMCheckpoint) {
        runCatching {
            val tmp = File(checkpointFile.parentFile, "active_session.tmp")
            tmp.writeText(json.encodeToString(cp))
            if (!tmp.renameTo(checkpointFile)) {
                checkpointFile.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }
}
