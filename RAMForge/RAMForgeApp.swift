import SwiftUI

@main
struct RAMForgeApp: App {
    @State private var settings: AppSettings
    @State private var localization: LocalizationManager
    @State private var reportStore: ReportStore
    @State private var engine: MemoryStressEngine
    @State private var automation: AutomationController

    init() {
        let appSettings = AppSettings()
        let loc = LocalizationManager()
        let store = ReportStore()
        let stressEngine = MemoryStressEngine(settings: appSettings, reportStore: store)
        let auto = AutomationController()
        auto.attach(to: stressEngine, isChinese: { loc.isChinese })

        _settings = State(initialValue: appSettings)
        _localization = State(initialValue: loc)
        _reportStore = State(initialValue: store)
        _engine = State(initialValue: stressEngine)
        _automation = State(initialValue: auto)
    }

    var body: some Scene {
        WindowGroup {
            MainTabView()
                .environment(settings)
                .environment(localization)
                .environment(reportStore)
                .environment(engine)
                .environment(automation)
                .preferredColorScheme(settings.appearanceMode.colorScheme)
                .onOpenURL { url in
                    automation.handleIncomingURL(url, engine: engine)
                }
                .task {
                    automation.handleLaunchArgumentsIfNeeded(engine: engine)
                }
        }
    }
}
