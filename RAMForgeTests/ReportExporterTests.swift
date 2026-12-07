import XCTest
@testable import RAMForge

final class ReportExporterTests: XCTestCase {
    private func makeFixtureReport() -> TestReport {
        let device = DeviceSnapshot(
            deviceName: "Test iPhone",
            modelIdentifier: "iPhone18,2",
            modelDisplayName: "iPhone 17 Pro Max",
            systemName: "iOS",
            systemVersion: "27.2",
            physicalMemoryGB: 12.0,
            processorCount: 6,
            gpuName: "Apple GPU",
            maxRefreshRateHz: 120,
            isSimulator: true,
            estimatedJetsamCeilingMB: 6144
        )
        let samples = [
            MetricSample(
                elapsedSeconds: 0.0,
                targetMB: 256,
                allocatedMB: 256,
                footprintMB: 260,
                rssMB: 280,
                vszMB: 1200,
                appCompressedMB: 2,
                procAvailableMB: 5884,
                sysAvailableMB: 4200,
                sysCompressedMB: 150,
                swapUsedMB: 0,
                pageoutsDelta: 0,
                appCPUPercent: 18.5,
                sysCPUPercent: 24.0,
                fps: 120,
                frameTimeMs: 8.3,
                droppedFramesDelta: 0,
                jankCountDelta: 0,
                thermalLevel: 0,
                batteryPercent: 88,
                batteryCharging: false,
                bandwidthMBps: 14200,
                latencyNs: 42.5
            ),
            MetricSample(
                elapsedSeconds: 1.0,
                targetMB: 256,
                allocatedMB: 256,
                footprintMB: 262,
                rssMB: 282,
                vszMB: 1200,
                appCompressedMB: 2,
                procAvailableMB: 5882,
                sysAvailableMB: 4190,
                sysCompressedMB: 155,
                swapUsedMB: 0,
                pageoutsDelta: 0,
                appCPUPercent: 20.0,
                sysCPUPercent: 25.5,
                fps: 118,
                frameTimeMs: 8.5,
                droppedFramesDelta: 0,
                jankCountDelta: 0,
                thermalLevel: 0,
                batteryPercent: 88,
                batteryCharging: false,
                bandwidthMBps: 14500,
                latencyNs: 41.2
            )
        ]
        let events = [
            TimelineEvent(
                elapsedSeconds: 0.5,
                category: .lifecycle,
                severity: .info,
                title: "Test Event",
                detail: "Detail, with comma"
            )
        ]
        let summary = ReportSummary(
            peakAllocatedMB: 256,
            peakFootprintMB: 262,
            averageFootprintMB: 261,
            peakRSSMB: 282,
            peakVSZMB: 1200,
            peakCompressedMB: 2,
            minSystemAvailableMB: 4190,
            minProcAvailableMB: 5882,
            peakSwapUsedMB: 0,
            totalPageouts: 0,
            averageAppCPUPercent: 19.25,
            peakAppCPUPercent: 20.0,
            averageFPS: 119.0,
            minFPS: 118.0,
            totalDroppedFrames: 0,
            totalJankCount: 0,
            peakBandwidthMBps: 14500,
            averageBandwidthMBps: 14350,
            averageLatencyNs: 41.85,
            peakThermalLevel: 0,
            startBatteryPercent: 88,
            endBatteryPercent: 88,
            memoryWarningCount: 0,
            criticalPressureCount: 0,
            allocationAttempts: 128,
            allocationFailures: 0,
            terminatedByOOM: false,
            stopReason: "Completed"
        )

        return TestReport(
            title: "Fixture Report",
            startedAt: Date(),
            endedAt: Date().addingTimeInterval(1.0),
            durationSeconds: 1.0,
            configuration: StressPreset.light.configuration,
            device: device,
            summary: summary,
            leakAnalysis: nil,
            fragmentationAnalysis: nil,
            oomAnalysis: nil,
            samples: samples,
            events: events
        )
    }

    func testJSONRoundTrip() throws {
        let report = makeFixtureReport()
        let jsonData = ReportExporter.exportJSON(report: report)
        XCTAssertFalse(jsonData.isEmpty)

        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        let decoded = try decoder.decode(TestReport.self, from: jsonData)
        XCTAssertEqual(decoded.id, report.id)
        XCTAssertEqual(decoded.summary.peakFootprintMB, report.summary.peakFootprintMB)
        XCTAssertEqual(decoded.samples.count, 2)
    }

    func testCSVFormatContainsHeadersAndRows() {
        let report = makeFixtureReport()
        let csvData = ReportExporter.exportCSV(report: report)
        let text = String(data: csvData, encoding: .utf8) ?? ""
        XCTAssertTrue(text.contains("timestamp,elapsed_s,target_mb"))
        XCTAssertTrue(text.contains("262.00"))
        XCTAssertTrue(text.contains("\"Detail, with comma\""))
    }

    @MainActor
    func testPDFExportProducesValidPDFHeader() {
        let report = makeFixtureReport()
        let pdfData = ReportExporter.exportPDF(report: report, isChinese: false)
        XCTAssertGreaterThan(pdfData.count, 1024)
        let prefix = String(data: pdfData.prefix(5), encoding: .ascii)
        XCTAssertEqual(prefix, "%PDF-")
    }
}
