import SwiftUI

enum AppTab: Int, Hashable {
    case monitor = 0
    case stress = 1
    case reports = 2
    case guide = 3
    case settings = 4
}

struct MainTabView: View {
    @Environment(LocalizationManager.self) private var l10n
    @Environment(MemoryStressEngine.self) private var engine

    @State private var selectedTab: AppTab = .monitor

    var body: some View {
        VStack(spacing: 0) {
            if engine.state.isActive {
                ActiveRunBanner(selectedTab: $selectedTab)
            }

            TabView(selection: $selectedTab) {
                DashboardView(selectedTab: $selectedTab)
                    .tabItem {
                        Label(l10n.t("tab.monitor"), systemImage: "waveform.path.ecg")
                    }
                    .tag(AppTab.monitor)

                StressControlView(selectedTab: $selectedTab)
                    .tabItem {
                        Label(l10n.t("tab.stress"), systemImage: "bolt.circle.fill")
                    }
                    .tag(AppTab.stress)

                ReportsListView(selectedTab: $selectedTab)
                    .tabItem {
                        Label(l10n.t("tab.reports"), systemImage: "doc.text.magnifyingglass")
                    }
                    .tag(AppTab.reports)

                GuideView()
                    .tabItem {
                        Label(l10n.t("tab.guide"), systemImage: "book.closed.fill")
                    }
                    .tag(AppTab.guide)

                SettingsView()
                    .tabItem {
                        Label(l10n.t("tab.settings"), systemImage: "gearshape.fill")
                    }
                    .tag(AppTab.settings)
            }
        }
    }
}

private struct ActiveRunBanner: View {
    @Environment(LocalizationManager.self) private var l10n
    @Environment(MemoryStressEngine.self) private var engine
    @Binding var selectedTab: AppTab

    var body: some View {
        HStack(spacing: 10) {
            Circle()
                .fill(engine.state == .paused ? Color.orange : Color.green)
                .frame(width: 9, height: 9)

            VStack(alignment: .leading, spacing: 1) {
                Text(engine.liveStatusMessage)
                    .font(.caption.weight(.semibold))
                    .lineLimit(1)
                if let sample = engine.monitor.latestSample {
                    Text(
                        String(
                            format: "%.0f MB · FPS %.0f · CPU %.0f%%",
                            sample.footprintMB,
                            sample.fps,
                            sample.appCPUPercent
                        )
                    )
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(.secondary)
                }
            }
            .onTapGesture {
                selectedTab = .monitor
            }

            Spacer()

            if engine.state == .running {
                Button {
                    engine.pause()
                } label: {
                    Image(systemName: "pause.fill")
                        .font(.caption.weight(.bold))
                }
                .buttonStyle(.bordered)
                .controlSize(.mini)
            } else if engine.state == .paused {
                Button {
                    engine.resume()
                } label: {
                    Image(systemName: "play.fill")
                        .font(.caption.weight(.bold))
                }
                .buttonStyle(.bordered)
                .controlSize(.mini)
            }

            Button(role: .destructive) {
                engine.emergencyReleaseAll()
            } label: {
                Text(l10n.t("common.stop"))
                    .font(.caption.weight(.bold))
            }
            .buttonStyle(.borderedProminent)
            .tint(.red)
            .controlSize(.mini)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 6)
        .background(.ultraThinMaterial)
        .overlay(alignment: .bottom) {
            Divider()
        }
    }
}
