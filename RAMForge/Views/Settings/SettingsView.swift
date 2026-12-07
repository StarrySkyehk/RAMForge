import SwiftUI
import UIKit

struct SettingsView: View {
    @Environment(AppSettings.self) private var settings
    @Environment(LocalizationManager.self) private var l10n
    @Environment(MemoryStressEngine.self) private var engine

    @State private var copiedBanner: String? = nil

    var body: some View {
        @Bindable var bindableSettings = settings
        @Bindable var bindableL10n = l10n

        NavigationStack {
            Form {
                Section(l10n.t("settings.appearance")) {
                    Picker(l10n.t("settings.appearance"), selection: $bindableSettings.appearanceMode) {
                        ForEach(AppearanceMode.allCases) { mode in
                            Text(l10n.t(mode.localizationKey)).tag(mode)
                        }
                    }
                    .pickerStyle(.segmented)

                    Picker(l10n.t("settings.language"), selection: $bindableL10n.language) {
                        ForEach(AppLanguage.allCases) { lang in
                            Text(lang.displayName).tag(lang)
                        }
                    }

                    Picker(l10n.t("settings.dashboard_density"), selection: $bindableSettings.dashboardDensity) {
                        ForEach(DashboardDensity.allCases) { density in
                            Text(l10n.t(density.localizationKey)).tag(density)
                        }
                    }
                }

                Section(l10n.t("settings.sampling")) {
                    Picker(l10n.t("settings.sampling"), selection: $bindableSettings.samplingInterval) {
                        Text("0.25 s (High)").tag(0.25)
                        Text("0.50 s (Default)").tag(0.5)
                        Text("1.00 s (Low Power)").tag(1.0)
                    }
                    .onChange(of: settings.samplingInterval) { _, newVal in
                        engine.updateSamplingInterval(newVal)
                    }

                    Toggle(l10n.t("settings.keep_awake"), isOn: $bindableSettings.keepScreenAwake)
                }

                Section(l10n.t("settings.oom_stats")) {
                    HStack {
                        Text(l10n.t("metric.oom_count"))
                        Spacer()
                        Text("\(settings.cumulativeOOMCount)")
                            .monospacedDigit()
                            .foregroundStyle(.secondary)
                    }
                    HStack {
                        Text("Last OOM Footprint")
                        Spacer()
                        Text(settings.lastOOMFootprintMB > 0 ? String(format: "%.1f MB", settings.lastOOMFootprintMB) : "—")
                            .monospacedDigit()
                            .foregroundStyle(.secondary)
                    }
                    Button(role: .destructive) {
                        settings.resetOOMStats()
                    } label: {
                        Text(l10n.t("settings.reset_oom"))
                    }
                }

                Section(l10n.t("settings.automation")) {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("Deep Link URL Scheme")
                            .font(.caption.weight(.semibold))
                        Text(Self.sampleDeepLink)
                            .font(.system(.caption2, design: .monospaced))
                            .foregroundStyle(.cyan)
                        Button {
                            UIPasteboard.general.string = Self.sampleDeepLink
                            showCopied("Deep link copied")
                        } label: {
                            Label("Copy Deep Link Example", systemImage: "link")
                                .font(.caption)
                        }
                    }
                    .padding(.vertical, 4)

                    VStack(alignment: .leading, spacing: 6) {
                        Text("CI / Host CLI Command (cli/ramforge-cli)")
                            .font(.caption.weight(.semibold))
                        Text(Self.sampleCLICommand)
                            .font(.system(.caption2, design: .monospaced))
                            .foregroundStyle(.secondary)
                        Button {
                            UIPasteboard.general.string = Self.sampleCLICommand
                            showCopied("CLI command copied")
                        } label: {
                            Label("Copy CLI Command", systemImage: "terminal")
                                .font(.caption)
                        }
                    }
                    .padding(.vertical, 4)

                    if let copiedBanner {
                        Text(copiedBanner)
                            .font(.caption2)
                            .foregroundStyle(.green)
                    }
                }

                Section(l10n.t("settings.about")) {
                    HStack {
                        Text("Bundle ID")
                        Spacer()
                        Text("com.starryskyehk.ramforge")
                            .font(.caption.monospaced())
                            .foregroundStyle(.secondary)
                    }
                    HStack {
                        Text("Version")
                        Spacer()
                        Text("1.0.0 (iOS 27 SDK)")
                            .foregroundStyle(.secondary)
                    }
                }
            }
            .navigationTitle(l10n.t("settings.title"))
        }
    }

    private static let sampleDeepLink =
        "ramforge://run?mode=stepRamp&targetMB=512&stepMB=64&duration=30&touch=page&pattern=mixed&autostart=1"

    private static let sampleCLICommand =
        "./cli/ramforge-cli run-sim --preset medium --target-mb 512 --duration 30 --export-format json"

    private func showCopied(_ msg: String) {
        copiedBanner = msg
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(2.0))
            if copiedBanner == msg { copiedBanner = nil }
        }
    }
}
