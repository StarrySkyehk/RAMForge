package com.starryskyehk.ramforge.models

import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.UUID

@Serializable
data class DeviceSnapshot(
    val deviceName: String = "",
    val modelIdentifier: String = "",
    val modelDisplayName: String = "",
    val systemName: String = "Android",
    val systemVersion: String = "",
    val physicalMemoryGB: Double = 0.0,
    val processorCount: Int = 1,
    val gpuName: String = "Unknown",
    val maxRefreshRateHz: Int = 60,
    val isSimulator: Boolean = false,
    val estimatedJetsamCeilingMB: Double? = null,
    val osPageSizeBytes: Long = 4096L,
    val dalvikHeapMB: Int = 256,
    val dalvikLargeHeapMB: Int = 512
)

@Serializable
data class ReportSummary(
    val peakAllocatedMB: Double = 0.0,
    val peakFootprintMB: Double = 0.0,
    val averageFootprintMB: Double = 0.0,
    val peakRSSMB: Double = 0.0,
    val peakVSZMB: Double = 0.0,
    val peakCompressedMB: Double = 0.0,
    val minSystemAvailableMB: Double = 0.0,
    val minProcAvailableMB: Double = 0.0,
    val peakSwapUsedMB: Double = 0.0,
    val totalPageouts: Long = 0L,
    val averageAppCPUPercent: Double = 0.0,
    val peakAppCPUPercent: Double = 0.0,
    val averageFPS: Double = 60.0,
    val minFPS: Double = 60.0,
    val totalDroppedFrames: Int = 0,
    val totalJankCount: Int = 0,
    val peakBandwidthMBps: Double = 0.0,
    val averageBandwidthMBps: Double = 0.0,
    val averageLatencyNs: Double = 0.0,
    val peakThermalLevel: Int = 0,
    val peakTemperatureC: Double = -1.0,
    val startBatteryPercent: Double = -1.0,
    val endBatteryPercent: Double = -1.0,
    val memoryWarningCount: Int = 0,
    val criticalPressureCount: Int = 0,
    val allocationAttempts: Int = 0,
    val allocationFailures: Int = 0,
    val terminatedByOOM: Boolean = false,
    val stopReason: String = "Completed"
)

@Serializable
enum class LeakVerdict(val rawValue: String) {
    noLeak("noLeak"),
    minorDrift("minorDrift"),
    suspectedLeak("suspectedLeak");

    val localizationKey: String get() = "leak.verdict.$rawValue"
}

@Serializable
data class LeakAnalysis(
    val baselinesMB: List<Double>,
    val slopeMBPerCycle: Double,
    val rSquared: Double,
    val netDeltaMB: Double,
    val verdict: LeakVerdict
)

@Serializable
data class FragmentationAnalysis(
    val rounds: Int,
    val totalAttempts: Int,
    val failedAttempts: Int,
    val failureRatePercent: Double,
    val maxContiguousProbeMB: Int
)

@Serializable
data class OOMAnalysis(
    val safeModeUsed: Boolean,
    val estimatedCeilingMB: Double,
    val confirmedCrashFootprintMB: Double? = null,
    val memoryWarningsReceived: Int
)

@Serializable
data class TestReport(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val startedAt: String,
    val endedAt: String,
    val durationSeconds: Double,
    val configuration: StressConfiguration,
    val device: DeviceSnapshot,
    val summary: ReportSummary,
    val leakAnalysis: LeakAnalysis? = null,
    val fragmentationAnalysis: FragmentationAnalysis? = null,
    val oomAnalysis: OOMAnalysis? = null,
    val samples: List<MetricSample> = emptyList(),
    val events: List<TimelineEvent> = emptyList()
) {
    val formattedDuration: String
        get() {
            val secs = durationSeconds.toInt()
            return when {
                secs >= 3600 -> String.format(Locale.US, "%dh %02dm %02ds", secs / 3600, (secs % 3600) / 60, secs % 60)
                secs >= 60 -> String.format(Locale.US, "%dm %02ds", secs / 60, secs % 60)
                else -> String.format(Locale.US, "%.1fs", durationSeconds)
            }
        }
}
