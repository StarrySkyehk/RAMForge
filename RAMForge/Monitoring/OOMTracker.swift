import Foundation

struct OOMCheckpoint: Codable, Sendable {
    var sessionId: UUID
    var title: String
    var startedAt: Date
    var lastUpdatedAt: Date
    var configuration: StressConfiguration
    var device: DeviceSnapshot
    var lastTargetMB: Double
    var lastAllocatedMB: Double
    var lastFootprintMB: Double
    var peakFootprintMB: Double
    var peakAllocatedMB: Double
    var peakRSSMB: Double
    var minSysAvailableMB: Double
    var memoryWarningCount: Int
    var criticalPressureCount: Int
    var endedNormally: Bool
    var recentSamples: [MetricSample]
    var events: [TimelineEvent]
}

@MainActor
final class OOMTracker {
    private let checkpointURL: URL

    init() {
        let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        let dir = appSupport.appendingPathComponent("RAMForge", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        self.checkpointURL = dir.appendingPathComponent("active_session.json")
    }

    func startSession(
        sessionId: UUID,
        title: String,
        configuration: StressConfiguration,
        device: DeviceSnapshot
    ) {
        let cp = OOMCheckpoint(
            sessionId: sessionId,
            title: title,
            startedAt: Date(),
            lastUpdatedAt: Date(),
            configuration: configuration,
            device: device,
            lastTargetMB: 0,
            lastAllocatedMB: 0,
            lastFootprintMB: 0,
            peakFootprintMB: 0,
            peakAllocatedMB: 0,
            peakRSSMB: 0,
            minSysAvailableMB: Double.greatestFiniteMagnitude,
            memoryWarningCount: 0,
            criticalPressureCount: 0,
            endedNormally: false,
            recentSamples: [],
            events: []
        )
        writeCheckpoint(cp)
    }

    func updateCheckpoint(
        sessionId: UUID,
        targetMB: Double,
        allocatedMB: Double,
        latestSample: MetricSample?,
        peakFootprintMB: Double,
        peakAllocatedMB: Double,
        peakRSSMB: Double,
        minSysAvailableMB: Double,
        memoryWarningCount: Int,
        criticalPressureCount: Int,
        samples: [MetricSample],
        events: [TimelineEvent]
    ) {
        guard var cp = readCheckpoint(), cp.sessionId == sessionId else { return }
        cp.lastUpdatedAt = Date()
        cp.lastTargetMB = targetMB
        cp.lastAllocatedMB = allocatedMB
        cp.lastFootprintMB = latestSample?.footprintMB ?? cp.lastFootprintMB
        cp.peakFootprintMB = max(cp.peakFootprintMB, peakFootprintMB)
        cp.peakAllocatedMB = max(cp.peakAllocatedMB, peakAllocatedMB)
        cp.peakRSSMB = max(cp.peakRSSMB, peakRSSMB)
        cp.minSysAvailableMB = min(cp.minSysAvailableMB, minSysAvailableMB)
        cp.memoryWarningCount = memoryWarningCount
        cp.criticalPressureCount = criticalPressureCount
        cp.recentSamples = Array(samples.suffix(240))
        cp.events = Array(events.suffix(120))
        writeCheckpoint(cp)
    }

    func markEndedNormally(sessionId: UUID) {
        if var cp = readCheckpoint(), cp.sessionId == sessionId {
            cp.endedNormally = true
            cp.lastUpdatedAt = Date()
            writeCheckpoint(cp)
        }
        clearCheckpoint()
    }

    func clearCheckpoint() {
        try? FileManager.default.removeItem(at: checkpointURL)
    }

    func recoverIfNeeded(reportStore: ReportStore, settings: AppSettings) -> TestReport? {
        guard let cp = readCheckpoint(), cp.endedNormally == false else {
            return nil
        }

        let duration = max(0.5, cp.lastUpdatedAt.timeIntervalSince(cp.startedAt))
        let crashEvent = TimelineEvent(
            elapsedSeconds: duration,
            category: .oom,
            severity: .critical,
            title: "Jetsam OOM Termination Detected",
            detail: String(
                format: "Process terminated at %.1f MB footprint (allocated %.1f MB, target %.0f MB).",
                cp.peakFootprintMB,
                cp.peakAllocatedMB,
                cp.lastTargetMB
            )
        )
        var events = cp.events
        events.append(crashEvent)

        let avgFootprint = cp.recentSamples.isEmpty
            ? cp.peakFootprintMB
            : cp.recentSamples.map(\.footprintMB).reduce(0, +) / Double(cp.recentSamples.count)

        let avgFPS = cp.recentSamples.isEmpty
            ? 60.0
            : cp.recentSamples.map(\.fps).reduce(0, +) / Double(cp.recentSamples.count)

        let minFPS = cp.recentSamples.map(\.fps).min() ?? avgFPS
        let minProcAvail = cp.recentSamples.map(\.procAvailableMB).min() ?? 0
        let peakVSZ = cp.recentSamples.map(\.vszMB).max() ?? cp.peakFootprintMB
        let peakCompressed = cp.recentSamples.map(\.appCompressedMB).max() ?? 0
        let peakSwap = cp.recentSamples.map(\.swapUsedMB).max() ?? 0
        let totalPageouts = cp.recentSamples.reduce(0) { $0 + $1.pageoutsDelta }
        let peakCPU = cp.recentSamples.map(\.appCPUPercent).max() ?? 0
        let avgCPU = cp.recentSamples.isEmpty ? 0 : cp.recentSamples.map(\.appCPUPercent).reduce(0, +) / Double(cp.recentSamples.count)
        let peakBW = cp.recentSamples.map(\.bandwidthMBps).max() ?? 0
        let avgBW = cp.recentSamples.isEmpty ? 0 : cp.recentSamples.map(\.bandwidthMBps).reduce(0, +) / Double(cp.recentSamples.count)
        let avgLat = cp.recentSamples.isEmpty ? 0 : cp.recentSamples.map(\.latencyNs).reduce(0, +) / Double(cp.recentSamples.count)
        let peakThermal = cp.recentSamples.map(\.thermalLevel).max() ?? 0
        let startBat = cp.recentSamples.first?.batteryPercent ?? -1
        let endBat = cp.recentSamples.last?.batteryPercent ?? -1

        let summary = ReportSummary(
            peakAllocatedMB: cp.peakAllocatedMB,
            peakFootprintMB: cp.peakFootprintMB,
            averageFootprintMB: avgFootprint,
            peakRSSMB: cp.peakRSSMB,
            peakVSZMB: peakVSZ,
            peakCompressedMB: peakCompressed,
            minSystemAvailableMB: cp.minSysAvailableMB == Double.greatestFiniteMagnitude ? 0 : cp.minSysAvailableMB,
            minProcAvailableMB: minProcAvail,
            peakSwapUsedMB: peakSwap,
            totalPageouts: totalPageouts,
            averageAppCPUPercent: avgCPU,
            peakAppCPUPercent: peakCPU,
            averageFPS: avgFPS,
            minFPS: minFPS,
            totalDroppedFrames: cp.recentSamples.reduce(0) { $0 + $1.droppedFramesDelta },
            totalJankCount: cp.recentSamples.reduce(0) { $0 + $1.jankCountDelta },
            peakBandwidthMBps: peakBW,
            averageBandwidthMBps: avgBW,
            averageLatencyNs: avgLat,
            peakThermalLevel: peakThermal,
            startBatteryPercent: startBat,
            endBatteryPercent: endBat,
            memoryWarningCount: cp.memoryWarningCount,
            criticalPressureCount: cp.criticalPressureCount,
            allocationAttempts: 0,
            allocationFailures: 0,
            terminatedByOOM: true,
            stopReason: "Jetsam OOM Termination"
        )

        let oomAnalysis = OOMAnalysis(
            safeModeUsed: cp.configuration.oomSafeMode,
            estimatedCeilingMB: cp.peakFootprintMB,
            confirmedCrashFootprintMB: cp.peakFootprintMB,
            memoryWarningsReceived: cp.memoryWarningCount
        )

        let report = TestReport(
            id: cp.sessionId,
            title: "\(cp.title) [OOM]",
            startedAt: cp.startedAt,
            endedAt: cp.lastUpdatedAt,
            durationSeconds: duration,
            configuration: cp.configuration,
            device: cp.device,
            summary: summary,
            leakAnalysis: nil,
            fragmentationAnalysis: nil,
            oomAnalysis: oomAnalysis,
            samples: cp.recentSamples,
            events: events
        )

        reportStore.save(report)
        settings.cumulativeOOMCount += 1
        settings.lastOOMFootprintMB = cp.peakFootprintMB
        clearCheckpoint()
        return report
    }

    private func readCheckpoint() -> OOMCheckpoint? {
        guard let data = try? Data(contentsOf: checkpointURL) else { return nil }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return try? decoder.decode(OOMCheckpoint.self, from: data)
    }

    private func writeCheckpoint(_ checkpoint: OOMCheckpoint) {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        if let data = try? encoder.encode(checkpoint) {
            try? data.write(to: checkpointURL, options: [.atomic])
        }
    }
}
