import SwiftUI
import UIKit

struct ReportDetailView: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(LocalizationManager.self) private var l10n
    @Environment(MemoryStressEngine.self) private var engine

    let report: TestReport
    @Binding var selectedTab: AppTab

    @State private var pdfURL: URL? = nil
    @State private var csvURL: URL? = nil
    @State private var jsonURL: URL? = nil
    @State private var copiedNote: String? = nil

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                // Header Summary Banner
                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Text(report.title)
                            .font(.headline)
                        Spacer()
                        if report.summary.terminatedByOOM {
                            Text("OOM KILLED")
                                .font(.caption2.bold())
                                .padding(.horizontal, 8)
                                .padding(.vertical, 3)
                                .background(Color.red.opacity(0.2))
                                .foregroundStyle(.red)
                                .clipShape(Capsule())
                        }
                    }

                    Text("\(report.device.modelDisplayName) · \(report.device.systemName) \(report.device.systemVersion) · \(report.formattedDuration)")
                        .font(.caption)
                        .foregroundStyle(.secondary)

                    Text("Stop: \(report.summary.stopReason)")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.cyan)
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Color(.secondarySystemGroupedBackground))
                .clipShape(RoundedRectangle(cornerRadius: 16))

                // Export & Reproducibility Card
                VStack(alignment: .leading, spacing: 10) {
                    Text(l10n.t("reports.detail.export_share"))
                        .font(.subheadline.weight(.semibold))

                    HStack(spacing: 8) {
                        if let pdfURL {
                            ShareLink(item: pdfURL) {
                                Label("PDF", systemImage: "doc.richtext")
                                    .frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.borderedProminent)
                            .controlSize(.small)
                        }
                        if let csvURL {
                            ShareLink(item: csvURL) {
                                Label("CSV", systemImage: "tablecells")
                                    .frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        }
                        if let jsonURL {
                            ShareLink(item: jsonURL) {
                                Label("JSON", systemImage: "curlybraces")
                                    .frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.bordered)
                            .controlSize(.small)
                        }
                    }

                    HStack(spacing: 8) {
                        Button {
                            if let json = report.configuration.toPrettyJSON() {
                                UIPasteboard.general.string = json
                                showCopied(l10n.t("common.copied"))
                            }
                        } label: {
                            Label(l10n.t("stress.copy_json"), systemImage: "doc.on.doc")
                                .font(.caption)
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)

                        Button {
                            if let url = report.configuration.toDeepLinkURL(autoStart: true) {
                                UIPasteboard.general.string = url.absoluteString
                                showCopied(l10n.t("common.copied"))
                            }
                        } label: {
                            Label(l10n.t("stress.copy_deeplink"), systemImage: "link")
                                .font(.caption)
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)

                        Spacer()

                        Button {
                            engine.activeConfiguration = report.configuration
                            if !engine.state.isActive {
                                engine.start(with: report.configuration)
                            }
                            selectedTab = .monitor
                            dismiss()
                        } label: {
                            Label(l10n.t("common.rerun"), systemImage: "arrow.clockwise")
                                .font(.caption.bold())
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(.cyan)
                        .controlSize(.small)
                    }

                    if let copiedNote {
                        Text(copiedNote)
                            .font(.caption2)
                            .foregroundStyle(.green)
                    }
                }
                .padding(14)
                .background(Color(.secondarySystemGroupedBackground))
                .clipShape(RoundedRectangle(cornerRadius: 16))

                // Executive Summary Grid
                ReportKVCard(title: l10n.t("reports.detail.summary"), rows: [
                    (l10n.t("metric.peak_footprint"), String(format: "%.1f MB", report.summary.peakFootprintMB)),
                    (l10n.t("metric.avg_footprint"), String(format: "%.1f MB", report.summary.averageFootprintMB)),
                    ("Peak RSS / VSZ", String(format: "%.0f / %.0f MB", report.summary.peakRSSMB, report.summary.peakVSZMB)),
                    (l10n.t("metric.min_available"), String(format: "%.1f MB", report.summary.minSystemAvailableMB)),
                    (l10n.t("metric.avg_fps"), String(format: "%.1f FPS (min %.1f)", report.summary.averageFPS, report.summary.minFPS)),
                    (l10n.t("metric.janks"), "\(report.summary.totalJankCount) janks / \(report.summary.totalDroppedFrames) drops"),
                    (l10n.t("metric.bandwidth"), String(format: "%.1f MB/s", report.summary.peakBandwidthMBps)),
                    (l10n.t("metric.latency"), String(format: "%.1f ns", report.summary.averageLatencyNs)),
                    (l10n.t("metric.warnings"), "\(report.summary.memoryWarningCount)"),
                    (l10n.t("metric.thermal"), thermalName(report.summary.peakThermalLevel)),
                    (l10n.t("metric.duration"), report.formattedDuration),
                    ("Peak Swap / Pageouts", String(format: "%.1f MB / %llu", report.summary.peakSwapUsedMB, report.summary.totalPageouts))
                ])

                // Specialized Analyses
                if let leak = report.leakAnalysis {
                    ReportKVCard(title: l10n.t("reports.detail.leak_analysis"), rows: [
                        ("Verdict", l10n.t(leak.verdict.localizationKey)),
                        ("Slope", String(format: "%.3f MB/cycle", leak.slopeMBPerCycle)),
                        ("R²", String(format: "%.3f", leak.rSquared)),
                        ("Net Baseline Delta", String(format: "%.2f MB", leak.netDeltaMB))
                    ])
                }

                if let frag = report.fragmentationAnalysis {
                    ReportKVCard(title: l10n.t("reports.detail.frag_analysis"), rows: [
                        ("Rounds", "\(frag.rounds)"),
                        ("Attempts / Failures", "\(frag.totalAttempts) / \(frag.failedAttempts)"),
                        ("Failure Rate", String(format: "%.2f%%", frag.failureRatePercent)),
                        ("Max Contiguous Probe", "\(frag.maxContiguousProbeMB) MB")
                    ])
                }

                if let oom = report.oomAnalysis {
                    ReportKVCard(title: l10n.t("reports.detail.oom_analysis"), rows: [
                        ("Safe Mode", oom.safeModeUsed ? l10n.t("common.yes") : l10n.t("common.no")),
                        ("Estimated Ceiling", String(format: "%.1f MB", oom.estimatedCeilingMB)),
                        ("Confirmed Crash", oom.confirmedCrashFootprintMB.map { String(format: "%.1f MB", $0) } ?? "N/A"),
                        ("Warnings Received", "\(oom.memoryWarningsReceived)")
                    ])
                }

                // Device & Config
                ReportKVCard(title: l10n.t("reports.detail.device"), rows: [
                    ("Model", report.device.modelDisplayName),
                    ("OS", "\(report.device.systemName) \(report.device.systemVersion)"),
                    ("Physical RAM", String(format: "%.2f GB", report.device.physicalMemoryGB)),
                    ("Metal GPU", report.device.gpuName),
                    ("CPU Cores", "\(report.device.processorCount)"),
                    ("Display Max Hz", "\(report.device.maxRefreshRateHz) Hz")
                ])

                ReportKVCard(title: l10n.t("reports.detail.config"), rows: [
                    ("Mode", l10n.t(report.configuration.mode.localizationKey)),
                    ("Target", "\(report.configuration.targetMB) MB"),
                    ("Block Size", l10n.t(report.configuration.blockSizeStrategy.localizationKey)),
                    ("Allocator", report.configuration.allocator.rawValue),
                    ("Touch Pages", l10n.t(report.configuration.touchStrategy.localizationKey)),
                    ("Threads", "\(report.configuration.threadCount)"),
                    ("R/W Pattern", l10n.t(report.configuration.accessPattern.localizationKey))
                ])

                // Charts & Events
                if !report.samples.isEmpty {
                    TelemetryChartsView(
                        samples: report.samples,
                        events: report.events,
                        showExtendedCharts: true
                    )
                }

                if !report.events.isEmpty {
                    EventTimelineView(events: report.events)
                }
            }
            .padding(14)
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle(l10n.t("reports.detail.title"))
        .navigationBarTitleDisplayMode(.inline)
        .task {
            let isCN = l10n.isChinese
            pdfURL = ReportExporter.writeExportFile(report: report, format: .pdf, isChinese: isCN)
            csvURL = ReportExporter.writeExportFile(report: report, format: .csv, isChinese: isCN)
            jsonURL = ReportExporter.writeExportFile(report: report, format: .json, isChinese: isCN)
        }
    }

    private func thermalName(_ level: Int) -> String {
        switch level {
        case 0: return l10n.t("thermal.nominal")
        case 1: return l10n.t("thermal.fair")
        case 2: return l10n.t("thermal.serious")
        default: return l10n.t("thermal.critical")
        }
    }

    private func showCopied(_ msg: String) {
        copiedNote = msg
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(2.0))
            if copiedNote == msg { copiedNote = nil }
        }
    }
}

private struct ReportKVCard: View {
    let title: String
    let rows: [(String, String)]

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title)
                .font(.subheadline.weight(.semibold))
            ForEach(Array(rows.enumerated()), id: \.offset) { _, row in
                HStack {
                    Text(row.0)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Spacer()
                    Text(row.1)
                        .font(.caption.monospacedDigit().weight(.medium))
                }
            }
        }
        .padding(14)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 16))
    }
}
