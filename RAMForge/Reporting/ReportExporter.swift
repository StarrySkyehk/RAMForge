import Foundation
import UIKit

enum ExportFormat: String, CaseIterable, Identifiable, Sendable {
    case pdf
    case csv
    case json

    var id: String { rawValue }
    var fileExtension: String { rawValue }
}

enum ReportExporter {
    static func exportJSON(report: TestReport) -> Data {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        return (try? encoder.encode(report)) ?? Data()
    }

    static func exportCSV(report: TestReport) -> Data {
        let iso = ISO8601DateFormatter()
        var lines: [String] = []
        lines.append("# RAMForge Memory Stress Report")
        lines.append("# Title,\(csvEscape(report.title))")
        lines.append("# Device,\(csvEscape(report.device.modelDisplayName)),OS,\(csvEscape("\(report.device.systemName) \(report.device.systemVersion)")),RAM_GB,\(String(format: "%.2f", report.device.physicalMemoryGB))")
        lines.append("# Mode,\(report.configuration.mode.rawValue),Target_MB,\(report.configuration.targetMB),Duration_s,\(String(format: "%.2f", report.durationSeconds)),Peak_Footprint_MB,\(String(format: "%.2f", report.summary.peakFootprintMB)),OOM,\(report.summary.terminatedByOOM)")
        lines.append("timestamp,elapsed_s,target_mb,allocated_mb,footprint_mb,rss_mb,vsz_mb,app_compressed_mb,proc_avail_mb,sys_avail_mb,sys_compressed_mb,swap_used_mb,pageouts_delta,app_cpu_pct,sys_cpu_pct,fps,frame_time_ms,dropped_frames,jank_count,thermal_level,battery_pct,bandwidth_mbps,latency_ns")

        for s in report.samples {
            let row: [String] = [
                csvEscape(iso.string(from: s.timestamp)),
                String(format: "%.3f", s.elapsedSeconds),
                String(format: "%.2f", s.targetMB),
                String(format: "%.2f", s.allocatedMB),
                String(format: "%.2f", s.footprintMB),
                String(format: "%.2f", s.rssMB),
                String(format: "%.2f", s.vszMB),
                String(format: "%.2f", s.appCompressedMB),
                String(format: "%.2f", s.procAvailableMB),
                String(format: "%.2f", s.sysAvailableMB),
                String(format: "%.2f", s.sysCompressedMB),
                String(format: "%.2f", s.swapUsedMB),
                "\(s.pageoutsDelta)",
                String(format: "%.2f", s.appCPUPercent),
                String(format: "%.2f", s.sysCPUPercent),
                String(format: "%.2f", s.fps),
                String(format: "%.2f", s.frameTimeMs),
                "\(s.droppedFramesDelta)",
                "\(s.jankCountDelta)",
                "\(s.thermalLevel)",
                String(format: "%.1f", s.batteryPercent),
                String(format: "%.2f", s.bandwidthMBps),
                String(format: "%.2f", s.latencyNs)
            ]
            lines.append(row.joined(separator: ","))
        }

        if !report.events.isEmpty {
            lines.append("")
            lines.append("# Event Timeline")
            lines.append("event_timestamp,elapsed_s,category,severity,title,detail")
            for ev in report.events {
                let row = [
                    csvEscape(iso.string(from: ev.timestamp)),
                    String(format: "%.2f", ev.elapsedSeconds),
                    csvEscape(ev.category.rawValue),
                    csvEscape(ev.severity.rawValue),
                    csvEscape(ev.title),
                    csvEscape(ev.detail)
                ]
                lines.append(row.joined(separator: ","))
            }
        }

        return lines.joined(separator: "\n").data(using: .utf8) ?? Data()
    }

    @MainActor
    static func exportPDF(report: TestReport, isChinese: Bool = false) -> Data {
        let pageRect = CGRect(x: 0, y: 0, width: 612, height: 792) // US Letter
        let margin: CGFloat = 36
        let contentWidth = pageRect.width - margin * 2
        let renderer = UIGraphicsPDFRenderer(bounds: pageRect)

        let iso = DateFormatter()
        iso.dateFormat = "yyyy-MM-dd HH:mm:ss"

        return renderer.pdfData { ctx in
            var y: CGFloat = 0

            func beginNewPage(headerTitle: String) {
                ctx.beginPage()
                // Header bar
                let headerRect = CGRect(x: 0, y: 0, width: pageRect.width, height: 64)
                UIColor(red: 0.06, green: 0.10, blue: 0.18, alpha: 1.0).setFill()
                UIRectFill(headerRect)

                let titleAttrs: [NSAttributedString.Key: Any] = [
                    .font: UIFont.boldSystemFont(ofSize: 18),
                    .foregroundColor: UIColor.white
                ]
                let subAttrs: [NSAttributedString.Key: Any] = [
                    .font: UIFont.systemFont(ofSize: 10),
                    .foregroundColor: UIColor(red: 0.56, green: 0.78, blue: 0.96, alpha: 1.0)
                ]
                (headerTitle as NSString).draw(at: CGPoint(x: margin, y: 14), withAttributes: titleAttrs)
                ("RAMForge · \(report.device.modelDisplayName) · \(report.device.systemName) \(report.device.systemVersion)" as NSString)
                    .draw(at: CGPoint(x: margin, y: 39), withAttributes: subAttrs)
                y = 82
            }

            func drawSectionHeading(_ text: String) {
                if y > pageRect.height - 90 {
                    beginNewPage(headerTitle: report.title)
                }
                let attrs: [NSAttributedString.Key: Any] = [
                    .font: UIFont.boldSystemFont(ofSize: 13),
                    .foregroundColor: UIColor(red: 0.09, green: 0.25, blue: 0.45, alpha: 1.0)
                ]
                (text as NSString).draw(at: CGPoint(x: margin, y: y), withAttributes: attrs)
                y += 18
                let line = UIBezierPath()
                line.move(to: CGPoint(x: margin, y: y))
                line.addLine(to: CGPoint(x: margin + contentWidth, y: y))
                UIColor(white: 0.85, alpha: 1.0).setStroke()
                line.lineWidth = 0.8
                line.stroke()
                y += 8
            }

            func drawKeyValueGrid(_ items: [(String, String)], columns: Int = 2) {
                let colWidth = contentWidth / CGFloat(columns)
                let labelAttrs: [NSAttributedString.Key: Any] = [
                    .font: UIFont.systemFont(ofSize: 9.5, weight: .semibold),
                    .foregroundColor: UIColor.darkGray
                ]
                let valAttrs: [NSAttributedString.Key: Any] = [
                    .font: UIFont.monospacedDigitSystemFont(ofSize: 10.5, weight: .regular),
                    .foregroundColor: UIColor.black
                ]

                let rows = Int(ceil(Double(items.count) / Double(columns)))
                for r in 0..<rows {
                    if y > pageRect.height - 46 {
                        beginNewPage(headerTitle: report.title)
                    }
                    for c in 0..<columns {
                        let idx = r * columns + c
                        guard idx < items.count else { continue }
                        let x = margin + CGFloat(c) * colWidth
                        let (k, v) = items[idx]
                        (k as NSString).draw(
                            in: CGRect(x: x, y: y, width: colWidth * 0.48, height: 15),
                            withAttributes: labelAttrs
                        )
                        (v as NSString).draw(
                            in: CGRect(x: x + colWidth * 0.48, y: y, width: colWidth * 0.50, height: 15),
                            withAttributes: valAttrs
                        )
                    }
                    y += 16
                }
                y += 8
            }

            // Page 1
            beginNewPage(headerTitle: report.title)

            drawSectionHeading(isChinese ? "设备信息与测试摘要" : "Device & Executive Summary")
            drawKeyValueGrid([
                (isChinese ? "设备型号" : "Model", report.device.modelDisplayName),
                (isChinese ? "系统版本" : "OS Version", "\(report.device.systemName) \(report.device.systemVersion)"),
                (isChinese ? "物理内存" : "Physical RAM", String(format: "%.2f GB", report.device.physicalMemoryGB)),
                (isChinese ? "GPU" : "Metal GPU", report.device.gpuName),
                (isChinese ? "开始时间" : "Started", iso.string(from: report.startedAt)),
                (isChinese ? "测试耗时" : "Duration", report.formattedDuration),
                (isChinese ? "峰值物理足迹" : "Peak Footprint", String(format: "%.1f MB", report.summary.peakFootprintMB)),
                (isChinese ? "平均物理足迹" : "Avg Footprint", String(format: "%.1f MB", report.summary.averageFootprintMB)),
                (isChinese ? "峰值 RSS / VSZ" : "Peak RSS / VSZ", String(format: "%.0f / %.0f MB", report.summary.peakRSSMB, report.summary.peakVSZMB)),
                (isChinese ? "最低系统可用" : "Min Sys Avail", String(format: "%.1f MB", report.summary.minSystemAvailableMB)),
                (isChinese ? "平均 / 最低 FPS" : "Avg / Min FPS", String(format: "%.1f / %.1f", report.summary.averageFPS, report.summary.minFPS)),
                (isChinese ? "卡顿 / 掉帧" : "Janks / Drops", "\(report.summary.totalJankCount) / \(report.summary.totalDroppedFrames)"),
                (isChinese ? "峰值读写带宽" : "Peak Bandwidth", String(format: "%.1f MB/s", report.summary.peakBandwidthMBps)),
                (isChinese ? "平均访问延迟" : "Avg Latency", String(format: "%.1f ns", report.summary.averageLatencyNs)),
                (isChinese ? "低内存警告" : "Mem Warnings", "\(report.summary.memoryWarningCount)"),
                (isChinese ? "OOM 强杀" : "OOM Killed", report.summary.terminatedByOOM ? "YES" : "NO"),
                (isChinese ? "最高温控" : "Peak Thermal", thermalName(report.summary.peakThermalLevel)),
                (isChinese ? "停止原因" : "Stop Reason", report.summary.stopReason)
            ], columns: 2)

            drawSectionHeading(isChinese ? "测试参数配置" : "Test Configuration")
            let cfg = report.configuration
            drawKeyValueGrid([
                (isChinese ? "模式" : "Mode", cfg.mode.rawValue),
                (isChinese ? "目标占用" : "Target MB", "\(cfg.targetMB) MB"),
                (isChinese ? "分配块策略" : "Block Size", cfg.blockSizeStrategy.rawValue),
                (isChinese ? "底层分配器" : "Allocator", cfg.allocator.rawValue),
                (isChinese ? "Touch Pages" : "Touch Pages", cfg.touchStrategy.rawValue),
                (isChinese ? "并发线程" : "Threads", "\(cfg.threadCount)"),
                (isChinese ? "读写模式" : "Access Pattern", cfg.accessPattern.rawValue),
                (isChinese ? "CPU / GPU" : "CPU / GPU Load", "\(cfg.enableCPUStress ? "\(cfg.cpuIntensityPercent)%" : "Off") / \(cfg.enableGPUStress ? "\(cfg.gpuIntensityPercent)%" : "Off")")
            ], columns: 2)

            // Vector-plotted Chart
            if report.samples.count >= 2 {
                drawSectionHeading(isChinese ? "内存足迹与系统响应曲线" : "Memory Footprint & System Response Curve")
                let chartBox = CGRect(x: margin, y: y, width: contentWidth, height: 170)
                drawChart(samples: report.samples, in: chartBox)
                y += 184
            }

            // Specialized analyses
            if let leak = report.leakAnalysis {
                drawSectionHeading(isChinese ? "内存泄漏回归分析" : "Leak Linear Regression Analysis")
                drawKeyValueGrid([
                    ("Slope (MB/cycle)", String(format: "%.3f", leak.slopeMBPerCycle)),
                    ("R^2", String(format: "%.3f", leak.rSquared)),
                    ("Net Delta", String(format: "%.2f MB", leak.netDeltaMB)),
                    ("Verdict", leak.verdict.rawValue)
                ], columns: 2)
            }

            if let frag = report.fragmentationAnalysis {
                drawSectionHeading(isChinese ? "内存碎片化统计" : "Memory Fragmentation Analysis")
                drawKeyValueGrid([
                    ("Rounds", "\(frag.rounds)"),
                    ("Attempts / Fails", "\(frag.totalAttempts) / \(frag.failedAttempts)"),
                    ("Failure Rate", String(format: "%.2f%%", frag.failureRatePercent)),
                    ("Max Contiguous Probe", "\(frag.maxContiguousProbeMB) MB")
                ], columns: 2)
            }

            if let oom = report.oomAnalysis {
                drawSectionHeading(isChinese ? "OOM 边界分析" : "OOM Boundary Analysis")
                drawKeyValueGrid([
                    ("Safe Mode", oom.safeModeUsed ? "Enabled" : "Disabled"),
                    ("Est. Ceiling", String(format: "%.1f MB", oom.estimatedCeilingMB)),
                    ("Confirmed Crash", oom.confirmedCrashFootprintMB.map { String(format: "%.1f MB", $0) } ?? "N/A"),
                    ("Warnings Received", "\(oom.memoryWarningsReceived)")
                ], columns: 2)
            }

            // Events timeline
            if !report.events.isEmpty {
                drawSectionHeading(isChinese ? "事件时间线" : "Event Timeline")
                let rowAttrs: [NSAttributedString.Key: Any] = [
                    .font: UIFont.monospacedSystemFont(ofSize: 8.5, weight: .regular),
                    .foregroundColor: UIColor.darkGray
                ]
                for ev in report.events {
                    if y > pageRect.height - 36 {
                        beginNewPage(headerTitle: "\(report.title) (Events)")
                    }
                    let line = String(format: "[+%6.1fs] [%-9s] %@ — %@", ev.elapsedSeconds, (ev.category.rawValue as NSString).utf8String ?? "", ev.title, ev.detail)
                    (line as NSString).draw(in: CGRect(x: margin, y: y, width: contentWidth, height: 14), withAttributes: rowAttrs)
                    y += 14
                }
            }
        }
    }

    static func writeExportFile(report: TestReport, format: ExportFormat, filename: String? = nil, isChinese: Bool = false) -> URL? {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        let dir = docs.appendingPathComponent("RAMForgeExports", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)

        let sanitizedTitle = (filename ?? "RAMForge_\(report.configuration.mode.rawValue)_\(report.id.uuidString.prefix(8))")
            .replacingOccurrences(of: "[^A-Za-z0-9_\\-]", with: "_", options: .regularExpression)
        let targetName = sanitizedTitle.hasSuffix(".\(format.fileExtension)")
            ? sanitizedTitle
            : "\(sanitizedTitle).\(format.fileExtension)"
        let url = dir.appendingPathComponent(targetName)

        let data: Data
        switch format {
        case .json:
            data = exportJSON(report: report)
        case .csv:
            data = exportCSV(report: report)
        case .pdf:
            data = MainActor.assumeIsolated {
                exportPDF(report: report, isChinese: isChinese)
            }
        }

        do {
            try data.write(to: url, options: [.atomic])
            return url
        } catch {
            return nil
        }
    }

    private static func drawChart(samples: [MetricSample], in rect: CGRect) {
        UIColor(white: 0.97, alpha: 1.0).setFill()
        UIRectFill(rect)
        UIColor(white: 0.80, alpha: 1.0).setStroke()
        let border = UIBezierPath(rect: rect)
        border.lineWidth = 0.8
        border.stroke()

        let plot = rect.insetBy(dx: 38, dy: 20)
        let maxT = max(1.0, samples.last?.elapsedSeconds ?? 1.0)
        let maxMB = max(
            100.0,
            samples.map { max($0.targetMB, max($0.footprintMB, $0.sysAvailableMB)) }.max() ?? 512.0
        )

        // Horizontal grid lines
        let gridAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.monospacedDigitSystemFont(ofSize: 7.5, weight: .regular),
            .foregroundColor: UIColor.gray
        ]
        for step in 0...4 {
            let frac = CGFloat(step) / 4.0
            let gy = plot.maxY - frac * plot.height
            let path = UIBezierPath()
            path.move(to: CGPoint(x: plot.minX, y: gy))
            path.addLine(to: CGPoint(x: plot.maxX, y: gy))
            UIColor(white: 0.88, alpha: 1.0).setStroke()
            path.lineWidth = 0.5
            path.stroke()
            let mbLabel = String(format: "%.0f", maxMB * Double(frac))
            (mbLabel as NSString).draw(at: CGPoint(x: rect.minX + 4, y: gy - 5), withAttributes: gridAttrs)
        }

        func strokeSeries(_ extractor: (MetricSample) -> Double, color: UIColor, dashed: Bool = false) {
            let path = UIBezierPath()
            for (idx, s) in samples.enumerated() {
                let x = plot.minX + CGFloat(s.elapsedSeconds / maxT) * plot.width
                let y = plot.maxY - CGFloat(min(maxMB, max(0.0, extractor(s))) / maxMB) * plot.height
                if idx == 0 {
                    path.move(to: CGPoint(x: x, y: y))
                } else {
                    path.addLine(to: CGPoint(x: x, y: y))
                }
            }
            color.setStroke()
            path.lineWidth = 1.6
            if dashed {
                path.setLineDash([4, 3], count: 2, phase: 0)
            }
            path.stroke()
        }

        strokeSeries(\.targetMB, color: UIColor.systemGray, dashed: true)
        strokeSeries(\.sysAvailableMB, color: UIColor.systemGreen)
        strokeSeries(\.footprintMB, color: UIColor.systemBlue)

        // Legend
        let legendAttrs: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: 8.0, weight: .semibold)]
        let legendItems: [(String, UIColor)] = [
            ("Footprint (MB)", .systemBlue),
            ("Sys Avail (MB)", .systemGreen),
            ("Target (MB)", .systemGray)
        ]
        var lx = plot.minX
        for (label, color) in legendItems {
            var attrs = legendAttrs
            attrs[.foregroundColor] = color
            ("— \(label)" as NSString).draw(at: CGPoint(x: lx, y: rect.minY + 4), withAttributes: attrs)
            lx += 105
        }
    }

    private static func thermalName(_ level: Int) -> String {
        switch level {
        case 0: return "Nominal"
        case 1: return "Fair"
        case 2: return "Serious"
        default: return "Critical"
        }
    }

    private static func csvEscape(_ value: String) -> String {
        if value.contains(",") || value.contains("\"") || value.contains("\n") {
            return "\"" + value.replacingOccurrences(of: "\"", with: "\"\"") + "\""
        }
        return value
    }
}
