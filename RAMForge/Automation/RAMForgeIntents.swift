import AppIntents
import Foundation

enum StressPresetIntentOption: String, AppEnum {
    case light
    case medium
    case heavy
    case endurance1h
    case leakDetection
    case fragmentation
    case lowMemory
    case oomSafe

    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Stress Preset")

    static let caseDisplayRepresentations: [StressPresetIntentOption: DisplayRepresentation] = [
        .light: "Light Warmup (256 MB)",
        .medium: "Medium Load (768 MB)",
        .heavy: "Heavy Pressure (1.5 GB)",
        .endurance1h: "1h Endurance",
        .leakDetection: "Leak Probe",
        .fragmentation: "Fragmentation Stress",
        .lowMemory: "Low-Memory Lab",
        .oomSafe: "OOM Safe Probe"
    ]
}

struct RunStressPresetIntent: AppIntent {
    static let title: LocalizedStringResource = "Run Memory Stress Preset"
    static let description = IntentDescription("Launch RAMForge and immediately execute a memory stress preset.")
    static let openAppWhenRun: Bool = true

    @Parameter(title: "Preset", default: .light)
    var preset: StressPresetIntentOption

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        NotificationCenter.default.post(
            name: AutomationController.runPresetNotification,
            object: nil,
            userInfo: ["preset": preset.rawValue]
        )
        return .result(dialog: "Starting \(preset.rawValue) stress test in RAMForge.")
    }
}

struct GetMemoryStatusIntent: AppIntent {
    static let title: LocalizedStringResource = "Get Device Memory Status"
    static let description = IntentDescription("Read current process footprint, Jetsam headroom, and system available memory.")
    static let openAppWhenRun: Bool = false

    func perform() async throws -> some IntentResult & ProvidesDialog {
        var t = rf_telemetry_t()
        let ok = rf_read_telemetry(&t)
        guard ok != 0 else {
            return .result(dialog: "Telemetry unavailable right now.")
        }

        let mb = 1024.0 * 1024.0
        let footprint = Double(t.phys_footprint_bytes) / mb
        let headroom = Double(t.proc_available_bytes) / mb
        let sysAvail = Double(t.sys_free_bytes + t.sys_inactive_bytes + t.sys_speculative_bytes) / mb

        let thermal: String
        switch ProcessInfo.processInfo.thermalState {
        case .nominal: thermal = "Nominal"
        case .fair: thermal = "Fair"
        case .serious: thermal = "Serious"
        case .critical: thermal = "Critical"
        @unknown default: thermal = "Unknown"
        }

        let msg = String(
            format: "RAMForge Footprint: %.1f MB | Jetsam Headroom: %.1f MB | System Available: %.1f MB | Thermal: %@",
            footprint, headroom, sysAvail, thermal
        )
        return .result(dialog: IntentDialog(stringLiteral: msg))
    }
}

struct RAMForgeShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: RunStressPresetIntent(),
            phrases: [
                "Run memory stress in \(.applicationName)",
                "Start RAM stress test with \(.applicationName)"
            ],
            shortTitle: "Run Memory Stress",
            systemImageName: "memorychip"
        )
        AppShortcut(
            intent: GetMemoryStatusIntent(),
            phrases: [
                "Check memory status in \(.applicationName)",
                "Measure RAM headroom with \(.applicationName)"
            ],
            shortTitle: "Check Memory Status",
            systemImageName: "gauge.with.dots.needle.67percent"
        )
    }
}
