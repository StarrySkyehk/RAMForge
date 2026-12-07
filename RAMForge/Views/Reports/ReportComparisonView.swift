import Charts
import SwiftUI

struct ReportComparisonView: View {
    @Environment(LocalizationManager.self) private var l10n

    let baseline: TestReport
    let candidate: TestReport

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                // Device Comparison Cards
                HStack(spacing: 10) {
                    ComparisonDeviceCard(
                        badge: "A",
                        label: l10n.t("reports.comparison.baseline"),
                        report: baseline,
                        tint: .cyan
                    )
                    ComparisonDeviceCard(
                        badge: "B",
                        label: l10n.t("reports.comparison.candidate"),
                        report: candidate,
                        tint: .orange
                    )
                }

                // Overlaid Footprint Chart
                VStack(alignment: .leading, spacing: 8) {
                    Text(l10n.t("reports.comparison.overlay"))
                        .font(.subheadline.weight(.semibold))

                    Chart {
                        ForEach(baseline.samples) { s in
                            LineMark(
                                x: .value("Elapsed (s)", s.elapsedSeconds),
                                y: .value("Footprint (MB)", s.footprintMB),
                                series: .value("Run", "BaselineA")
                            )
                            .foregroundStyle(Color.cyan)
                            .lineStyle(StrokeStyle(lineWidth: 2.0))
                        }

                        ForEach(candidate.samples) { s in
                            LineMark(
                                x: .value("Elapsed (s)", s.elapsedSeconds),
                                y: .value("Footprint (MB)", s.footprintMB),
                                series: .value("Run", "CandidateB")
                            )
                            .foregroundStyle(Color.orange)
                            .lineStyle(StrokeStyle(lineWidth: 2.0))
                        }
                    }
                    .chartXAxisLabel("s")
                    .chartYAxisLabel("MB")
                    .frame(height: 210)

                    HStack(spacing: 16) {
                        HStack(spacing: 5) {
                            Circle().fill(Color.cyan).frame(width: 8, height: 8)
                            Text("A: \(baseline.device.modelDisplayName) (\(baseline.device.systemVersion))")
                                .font(.caption2)
                        }
                        HStack(spacing: 5) {
                            Circle().fill(Color.orange).frame(width: 8, height: 8)
                            Text("B: \(candidate.device.modelDisplayName) (\(candidate.device.systemVersion))")
                                .font(.caption2)
                        }
                    }
                    .foregroundStyle(.secondary)
                }
                .padding(14)
                .background(Color(.secondarySystemGroupedBackground))
                .clipShape(RoundedRectangle(cornerRadius: 16))

                // Delta Matrix
                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Text("Metric").font(.caption.weight(.bold)).frame(maxWidth: .infinity, alignment: .leading)
                        Text("A").font(.caption.weight(.bold)).frame(width: 68, alignment: .trailing)
                        Text("B").font(.caption.weight(.bold)).frame(width: 68, alignment: .trailing)
                        Text(l10n.t("reports.comparison.delta")).font(.caption.weight(.bold)).frame(width: 72, alignment: .trailing)
                    }
                    .foregroundStyle(.secondary)

                    Divider()

                    DeltaRow(
                        label: l10n.t("metric.peak_footprint"),
                        a: baseline.summary.peakFootprintMB,
                        b: candidate.summary.peakFootprintMB,
                        unit: "MB",
                        higherIsBetter: true
                    )
                    DeltaRow(
                        label: l10n.t("metric.min_available"),
                        a: baseline.summary.minSystemAvailableMB,
                        b: candidate.summary.minSystemAvailableMB,
                        unit: "MB",
                        higherIsBetter: true
                    )
                    DeltaRow(
                        label: l10n.t("metric.avg_fps"),
                        a: baseline.summary.averageFPS,
                        b: candidate.summary.averageFPS,
                        unit: "FPS",
                        higherIsBetter: true
                    )
                    DeltaRow(
                        label: l10n.t("metric.janks"),
                        a: Double(baseline.summary.totalJankCount),
                        b: Double(candidate.summary.totalJankCount),
                        unit: "",
                        higherIsBetter: false,
                        decimals: 0
                    )
                    DeltaRow(
                        label: l10n.t("metric.bandwidth"),
                        a: baseline.summary.peakBandwidthMBps,
                        b: candidate.summary.peakBandwidthMBps,
                        unit: "MB/s",
                        higherIsBetter: true,
                        decimals: 0
                    )
                    DeltaRow(
                        label: l10n.t("metric.latency"),
                        a: baseline.summary.averageLatencyNs,
                        b: candidate.summary.averageLatencyNs,
                        unit: "ns",
                        higherIsBetter: false
                    )
                    DeltaRow(
                        label: l10n.t("metric.warnings"),
                        a: Double(baseline.summary.memoryWarningCount),
                        b: Double(candidate.summary.memoryWarningCount),
                        unit: "",
                        higherIsBetter: false,
                        decimals: 0
                    )
                    DeltaRow(
                        label: l10n.t("metric.thermal"),
                        a: Double(baseline.summary.peakThermalLevel),
                        b: Double(candidate.summary.peakThermalLevel),
                        unit: "",
                        higherIsBetter: false,
                        decimals: 0
                    )
                }
                .padding(14)
                .background(Color(.secondarySystemGroupedBackground))
                .clipShape(RoundedRectangle(cornerRadius: 16))
            }
            .padding(14)
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle(l10n.t("reports.comparison.title"))
        .navigationBarTitleDisplayMode(.inline)
    }
}

private struct ComparisonDeviceCard: View {
    let badge: String
    let label: String
    let report: TestReport
    let tint: Color

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(badge)
                    .font(.caption.bold())
                    .padding(.horizontal, 7)
                    .padding(.vertical, 2)
                    .background(tint.opacity(0.2))
                    .foregroundStyle(tint)
                    .clipShape(Capsule())
                Text(label)
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            Text(report.title)
                .font(.caption.weight(.bold))
                .lineLimit(1)
            Text(report.device.modelDisplayName)
                .font(.caption2)
                .lineLimit(1)
            Text("\(report.device.systemName) \(report.device.systemVersion) · \(report.formattedDuration)")
                .font(.caption2)
                .foregroundStyle(.secondary)
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }
}

private struct DeltaRow: View {
    let label: String
    let a: Double
    let b: Double
    let unit: String
    let higherIsBetter: Bool
    var decimals: Int = 1

    private var delta: Double { b - a }

    private var deltaColor: Color {
        if abs(delta) < 0.05 { return .secondary }
        let improved = higherIsBetter ? (delta > 0) : (delta < 0)
        return improved ? .green : .red
    }

    var body: some View {
        HStack {
            Text(label)
                .font(.caption2)
                .frame(maxWidth: .infinity, alignment: .leading)
            Text(format(a))
                .font(.caption2.monospacedDigit())
                .frame(width: 68, alignment: .trailing)
            Text(format(b))
                .font(.caption2.monospacedDigit())
                .frame(width: 68, alignment: .trailing)
            Text(formatDelta(delta))
                .font(.caption2.bold().monospacedDigit())
                .foregroundStyle(deltaColor)
                .frame(width: 72, alignment: .trailing)
        }
        .padding(.vertical, 2)
    }

    private func format(_ v: Double) -> String {
        let num = String(format: "%.\(decimals)f", v)
        return unit.isEmpty ? num : "\(num)"
    }

    private func formatDelta(_ d: Double) -> String {
        let sign = d > 0 ? "+" : ""
        return "\(sign)\(String(format: "%.\(decimals)f", d))"
    }
}
