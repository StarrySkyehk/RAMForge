import Foundation

enum StressMode: String, CaseIterable, Identifiable, Codable, Sendable {
    case fixed
    case stepRamp
    case pulse
    case endurance
    case leakDetection
    case fragmentation
    case lowMemoryBehavior
    case oomBoundary
    case customScript

    var id: String { rawValue }

    var localizationKey: String { "mode.\(rawValue)" }
    var descriptionKey: String { "mode.desc.\(rawValue)" }

    var systemImage: String {
        switch self {
        case .fixed: return "memorychip"
        case .stepRamp: return "stairs"
        case .pulse: return "waveform.path.ecg"
        case .endurance: return "timer"
        case .leakDetection: return "drop.triangle"
        case .fragmentation: return "square.grid.3x3.topleft.filled"
        case .lowMemoryBehavior: return "exclamationmark.triangle"
        case .oomBoundary: return "flame.fill"
        case .customScript: return "chevron.left.forwardslash.chevron.right"
        }
    }
}

enum BlockSizeStrategy: String, CaseIterable, Identifiable, Codable, Sendable {
    case small64KB
    case medium2MB
    case large32MB
    case mixed
    case custom

    var id: String { rawValue }
    var localizationKey: String { "block.\(rawValue)" }

    func chunkSizesBytes(customKB: Int, remainingBytes: Int) -> [Int] {
        let clampedCustom = max(16, min(customKB, 512 * 1024)) * 1024
        switch self {
        case .small64KB:
            return [min(64 * 1024, remainingBytes)]
        case .medium2MB:
            return [min(2 * 1024 * 1024, remainingBytes)]
        case .large32MB:
            return [min(32 * 1024 * 1024, remainingBytes)]
        case .custom:
            return [min(clampedCustom, remainingBytes)]
        case .mixed:
            let palette = [64 * 1024, 512 * 1024, 2 * 1024 * 1024, 8 * 1024 * 1024, 16 * 1024 * 1024]
            let chosen = palette.randomElement() ?? (2 * 1024 * 1024)
            return [min(chosen, remainingBytes)]
        }
    }
}

enum AllocatorKind: String, CaseIterable, Identifiable, Codable, Sendable {
    case malloc
    case posixMemalign
    case vmAllocate

    var id: String { rawValue }
    var localizationKey: String { "alloc.\(rawValue)" }

    var cValue: rf_allocator_t {
        switch self {
        case .malloc: return RF_ALLOC_MALLOC
        case .posixMemalign: return RF_ALLOC_POSIX_MEMALIGN
        case .vmAllocate: return RF_ALLOC_VM_ALLOCATE
        }
    }
}

enum TouchPageStrategy: String, CaseIterable, Identifiable, Codable, Sendable {
    case none
    case writePerPage
    case fullRandom
    case zeroFill

    var id: String { rawValue }
    var localizationKey: String { "touch.\(rawValue)" }

    var cValue: rf_touch_t {
        switch self {
        case .none: return RF_TOUCH_NONE
        case .writePerPage: return RF_TOUCH_PER_PAGE
        case .fullRandom: return RF_TOUCH_FULL_RANDOM
        case .zeroFill: return RF_TOUCH_ZERO_FILL
        }
    }

    static func parse(_ token: String) -> TouchPageStrategy? {
        switch token.lowercased() {
        case "none", "virtual": return TouchPageStrategy.none
        case "page", "writeperpage", "perpage", "per-page": return .writePerPage
        case "full", "fullrandom", "random": return .fullRandom
        case "zero", "zerofill", "memset0": return .zeroFill
        default: return nil
        }
    }
}

enum AccessPattern: String, CaseIterable, Identifiable, Codable, Sendable {
    case idleHold
    case sequentialWrite
    case randomRead
    case memcpyBench
    case memsetBench
    case mixedRW

    var id: String { rawValue }
    var localizationKey: String { "rw.\(rawValue)" }

    var cValue: rf_rw_pattern_t {
        switch self {
        case .idleHold: return RF_RW_IDLE
        case .sequentialWrite: return RF_RW_SEQ_WRITE
        case .randomRead: return RF_RW_RANDOM_READ
        case .memcpyBench: return RF_RW_MEMCPY
        case .memsetBench: return RF_RW_MEMSET
        case .mixedRW: return RF_RW_MIXED
        }
    }

    static func parse(_ token: String) -> AccessPattern? {
        switch token.lowercased() {
        case "idle", "idlehold", "hold": return .idleHold
        case "seqwrite", "sequentialwrite", "seq": return .sequentialWrite
        case "randread", "randomread", "rand": return .randomRead
        case "memcpy", "memcpybench": return .memcpyBench
        case "memset", "memsetbench": return .memsetBench
        case "mixed", "mixedrw": return .mixedRW
        default: return nil
        }
    }
}

struct StressConfiguration: Codable, Equatable, Hashable, Sendable {
    var name: String = "Custom Run"
    var mode: StressMode = .fixed

    // Fixed / General
    var targetMB: Int = 256
    var durationSeconds: Int = 60

    // Step Ramp
    var stepIncrementMB: Int = 64
    var stepIntervalSeconds: Double = 2.0

    // Pulse / Spike
    var pulseBaselineMB: Int = 128
    var pulsePeakMB: Int = 512
    var pulseHighSeconds: Double = 3.0
    var pulseLowSeconds: Double = 2.0
    var pulseCycles: Int = 6

    // Endurance
    var enduranceRetouchIntervalSeconds: Double = 15.0

    // Leak Detection
    var leakCycles: Int = 15
    var leakChunkMB: Int = 64
    var leakSettleSeconds: Double = 1.0
    var leakSimulateDemo: Bool = false

    // Fragmentation
    var fragRounds: Int = 10
    var fragProbeMB: Int = 32

    // Memory & Concurrency
    var blockSizeStrategy: BlockSizeStrategy = .medium2MB
    var customBlockSizeKB: Int = 1024
    var allocator: AllocatorKind = .malloc
    var touchStrategy: TouchPageStrategy = .writePerPage
    var threadCount: Int = 2
    var accessPattern: AccessPattern = .sequentialWrite

    // Joint CPU / GPU Load
    var enableCPUStress: Bool = false
    var cpuIntensityPercent: Int = 60
    var enableGPUStress: Bool = false
    var gpuIntensityPercent: Int = 50
    var gpuBufferMB: Int = 64

    // Safety Guards
    var safetyStopOnMemoryWarning: Bool = true
    var safetyStopOnCriticalPressure: Bool = true
    var safetyMinHeadroomMB: Int = 128
    var safetyStopOnThermalCritical: Bool = true
    var oomSafeMode: Bool = true

    // Custom Script
    var customScriptText: String = CustomScriptTemplates.stepAndPulseCombo

    static let defaultConfig = StressConfiguration()

    func toCompactJSON() -> String? {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        guard let data = try? encoder.encode(self) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func toPrettyJSON() -> String? {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        guard let data = try? encoder.encode(self) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    static func fromJSON(_ jsonString: String) -> StressConfiguration? {
        guard let data = jsonString.data(using: .utf8) else { return nil }
        return try? JSONDecoder().decode(StressConfiguration.self, from: data)
    }

    func toDeepLinkURL(autoStart: Bool = true) -> URL? {
        guard let json = toCompactJSON(),
              let rawData = json.data(using: .utf8) else {
            return nil
        }
        let b64 = rawData.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")

        var components = URLComponents()
        components.scheme = "ramforge"
        components.host = "run"
        components.queryItems = [
            URLQueryItem(name: "mode", value: mode.rawValue),
            URLQueryItem(name: "targetMB", value: "\(targetMB)"),
            URLQueryItem(name: "duration", value: "\(durationSeconds)"),
            URLQueryItem(name: "autostart", value: autoStart ? "1" : "0"),
            URLQueryItem(name: "config", value: b64)
        ]
        return components.url
    }

    static func fromDeepLinkURL(_ url: URL) -> (config: StressConfiguration, autoStart: Bool, exportFormat: String?)? {
        guard url.scheme?.lowercased() == "ramforge",
              url.host?.lowercased() == "run" else {
            return nil
        }

        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        let map = Dictionary(items.compactMap { item -> (String, String)? in
            guard let v = item.value else { return nil }
            return (item.name.lowercased(), v)
        }, uniquingKeysWith: { _, latest in latest })

        var cfg = StressConfiguration.defaultConfig
        if let b64 = map["config"] {
            var padded = b64
                .replacingOccurrences(of: "-", with: "+")
                .replacingOccurrences(of: "_", with: "/")
            let rem = padded.count % 4
            if rem > 0 {
                padded += String(repeating: "=", count: 4 - rem)
            }
            if let data = Data(base64Encoded: padded),
               let decoded = try? JSONDecoder().decode(StressConfiguration.self, from: data) {
                cfg = decoded
            }
        }

        if let presetRaw = map["preset"],
           let preset = StressPreset.allCases.first(where: { $0.rawValue.caseInsensitiveCompare(presetRaw) == .orderedSame }) {
            cfg = preset.configuration
        }
        if let modeRaw = map["mode"],
           let mode = StressMode(rawValue: modeRaw) ?? StressMode.allCases.first(where: { $0.rawValue.caseInsensitiveCompare(modeRaw) == .orderedSame }) {
            cfg.mode = mode
        }
        if let v = map["targetmb"].flatMap(Int.init) { cfg.targetMB = max(1, v) }
        if let v = map["duration"].flatMap(Int.init) { cfg.durationSeconds = max(1, v) }
        if let v = map["stepmb"].flatMap(Int.init) { cfg.stepIncrementMB = max(1, v) }
        if let v = map["stepinterval"].flatMap(Double.init) { cfg.stepIntervalSeconds = max(0.2, v) }
        if let v = map["threads"].flatMap(Int.init) { cfg.threadCount = max(1, min(16, v)) }
        if let v = map["touch"], let parsed = TouchPageStrategy.parse(v) { cfg.touchStrategy = parsed }
        if let v = map["pattern"], let parsed = AccessPattern.parse(v) { cfg.accessPattern = parsed }
        if let v = map["blocksize"], let parsed = BlockSizeStrategy(rawValue: v) { cfg.blockSizeStrategy = parsed }
        if let v = map["oomsafe"] { cfg.oomSafeMode = (v == "1" || v.lowercased() == "true") }

        let autoStart = map["autostart"].map { $0 != "0" && $0.lowercased() != "false" } ?? true
        let exportFormat = map["export"]
        return (cfg, autoStart, exportFormat)
    }
}
