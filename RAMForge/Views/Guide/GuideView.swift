import SwiftUI

struct GuideView: View {
    @Environment(LocalizationManager.self) private var l10n
    @State private var selectedSection: Int = 0

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Picker("Section", selection: $selectedSection) {
                    Text(l10n.t("guide.section.glossary")).tag(0)
                    Text(l10n.t("guide.section.compatibility")).tag(1)
                    Text(l10n.t("guide.section.roadmap")).tag(2)
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, 14)
                .padding(.vertical, 8)

                switch selectedSection {
                case 0:
                    EducationGlossaryView()
                case 1:
                    CompatibilityView()
                default:
                    MVPRoadmapView()
                }
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle(l10n.t("guide.title"))
        }
    }
}
