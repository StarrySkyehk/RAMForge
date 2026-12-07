import Foundation

enum EventCategory: String, CaseIterable, Codable, Identifiable, Sendable {
    case lifecycle
    case stress
    case warning
    case pressure
    case thermal
    case error
    case oom
    case automation

    var id: String { rawValue }

    var label: String {
        switch self {
        case .lifecycle: return "Lifecycle"
        case .stress: return "Stress"
        case .warning: return "MemWarn"
        case .pressure: return "Pressure"
        case .thermal: return "Thermal"
        case .error: return "Error"
        case .oom: return "OOM"
        case .automation: return "Automation"
        }
    }

    var systemImage: String {
        switch self {
        case .lifecycle: return "play.circle.fill"
        case .stress: return "waveform.path.ecg"
        case .warning: return "exclamationmark.triangle.fill"
        case .pressure: return "gauge.high"
        case .thermal: return "thermometer.high"
        case .error: return "xmark.octagon.fill"
        case .oom: return "flame.fill"
        case .automation: return "terminal.fill"
        }
    }
}

enum EventSeverity: String, Codable, Sendable {
    case info
    case warning
    case critical
    case success
}

struct TimelineEvent: Codable, Identifiable, Hashable, Sendable {
    var id: UUID = UUID()
    var timestamp: Date = Date()
    var elapsedSeconds: Double
    var category: EventCategory
    var severity: EventSeverity
    var title: String
    var detail: String = ""
}
