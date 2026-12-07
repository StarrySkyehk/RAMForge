import Foundation
import Observation
import os

struct AutomationRequest: Equatable, Sendable {
    var configuration: StressConfiguration
    var autoStart: Bool
    var exportFormat: ExportFormat?
    var exportFilename: String?
}

@Observable
@MainActor
final class AutomationController {
    private static let logger = Logger(subsystem: "com.starryskyehk.ramforge", category: "Automation")
    static let runPresetNotification = Notification.Name("RAMForgeRunPresetFromIntent")

    private(set) var lastAutomationStatus: String?
    private var hasHandledLaunchArgs = false
    private var pendingExportFormat: ExportFormat?
    private var pendingExportFilename: String?

    func attach(to engine: MemoryStressEngine, isChinese: @escaping () -> Bool) {
        engine.onRunCompleted = { [weak self] report in
            self?.handleRunCompleted(report: report, isChinese: isChinese())
        }

        NotificationCenter.default.addObserver(
            forName: Self.runPresetNotification,
            object: nil,
            queue: .main
        ) { [weak self, weak engine] note in
            guard let rawPreset = note.userInfo?["preset"] as? String,
                  let preset = StressPreset(rawValue: rawPreset) else { return }
            Task { @MainActor in
                guard let self, let engine else { return }
                self.pendingExportFormat = .json
                self.pendingExportFilename = nil
                engine.start(with: preset.configuration)
                self.lastAutomationStatus = "Started preset via Shortcuts: \(preset.rawValue)"
            }
        }
    }

    func handleIncomingURL(_ url: URL, engine: MemoryStressEngine) {
        guard url.scheme?.lowercased() == "ramforge" else { return }
        let host = url.host?.lowercased() ?? ""

        if host == "stop" {
            engine.stop(reason: "Deep Link Stop")
            lastAutomationStatus = "Stopped via ramforge://stop"
            return
        }

        if let parsed = StressConfiguration.fromDeepLinkURL(url) {
            pendingExportFormat = parsed.exportFormat.flatMap { ExportFormat(rawValue: $0.lowercased()) }
            pendingExportFilename = nil
            engine.activeConfiguration = parsed.config
            if parsed.autoStart {
                if engine.state.isActive {
                    engine.stop(reason: "Replaced by Deep Link")
                }
                Task { @MainActor in
                    try? await Task.sleep(for: .milliseconds(250))
                    engine.start(with: parsed.config)
                }
                lastAutomationStatus = "Auto-started via deep link (\(parsed.config.mode.rawValue))"
            } else {
                lastAutomationStatus = "Loaded config via deep link (\(parsed.config.mode.rawValue))"
            }
            engine.logEvent(
                category: .automation,
                severity: .info,
                title: "Deep Link Received",
                detail: url.absoluteString
            )
        }
    }

    func handleLaunchArgumentsIfNeeded(engine: MemoryStressEngine) {
        guard !hasHandledLaunchArgs else { return }
        hasHandledLaunchArgs = true

        guard let req = Self.parseLaunchArguments(ProcessInfo.processInfo.arguments) else {
            return
        }

        pendingExportFormat = req.exportFormat
        pendingExportFilename = req.exportFilename
        engine.activeConfiguration = req.configuration
        if req.autoStart {
            engine.start(with: req.configuration)
            lastAutomationStatus = "CI Auto-Run started (\(req.configuration.mode.rawValue))"
            engine.logEvent(
                category: .automation,
                severity: .info,
                title: "CLI / CI Auto-Run Started",
                detail: "Mode=\(req.configuration.mode.rawValue), Target=\(req.configuration.targetMB)MB"
            )
        }
    }

    static func parseLaunchArguments(_ args: [String]) -> AutomationRequest? {
        guard args.contains("--ramforge-auto-run") else {
            return nil
        }

        var cfg = StressConfiguration.defaultConfig
        var exportFormat: ExportFormat? = .json
        var exportFilename: String?

        var i = 0
        while i < args.count {
            let arg = args[i]
            func nextVal() -> String? {
                guard i + 1 < args.count else { return nil }
                i += 1
                return args[i]
            }

            switch arg {
            case "--preset":
                if let val = nextVal(),
                   let preset = StressPreset.allCases.first(where: { $0.rawValue.caseInsensitiveCompare(val) == .orderedSame }) {
                    cfg = preset.configuration
                }
            case "--mode":
                if let val = nextVal(),
                   let mode = StressMode.allCases.first(where: { $0.rawValue.caseInsensitiveCompare(val) == .orderedSame }) {
                    cfg.mode = mode
                }
            case "--target-mb":
                if let val = nextVal(), let n = Int(val) {
                    cfg.targetMB = max(1, n)
                }
            case "--step-mb":
                if let val = nextVal(), let n = Int(val) {
                    cfg.stepIncrementMB = max(1, n)
                }
            case "--step-interval":
                if let val = nextVal(), let d = Double(val) {
                    cfg.stepIntervalSeconds = max(0.2, d)
                }
            case "--duration":
                if let val = nextVal(), let n = Int(val) {
                    cfg.durationSeconds = max(1, n)
                }
            case "--threads":
                if let val = nextVal(), let n = Int(val) {
                    cfg.threadCount = max(1, min(16, n))
                }
            case "--touch":
                if let val = nextVal(), let t = TouchPageStrategy.parse(val) {
                    cfg.touchStrategy = t
                }
            case "--pattern":
                if let val = nextVal(), let p = AccessPattern.parse(val) {
                    cfg.accessPattern = p
                }
            case "--block-size":
                if let val = nextVal(), let b = BlockSizeStrategy(rawValue: val) {
                    cfg.blockSizeStrategy = b
                }
            case "--export-format":
                if let val = nextVal(), let fmt = ExportFormat(rawValue: val.lowercased()) {
                    exportFormat = fmt
                }
            case "--export-filename":
                if let val = nextVal() {
                    exportFilename = val
                }
            default:
                break
            }
            i += 1
        }

        return AutomationRequest(
            configuration: cfg,
            autoStart: true,
            exportFormat: exportFormat,
            exportFilename: exportFilename
        )
    }

    private func handleRunCompleted(report: TestReport, isChinese: Bool) {
        let format = pendingExportFormat ?? .json
        let exportedURL = ReportExporter.writeExportFile(
            report: report,
            format: format,
            filename: pendingExportFilename,
            isChinese: isChinese
        )
        pendingExportFormat = nil
        pendingExportFilename = nil

        let summaryPayload: [String: Any] = [
            "reportId": report.id.uuidString,
            "mode": report.configuration.mode.rawValue,
            "durationSeconds": round(report.durationSeconds * 100) / 100,
            "peakFootprintMB": round(report.summary.peakFootprintMB * 100) / 100,
            "minSysAvailableMB": round(report.summary.minSystemAvailableMB * 100) / 100,
            "averageFPS": round(report.summary.averageFPS * 10) / 10,
            "janks": report.summary.totalJankCount,
            "warnings": report.summary.memoryWarningCount,
            "terminatedByOOM": report.summary.terminatedByOOM,
            "stopReason": report.summary.stopReason,
            "exportPath": exportedURL?.path ?? ""
        ]

        if let data = try? JSONSerialization.data(withJSONObject: summaryPayload),
           let jsonLine = String(data: data, encoding: .utf8) {
            let line = "[RAMFORGE_RESULT] \(jsonLine)"
            Self.logger.notice("\(line, privacy: .public)")
            print(line)
        }
    }
}
