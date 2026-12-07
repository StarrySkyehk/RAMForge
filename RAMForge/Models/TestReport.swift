import Foundation

struct DeviceSnapshot: Codable, Equatable, Hashable, Sendable {
    var deviceName: String
    var modelIdentifier: String
    var modelDisplayName: String
    var systemName: String
    var systemVersion: String
    var physicalMemoryGB: Double
    var processorCount: Int
    var gpuName: String
    var maxRefreshRateHz: Int
    var isSimulator: Bool
    var estimatedJetsamCeilingMB: Double?
}

struct ReportSummary: Codable, Equatable, Hashable, Sendable {
    var peakAllocatedMB: Double
    var peakFootprintMB: Double
    var averageFootprintMB: Double
    var peakRSSMB: Double
    var peakVSZMB: Double
    var peakCompressedMB: Double
    var minSystemAvailableMB: Double
    var minProcAvailableMB: Double
    var peakSwapUsedMB: Double
    var totalPageouts: UInt64
    var averageAppCPUPercent: Double
    var peakAppCPUPercent: Double
    var averageFPS: Double
    var minFPS: Double
    var totalDroppedFrames: Int
    var totalJankCount: Int
    var peakBandwidthMBps: Double
    var averageBandwidthMBps: Double
    var averageLatencyNs: Double
    var peakThermalLevel: Int
    var startBatteryPercent: Double
    var endBatteryPercent: Double
    var memoryWarningCount: Int
    var criticalPressureCount: Int
    var allocationAttempts: Int
    var allocationFailures: Int
    var terminatedByOOM: Bool
    var stopReason: String
}

enum LeakVerdict: String, Codable, Sendable {
    case noLeak
    case minorDrift
    case suspectedLeak

    var localizationKey: String { "leak.verdict.\(rawValue)" }
}

struct LeakAnalysis: Codable, Equatable, Hashable, Sendable {
    var baselinesMB: [Double]
    var slopeMBPerCycle: Double
    var rSquared: Double
    var netDeltaMB: Double
    var verdict: LeakVerdict
}

struct FragmentationAnalysis: Codable, Equatable, Hashable, Sendable {
    var rounds: Int
    var totalAttempts: Int
    var failedAttempts: Int
    var failureRatePercent: Double
    var maxContiguousProbeMB: Int
}

struct OOMAnalysis: Codable, Equatable, Hashable, Sendable {
    var safeModeUsed: Bool
    var estimatedCeilingMB: Double
    var confirmedCrashFootprintMB: Double?
    var memoryWarningsReceived: Int
}

struct TestReport: Codable, Identifiable, Equatable, Hashable, Sendable {
    var id: UUID = UUID()
    var title: String
    var startedAt: Date
    var endedAt: Date
    var durationSeconds: Double
    var configuration: StressConfiguration
    var device: DeviceSnapshot
    var summary: ReportSummary
    var leakAnalysis: LeakAnalysis?
    var fragmentationAnalysis: FragmentationAnalysis?
    var oomAnalysis: OOMAnalysis?
    var samples: [MetricSample]
    var events: [TimelineEvent]

    var formattedDuration: String {
        let secs = Int(durationSeconds.rounded())
        if secs >= 3600 {
            return String(format: "%dh %02dm %02ds", secs / 3600, (secs % 3600) / 60, secs % 60)
        } else if secs >= 60 {
            return String(format: "%dm %02ds", secs / 60, secs % 60)
        } else {
            return String(format: "%.1fs", durationSeconds)
        }
    }
}
