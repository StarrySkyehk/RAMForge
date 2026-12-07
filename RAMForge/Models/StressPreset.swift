import Foundation

enum StressPreset: String, CaseIterable, Identifiable, Codable, Sendable {
    case light
    case medium
    case heavy
    case endurance1h
    case leakDetection
    case fragmentation
    case lowMemory
    case oomSafe

    var id: String { rawValue }
    var localizationKey: String { "preset.\(rawValue)" }

    var badgeText: String {
        switch self {
        case .light: return "256 MB · 30s"
        case .medium: return "768 MB · 60s"
        case .heavy: return "1.5 GB · 90s"
        case .endurance1h: return "512 MB · 1h"
        case .leakDetection: return "15 Cycles"
        case .fragmentation: return "Mixed · 10x"
        case .lowMemory: return "Ramp · Safe"
        case .oomSafe: return "Ceiling Probe"
        }
    }

    var systemImage: String {
        switch self {
        case .light: return "leaf.fill"
        case .medium: return "gauge.with.dots.needle.50percent"
        case .heavy: return "bolt.fill"
        case .endurance1h: return "clock.badge.checkmark"
        case .leakDetection: return "drop.triangle.fill"
        case .fragmentation: return "square.grid.3x3.middleright.filled"
        case .lowMemory: return "exclamationmark.shield.fill"
        case .oomSafe: return "scope"
        }
    }

    var configuration: StressConfiguration {
        switch self {
        case .light:
            var c = StressConfiguration()
            c.name = "Light Warmup"
            c.mode = .fixed
            c.targetMB = 256
            c.durationSeconds = 30
            c.blockSizeStrategy = .medium2MB
            c.touchStrategy = .writePerPage
            c.threadCount = 2
            c.accessPattern = .sequentialWrite
            return c

        case .medium:
            var c = StressConfiguration()
            c.name = "Medium Load"
            c.mode = .stepRamp
            c.targetMB = 768
            c.stepIncrementMB = 64
            c.stepIntervalSeconds = 1.5
            c.durationSeconds = 60
            c.blockSizeStrategy = .medium2MB
            c.touchStrategy = .writePerPage
            c.threadCount = 4
            c.accessPattern = .mixedRW
            return c

        case .heavy:
            var c = StressConfiguration()
            c.name = "Heavy Pressure"
            c.mode = .pulse
            c.targetMB = 1536
            c.pulseBaselineMB = 256
            c.pulsePeakMB = 1536
            c.pulseHighSeconds = 4.0
            c.pulseLowSeconds = 2.0
            c.pulseCycles = 8
            c.blockSizeStrategy = .large32MB
            c.touchStrategy = .fullRandom
            c.threadCount = 4
            c.accessPattern = .memcpyBench
            c.enableCPUStress = true
            c.cpuIntensityPercent = 70
            c.enableGPUStress = true
            c.gpuIntensityPercent = 60
            return c

        case .endurance1h:
            var c = StressConfiguration()
            c.name = "1h Endurance"
            c.mode = .endurance
            c.targetMB = 512
            c.durationSeconds = 3600
            c.enduranceRetouchIntervalSeconds = 15.0
            c.blockSizeStrategy = .medium2MB
            c.touchStrategy = .writePerPage
            c.threadCount = 2
            c.accessPattern = .mixedRW
            return c

        case .leakDetection:
            var c = StressConfiguration()
            c.name = "Leak Probe"
            c.mode = .leakDetection
            c.leakCycles = 15
            c.leakChunkMB = 64
            c.leakSettleSeconds = 1.0
            c.leakSimulateDemo = false
            c.blockSizeStrategy = .medium2MB
            c.touchStrategy = .writePerPage
            c.threadCount = 2
            return c

        case .fragmentation:
            var c = StressConfiguration()
            c.name = "Fragmentation Stress"
            c.mode = .fragmentation
            c.targetMB = 384
            c.fragRounds = 10
            c.fragProbeMB = 32
            c.blockSizeStrategy = .mixed
            c.touchStrategy = .writePerPage
            c.threadCount = 2
            return c

        case .lowMemory:
            var c = StressConfiguration()
            c.name = "Low-Memory Behavior"
            c.mode = .lowMemoryBehavior
            c.targetMB = 4096
            c.stepIncrementMB = 64
            c.stepIntervalSeconds = 1.5
            c.durationSeconds = 120
            c.blockSizeStrategy = .medium2MB
            c.touchStrategy = .writePerPage
            c.safetyStopOnMemoryWarning = false
            c.safetyStopOnCriticalPressure = true
            c.safetyMinHeadroomMB = 96
            return c

        case .oomSafe:
            var c = StressConfiguration()
            c.name = "OOM Safe Probe"
            c.mode = .oomBoundary
            c.targetMB = 8192
            c.stepIncrementMB = 32
            c.stepIntervalSeconds = 0.6
            c.durationSeconds = 180
            c.blockSizeStrategy = .medium2MB
            c.touchStrategy = .writePerPage
            c.safetyStopOnMemoryWarning = false
            c.safetyStopOnCriticalPressure = true
            c.safetyMinHeadroomMB = 96
            c.oomSafeMode = true
            return c
        }
    }
}
