import SwiftUI
import UIKit

struct StressControlView: View {
    @Environment(LocalizationManager.self) private var l10n
    @Environment(MemoryStressEngine.self) private var engine

    @Binding var selectedTab: AppTab

    @State private var showScriptEditor: Bool = false
    @State private var showUnsafeOOMAlert: Bool = false
    @State private var feedbackMessage: String? = nil

    var body: some View {
        @Bindable var bindableEngine = engine

        NavigationStack {
            Form {
                // Presets Section
                Section(l10n.t("stress.presets")) {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 10) {
                            ForEach(StressPreset.allCases) { preset in
                                Button {
                                    engine.loadPreset(preset)
                                } label: {
                                    VStack(alignment: .leading, spacing: 4) {
                                        HStack {
                                            Image(systemName: preset.systemImage)
                                                .foregroundStyle(.cyan)
                                            Spacer()
                                        }
                                        Text(l10n.t(preset.localizationKey))
                                            .font(.caption.weight(.bold))
                                            .foregroundStyle(.primary)
                                        Text(preset.badgeText)
                                            .font(.caption2)
                                            .foregroundStyle(.secondary)
                                    }
                                    .frame(width: 118, alignment: .leading)
                                    .padding(10)
                                    .background(Color(.tertiarySystemGroupedBackground))
                                    .clipShape(RoundedRectangle(cornerRadius: 12))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.vertical, 2)
                    }
                }

                // Mode Selection
                Section {
                    Picker(l10n.t("stress.mode"), selection: $bindableEngine.activeConfiguration.mode) {
                        ForEach(StressMode.allCases) { mode in
                            Label(l10n.t(mode.localizationKey), systemImage: mode.systemImage)
                                .tag(mode)
                        }
                    }

                    Text(l10n.t(engine.activeConfiguration.mode.descriptionKey))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } header: {
                    Text(l10n.t("stress.mode"))
                }

                // Mode-Specific Parameters
                Section(l10n.t("stress.parameters")) {
                    modeParametersSection(cfg: $bindableEngine.activeConfiguration)
                }

                // Block Size, Allocator, Touch Strategy
                Section(l10n.t("stress.memory_strategy")) {
                    Picker(l10n.t("param.block_size"), selection: $bindableEngine.activeConfiguration.blockSizeStrategy) {
                        ForEach(BlockSizeStrategy.allCases) { strat in
                            Text(l10n.t(strat.localizationKey)).tag(strat)
                        }
                    }

                    if engine.activeConfiguration.blockSizeStrategy == .custom {
                        Stepper(
                            "\(l10n.t("param.custom_block_kb")): \(engine.activeConfiguration.customBlockSizeKB) KB",
                            value: $bindableEngine.activeConfiguration.customBlockSizeKB,
                            in: 16...65536,
                            step: 128
                        )
                    }

                    Picker(l10n.t("param.allocator"), selection: $bindableEngine.activeConfiguration.allocator) {
                        ForEach(AllocatorKind.allCases) { alloc in
                            Text(l10n.t(alloc.localizationKey)).tag(alloc)
                        }
                    }

                    Picker(l10n.t("param.touch_strategy"), selection: $bindableEngine.activeConfiguration.touchStrategy) {
                        ForEach(TouchPageStrategy.allCases) { touch in
                            Text(l10n.t(touch.localizationKey)).tag(touch)
                        }
                    }
                }

                // Concurrency & R/W Pattern
                Section(l10n.t("stress.concurrency_rw")) {
                    Stepper(
                        "\(l10n.t("param.threads")): \(engine.activeConfiguration.threadCount)",
                        value: $bindableEngine.activeConfiguration.threadCount,
                        in: 1...16
                    )

                    Picker(l10n.t("param.access_pattern"), selection: $bindableEngine.activeConfiguration.accessPattern) {
                        ForEach(AccessPattern.allCases) { pat in
                            Text(l10n.t(pat.localizationKey)).tag(pat)
                        }
                    }
                }

                // Joint CPU / GPU Stress
                Section(l10n.t("stress.joint_compute")) {
                    Toggle(l10n.t("param.enable_cpu"), isOn: $bindableEngine.activeConfiguration.enableCPUStress)
                    if engine.activeConfiguration.enableCPUStress {
                        VStack(alignment: .leading) {
                            HStack {
                                Text(l10n.t("param.cpu_intensity"))
                                Spacer()
                                Text("\(engine.activeConfiguration.cpuIntensityPercent)%")
                                    .monospacedDigit()
                                    .foregroundStyle(.secondary)
                            }
                            Slider(
                                value: Binding(
                                    get: { Double(engine.activeConfiguration.cpuIntensityPercent) },
                                    set: { engine.activeConfiguration.cpuIntensityPercent = Int($0) }
                                ),
                                in: 10...100,
                                step: 5
                            )
                        }
                    }

                    Toggle(l10n.t("param.enable_gpu"), isOn: $bindableEngine.activeConfiguration.enableGPUStress)
                        .disabled(!engine.gpuBurner.isAvailable)

                    if !engine.gpuBurner.isAvailable {
                        Text("Metal GPU compute unavailable on this runtime.")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    } else if engine.activeConfiguration.enableGPUStress {
                        VStack(alignment: .leading) {
                            HStack {
                                Text(l10n.t("param.gpu_intensity"))
                                Spacer()
                                Text("\(engine.activeConfiguration.gpuIntensityPercent)%")
                                    .monospacedDigit()
                                    .foregroundStyle(.secondary)
                            }
                            Slider(
                                value: Binding(
                                    get: { Double(engine.activeConfiguration.gpuIntensityPercent) },
                                    set: { engine.activeConfiguration.gpuIntensityPercent = Int($0) }
                                ),
                                in: 10...100,
                                step: 5
                            )
                        }
                        Stepper(
                            "\(l10n.t("param.gpu_buffer_mb")): \(engine.activeConfiguration.gpuBufferMB) MB",
                            value: $bindableEngine.activeConfiguration.gpuBufferMB,
                            in: 16...512,
                            step: 16
                        )
                    }
                }

                // Safety Guards
                Section(l10n.t("stress.safety_guards")) {
                    Toggle(l10n.t("param.stop_warning"), isOn: $bindableEngine.activeConfiguration.safetyStopOnMemoryWarning)
                    Toggle(l10n.t("param.stop_critical"), isOn: $bindableEngine.activeConfiguration.safetyStopOnCriticalPressure)
                    Stepper(
                        "\(l10n.t("param.min_headroom_mb")): \(engine.activeConfiguration.safetyMinHeadroomMB) MB",
                        value: $bindableEngine.activeConfiguration.safetyMinHeadroomMB,
                        in: 0...1024,
                        step: 32
                    )
                    Toggle(l10n.t("param.stop_thermal"), isOn: $bindableEngine.activeConfiguration.safetyStopOnThermalCritical)
                }

                // Config Reproducibility
                Section(l10n.t("stress.config_sharing")) {
                    Button {
                        if let json = engine.activeConfiguration.toPrettyJSON() {
                            UIPasteboard.general.string = json
                            showTemporaryFeedback(l10n.t("common.copied"))
                        }
                    } label: {
                        Label(l10n.t("stress.copy_json"), systemImage: "doc.on.doc")
                    }

                    Button {
                        if let url = engine.activeConfiguration.toDeepLinkURL(autoStart: true) {
                            UIPasteboard.general.string = url.absoluteString
                            showTemporaryFeedback(l10n.t("common.copied"))
                        }
                    } label: {
                        Label(l10n.t("stress.copy_deeplink"), systemImage: "link")
                    }

                    Button {
                        if let clip = UIPasteboard.general.string,
                           let parsed = StressConfiguration.fromJSON(clip) {
                            engine.activeConfiguration = parsed
                            showTemporaryFeedback("Config Loaded")
                        } else if let clip = UIPasteboard.general.string,
                                  let url = URL(string: clip),
                                  let parsed = StressConfiguration.fromDeepLinkURL(url) {
                            engine.activeConfiguration = parsed.config
                            showTemporaryFeedback("Deep Link Loaded")
                        } else {
                            showTemporaryFeedback("Clipboard has no valid RAMForge config")
                        }
                    } label: {
                        Label(l10n.t("stress.paste_json"), systemImage: "doc.on.clipboard")
                    }

                    if let feedbackMessage {
                        Text(feedbackMessage)
                            .font(.caption)
                            .foregroundStyle(.cyan)
                    }
                }

                // Primary CTA
                Section {
                    if engine.state.isActive {
                        Button(role: .destructive) {
                            engine.emergencyReleaseAll()
                        } label: {
                            HStack {
                                Spacer()
                                Label(l10n.t("common.emergency_release"), systemImage: "stop.circle.fill")
                                    .font(.headline)
                                Spacer()
                            }
                        }
                    } else {
                        Button {
                            engine.start()
                            selectedTab = .monitor
                        } label: {
                            HStack {
                                Spacer()
                                Label(l10n.t("common.start"), systemImage: "play.fill")
                                    .font(.headline)
                                Spacer()
                            }
                        }
                    }
                }
            }
            .navigationTitle(l10n.t("stress.title"))
            .sheet(isPresented: $showScriptEditor) {
                ScriptEditorView(scriptText: $bindableEngine.activeConfiguration.customScriptText)
            }
            .alert(l10n.t("oom.unsafe_alert.title"), isPresented: $showUnsafeOOMAlert) {
                Button(l10n.t("oom.unsafe_alert.confirm"), role: .destructive) {
                    engine.activeConfiguration.oomSafeMode = false
                }
                Button(l10n.t("common.cancel"), role: .cancel) {
                    engine.activeConfiguration.oomSafeMode = true
                }
            } message: {
                Text(l10n.t("oom.unsafe_alert.body"))
            }
        }
    }

    @ViewBuilder
    private func modeParametersSection(cfg: Binding<StressConfiguration>) -> some View {
        switch cfg.wrappedValue.mode {
        case .fixed:
            targetMBControl(cfg: cfg)
            durationControl(cfg: cfg)

        case .stepRamp:
            targetMBControl(cfg: cfg)
            Stepper(
                "\(l10n.t("param.step_inc_mb")): +\(cfg.wrappedValue.stepIncrementMB) MB",
                value: cfg.stepIncrementMB,
                in: 16...1024,
                step: 16
            )
            Stepper(
                String(format: "%@: %.1fs", l10n.t("param.step_interval_sec"), cfg.wrappedValue.stepIntervalSeconds),
                value: cfg.stepIntervalSeconds,
                in: 0.5...30.0,
                step: 0.5
            )
            durationControl(cfg: cfg)

        case .pulse:
            Stepper(
                "\(l10n.t("param.pulse_base_mb")): \(cfg.wrappedValue.pulseBaselineMB) MB",
                value: cfg.pulseBaselineMB,
                in: 0...4096,
                step: 32
            )
            Stepper(
                "\(l10n.t("param.pulse_peak_mb")): \(cfg.wrappedValue.pulsePeakMB) MB",
                value: cfg.pulsePeakMB,
                in: 64...8192,
                step: 64
            )
            Stepper(
                String(format: "%@: %.1fs", l10n.t("param.pulse_high_sec"), cfg.wrappedValue.pulseHighSeconds),
                value: cfg.pulseHighSeconds,
                in: 0.5...30.0,
                step: 0.5
            )
            Stepper(
                String(format: "%@: %.1fs", l10n.t("param.pulse_low_sec"), cfg.wrappedValue.pulseLowSeconds),
                value: cfg.pulseLowSeconds,
                in: 0.5...30.0,
                step: 0.5
            )
            Stepper(
                "\(l10n.t("param.pulse_cycles")): \(cfg.wrappedValue.pulseCycles)",
                value: cfg.pulseCycles,
                in: 1...100
            )

        case .endurance:
            targetMBControl(cfg: cfg)
            durationControl(cfg: cfg, includeLongEndurance: true)
            Stepper(
                String(format: "%@: %.0fs", l10n.t("param.retouch_sec"), cfg.wrappedValue.enduranceRetouchIntervalSeconds),
                value: cfg.enduranceRetouchIntervalSeconds,
                in: 5...120,
                step: 5
            )

        case .leakDetection:
            Stepper(
                "\(l10n.t("param.leak_cycles")): \(cfg.wrappedValue.leakCycles)",
                value: cfg.leakCycles,
                in: 5...60,
                step: 1
            )
            Stepper(
                "\(l10n.t("param.leak_chunk_mb")): \(cfg.wrappedValue.leakChunkMB) MB",
                value: cfg.leakChunkMB,
                in: 16...512,
                step: 16
            )
            Stepper(
                String(format: "%@: %.1fs", l10n.t("param.leak_settle_sec"), cfg.wrappedValue.leakSettleSeconds),
                value: cfg.leakSettleSeconds,
                in: 0.5...10.0,
                step: 0.5
            )
            Toggle(l10n.t("param.leak_sim_demo"), isOn: cfg.leakSimulateDemo)

        case .fragmentation:
            targetMBControl(cfg: cfg)
            Stepper(
                "\(l10n.t("param.frag_rounds")): \(cfg.wrappedValue.fragRounds)",
                value: cfg.fragRounds,
                in: 2...50
            )
            Stepper(
                "\(l10n.t("param.frag_probe_mb")): \(cfg.wrappedValue.fragProbeMB) MB",
                value: cfg.fragProbeMB,
                in: 4...256,
                step: 4
            )

        case .lowMemoryBehavior:
            targetMBControl(cfg: cfg)
            Stepper(
                "\(l10n.t("param.step_inc_mb")): +\(cfg.wrappedValue.stepIncrementMB) MB",
                value: cfg.stepIncrementMB,
                in: 16...512,
                step: 16
            )
            Stepper(
                String(format: "%@: %.1fs", l10n.t("param.step_interval_sec"), cfg.wrappedValue.stepIntervalSeconds),
                value: cfg.stepIntervalSeconds,
                in: 0.5...15.0,
                step: 0.5
            )

        case .oomBoundary:
            Stepper(
                "\(l10n.t("param.step_inc_mb")): +\(cfg.wrappedValue.stepIncrementMB) MB",
                value: cfg.stepIncrementMB,
                in: 16...64,
                step: 16
            )
            Stepper(
                String(format: "%@: %.1fs", l10n.t("param.step_interval_sec"), cfg.wrappedValue.stepIntervalSeconds),
                value: cfg.stepIntervalSeconds,
                in: 0.3...5.0,
                step: 0.2
            )
            Toggle(
                l10n.t("param.oom_safe_mode"),
                isOn: Binding(
                    get: { cfg.wrappedValue.oomSafeMode },
                    set: { nextVal in
                        if nextVal == false {
                            showUnsafeOOMAlert = true
                        } else {
                            cfg.wrappedValue.oomSafeMode = true
                        }
                    }
                )
            )

        case .customScript:
            let parsed = CustomScriptParser.parse(cfg.wrappedValue.customScriptText)
            Button {
                showScriptEditor = true
            } label: {
                Label(l10n.t("stress.edit_script"), systemImage: "chevron.left.forwardslash.chevron.right")
            }
            if parsed.isValid {
                Text(l10n.f("script.syntax_ok", parsed.stages.count, parsed.estimatedDurationSeconds))
                    .font(.caption)
                    .foregroundStyle(.green)
            } else if let err = parsed.errors.first {
                Text("Line \(err.lineNumber): \(err.message)")
                    .font(.caption)
                    .foregroundStyle(.red)
            }
        }
    }

    @ViewBuilder
    private func targetMBControl(cfg: Binding<StressConfiguration>) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(l10n.t("param.target_mb"))
                Spacer()
                TextField("MB", value: cfg.targetMB, format: .number)
                    .keyboardType(.numberPad)
                    .multilineTextAlignment(.trailing)
                    .frame(width: 84)
                    .textFieldStyle(.roundedBorder)
                Text("MB")
                    .foregroundStyle(.secondary)
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach([128, 256, 512, 1024, 1536, 2048, 4096], id: \.self) { mb in
                        Button(mb >= 1024 ? "\(mb / 1024 == 1 ? "1" : String(format: "%.1f", Double(mb) / 1024.0)) GB" : "\(mb) MB") {
                            cfg.wrappedValue.targetMB = mb
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.mini)
                        .tint(cfg.wrappedValue.targetMB == mb ? .cyan : .secondary)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func durationControl(cfg: Binding<StressConfiguration>, includeLongEndurance: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Stepper(
                "\(l10n.t("param.duration_sec")): \(cfg.wrappedValue.durationSeconds)s",
                value: cfg.durationSeconds,
                in: 5...86400,
                step: 15
            )

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    let choices = includeLongEndurance ? [60, 600, 1800, 3600] : [15, 30, 60, 300, 600, 3600]
                    ForEach(choices, id: \.self) { secs in
                        let label = secs >= 3600 ? "\(secs / 3600)h" : (secs >= 60 ? "\(secs / 60)m" : "\(secs)s")
                        Button(label) {
                            cfg.wrappedValue.durationSeconds = secs
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.mini)
                        .tint(cfg.wrappedValue.durationSeconds == secs ? .cyan : .secondary)
                    }
                }
            }
        }
    }

    private func showTemporaryFeedback(_ text: String) {
        feedbackMessage = text
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(2.5))
            if feedbackMessage == text {
                feedbackMessage = nil
            }
        }
    }
}
