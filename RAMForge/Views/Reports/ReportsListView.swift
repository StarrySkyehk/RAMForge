import SwiftUI
import UniformTypeIdentifiers

struct ReportsListView: View {
    @Environment(LocalizationManager.self) private var l10n
    @Environment(ReportStore.self) private var reportStore

    @Binding var selectedTab: AppTab

    @State private var searchText: String = ""
    @State private var isCompareMode: Bool = false
    @State private var selectedForCompare: [UUID] = []
    @State private var showComparison: Bool = false
    @State private var showImporter: Bool = false
    @State private var importError: String? = nil

    private var filteredReports: [TestReport] {
        if searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return reportStore.reports
        }
        let q = searchText.lowercased()
        return reportStore.reports.filter {
            $0.title.lowercased().contains(q)
                || $0.device.modelDisplayName.lowercased().contains(q)
                || $0.device.systemVersion.lowercased().contains(q)
                || $0.configuration.mode.rawValue.lowercased().contains(q)
        }
    }

    private var comparePair: (TestReport, TestReport)? {
        guard selectedForCompare.count == 2,
              let a = reportStore.reports.first(where: { $0.id == selectedForCompare[0] }),
              let b = reportStore.reports.first(where: { $0.id == selectedForCompare[1] }) else {
            return nil
        }
        return (a, b)
    }

    var body: some View {
        NavigationStack {
            Group {
                if reportStore.reports.isEmpty {
                    ContentUnavailableView {
                        Label(l10n.t("reports.empty.title"), systemImage: "doc.text.magnifyingglass")
                    } description: {
                        Text(l10n.t("reports.empty.body"))
                    } actions: {
                        Button(l10n.t("reports.import_json")) {
                            showImporter = true
                        }
                        .buttonStyle(.borderedProminent)
                    }
                } else {
                    List {
                        if isCompareMode {
                            Section {
                                HStack {
                                    Text(l10n.f("reports.compare_pick", selectedForCompare.count))
                                        .font(.caption.weight(.semibold))
                                    Spacer()
                                    Button(l10n.t("reports.compare_action")) {
                                        showComparison = true
                                    }
                                    .buttonStyle(.borderedProminent)
                                    .controlSize(.small)
                                    .disabled(comparePair == nil)
                                }
                            }
                        }

                        ForEach(filteredReports) { report in
                            if isCompareMode {
                                Button {
                                    toggleSelection(report.id)
                                } label: {
                                    HStack {
                                        Image(
                                            systemName: selectedForCompare.contains(report.id)
                                                ? "checkmark.circle.fill"
                                                : "circle"
                                        )
                                        .foregroundStyle(
                                            selectedForCompare.contains(report.id) ? Color.cyan : Color.secondary
                                        )
                                        ReportRowView(report: report)
                                    }
                                }
                                .buttonStyle(.plain)
                            } else {
                                NavigationLink {
                                    ReportDetailView(report: report, selectedTab: $selectedTab)
                                } label: {
                                    ReportRowView(report: report)
                                }
                            }
                        }
                        .onDelete { offsets in
                            for idx in offsets {
                                let target = filteredReports[idx]
                                reportStore.delete(target)
                            }
                        }
                    }
                    .searchable(text: $searchText, prompt: l10n.t("common.search"))
                }
            }
            .navigationTitle(l10n.t("reports.title"))
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button {
                        showImporter = true
                    } label: {
                        Label(l10n.t("common.import"), systemImage: "square.and.arrow.down")
                    }
                }

                ToolbarItem(placement: .topBarTrailing) {
                    if reportStore.reports.count >= 2 {
                        Button(isCompareMode ? l10n.t("common.done") : l10n.t("reports.compare")) {
                            isCompareMode.toggle()
                            selectedForCompare.removeAll()
                        }
                    }
                }
            }
            .navigationDestination(isPresented: $showComparison) {
                if let pair = comparePair {
                    ReportComparisonView(baseline: pair.0, candidate: pair.1)
                }
            }
            .fileImporter(
                isPresented: $showImporter,
                allowedContentTypes: [.json],
                allowsMultipleSelection: false
            ) { result in
                switch result {
                case .success(let urls):
                    if let first = urls.first {
                        do {
                            _ = try reportStore.importReport(from: first)
                        } catch {
                            importError = error.localizedDescription
                        }
                    }
                case .failure(let error):
                    importError = error.localizedDescription
                }
            }
            .alert("Import Failed", isPresented: Binding(
                get: { importError != nil },
                set: { if !$0 { importError = nil } }
            )) {
                Button("OK", role: .cancel) { importError = nil }
            } message: {
                Text(importError ?? "")
            }
        }
    }

    private func toggleSelection(_ id: UUID) {
        if let idx = selectedForCompare.firstIndex(of: id) {
            selectedForCompare.remove(at: idx)
        } else {
            if selectedForCompare.count >= 2 {
                selectedForCompare.removeFirst()
            }
            selectedForCompare.append(id)
        }
    }
}

private struct ReportRowView: View {
    let report: TestReport

    private static let dateFormatter: DateFormatter = {
        let df = DateFormatter()
        df.dateStyle = .short
        df.timeStyle = .short
        return df
    }()

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(report.title)
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(1)
                Spacer()
                if report.summary.terminatedByOOM {
                    Text("OOM")
                        .font(.caption2.bold())
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.red.opacity(0.2))
                        .foregroundStyle(.red)
                        .clipShape(Capsule())
                }
                Text(String(format: "%.0f MB", report.summary.peakFootprintMB))
                    .font(.caption.bold().monospacedDigit())
                    .foregroundStyle(.cyan)
            }

            HStack {
                Text("\(report.device.modelDisplayName) · iOS \(report.device.systemVersion)")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                Spacer()
                Text(Self.dateFormatter.string(from: report.startedAt))
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }

            HStack(spacing: 10) {
                Text(report.configuration.mode.rawValue)
                Text("·")
                Text(report.formattedDuration)
                Text("·")
                Text(String(format: "%.0f FPS", report.summary.averageFPS))
                if report.summary.memoryWarningCount > 0 {
                    Text("· \(report.summary.memoryWarningCount) Warn")
                        .foregroundStyle(.orange)
                }
            }
            .font(.caption2)
            .foregroundStyle(.secondary)
        }
        .padding(.vertical, 3)
    }
}
