import Charts
import SwiftUI

struct TelemetryChartsView: View {
    @Environment(LocalizationManager.self) private var l10n

    let samples: [MetricSample]
    let events: [TimelineEvent]
    let showExtendedCharts: Bool

    @State private var showTarget: Bool = true
    @State private var showFootprint: Bool = true
    @State private var showSysAvail: Bool = true
    @State private var showRSS: Bool = false
    @State private var showSwapComp: Bool = false

    private var memoryWarningEvents: [TimelineEvent] {
        events.filter {
            $0.category == .warning || $0.category == .pressure || $0.category == .oom || ($0.category == .lifecycle && $0.title.contains("Safety"))
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            // Chart 1: Memory & System Response Overlay
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Text(l10n.t("dashboard.charts.overlay"))
                        .font(.subheadline.weight(.semibold))
                    Spacer()
                    if let last = samples.last {
                        Text(String(format: "%.0f s", last.elapsedSeconds))
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                }

                // Interactive Series Toggles
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        SeriesToggleChip(title: l10n.t("dashboard.charts.series.footprint"), color: .cyan, isOn: $showFootprint)
                        SeriesToggleChip(title: l10n.t("dashboard.charts.series.target"), color: .orange, isOn: $showTarget)
                        SeriesToggleChip(title: l10n.t("dashboard.charts.series.sys_avail"), color: .green, isOn: $showSysAvail)
                        SeriesToggleChip(title: l10n.t("dashboard.charts.series.rss"), color: .purple, isOn: $showRSS)
                        SeriesToggleChip(title: l10n.t("dashboard.charts.series.swap_comp"), color: .pink, isOn: $showSwapComp)
                    }
                }

                if samples.count < 2 {
                    ContentUnavailableView {
                        Label("Collecting Telemetry...", systemImage: "chart.xyaxis.line")
                    }
                    .frame(height: 190)
                } else {
                    Chart {
                        if showTarget {
                            ForEach(samples) { s in
                                LineMark(
                                    x: .value("Time", s.elapsedSeconds),
                                    y: .value("MB", s.targetMB),
                                    series: .value("Series", "Target")
                                )
                                .foregroundStyle(Color.orange.opacity(0.85))
                                .lineStyle(StrokeStyle(lineWidth: 1.5, dash: [5, 3]))
                            }
                        }

                        if showSysAvail {
                            ForEach(samples) { s in
                                LineMark(
                                    x: .value("Time", s.elapsedSeconds),
                                    y: .value("MB", s.sysAvailableMB),
                                    series: .value("Series", "SysAvail")
                                )
                                .foregroundStyle(Color.green)
                                .lineStyle(StrokeStyle(lineWidth: 1.8))
                            }
                        }

                        if showRSS {
                            ForEach(samples) { s in
                                LineMark(
                                    x: .value("Time", s.elapsedSeconds),
                                    y: .value("MB", s.rssMB),
                                    series: .value("Series", "RSS")
                                )
                                .foregroundStyle(Color.purple)
                                .lineStyle(StrokeStyle(lineWidth: 1.5))
                            }
                        }

                        if showSwapComp {
                            ForEach(samples) { s in
                                LineMark(
                                    x: .value("Time", s.elapsedSeconds),
                                    y: .value("MB", s.swapUsedMB + s.appCompressedMB),
                                    series: .value("Series", "SwapComp")
                                )
                                .foregroundStyle(Color.pink)
                                .lineStyle(StrokeStyle(lineWidth: 1.5))
                            }
                        }

                        if showFootprint {
                            ForEach(samples) { s in
                                LineMark(
                                    x: .value("Time", s.elapsedSeconds),
                                    y: .value("MB", s.footprintMB),
                                    series: .value("Series", "Footprint")
                                )
                                .foregroundStyle(Color.cyan)
                                .lineStyle(StrokeStyle(lineWidth: 2.4))
                            }
                        }

                        ForEach(memoryWarningEvents) { ev in
                            RuleMark(x: .value("Event", ev.elapsedSeconds))
                                .foregroundStyle(ev.severity == .critical ? Color.red : Color.yellow)
                                .lineStyle(StrokeStyle(lineWidth: 1.2, dash: [3, 2]))
                                .annotation(position: .top, alignment: .leading) {
                                    Text(ev.category.label)
                                        .font(.system(size: 8, weight: .bold))
                                        .padding(.horizontal, 4)
                                        .padding(.vertical, 1)
                                        .background((ev.severity == .critical ? Color.red : Color.orange).opacity(0.85))
                                        .foregroundStyle(.white)
                                        .clipShape(Capsule())
                                }
                        }
                    }
                    .chartYAxisLabel("MB")
                    .chartXAxisLabel("s")
                    .frame(height: 210)
                }
            }
            .padding(14)
            .background(Color(.secondarySystemGroupedBackground))
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))

            if showExtendedCharts && samples.count >= 2 {
                // Chart 2: Swap, VM Compressor & Bandwidth
                VStack(alignment: .leading, spacing: 8) {
                    Text(l10n.t("dashboard.charts.swap_bw"))
                        .font(.subheadline.weight(.semibold))

                    Chart {
                        ForEach(samples) { s in
                            LineMark(
                                x: .value("Time", s.elapsedSeconds),
                                y: .value("SysCompressed", s.sysCompressedMB),
                                series: .value("Series", "SysCompressed")
                            )
                            .foregroundStyle(Color.indigo)
                            .lineStyle(StrokeStyle(lineWidth: 1.8))

                            LineMark(
                                x: .value("Time", s.elapsedSeconds),
                                y: .value("SwapUsed", s.swapUsedMB),
                                series: .value("Series", "SwapUsed")
                            )
                            .foregroundStyle(Color.pink)
                            .lineStyle(StrokeStyle(lineWidth: 1.8))
                        }
                    }
                    .chartYAxisLabel("MB")
                    .frame(height: 150)

                    HStack(spacing: 14) {
                        LegendDot(color: .indigo, title: "Sys Compressor (MB)")
                        LegendDot(color: .pink, title: "Swap (MB)")
                        if let last = samples.last, last.bandwidthMBps > 0 {
                            Spacer()
                            Text(String(format: "%.0f MB/s · %.0f ns", last.bandwidthMBps, last.latencyNs))
                                .font(.caption2.monospacedDigit().weight(.semibold))
                                .foregroundStyle(.cyan)
                        }
                    }
                }
                .padding(14)
                .background(Color(.secondarySystemGroupedBackground))
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))

                // Chart 3: CPU %, Foreground FPS & Thermal
                VStack(alignment: .leading, spacing: 8) {
                    Text(l10n.t("dashboard.charts.cpu_fps_thermal"))
                        .font(.subheadline.weight(.semibold))

                    Chart {
                        ForEach(samples) { s in
                            LineMark(
                                x: .value("Time", s.elapsedSeconds),
                                y: .value("FPS", s.fps),
                                series: .value("Series", "FPS")
                            )
                            .foregroundStyle(Color.mint)
                            .lineStyle(StrokeStyle(lineWidth: 2.0))

                            LineMark(
                                x: .value("Time", s.elapsedSeconds),
                                y: .value("AppCPU", min(120.0, s.appCPUPercent)),
                                series: .value("Series", "AppCPU")
                            )
                            .foregroundStyle(Color.yellow)
                            .lineStyle(StrokeStyle(lineWidth: 1.6))

                            LineMark(
                                x: .value("Time", s.elapsedSeconds),
                                y: .value("Thermal", Double(s.thermalLevel) * 30.0),
                                series: .value("Series", "Thermal")
                            )
                            .foregroundStyle(Color.red)
                            .lineStyle(StrokeStyle(lineWidth: 1.3, dash: [4, 2]))
                        }
                    }
                    .chartYScale(domain: 0...130)
                    .frame(height: 150)

                    HStack(spacing: 14) {
                        LegendDot(color: .mint, title: l10n.t("dashboard.charts.series.fps"))
                        LegendDot(color: .yellow, title: l10n.t("dashboard.charts.series.cpu"))
                        LegendDot(color: .red, title: "Thermal (0-90)")
                    }
                }
                .padding(14)
                .background(Color(.secondarySystemGroupedBackground))
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
        }
    }
}

private struct SeriesToggleChip: View {
    let title: String
    let color: Color
    @Binding var isOn: Bool

    var body: some View {
        Button {
            isOn.toggle()
        } label: {
            HStack(spacing: 5) {
                Circle()
                    .fill(color)
                    .frame(width: 7, height: 7)
                Text(title)
                    .font(.caption2.weight(.medium))
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 5)
            .background(isOn ? color.opacity(0.18) : Color(.tertiarySystemGroupedBackground))
            .overlay(
                Capsule().stroke(isOn ? color : Color.clear, lineWidth: 1)
            )
            .clipShape(Capsule())
            .foregroundStyle(isOn ? .primary : .secondary)
        }
        .buttonStyle(.plain)
    }
}

private struct LegendDot: View {
    let color: Color
    let title: String

    var body: some View {
        HStack(spacing: 4) {
            Circle()
                .fill(color)
                .frame(width: 7, height: 7)
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
        }
    }
}
