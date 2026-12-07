package com.starryskyehk.ramforge

import com.starryskyehk.ramforge.models.DeviceSnapshot
import com.starryskyehk.ramforge.models.EventCategory
import com.starryskyehk.ramforge.models.EventSeverity
import com.starryskyehk.ramforge.models.MetricSample
import com.starryskyehk.ramforge.models.ReportSummary
import com.starryskyehk.ramforge.models.StressPreset
import com.starryskyehk.ramforge.models.TestReport
import com.starryskyehk.ramforge.models.TimelineEvent
import com.starryskyehk.ramforge.reporting.ReportExporter
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportExporterTest {
    private fun fixture(): TestReport {
        val dev = DeviceSnapshot(
            deviceName = "Pixel 9 Pro",
            modelIdentifier = "caiman",
            modelDisplayName = "Google Pixel 9 Pro",
            systemName = "Android",
            systemVersion = "15 (API 35)",
            physicalMemoryGB = 16.0,
            processorCount = 8,
            gpuName = "Mali-G715",
            maxRefreshRateHz = 120,
            isSimulator = false
        )
        val s1 = MetricSample(
            timestamp = "2026-12-07T00:00:00Z",
            elapsedSeconds = 0.0,
            targetMB = 256.0,
            allocatedMB = 256.0,
            footprintMB = 262.0,
            rssMB = 290.0,
            vszMB = 1400.0,
            appCompressedMB = 4.0,
            procAvailableMB = 8000.0,
            sysAvailableMB = 8000.0,
            sysCompressedMB = 120.0,
            swapUsedMB = 40.0,
            appCPUPercent = 22.0,
            sysCPUPercent = 28.0,
            fps = 120.0,
            frameTimeMs = 8.3,
            droppedFramesDelta = 0,
            jankCountDelta = 0,
            thermalLevel = 0,
            temperatureC = 34.5,
            batteryPercent = 90.0,
            batteryCharging = false,
            bandwidthMBps = 16000.0,
            latencyNs = 44.0
        )
        val ev = TimelineEvent(
            timestamp = "2026-12-07T00:00:01Z",
            elapsedSeconds = 1.0,
            category = EventCategory.lifecycle,
            severity = EventSeverity.info,
            title = "Started",
            detail = "Detail, with comma"
        )
        return TestReport(
            title = "Android Fixture",
            startedAt = "2026-12-07T00:00:00Z",
            endedAt = "2026-12-07T00:00:02Z",
            durationSeconds = 2.0,
            configuration = StressPreset.light.configuration,
            device = dev,
            summary = ReportSummary(peakFootprintMB = 262.0, averageFPS = 120.0),
            samples = listOf(s1),
            events = listOf(ev)
        )
    }

    @Test
    fun jsonRoundTrip() {
        val report = fixture()
        val encoded = ReportExporter.exportJSON(report)
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString<TestReport>(encoded)
        assertEquals(report.id, decoded.id)
        assertEquals(262.0, decoded.summary.peakFootprintMB, 0.01)
        assertEquals(1, decoded.samples.size)
    }

    @Test
    fun csvContainsHeadersAndEscapedDetail() {
        val csv = ReportExporter.exportCSV(fixture())
        assertTrue(csv.contains("timestamp,elapsed_s,target_mb,allocated_mb,pss_mb"))
        assertTrue(csv.contains("262.00"))
        assertTrue(csv.contains("\"Detail, with comma\""))
    }
}
