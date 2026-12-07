import SwiftUI

struct EventTimelineView: View {
    @Environment(LocalizationManager.self) private var l10n

    let events: [TimelineEvent]
    @State private var selectedCategory: EventCategory? = nil

    private var filteredEvents: [TimelineEvent] {
        guard let selectedCategory else { return events }
        return events.filter { $0.category == selectedCategory }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(l10n.t("dashboard.timeline.title"))
                    .font(.subheadline.weight(.semibold))
                Spacer()
                Text("\(filteredEvents.count)")
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.secondary)
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    FilterPill(title: l10n.t("dashboard.timeline.filter.all"), isSelected: selectedCategory == nil) {
                        selectedCategory = nil
                    }
                    ForEach(EventCategory.allCases) { cat in
                        FilterPill(title: cat.label, isSelected: selectedCategory == cat) {
                            selectedCategory = cat
                        }
                    }
                }
            }

            if filteredEvents.isEmpty {
                Text(l10n.t("dashboard.timeline.empty"))
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .padding(.vertical, 12)
            } else {
                LazyVStack(alignment: .leading, spacing: 8) {
                    ForEach(filteredEvents.prefix(80)) { ev in
                        HStack(alignment: .top, spacing: 10) {
                            Image(systemName: ev.category.systemImage)
                                .font(.caption)
                                .foregroundStyle(colorFor(ev.severity))
                                .frame(width: 18)
                                .padding(.top, 2)

                            VStack(alignment: .leading, spacing: 2) {
                                HStack {
                                    Text(ev.title)
                                        .font(.caption.weight(.semibold))
                                    Spacer()
                                    Text(String(format: "+%.1fs", ev.elapsedSeconds))
                                        .font(.caption2.monospacedDigit())
                                        .foregroundStyle(.secondary)
                                }
                                if !ev.detail.isEmpty {
                                    Text(ev.detail)
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                            }
                        }
                        .padding(8)
                        .background(Color(.tertiarySystemGroupedBackground))
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                }
            }
        }
        .padding(14)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private func colorFor(_ severity: EventSeverity) -> Color {
        switch severity {
        case .info: return .cyan
        case .warning: return .orange
        case .critical: return .red
        case .success: return .green
        }
    }
}

private struct FilterPill: View {
    let title: String
    let isSelected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.caption2.weight(.medium))
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(isSelected ? Color.accentColor.opacity(0.22) : Color(.tertiarySystemGroupedBackground))
                .foregroundStyle(isSelected ? Color.accentColor : .secondary)
                .clipShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}
