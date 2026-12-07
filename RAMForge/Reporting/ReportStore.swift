import Foundation
import Observation

@Observable
@MainActor
final class ReportStore {
    private(set) var reports: [TestReport] = []
    private let reportsDirectory: URL

    init(directory: URL? = nil) {
        if let directory {
            self.reportsDirectory = directory
        } else {
            let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
                ?? FileManager.default.temporaryDirectory
            self.reportsDirectory = docs.appendingPathComponent("RAMForgeReports", isDirectory: true)
        }
        try? FileManager.default.createDirectory(at: reportsDirectory, withIntermediateDirectories: true)
        loadAll()
    }

    func loadAll() {
        guard let urls = try? FileManager.default.contentsOfDirectory(
            at: reportsDirectory,
            includingPropertiesForKeys: [.contentModificationDateKey],
            options: [.skipsHiddenFiles]
        ) else {
            reports = []
            return
        }

        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601

        var loaded: [TestReport] = []
        for url in urls where url.pathExtension.lowercased() == "json" {
            if let data = try? Data(contentsOf: url),
               let report = try? decoder.decode(TestReport.self, from: data) {
                loaded.append(report)
            }
        }
        reports = loaded.sorted { $0.startedAt > $1.startedAt }
    }

    func save(_ report: TestReport) {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]

        let fileURL = reportsDirectory.appendingPathComponent("report_\(report.id.uuidString).json")
        if let data = try? encoder.encode(report) {
            try? data.write(to: fileURL, options: [.atomic])
        }

        if let idx = reports.firstIndex(where: { $0.id == report.id }) {
            reports[idx] = report
        } else {
            reports.insert(report, at: 0)
        }
        reports.sort { $0.startedAt > $1.startedAt }
    }

    func delete(_ report: TestReport) {
        let fileURL = reportsDirectory.appendingPathComponent("report_\(report.id.uuidString).json")
        try? FileManager.default.removeItem(at: fileURL)
        reports.removeAll { $0.id == report.id }
    }

    func deleteAll() {
        for report in reports {
            let fileURL = reportsDirectory.appendingPathComponent("report_\(report.id.uuidString).json")
            try? FileManager.default.removeItem(at: fileURL)
        }
        reports.removeAll()
    }

    func importReport(from url: URL) throws -> TestReport {
        let accessed = url.startAccessingSecurityScopedResource()
        defer {
            if accessed {
                url.stopAccessingSecurityScopedResource()
            }
        }
        let data = try Data(contentsOf: url)
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        var decoded = try decoder.decode(TestReport.self, from: data)
        if reports.contains(where: { $0.id == decoded.id }) {
            decoded.id = UUID()
            decoded.title = "\(decoded.title) (Imported)"
        }
        save(decoded)
        return decoded
    }
}
