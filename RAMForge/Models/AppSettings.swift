import Foundation
import Observation
import SwiftUI

enum AppearanceMode: String, CaseIterable, Identifiable, Codable, Sendable {
    case system
    case light
    case dark

    var id: String { rawValue }

    var localizationKey: String { "settings.appearance.\(rawValue)" }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }
}

enum DashboardDensity: String, CaseIterable, Identifiable, Codable, Sendable {
    case simple
    case full

    var id: String { rawValue }
    var localizationKey: String { "dashboard.density.\(rawValue)" }
}

@Observable
@MainActor
final class AppSettings {
    private enum Keys {
        static let appearance = "ramforge.settings.appearance"
        static let density = "ramforge.settings.density"
        static let sampling = "ramforge.settings.samplingInterval"
        static let keepAwake = "ramforge.settings.keepScreenAwake"
        static let oomCount = "ramforge.stats.oomCount"
        static let lastOOMFootprint = "ramforge.stats.lastOOMFootprintMB"
    }

    var appearanceMode: AppearanceMode {
        didSet { UserDefaults.standard.set(appearanceMode.rawValue, forKey: Keys.appearance) }
    }

    var dashboardDensity: DashboardDensity {
        didSet { UserDefaults.standard.set(dashboardDensity.rawValue, forKey: Keys.density) }
    }

    var samplingInterval: Double {
        didSet { UserDefaults.standard.set(samplingInterval, forKey: Keys.sampling) }
    }

    var keepScreenAwake: Bool {
        didSet { UserDefaults.standard.set(keepScreenAwake, forKey: Keys.keepAwake) }
    }

    var cumulativeOOMCount: Int {
        didSet { UserDefaults.standard.set(cumulativeOOMCount, forKey: Keys.oomCount) }
    }

    var lastOOMFootprintMB: Double {
        didSet { UserDefaults.standard.set(lastOOMFootprintMB, forKey: Keys.lastOOMFootprint) }
    }

    init() {
        let d = UserDefaults.standard
        self.appearanceMode = AppearanceMode(rawValue: d.string(forKey: Keys.appearance) ?? "") ?? .dark
        self.dashboardDensity = DashboardDensity(rawValue: d.string(forKey: Keys.density) ?? "") ?? .full

        let savedSampling = d.double(forKey: Keys.sampling)
        self.samplingInterval = savedSampling > 0 ? savedSampling : 0.5

        if d.object(forKey: Keys.keepAwake) == nil {
            self.keepScreenAwake = true
        } else {
            self.keepScreenAwake = d.bool(forKey: Keys.keepAwake)
        }

        self.cumulativeOOMCount = d.integer(forKey: Keys.oomCount)
        self.lastOOMFootprintMB = d.double(forKey: Keys.lastOOMFootprint)
    }

    func resetOOMStats() {
        cumulativeOOMCount = 0
        lastOOMFootprintMB = 0
    }
}
