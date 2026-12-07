import Foundation
import Observation

enum AppLanguage: String, CaseIterable, Identifiable, Codable, Sendable {
    case system
    case zhHans = "zh-Hans"
    case en

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .system: return "System / 跟随系统"
        case .zhHans: return "简体中文"
        case .en: return "English"
        }
    }
}

@Observable
@MainActor
final class LocalizationManager {
    private static let defaultsKey = "ramforge.settings.language"

    var language: AppLanguage {
        didSet {
            UserDefaults.standard.set(language.rawValue, forKey: Self.defaultsKey)
            refreshBundle()
        }
    }

    private(set) var activeBundle: Bundle = .main
    private let fallbackBundle: Bundle

    init() {
        let saved = UserDefaults.standard.string(forKey: Self.defaultsKey)
        self.language = AppLanguage(rawValue: saved ?? "") ?? .system

        if let enPath = Bundle.main.path(forResource: "en", ofType: "lproj"),
           let enBundle = Bundle(path: enPath) {
            self.fallbackBundle = enBundle
        } else {
            self.fallbackBundle = .main
        }

        refreshBundle()
    }

    var effectiveLocaleIdentifier: String {
        switch language {
        case .zhHans:
            return "zh-Hans"
        case .en:
            return "en"
        case .system:
            let preferred = Locale.preferredLanguages.first ?? "en"
            return preferred.hasPrefix("zh") ? "zh-Hans" : "en"
        }
    }

    var isChinese: Bool {
        effectiveLocaleIdentifier.hasPrefix("zh")
    }

    private func refreshBundle() {
        let code = effectiveLocaleIdentifier
        if let path = Bundle.main.path(forResource: code, ofType: "lproj"),
           let bundle = Bundle(path: path) {
            activeBundle = bundle
        } else {
            activeBundle = fallbackBundle
        }
    }

    func t(_ key: String) -> String {
        let localized = activeBundle.localizedString(forKey: key, value: "__MISSING__", table: nil)
        if localized != "__MISSING__" {
            return localized
        }
        let fallback = fallbackBundle.localizedString(forKey: key, value: "__MISSING__", table: nil)
        if fallback != "__MISSING__" {
            return fallback
        }
        return key
    }

    func f(_ key: String, _ args: CVarArg...) -> String {
        let format = t(key)
        return String(format: format, arguments: args)
    }
}
