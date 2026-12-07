import Charts
import SwiftUI

struct ScriptEditorView: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(LocalizationManager.self) private var l10n

    @Binding var scriptText: String

    private var parsed: ScriptParseResult {
        CustomScriptParser.parse(scriptText)
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    // Templates
                    VStack(alignment: .leading, spacing: 6) {
                        Text(l10n.t("script.templates"))
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.secondary)

                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                Button("Step & Pulse") {
                                    scriptText = CustomScriptTemplates.stepAndPulseCombo
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)

                                Button("Sawtooth Leak") {
                                    scriptText = CustomScriptTemplates.sawtoothLeakProbe
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)

                                Button("Thermal Endurance") {
                                    scriptText = CustomScriptTemplates.thermalEnduranceCurve
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)

                                Button("JSON Example") {
                                    scriptText = Self.sampleJSON
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                            }
                        }
                    }

                    // Syntax Status
                    if parsed.isValid {
                        Label(
                            l10n.f("script.syntax_ok", parsed.stages.count, parsed.estimatedDurationSeconds),
                            systemImage: "checkmark.seal.fill"
                        )
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.green)
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color.green.opacity(0.12))
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                    } else {
                        VStack(alignment: .leading, spacing: 4) {
                            ForEach(parsed.errors) { err in
                                Label("Line \(err.lineNumber): \(err.message)", systemImage: "xmark.octagon.fill")
                                    .font(.caption)
                                    .foregroundStyle(.red)
                            }
                        }
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color.red.opacity(0.12))
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                    }

                    // Curve Preview Chart
                    if parsed.curvePreview.count >= 2 {
                        VStack(alignment: .leading, spacing: 6) {
                            Text(l10n.t("script.preview_chart"))
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.secondary)

                            Chart {
                                ForEach(parsed.curvePreview) { pt in
                                    AreaMark(
                                        x: .value("Time (s)", pt.timeSeconds),
                                        y: .value("MB", pt.plannedMB)
                                    )
                                    .foregroundStyle(Color.cyan.opacity(0.18))

                                    LineMark(
                                        x: .value("Time (s)", pt.timeSeconds),
                                        y: .value("MB", pt.plannedMB)
                                    )
                                    .foregroundStyle(Color.cyan)
                                    .lineStyle(StrokeStyle(lineWidth: 2))
                                }
                            }
                            .chartXAxisLabel("s")
                            .chartYAxisLabel("MB")
                            .frame(height: 150)
                        }
                        .padding(12)
                        .background(Color(.secondarySystemGroupedBackground))
                        .clipShape(RoundedRectangle(cornerRadius: 14))
                    }

                    // Editor
                    TextEditor(text: $scriptText)
                        .font(.system(.caption, design: .monospaced))
                        .autocorrectionDisabled()
                        .textInputAutocapitalization(.never)
                        .frame(minHeight: 220)
                        .padding(8)
                        .background(Color(.secondarySystemGroupedBackground))
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                        .overlay(
                            RoundedRectangle(cornerRadius: 12)
                                .stroke(Color.secondary.opacity(0.25), lineWidth: 1)
                        )

                    Text(l10n.t("script.help_hint"))
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
                .padding(14)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle(l10n.t("script.title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(l10n.t("common.done")) {
                        dismiss()
                    }
                    .fontWeight(.semibold)
                }
            }
        }
    }

    private static let sampleJSON = """
    [
      {"action": "alloc", "mb": 256, "touch": "page", "pattern": "seqWrite"},
      {"action": "hold", "seconds": 5},
      {"action": "ramp", "stepMB": 64, "everySeconds": 2, "toMB": 512},
      {"action": "pulse", "peakMB": 768, "highSeconds": 2, "lowSeconds": 2, "cycles": 3},
      {"action": "free"}
    ]
    """
}
