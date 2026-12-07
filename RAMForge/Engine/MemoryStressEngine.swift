import Foundation
import Observation
import UIKit

enum EngineState: String, Sendable {
    case idle
    case running
    case paused
    case stopping

    var isActive: Bool {
        self == .running || self == .paused || self == .stopping
    }
}

@Observable
@MainActor
final class MemoryStressEngine {
    let monitor: SystemMonitor
    let settings: AppSettings
    let reportStore: ReportStore
    let pool = AllocationPool()
    let cpuBurner = CPUBurner()
    let gpuBurner = GPUBurner()
    let oomTracker = OOMTracker()

    var activeConfiguration: StressConfiguration = StressPreset.light.configuration
    private(set) var state: EngineState = .idle
    private(set) var liveStatusMessage: String = "Ready"
    private(set) var progressFraction: Double = 0.0
    private(set) var currentTargetMB: Double = 0.0
    private(set) var elapsedSeconds: Double = 0.0
    private(set) var liveEvents: [TimelineEvent] = []
    private(set) var latestReport: TestReport?
    var recoveredOOMReport: TestReport?
    var onRunCompleted: ((TestReport) -> Void)?

    private var stressTask: Task<Void, Never>?
    private var currentSessionId: UUID?
    private var sessionStartedAt: Date = Date()
    private var sessionSamples: [MetricSample] = []
    private var lastThermalLevel: Int = 0
    private var stopReason: String = "Completed"
    private var shouldStopRun: Bool = false

    // Mode-specific analytics collected during run
    private var leakBaselines: [Double] = []
    private var simulatedLeakPool: AllocationPool?
    private var fragResult: FragmentationAnalysis?
    private var oomEstimatedCeilingMB: Double?

    init(settings: AppSettings, reportStore: ReportStore) {
        self.settings = settings
        self.reportStore = reportStore
        self.monitor = SystemMonitor()

        self.monitor.configureProviders(
            targetMB: { [weak self] in self?.currentTargetMB ?? 0 },
            allocatedMB: { [weak self] in self?.pool.allocatedMB ?? 0 },
            benchmark: { [weak self] in self?.pool.latestBenchmark ?? (0, 0) },
            onSample: { [weak self] sample in
                self?.handleNewTelemetrySample(sample)
            }
        )

        self.monitor.onMemoryWarning = { [weak self] in
            self?.handleMemoryWarning()
        }
        self.monitor.onMemoryPressure = { [weak self] event in
            self?.handleMemoryPressure(event)
        }
        self.monitor.onThermalStateChange = { [weak self] thermal in
            self?.handleThermalChange(thermal)
        }

        if let recovered = oomTracker.recoverIfNeeded(reportStore: reportStore, settings: settings) {
            self.recoveredOOMReport = recovered
            self.latestReport = recovered
        }

        self.monitor.start(interval: settings.samplingInterval)
    }

    func updateSamplingInterval(_ interval: Double) {
        monitor.updateSamplingInterval(interval)
    }

    func loadPreset(_ preset: StressPreset) {
        activeConfiguration = preset.configuration
    }

    func start(with configuration: StressConfiguration? = nil) {
        guard state == .idle else { return }
        if let configuration {
            activeConfiguration = configuration
        }

        let cfg = activeConfiguration
        let sessionId = UUID()
        self.currentSessionId = sessionId
        self.sessionStartedAt = Date()
        self.sessionSamples.removeAll()
        self.liveEvents.removeAll()
        self.leakBaselines.removeAll()
        self.simulatedLeakPool = nil
        self.fragResult = nil
        self.oomEstimatedCeilingMB = nil
        self.stopReason = "Completed"
        self.shouldStopRun = false
        self.progressFraction = 0.0
        self.currentTargetMB = 0.0
        self.elapsedSeconds = 0.0
        self.lastThermalLevel = monitor.latestSample?.thermalLevel ?? 0

        pool.releaseAll()
        pool.resetCounters()
        monitor.resetSessionClock()
        state = .running

        if settings.keepScreenAwake {
            UIApplication.shared.isIdleTimerDisabled = true
        }

        let device = DeviceInspector.snapshot()
        oomTracker.startSession(
            sessionId: sessionId,
            title: cfg.name.isEmpty ? cfg.mode.rawValue : cfg.name,
            configuration: cfg,
            device: device
        )

        logEvent(
            category: .lifecycle,
            severity: .info,
            title: "Started \(cfg.mode.rawValue)",
            detail: "Target=\(cfg.targetMB)MB, Touch=\(cfg.touchStrategy.rawValue), Threads=\(cfg.threadCount)"
        )

        if cfg.enableCPUStress {
            cpuBurner.start(workers: cfg.threadCount, intensityPercent: cfg.cpuIntensityPercent)
            logEvent(category: .stress, severity: .info, title: "CPU Burners Active", detail: "\(cfg.threadCount) threads @ \(cfg.cpuIntensityPercent)%")
        }
        if cfg.enableGPUStress {
            if gpuBurner.isAvailable {
                gpuBurner.start(bufferMB: cfg.gpuBufferMB, intensityPercent: cfg.gpuIntensityPercent)
                logEvent(category: .stress, severity: .info, title: "Metal GPU Burner Active", detail: "\(cfg.gpuBufferMB)MB @ \(cfg.gpuIntensityPercent)%")
            } else {
                logEvent(category: .warning, severity: .warning, title: "Metal GPU Unavailable", detail: "Skipping GPU workload on this device.")
            }
        }

        stressTask = Task { [weak self] in
            guard let self else { return }
            await self.executeModeLoop(cfg: cfg, sessionId: sessionId)
            await self.finalizeSession(cfg: cfg, sessionId: sessionId, device: device)
        }
    }

    func pause() {
        guard state == .running else { return }
        state = .paused
        cpuBurner.stop()
        gpuBurner.stop()
        liveStatusMessage = "Paused"
        logEvent(category: .lifecycle, severity: .info, title: "Paused", detail: "Holding allocated memory at \(String(format: "%.1f", pool.allocatedMB)) MB")
    }

    func resume() {
        guard state == .paused else { return }
        state = .running
        if activeConfiguration.enableCPUStress {
            cpuBurner.start(workers: activeConfiguration.threadCount, intensityPercent: activeConfiguration.cpuIntensityPercent)
        }
        if activeConfiguration.enableGPUStress && gpuBurner.isAvailable {
            gpuBurner.start(bufferMB: activeConfiguration.gpuBufferMB, intensityPercent: activeConfiguration.gpuIntensityPercent)
        }
        liveStatusMessage = "Resumed"
        logEvent(category: .lifecycle, severity: .info, title: "Resumed", detail: "")
    }

    func stop(reason: String = "User Stopped") {
        guard state == .running || state == .paused else { return }
        stopReason = reason
        shouldStopRun = true
        state = .stopping
        liveStatusMessage = "Stopping (\(reason))..."
        stressTask?.cancel()
    }

    func emergencyReleaseAll() {
        stopReason = "Emergency Release"
        shouldStopRun = true
        cpuBurner.stop()
        gpuBurner.stop()
        simulatedLeakPool?.releaseAll()
        simulatedLeakPool = nil
        pool.releaseAll()
        currentTargetMB = 0
        if state == .running || state == .paused {
            state = .stopping
            stressTask?.cancel()
        }
        logEvent(category: .lifecycle, severity: .warning, title: "Emergency Release Triggered", detail: "Freed all allocated memory immediately.")
    }

    // MARK: - Mode Runners

    private func executeModeLoop(cfg: StressConfiguration, sessionId: UUID) async {
        switch cfg.mode {
        case .fixed:
            await runFixedMode(cfg: cfg)
        case .stepRamp:
            await runStepRampMode(cfg: cfg)
        case .pulse:
            await runPulseMode(cfg: cfg)
        case .endurance:
            await runEnduranceMode(cfg: cfg)
        case .leakDetection:
            await runLeakDetectionMode(cfg: cfg)
        case .fragmentation:
            await runFragmentationMode(cfg: cfg)
        case .lowMemoryBehavior:
            await runLowMemoryMode(cfg: cfg)
        case .oomBoundary:
            await runOOMBoundaryMode(cfg: cfg, sessionId: sessionId)
        case .customScript:
            await runCustomScriptMode(cfg: cfg)
        }
    }

    private func runFixedMode(cfg: StressConfiguration) async {
        currentTargetMB = Double(cfg.targetMB)
        liveStatusMessage = "Allocating \(cfg.targetMB) MB..."
        await allocateToTargetMB(cfg.targetMB, cfg: cfg)

        let totalSecs = max(1, cfg.durationSeconds)
        liveStatusMessage = "Holding \(cfg.targetMB) MB (\(cfg.accessPattern.rawValue))..."
        await sustainWithPattern(durationSeconds: Double(totalSecs), cfg: cfg, progressBase: 0.1, progressSpan: 0.9)
    }

    private func runStepRampMode(cfg: StressConfiguration) async {
        let target = max(1, cfg.targetMB)
        let step = max(1, cfg.stepIncrementMB)
        let interval = max(0.2, cfg.stepIntervalSeconds)
        var currentGoal = 0

        while currentGoal < target && !shouldStopRun && !Task.isCancelled {
            await waitWhilePaused()
            if shouldStopRun || Task.isCancelled { break }

            currentGoal = min(target, currentGoal + step)
            currentTargetMB = Double(currentGoal)
            liveStatusMessage = "Stepping to \(currentGoal) / \(target) MB..."

            await allocateToTargetMB(currentGoal, cfg: cfg)
            progressFraction = min(0.85, Double(currentGoal) / Double(target) * 0.85)
            await sleepCheckingPause(seconds: interval, cfg: cfg)
        }

        if !shouldStopRun && !Task.isCancelled {
            let holdRemain = max(3.0, Double(cfg.durationSeconds) * 0.25)
            liveStatusMessage = "Holding peak \(currentGoal) MB..."
            await sustainWithPattern(durationSeconds: holdRemain, cfg: cfg, progressBase: 0.85, progressSpan: 0.15)
        }
    }

    private func runPulseMode(cfg: StressConfiguration) async {
        let cycles = max(1, cfg.pulseCycles)
        let baseMB = max(0, cfg.pulseBaselineMB)
        let peakMB = max(baseMB + 16, cfg.pulsePeakMB)

        currentTargetMB = Double(baseMB)
        if baseMB > 0 {
            await allocateToTargetMB(baseMB, cfg: cfg)
        }

        for cycle in 1...cycles {
            if shouldStopRun || Task.isCancelled { break }
            await waitWhilePaused()

            // Spike up
            currentTargetMB = Double(peakMB)
            liveStatusMessage = "Pulse \(cycle)/\(cycles): Spike -> \(peakMB) MB"
            logEvent(category: .stress, severity: .info, title: "Pulse Peak \(cycle)/\(cycles)", detail: "Allocating to \(peakMB) MB")
            await allocateToTargetMB(peakMB, cfg: cfg)
            await sustainWithPattern(durationSeconds: cfg.pulseHighSeconds, cfg: cfg, progressBase: Double(cycle - 1) / Double(cycles), progressSpan: 0.5 / Double(cycles))

            if shouldStopRun || Task.isCancelled { break }

            // Drop down
            currentTargetMB = Double(baseMB)
            liveStatusMessage = "Pulse \(cycle)/\(cycles): Release -> \(baseMB) MB"
            await releaseDownToMB(baseMB)
            await sleepCheckingPause(seconds: cfg.pulseLowSeconds, cfg: cfg)
            progressFraction = Double(cycle) / Double(cycles)
        }
    }

    private func runEnduranceMode(cfg: StressConfiguration) async {
        currentTargetMB = Double(cfg.targetMB)
        liveStatusMessage = "Endurance: Allocating \(cfg.targetMB) MB..."
        await allocateToTargetMB(cfg.targetMB, cfg: cfg)

        let total = max(5.0, Double(cfg.durationSeconds))
        let retouchEvery = max(2.0, cfg.enduranceRetouchIntervalSeconds)
        var elapsedHold: Double = 0
        var lastRetouch: Double = 0

        while elapsedHold < total && !shouldStopRun && !Task.isCancelled {
            await waitWhilePaused()
            if shouldStopRun || Task.isCancelled { break }

            let slice = min(1.0, total - elapsedHold)
            if cfg.accessPattern != .idleHold {
                await runBackgroundBenchmark(pattern: cfg.accessPattern, threads: cfg.threadCount)
            }

            if elapsedHold - lastRetouch >= retouchEvery && cfg.touchStrategy != .none {
                lastRetouch = elapsedHold
                let touchPolicy = cfg.touchStrategy
                let poolRef = pool
                await Task.detached(priority: .userInitiated) {
                    poolRef.retouchAll(policy: touchPolicy)
                }.value
            }

            try? await Task.sleep(for: .seconds(slice))
            elapsedHold += slice
            progressFraction = min(1.0, elapsedHold / total)
            liveStatusMessage = String(format: "Endurance %.0f%% (%d / %d s)", progressFraction * 100.0, Int(elapsedHold), Int(total))
        }
    }

    private func runLeakDetectionMode(cfg: StressConfiguration) async {
        let cycles = max(3, cfg.leakCycles)
        let chunkMB = max(8, cfg.leakChunkMB)
        let settleSecs = max(0.3, cfg.leakSettleSeconds)
        var baselines: [Double] = []

        if cfg.leakSimulateDemo {
            simulatedLeakPool = AllocationPool()
            logEvent(category: .stress, severity: .info, title: "Demo Leak Simulation Active", detail: "Retaining 2 MB per cycle to demonstrate regression detection.")
        }

        // Initial baseline before cycle 1
        try? await Task.sleep(for: .seconds(0.4))
        monitor.sampleNow()
        baselines.append(monitor.latestSample?.footprintMB ?? 0)

        for cycle in 1...cycles {
            if shouldStopRun || Task.isCancelled { break }
            await waitWhilePaused()

            currentTargetMB = Double(chunkMB)
            liveStatusMessage = "Leak Probe \(cycle)/\(cycles): Allocate \(chunkMB) MB"
            await allocateToTargetMB(chunkMB, cfg: cfg)
            try? await Task.sleep(for: .seconds(0.35))

            if cfg.leakSimulateDemo, let leakPool = simulatedLeakPool {
                await Task.detached(priority: .userInitiated) {
                    _ = leakPool.allocateSingleContiguous(
                        sizeBytes: 2 * 1024 * 1024,
                        allocator: .malloc,
                        touchStrategy: .writePerPage
                    )
                }.value
            }

            currentTargetMB = 0
            liveStatusMessage = "Leak Probe \(cycle)/\(cycles): Free & Settle..."
            let poolRef = pool
            await Task.detached(priority: .userInitiated) {
                poolRef.releaseAll()
            }.value

            try? await Task.sleep(for: .seconds(settleSecs))
            monitor.sampleNow()
            let postFootprint = monitor.latestSample?.footprintMB ?? 0
            baselines.append(postFootprint)
            progressFraction = Double(cycle) / Double(cycles)
        }

        self.leakBaselines = baselines
        let analysis = LeakAnalyzer.analyze(baselinesMB: baselines)
        logEvent(
            category: .stress,
            severity: analysis.verdict == .suspectedLeak ? .warning : .success,
            title: "Leak Analysis: \(analysis.verdict.rawValue)",
            detail: String(format: "Slope=%.3f MB/cycle, R²=%.3f, Net=%.2f MB", analysis.slopeMBPerCycle, analysis.rSquared, analysis.netDeltaMB)
        )
    }

    private func runFragmentationMode(cfg: StressConfiguration) async {
        let rounds = max(2, cfg.fragRounds)
        let arenaMB = max(64, cfg.targetMB)
        let baseProbeMB = max(8, cfg.fragProbeMB)
        var maxSucceededProbe = 0

        for round in 1...rounds {
            if shouldStopRun || Task.isCancelled { break }
            await waitWhilePaused()

            currentTargetMB = Double(arenaMB)
            liveStatusMessage = "Fragmentation \(round)/\(rounds): Mixed Alloc \(arenaMB) MB"
            var mixedCfg = cfg
            mixedCfg.blockSizeStrategy = .mixed
            await allocateToTargetMB(arenaMB, cfg: mixedCfg)

            // Punch checkerboard holes by freeing odd-indexed chunks
            let poolRef = pool
            let freedBytes = await Task.detached(priority: .userInitiated) {
                poolRef.releaseOddIndexed()
            }.value
            let freedMB = Double(freedBytes) / (1024.0 * 1024.0)
            currentTargetMB = pool.allocatedMB
            liveStatusMessage = String(format: "Frag %d/%d: Punched %.0f MB holes, Probing contiguous...", round, rounds, freedMB)

            // Attempt contiguous probe blocks stepping upward
            for mult in [1, 2, 4] {
                let probeMB = baseProbeMB * mult
                let ok = await Task.detached(priority: .userInitiated) {
                    poolRef.allocateSingleContiguous(
                        sizeBytes: probeMB * 1024 * 1024,
                        allocator: cfg.allocator,
                        touchStrategy: cfg.touchStrategy
                    )
                }.value
                if ok {
                    maxSucceededProbe = max(maxSucceededProbe, probeMB)
                }
            }

            await Task.detached(priority: .userInitiated) {
                poolRef.releaseAll()
            }.value
            currentTargetMB = 0
            try? await Task.sleep(for: .seconds(0.3))
            progressFraction = Double(round) / Double(rounds)
        }

        let stats = pool.stats
        let rate = stats.attempts > 0 ? (Double(stats.failures) / Double(stats.attempts)) * 100.0 : 0.0
        self.fragResult = FragmentationAnalysis(
            rounds: rounds,
            totalAttempts: stats.attempts,
            failedAttempts: stats.failures,
            failureRatePercent: rate,
            maxContiguousProbeMB: maxSucceededProbe
        )
        logEvent(
            category: .stress,
            severity: stats.failures > 0 ? .warning : .success,
            title: "Fragmentation Complete",
            detail: String(format: "Failures=%d/%d (%.2f%%), Max Contiguous=%d MB", stats.failures, stats.attempts, rate, maxSucceededProbe)
        )
    }

    private func runLowMemoryMode(cfg: StressConfiguration) async {
        let maxProbe = max(512, cfg.targetMB)
        let step = max(32, cfg.stepIncrementMB)
        let interval = max(0.5, cfg.stepIntervalSeconds)
        var goal = 0

        while goal < maxProbe && !shouldStopRun && !Task.isCancelled {
            await waitWhilePaused()
            if shouldStopRun || Task.isCancelled { break }

            goal += step
            currentTargetMB = Double(goal)
            liveStatusMessage = "Low-Mem Probe: \(goal) MB (Warnings: \(monitor.memoryWarningCount))"
            await allocateToTargetMB(goal, cfg: cfg)
            progressFraction = min(0.9, Double(goal) / Double(maxProbe) * 0.9)
            await sleepCheckingPause(seconds: interval, cfg: cfg)
        }

        // Observe release recovery
        liveStatusMessage = "Releasing memory & measuring recovery..."
        currentTargetMB = 0
        let poolRef = pool
        await Task.detached(priority: .userInitiated) {
            poolRef.releaseAll()
        }.value
        try? await Task.sleep(for: .seconds(3.0))
        progressFraction = 1.0
    }

    private func runOOMBoundaryMode(cfg: StressConfiguration, sessionId: UUID) async {
        let step = max(16, min(64, cfg.stepIncrementMB))
        let interval = max(0.3, cfg.stepIntervalSeconds)
        let capMB = DeviceInspector.isSimulator ? min(cfg.targetMB, 4096) : max(cfg.targetMB, 16384)
        var goal = 0

        logEvent(
            category: .oom,
            severity: cfg.oomSafeMode ? .info : .critical,
            title: cfg.oomSafeMode ? "OOM Safe Boundary Probe Started" : "UNSAFE True OOM Probe Started",
            detail: "Step=+\(step)MB, SafeMode=\(cfg.oomSafeMode), MinHeadroom=\(cfg.safetyMinHeadroomMB)MB"
        )

        while goal < capMB && !shouldStopRun && !Task.isCancelled {
            await waitWhilePaused()
            if shouldStopRun || Task.isCancelled { break }

            goal += step
            currentTargetMB = Double(goal)
            liveStatusMessage = "OOM Probe: \(goal) MB (Headroom: \(String(format: "%.0f", monitor.latestSample?.procAvailableMB ?? 0)) MB)"

            let added = await allocateToTargetMB(goal, cfg: cfg)
            monitor.sampleNow()

            // Persist atomic OOM checkpoint after every step
            oomTracker.updateCheckpoint(
                sessionId: sessionId,
                targetMB: currentTargetMB,
                allocatedMB: pool.allocatedMB,
                latestSample: monitor.latestSample,
                peakFootprintMB: sessionSamples.map(\.footprintMB).max() ?? (monitor.latestSample?.footprintMB ?? 0),
                peakAllocatedMB: sessionSamples.map(\.allocatedMB).max() ?? pool.allocatedMB,
                peakRSSMB: sessionSamples.map(\.rssMB).max() ?? (monitor.latestSample?.rssMB ?? 0),
                minSysAvailableMB: sessionSamples.map(\.sysAvailableMB).min() ?? (monitor.latestSample?.sysAvailableMB ?? 0),
                memoryWarningCount: monitor.memoryWarningCount,
                criticalPressureCount: monitor.criticalPressureCount,
                samples: sessionSamples,
                events: liveEvents
            )

            if added == 0 && pool.stats.failures > 0 {
                stopReason = "Allocation Failed Near Ceiling"
                break
            }

            if cfg.oomSafeMode, let sample = monitor.latestSample, sample.procAvailableMB > 0 {
                let headroom = sample.procAvailableMB
                if headroom <= Double(cfg.safetyMinHeadroomMB) {
                    oomEstimatedCeilingMB = sample.footprintMB + headroom
                    stopReason = "OOM Safe Guard (\(Int(headroom)) MB Headroom Remaining)"
                    logEvent(
                        category: .oom,
                        severity: .warning,
                        title: "Safe OOM Guard Triggered",
                        detail: String(format: "Stopped safely at %.1f MB footprint; Est. Ceiling ≈ %.1f MB", sample.footprintMB, oomEstimatedCeilingMB ?? sample.footprintMB)
                    )
                    break
                }
            }

            progressFraction = min(0.95, Double(goal) / Double(max(1, capMB)))
            try? await Task.sleep(for: .seconds(interval))
        }

        if oomEstimatedCeilingMB == nil, let sample = monitor.latestSample {
            oomEstimatedCeilingMB = sample.procAvailableMB > 0
                ? (sample.footprintMB + sample.procAvailableMB)
                : sample.footprintMB
        }
    }

    private func runCustomScriptMode(cfg: StressConfiguration) async {
        let parsed = CustomScriptParser.parse(cfg.customScriptText)
        guard parsed.isValid else {
            stopReason = "Script Parse Error"
            let msg = parsed.errors.first?.message ?? "Invalid script"
            logEvent(category: .error, severity: .critical, title: "Script Error", detail: msg)
            return
        }

        let totalEst = max(1.0, parsed.estimatedDurationSeconds)
        var elapsedScript: Double = 0
        var activeTouch = cfg.touchStrategy
        var activePattern = cfg.accessPattern

        for (index, stage) in parsed.stages.enumerated() {
            if shouldStopRun || Task.isCancelled { break }
            await waitWhilePaused()

            switch stage {
            case let .alloc(mb, touch, pattern):
                if let touch { activeTouch = touch }
                if let pattern { activePattern = pattern }
                var stageCfg = cfg
                stageCfg.touchStrategy = activeTouch
                stageCfg.accessPattern = activePattern
                let nextGoal = Int(pool.allocatedMB.rounded()) + mb
                currentTargetMB = Double(nextGoal)
                liveStatusMessage = "Script [\(index + 1)/\(parsed.stages.count)]: ALLOC +\(mb) MB"
                logEvent(category: .stress, severity: .info, title: "Script ALLOC +\(mb) MB", detail: "Total target \(nextGoal) MB")
                await allocateToTargetMB(nextGoal, cfg: stageCfg)

            case let .hold(seconds):
                var stageCfg = cfg
                stageCfg.accessPattern = activePattern
                liveStatusMessage = "Script [\(index + 1)/\(parsed.stages.count)]: HOLD \(Int(seconds))s"
                await sustainWithPattern(durationSeconds: seconds, cfg: stageCfg, progressBase: elapsedScript / totalEst, progressSpan: seconds / totalEst)
                elapsedScript += seconds

            case let .ramp(stepMB, everySeconds, toMB):
                var stageCfg = cfg
                stageCfg.touchStrategy = activeTouch
                stageCfg.accessPattern = activePattern
                var currentGoal = Int(pool.allocatedMB.rounded())
                while currentGoal < toMB && !shouldStopRun && !Task.isCancelled {
                    currentGoal = min(toMB, currentGoal + stepMB)
                    currentTargetMB = Double(currentGoal)
                    liveStatusMessage = "Script RAMP -> \(currentGoal)/\(toMB) MB"
                    await allocateToTargetMB(currentGoal, cfg: stageCfg)
                    try? await Task.sleep(for: .seconds(everySeconds))
                    elapsedScript += everySeconds
                    progressFraction = min(1.0, elapsedScript / totalEst)
                }

            case let .pulse(peakMB, highSeconds, lowSeconds, cycles):
                var stageCfg = cfg
                stageCfg.touchStrategy = activeTouch
                stageCfg.accessPattern = activePattern
                let baselineMB = Int(pool.allocatedMB.rounded())
                for c in 1...cycles {
                    if shouldStopRun || Task.isCancelled { break }
                    currentTargetMB = Double(peakMB)
                    liveStatusMessage = "Script PULSE \(c)/\(cycles): \(peakMB) MB"
                    await allocateToTargetMB(peakMB, cfg: stageCfg)
                    await sustainWithPattern(durationSeconds: highSeconds, cfg: stageCfg, progressBase: elapsedScript / totalEst, progressSpan: highSeconds / totalEst)
                    elapsedScript += highSeconds

                    currentTargetMB = Double(baselineMB)
                    await releaseDownToMB(baselineMB)
                    try? await Task.sleep(for: .seconds(lowSeconds))
                    elapsedScript += lowSeconds
                }

            case let .compute(cpuPercent, gpuPercent):
                if cpuPercent > 0 {
                    cpuBurner.start(workers: cfg.threadCount, intensityPercent: cpuPercent)
                } else {
                    cpuBurner.stop()
                }
                if gpuPercent > 0 && gpuBurner.isAvailable {
                    gpuBurner.start(bufferMB: cfg.gpuBufferMB, intensityPercent: gpuPercent)
                } else {
                    gpuBurner.stop()
                }
                logEvent(category: .stress, severity: .info, title: "Script Compute Update", detail: "CPU=\(cpuPercent)%, GPU=\(gpuPercent)%")

            case let .free(mb):
                if let mb {
                    let nextGoal = max(0, Int(pool.allocatedMB.rounded()) - mb)
                    currentTargetMB = Double(nextGoal)
                    liveStatusMessage = "Script FREE \(mb) MB"
                    await releaseDownToMB(nextGoal)
                } else {
                    currentTargetMB = 0
                    liveStatusMessage = "Script FREE ALL"
                    let poolRef = pool
                    await Task.detached(priority: .userInitiated) {
                        poolRef.releaseAll()
                    }.value
                }
            }

            progressFraction = min(1.0, elapsedScript / totalEst)
        }
    }

    // MARK: - Helpers

    @discardableResult
    private func allocateToTargetMB(_ targetMB: Int, cfg: StressConfiguration) async -> UInt64 {
        let targetBytes = UInt64(max(0, targetMB)) * 1024 * 1024
        let currentBytes = pool.allocatedBytes
        guard targetBytes > currentBytes else { return 0 }

        let toAdd = targetBytes - currentBytes
        let poolRef = pool
        let batch = await Task.detached(priority: .userInitiated) {
            poolRef.allocate(
                bytesToAdd: toAdd,
                blockStrategy: cfg.blockSizeStrategy,
                customBlockSizeKB: cfg.customBlockSizeKB,
                allocator: cfg.allocator,
                touchStrategy: cfg.touchStrategy,
                threadCount: cfg.threadCount
            )
        }.value

        if batch.failures > 0 {
            logEvent(
                category: .error,
                severity: .warning,
                title: "Allocation Failure",
                detail: "Failed \(batch.failures)/\(batch.attempts) chunks while allocating \(targetMB) MB."
            )
        }
        return batch.bytesAdded
    }

    private func releaseDownToMB(_ targetMB: Int) async {
        let targetBytes = UInt64(max(0, targetMB)) * 1024 * 1024
        let currentBytes = pool.allocatedBytes
        guard currentBytes > targetBytes else { return }
        let toFree = currentBytes - targetBytes
        let poolRef = pool
        await Task.detached(priority: .userInitiated) {
            poolRef.release(bytes: toFree)
        }.value
    }

    private func sustainWithPattern(durationSeconds: Double, cfg: StressConfiguration, progressBase: Double, progressSpan: Double) async {
        let total = max(0.2, durationSeconds)
        var elapsed = 0.0
        while elapsed < total && !shouldStopRun && !Task.isCancelled {
            await waitWhilePaused()
            if shouldStopRun || Task.isCancelled { break }

            let step = min(0.5, total - elapsed)
            if cfg.accessPattern != .idleHold {
                await runBackgroundBenchmark(pattern: cfg.accessPattern, threads: cfg.threadCount)
            }
            try? await Task.sleep(for: .seconds(step))
            elapsed += step
            progressFraction = min(1.0, progressBase + (elapsed / total) * progressSpan)
        }
    }

    private func sleepCheckingPause(seconds: Double, cfg: StressConfiguration) async {
        var remaining = max(0.0, seconds)
        while remaining > 0 && !shouldStopRun && !Task.isCancelled {
            await waitWhilePaused()
            if shouldStopRun || Task.isCancelled { break }
            let slice = min(0.25, remaining)
            if cfg.accessPattern != .idleHold {
                await runBackgroundBenchmark(pattern: cfg.accessPattern, threads: cfg.threadCount)
            }
            try? await Task.sleep(for: .seconds(slice))
            remaining -= slice
        }
    }

    private func waitWhilePaused() async {
        while state == .paused && !shouldStopRun && !Task.isCancelled {
            try? await Task.sleep(for: .seconds(0.2))
        }
    }

    private func runBackgroundBenchmark(pattern: AccessPattern, threads: Int) async {
        let poolRef = pool
        _ = await Task.detached(priority: .userInitiated) {
            poolRef.runAccessBenchmark(pattern: pattern, threadCount: threads)
        }.value
    }

    // MARK: - Telemetry & Safety Hooks

    private func handleNewTelemetrySample(_ sample: MetricSample) {
        guard state == .running || state == .paused else { return }
        sessionSamples.append(sample)
        elapsedSeconds = Date().timeIntervalSince(sessionStartedAt)

        if sample.thermalLevel > lastThermalLevel && sample.thermalLevel >= 2 {
            let label = sample.thermalLevel == 3 ? "Critical" : "Serious"
            logEvent(
                category: .thermal,
                severity: sample.thermalLevel == 3 ? .critical : .warning,
                title: "Thermal State -> \(label)",
                detail: String(format: "Footprint %.1f MB, CPU %.1f%%", sample.footprintMB, sample.appCPUPercent)
            )
        }
        lastThermalLevel = sample.thermalLevel

        // Safety checks
        let cfg = activeConfiguration
        if cfg.safetyStopOnThermalCritical && sample.thermalLevel >= 3 {
            stop(reason: "Safety Stop: Thermal Critical")
            return
        }

        // Only check procAvailableMB safety floor when running on real hardware (> 0)
        // and not in OOM mode (OOM mode handles its own headroom check with ceiling calc)
        if cfg.mode != .oomBoundary && cfg.safetyMinHeadroomMB > 0 && sample.procAvailableMB > 0 {
            if sample.procAvailableMB <= Double(cfg.safetyMinHeadroomMB) {
                stop(reason: "Safety Stop: Low Jetsam Headroom (\(Int(sample.procAvailableMB)) MB)")
                return
            }
        }
    }

    private func handleMemoryWarning() {
        logEvent(
            category: .warning,
            severity: .warning,
            title: "didReceiveMemoryWarning",
            detail: String(format: "Footprint=%.1f MB, Headroom=%.1f MB", monitor.latestSample?.footprintMB ?? 0, monitor.latestSample?.procAvailableMB ?? 0)
        )
        if (state == .running || state == .paused) && activeConfiguration.safetyStopOnMemoryWarning && activeConfiguration.mode != .oomBoundary {
            stop(reason: "Safety Stop: Low-Memory Warning")
        }
    }

    private func handleMemoryPressure(_ event: DispatchSource.MemoryPressureEvent) {
        if event.contains(.critical) {
            logEvent(
                category: .pressure,
                severity: .critical,
                title: "Kernel Memory Pressure: CRITICAL",
                detail: String(format: "Sys Available=%.1f MB", monitor.latestSample?.sysAvailableMB ?? 0)
            )
            if (state == .running || state == .paused) && activeConfiguration.safetyStopOnCriticalPressure {
                if activeConfiguration.mode != .oomBoundary || activeConfiguration.oomSafeMode {
                    stop(reason: "Safety Stop: Critical Memory Pressure")
                }
            }
        } else if event.contains(.warning) {
            logEvent(
                category: .pressure,
                severity: .warning,
                title: "Kernel Memory Pressure: WARNING",
                detail: String(format: "Sys Available=%.1f MB", monitor.latestSample?.sysAvailableMB ?? 0)
            )
        }
    }

    private func handleThermalChange(_ thermal: ProcessInfo.ThermalState) {
        if thermal == .critical {
            logEvent(category: .thermal, severity: .critical, title: "Thermal Critical Notification", detail: "")
            if (state == .running || state == .paused) && activeConfiguration.safetyStopOnThermalCritical {
                stop(reason: "Safety Stop: Thermal Critical")
            }
        }
    }

    private func finalizeSession(cfg: StressConfiguration, sessionId: UUID, device: DeviceSnapshot) async {
        cpuBurner.stop()
        gpuBurner.stop()
        simulatedLeakPool?.releaseAll()
        simulatedLeakPool = nil

        let poolRef = pool
        await Task.detached(priority: .userInitiated) {
            poolRef.releaseAll()
        }.value

        currentTargetMB = 0
        UIApplication.shared.isIdleTimerDisabled = false

        let endedAt = Date()
        let duration = max(0.1, endedAt.timeIntervalSince(sessionStartedAt))

        if sessionSamples.isEmpty, let latest = monitor.latestSample {
            sessionSamples.append(latest)
        }

        logEvent(
            category: .lifecycle,
            severity: .success,
            title: "Session Finished (\(stopReason))",
            detail: String(format: "Duration %.1fs, Samples=%d", duration, sessionSamples.count)
        )

        let report = buildReport(
            id: sessionId,
            cfg: cfg,
            device: device,
            startedAt: sessionStartedAt,
            endedAt: endedAt,
            duration: duration
        )

        reportStore.save(report)
        latestReport = report
        oomTracker.markEndedNormally(sessionId: sessionId)

        progressFraction = 1.0
        state = .idle
        liveStatusMessage = "Ready (\(stopReason))"
        onRunCompleted?(report)
    }

    private func buildReport(
        id: UUID,
        cfg: StressConfiguration,
        device: DeviceSnapshot,
        startedAt: Date,
        endedAt: Date,
        duration: Double
    ) -> TestReport {
        let samples = sessionSamples
        let count = Double(max(1, samples.count))

        let peakAlloc = samples.map(\.allocatedMB).max() ?? 0
        let peakFootprint = samples.map(\.footprintMB).max() ?? 0
        let avgFootprint = samples.map(\.footprintMB).reduce(0, +) / count
        let peakRSS = samples.map(\.rssMB).max() ?? 0
        let peakVSZ = samples.map(\.vszMB).max() ?? 0
        let peakComp = samples.map(\.appCompressedMB).max() ?? 0
        let minSysAvail = samples.map(\.sysAvailableMB).min() ?? 0
        let minProcAvail = samples.map(\.procAvailableMB).min() ?? 0
        let peakSwap = samples.map(\.swapUsedMB).max() ?? 0
        let totalPageouts = samples.reduce(0) { $0 + $1.pageoutsDelta }
        let avgCPU = samples.map(\.appCPUPercent).reduce(0, +) / count
        let peakCPU = samples.map(\.appCPUPercent).max() ?? 0
        let avgFPS = samples.map(\.fps).reduce(0, +) / count
        let minFPS = samples.map(\.fps).min() ?? 60.0
        let dropped = samples.reduce(0) { $0 + $1.droppedFramesDelta }
        let janks = samples.reduce(0) { $0 + $1.jankCountDelta }
        let bwSamples = samples.filter { $0.bandwidthMBps > 0 }
        let peakBW = bwSamples.map(\.bandwidthMBps).max() ?? 0
        let avgBW = bwSamples.isEmpty ? 0 : bwSamples.map(\.bandwidthMBps).reduce(0, +) / Double(bwSamples.count)
        let latSamples = samples.filter { $0.latencyNs > 0 }
        let avgLat = latSamples.isEmpty ? 0 : latSamples.map(\.latencyNs).reduce(0, +) / Double(latSamples.count)
        let peakThermal = samples.map(\.thermalLevel).max() ?? 0
        let startBat = samples.first?.batteryPercent ?? -1
        let endBat = samples.last?.batteryPercent ?? -1
        let poolStats = pool.stats

        let summary = ReportSummary(
            peakAllocatedMB: peakAlloc,
            peakFootprintMB: peakFootprint,
            averageFootprintMB: avgFootprint,
            peakRSSMB: peakRSS,
            peakVSZMB: peakVSZ,
            peakCompressedMB: peakComp,
            minSystemAvailableMB: minSysAvail,
            minProcAvailableMB: minProcAvail,
            peakSwapUsedMB: peakSwap,
            totalPageouts: totalPageouts,
            averageAppCPUPercent: avgCPU,
            peakAppCPUPercent: peakCPU,
            averageFPS: avgFPS,
            minFPS: minFPS,
            totalDroppedFrames: dropped,
            totalJankCount: janks,
            peakBandwidthMBps: peakBW,
            averageBandwidthMBps: avgBW,
            averageLatencyNs: avgLat,
            peakThermalLevel: peakThermal,
            startBatteryPercent: startBat,
            endBatteryPercent: endBat,
            memoryWarningCount: monitor.memoryWarningCount,
            criticalPressureCount: monitor.criticalPressureCount,
            allocationAttempts: poolStats.attempts,
            allocationFailures: poolStats.failures,
            terminatedByOOM: false,
            stopReason: stopReason
        )

        let leakAnalysis: LeakAnalysis? = (cfg.mode == .leakDetection && leakBaselines.count >= 2)
            ? LeakAnalyzer.analyze(baselinesMB: leakBaselines)
            : nil

        let oomAnalysis: OOMAnalysis? = (cfg.mode == .oomBoundary)
            ? OOMAnalysis(
                safeModeUsed: cfg.oomSafeMode,
                estimatedCeilingMB: oomEstimatedCeilingMB ?? peakFootprint,
                confirmedCrashFootprintMB: nil,
                memoryWarningsReceived: monitor.memoryWarningCount
            )
            : nil

        let title = cfg.name.isEmpty ? cfg.mode.rawValue : cfg.name
        return TestReport(
            id: id,
            title: title,
            startedAt: startedAt,
            endedAt: endedAt,
            durationSeconds: duration,
            configuration: cfg,
            device: device,
            summary: summary,
            leakAnalysis: leakAnalysis,
            fragmentationAnalysis: fragResult,
            oomAnalysis: oomAnalysis,
            samples: samples,
            events: liveEvents
        )
    }

    func logEvent(category: EventCategory, severity: EventSeverity, title: String, detail: String) {
        let elapsed = state.isActive ? Date().timeIntervalSince(sessionStartedAt) : 0
        let ev = TimelineEvent(
            elapsedSeconds: elapsed,
            category: category,
            severity: severity,
            title: title,
            detail: detail
        )
        liveEvents.insert(ev, at: 0)
    }
}
