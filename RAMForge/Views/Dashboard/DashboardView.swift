import SwiftUI

struct DashboardView: View {
    @Environment(AppSettings.self) private var settings
    @Environment(LocalizationManager.self) private var l10n
    @Environment(MemoryStressEngine.self) private var engine

    @Binding var selectedTab: AppTab
    @State private var inspectedOOMReport: TestReport? = nil

    private var sample: MetricSample? { engine.monitor.latestSample }
    private var isSimple: Bool { settings.dashboardDensity == .simple }

    var body: some View {
        @Bindable var bindableSettings = settings

        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    if let oomReport = engine.recoveredOOMReport {
                        OOMRecoveryBanner(
                            report: oomReport,
                            onDismiss: { engine.recoveredOOMReport = nil },
                            onView: { inspectedOOMReport = oomReport }
                        )
                    }

                    // Top Pressure Gauge & Action Card
                    PressureGaugeHeaderCard(
                        sample: sample,
                        device: engine.monitor.deviceSnapshot,
                        engine: engine,
                        selectedTab: $selectedTab
                    )

                    // Quick Presets Strip
                    QuickPresetsStrip(engine: engine)

                    // KPI Grid (4 in Simple, 12 in Full)
                    kpiGrid

                    // Charts
                    TelemetryChartsView(
                        samples: engine.monitor.liveSamples,
                        events: engine.liveEvents,
                        showExtendedCharts: !isSimple
                    )

                    // Event Timeline (Full mode)
                    if !isSimple {
                        EventTimelineView(events: engine.liveEvents)
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle(l10n.t("dashboard.title"))
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Picker("Density", selection: $bindableSettings.dashboardDensity) {
                        Text(l10n.t("dashboard.density.simple")).tag(DashboardDensity.simple)
                        Text(l10n.t("dashboard.density.full")).tag(DashboardDensity.full)
                    }
                    .pickerStyle(.segmented)
                    .frame(width: 138)
                }
            }
            .sheet(item: $inspectedOOMReport) { report in
                NavigationStack {
                    ReportDetailView(report: report, selectedTab: $selectedTab)
                }
            }
        }
    }

    private var kpiGrid: some View {
        let columns = [
            GridItem(.flexible(), spacing: 10),
            GridItem(.flexible(), spacing: 10)
        ]

        return LazyVGrid(columns: columns, spacing: 10) {
            KPIMetricCard(
                title: l10n.t("metric.footprint"),
                value: formatMB(sample?.footprintMB),
                subtitle: String(format: "Alloc: %.0f MB", sample?.allocatedMB ?? 0),
                icon: "memorychip",
                tint: .cyan
            )
            KPIMetricCard(
                title: l10n.t("metric.sys_avail"),
                value: formatMB(sample?.sysAvailableMB),
                subtitle: sample?.procAvailableMB ?? 0 > 0
                    ? String(format: "Jetsam: %.0f MB", sample?.procAvailableMB ?? 0)
                    : l10n.t("dashboard.gauge.sim_note"),
                icon: "internaldrive",
                tint: .green
            )
            KPIMetricCard(
                title: l10n.t("metric.fps"),
                value: String(format: "%.0f FPS", sample?.fps ?? 60),
                subtitle: String(format: "%.1f ms · %d janks", sample?.frameTimeMs ?? 16.7, sample?.jankCountDelta ?? 0),
                icon: "speedometer",
                tint: (sample?.fps ?? 60) >= 50 ? .mint : .orange
            )
            KPIMetricCard(
                title: l10n.t("metric.thermal"),
                value: thermalLabel(sample?.thermalLevel ?? 0),
                subtitle: String(format: "Warn: %d · OOM: %d", engine.monitor.memoryWarningCount, settings.cumulativeOOMCount),
                icon: "thermometer.medium",
                tint: thermalColor(sample?.thermalLevel ?? 0)
            )

            if !isSimple {
                KPIMetricCard(
                    title: l10n.t("metric.rss"),
                    value: formatMB(sample?.rssMB),
                    subtitle: "Resident Set Size",
                    icon: "square.stack.3d.up",
                    tint: .purple
                )
                KPIMetricCard(
                    title: l10n.t("metric.vsz"),
                    value: formatMB(sample?.vszMB),
                    subtitle: "Virtual Address Space",
                    icon: "rectangle.3.group",
                    tint: .indigo
                )
                KPIMetricCard(
                    title: l10n.t("metric.compressed"),
                    value: formatMB(sample?.appCompressedMB),
                    subtitle: String(format: "Sys Comp: %.0f MB", sample?.sysCompressedMB ?? 0),
                    icon: "archivebox",
                    tint: .blue
                )
                KPIMetricCard(
                    title: l10n.t("metric.swap_used"),
                    value: formatMB(sample?.swapUsedMB),
                    subtitle: String(format: "Pageouts Δ: %llu", sample?.pageoutsDelta ?? 0),
                    icon: "arrow.left.arrow.right.square",
                    tint: .pink
                )
                KPIMetricCard(
                    title: l10n.t("metric.app_cpu"),
                    value: String(format: "%.1f%%", sample?.appCPUPercent ?? 0),
                    subtitle: String(format: "Sys CPU: %.1f%%", sample?.sysCPUPercent ?? 0),
                    icon: "cpu",
                    tint: .yellow
                )
                KPIMetricCard(
                    title: l10n.t("metric.bandwidth"),
                    value: (sample?.bandwidthMBps ?? 0) > 0 ? String(format: "%.0f MB/s", sample?.bandwidthMBps ?? 0) : "—",
                    subtitle: (sample?.latencyNs ?? 0) > 0 ? String(format: "Lat: %.1f ns", sample?.latencyNs ?? 0) : "Idle / No RW",
                    icon: "bolt.horizontal",
                    tint: .teal
                )
                KPIMetricCard(
                    title: l10n.t("metric.battery"),
                    value: (sample?.batteryPercent ?? -1) >= 0 ? String(format: "%.0f%%", sample?.batteryPercent ?? 0) : "N/A",
                    subtitle: (sample?.batteryCharging ?? false) ? "Charging" : "Discharging",
                    icon: "battery.75",
                    tint: .green
                )
                KPIMetricCard(
                    title: l10n.t("metric.oom_count"),
                    value: "\(settings.cumulativeOOMCount)",
                    subtitle: settings.lastOOMFootprintMB > 0
                        ? String(format: "Last: %.0f MB", settings.lastOOMFootprintMB)
                        : "No crash recorded",
                    icon: "flame.fill",
                    tint: settings.cumulativeOOMCount > 0 ? .red : .secondary
                )
            }
        }
    }

    private func formatMB(_ val: Double?) -> String {
        guard let val else { return "—" }
        if val >= 1024 {
            return String(format: "%.2f GB", val / 1024.0)
        }
        return String(format: "%.1f MB", val)
    }

    private func thermalLabel(_ level: Int) -> String {
        switch level {
        case 0: return l10n.t("thermal.nominal")
        case 1: return l10n.t("thermal.fair")
        case 2: return l10n.t("thermal.serious")
        default: return l10n.t("thermal.critical")
        }
    }

    private func thermalColor(_ level: Int) -> Color {
        switch level {
        case 0: return .green
        case 1: return .yellow
        case 2: return .orange
        default: return .red
        }
    }
}

private struct OOMRecoveryBanner: View {
    @Environment(LocalizationManager.self) private var l10n
    let report: TestReport
    let onDismiss: () -> Void
    let onView: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Label(l10n.t("dashboard.oom_banner.title"), systemImage: "flame.fill")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(.red)
                Spacer()
            }
            Text(
                l10n.f(
                    "dashboard.oom_banner.body",
                    report.summary.peakFootprintMB,
                    report.summary.peakAllocatedMB
                )
            )
            .font(.caption)
            .foregroundStyle(.secondary)

            HStack {
                Button(l10n.t("dashboard.oom_banner.view_report")) {
                    onView()
                }
                .buttonStyle(.borderedProminent)
                .tint(.red)
                .controlSize(.small)

                Button(l10n.t("dashboard.oom_banner.dismiss")) {
                    onDismiss()
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
            }
        }
        .padding(14)
        .background(Color.red.opacity(0.12))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(Color.red.opacity(0.45), lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

private struct PressureGaugeHeaderCard: View {
    @Environment(LocalizationManager.self) private var l10n

    let sample: MetricSample?
    let device: DeviceSnapshot
    let engine: MemoryStressEngine
    @Binding var selectedTab: AppTab

    private var ceilingMB: Double {
        if let est = device.estimatedJetsamCeilingMB, est > 0 {
            return est
        }
        return max(1024, device.physicalMemoryGB * 1024.0)
    }

    private var fillRatio: Double {
        let fp = sample?.footprintMB ?? 0
        return min(1.0, max(0.0, fp / ceilingMB))
    }

    private var ringColor: Color {
        if fillRatio > 0.85 { return .red }
        if fillRatio > 0.65 { return .orange }
        return .cyan
    }

    var body: some View {
        HStack(spacing: 16) {
            ZStack {
                Circle()
                    .stroke(Color.primary.opacity(0.1), lineWidth: 10)
                Circle()
                    .trim(from: 0, to: fillRatio)
                    .stroke(
                        AngularGradient(colors: [.cyan, .orange, .red], center: .center),
                        style: StrokeStyle(lineWidth: 10, lineCap: .round)
                    )
                    .rotationEffect(.degrees(-90))
                    .animation(.easeOut(duration: 0.25), value: fillRatio)

                VStack(spacing: 1) {
                    Text(String(format: "%.0f", sample?.footprintMB ?? 0))
                        .font(.title3.bold().monospacedDigit())
                        .foregroundStyle(ringColor)
                    Text("MB")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.secondary)
                }
            }
            .frame(width: 86, height: 86)

            VStack(alignment: .leading, spacing: 5) {
                HStack {
                    Text(device.modelDisplayName)
                        .font(.subheadline.weight(.bold))
                        .lineLimit(1)
                    Spacer()
                    Text("\(device.systemName) \(device.systemVersion)")
                        .font(.caption2.weight(.semibold))
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(Color.cyan.opacity(0.15))
                        .foregroundStyle(.cyan)
                        .clipShape(Capsule())
                }

                Text(
                    String(
                        format: "%@: %.0f MB · RAM %.1f GB · %dHz",
                        l10n.t("dashboard.gauge.ceiling"),
                        ceilingMB,
                        device.physicalMemoryGB,
                        device.maxRefreshRateHz
                    )
                )
                .font(.caption)
                .foregroundStyle(.secondary)

                HStack(spacing: 8) {
                    if engine.state.isActive {
                        Button(role: .destructive) {
                            engine.emergencyReleaseAll()
                        } label: {
                            Label(l10n.t("common.emergency_release"), systemImage: "stop.circle.fill")
                                .font(.caption.weight(.bold))
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(.red)
                        .controlSize(.small)
                    } else {
                        Button {
                            engine.start()
                        } label: {
                            Label(l10n.t("common.start"), systemImage: "play.fill")
                                .font(.caption.weight(.bold))
                        }
                        .buttonStyle(.borderedProminent)
                        .controlSize(.small)

                        Button {
                            selectedTab = .stress
                        } label: {
                            Label(l10n.t("tab.stress"), systemImage: "slider.horizontal.3")
                                .font(.caption.weight(.medium))
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.small)
                    }
                }
                .padding(.top, 2)
            }
        }
        .padding(14)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

private struct QuickPresetsStrip: View {
    @Environment(LocalizationManager.self) private var l10n
    let engine: MemoryStressEngine

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(l10n.t("dashboard.quick_actions"))
                .font(.caption.weight(.semibold))
                .foregroundStyle(.secondary)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(StressPreset.allCases) { preset in
                        Button {
                            engine.loadPreset(preset)
                            if !engine.state.isActive {
                                engine.start(with: preset.configuration)
                            }
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: preset.systemImage)
                                    .font(.caption)
                                    .foregroundStyle(.cyan)
                                VStack(alignment: .leading, spacing: 1) {
                                    Text(l10n.t(preset.localizationKey))
                                        .font(.caption.weight(.semibold))
                                    Text(preset.badgeText)
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                            }
                            .padding(.horizontal, 11)
                            .padding(.vertical, 8)
                            .background(Color(.secondarySystemGroupedBackground))
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }
                        .buttonStyle(.plain)
                        .disabled(engine.state.isActive)
                    }
                }
            }
        }
    }
}

private struct KPIMetricCard: View {
    let title: String
    let value: String
    let subtitle: String
    let icon: String
    let tint: Color

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Image(systemName: icon)
                    .font(.caption)
                    .foregroundStyle(tint)
                Text(title)
                    .font(.caption2.weight(.medium))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                Spacer()
            }
            Text(value)
                .font(.headline.bold().monospacedDigit())
                .lineLimit(1)
                .minimumScaleFactor(0.8)
            Text(subtitle)
                .font(.caption2)
                .foregroundStyle(.secondary)
                .lineLimit(1)
        }
        .padding(11)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}
