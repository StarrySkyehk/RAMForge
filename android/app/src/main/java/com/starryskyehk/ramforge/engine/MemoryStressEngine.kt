package com.starryskyehk.ramforge.engine

import android.content.Context
import com.starryskyehk.ramforge.models.AccessPattern
import com.starryskyehk.ramforge.models.AllocatorKind
import com.starryskyehk.ramforge.models.AppSettings
import com.starryskyehk.ramforge.models.BlockSizeStrategy
import com.starryskyehk.ramforge.models.CustomScriptParser
import com.starryskyehk.ramforge.models.DeviceSnapshot
import com.starryskyehk.ramforge.models.EventCategory
import com.starryskyehk.ramforge.models.EventSeverity
import com.starryskyehk.ramforge.models.FragmentationAnalysis
import com.starryskyehk.ramforge.models.MetricSample
import com.starryskyehk.ramforge.models.OOMAnalysis
import com.starryskyehk.ramforge.models.ReportSummary
import com.starryskyehk.ramforge.models.ScriptStage
import com.starryskyehk.ramforge.models.StressConfiguration
import com.starryskyehk.ramforge.models.StressMode
import com.starryskyehk.ramforge.models.StressPreset
import com.starryskyehk.ramforge.models.TestReport
import com.starryskyehk.ramforge.models.TimelineEvent
import com.starryskyehk.ramforge.monitoring.DeviceInspector
import com.starryskyehk.ramforge.monitoring.OOMTracker
import com.starryskyehk.ramforge.monitoring.SystemMonitor
import com.starryskyehk.ramforge.reporting.ReportStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class EngineState {
    IDLE,
    RUNNING,
    PAUSED,
    STOPPING;

    val isActive: Boolean get() = this == RUNNING || this == PAUSED || this == STOPPING
}

class MemoryStressEngine(
    private val context: Context,
    val settings: AppSettings,
    val reportStore: ReportStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val monitor = SystemMonitor(context)
    val pool = AllocationPool()
    val cpuBurner = CPUBurner()
    val gpuBurner = GPUBurner()
    val oomTracker = OOMTracker(context)

    private val _activeConfiguration = MutableStateFlow(StressPreset.light.configuration)
    val activeConfiguration: StateFlow<StressConfiguration> = _activeConfiguration.asStateFlow()

    private val _state = MutableStateFlow(EngineState.IDLE)
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _liveStatusMessage = MutableStateFlow("Ready")
    val liveStatusMessage: StateFlow<String> = _liveStatusMessage.asStateFlow()

    private val _progressFraction = MutableStateFlow(0.0)
    val progressFraction: StateFlow<Double> = _progressFraction.asStateFlow()

    private val _currentTargetMB = MutableStateFlow(0.0)
    val currentTargetMB: StateFlow<Double> = _currentTargetMB.asStateFlow()

    private val _liveEvents = MutableStateFlow<List<TimelineEvent>>(emptyList())
    val liveEvents: StateFlow<List<TimelineEvent>> = _liveEvents.asStateFlow()

    private val _recoveredOOMReport = MutableStateFlow<TestReport?>(null)
    val recoveredOOMReport: StateFlow<TestReport?> = _recoveredOOMReport.asStateFlow()

    var onRunCompleted: ((TestReport) -> Unit)? = null

    private var stressJob: Job? = null
    private var currentSessionId: String? = null
    private var sessionStartedMs: Long = 0L
    private var sessionStartedIso: String = ""
    private val sessionSamples = CopyOnWriteArrayList<MetricSample>()
    private var lastThermalLevel: Int = 0

    @Volatile
    private var stopReason: String = "Completed"

    @Volatile
    private var shouldStopRun: Boolean = false

    private var leakBaselines: List<Double> = emptyList()
    private var simulatedLeakPool: AllocationPool? = null
    private var fragResult: FragmentationAnalysis? = null
    private var oomEstimatedCeilingMB: Double? = null

    init {
        monitor.configureProviders(
            targetMB = { _currentTargetMB.value },
            allocatedMB = { pool.allocatedMB },
            benchmark = { pool.latestBenchmark },
            onSample = { sample -> handleNewSample(sample) }
        )
        monitor.onMemoryWarning = { handleMemoryWarning() }
        monitor.onCriticalPressure = { handleCriticalPressure() }
        monitor.onThermalCritical = { handleThermalCritical() }

        val recovered = oomTracker.recoverIfNeeded(reportStore, settings)
        if (recovered != null) {
            _recoveredOOMReport.value = recovered
        }
        monitor.start(settings.samplingInterval.value)
    }

    fun updateConfiguration(cfg: StressConfiguration) {
        _activeConfiguration.value = cfg
    }

    fun loadPreset(preset: StressPreset) {
        _activeConfiguration.value = preset.configuration
    }

    fun dismissRecoveredOOM() {
        _recoveredOOMReport.value = null
    }

    fun updateSamplingInterval(interval: Double) {
        monitor.updateSamplingInterval(interval)
    }

    fun start(overrideConfig: StressConfiguration? = null) {
        if (_state.value != EngineState.IDLE) return
        val cfg = overrideConfig ?: _activeConfiguration.value
        _activeConfiguration.value = cfg

        val sessionId = UUID.randomUUID().toString()
        currentSessionId = sessionId
        sessionStartedMs = System.currentTimeMillis()
        sessionStartedIso = Instant.ofEpochMilli(sessionStartedMs).toString()
        sessionSamples.clear()
        _liveEvents.value = emptyList()
        leakBaselines = emptyList()
        simulatedLeakPool = null
        fragResult = null
        oomEstimatedCeilingMB = null
        stopReason = "Completed"
        shouldStopRun = false
        _progressFraction.value = 0.0
        _currentTargetMB.value = 0.0
        lastThermalLevel = monitor.latestSample.value?.thermalLevel ?: 0

        pool.releaseAll()
        pool.resetCounters()
        monitor.resetSessionClock()
        _state.value = EngineState.RUNNING

        val device = DeviceInspector.snapshot(context)
        oomTracker.startSession(sessionId, cfg.name.ifBlank { cfg.mode.rawValue }, cfg, device)

        logEvent(
            EventCategory.lifecycle,
            EventSeverity.info,
            "Started ${cfg.mode.rawValue}",
            "Target=${cfg.targetMB}MB, Touch=${cfg.touchStrategy.rawValue}, Threads=${cfg.threadCount}"
        )

        if (cfg.enableCPUStress) {
            cpuBurner.start(cfg.threadCount, cfg.cpuIntensityPercent)
            logEvent(EventCategory.stress, EventSeverity.info, "CPU Burners Active", "${cfg.threadCount} threads @ ${cfg.cpuIntensityPercent}%")
        }
        if (cfg.enableGPUStress) {
            if (gpuBurner.isAvailable) {
                gpuBurner.start(cfg.gpuBufferMB, cfg.gpuIntensityPercent)
                logEvent(EventCategory.stress, EventSeverity.info, "GLES 3.1 GPU Compute Active", "${cfg.gpuBufferMB}MB @ ${cfg.gpuIntensityPercent}%")
            } else {
                logEvent(EventCategory.warning, EventSeverity.warning, "GPU Compute Unavailable", "Running memory/CPU only.")
            }
        }

        stressJob = scope.launch {
            try {
                executeModeLoop(cfg, sessionId)
            } catch (_: CancellationException) {
                // Normal stop cancellation
            } finally {
                finalizeSession(cfg, sessionId, device)
            }
        }
    }

    fun pause() {
        if (_state.value != EngineState.RUNNING) return
        _state.value = EngineState.PAUSED
        cpuBurner.stop()
        gpuBurner.stop()
        _liveStatusMessage.value = "Paused"
        logEvent(EventCategory.lifecycle, EventSeverity.info, "Paused", String.format(Locale.US, "Allocated=%.1f MB", pool.allocatedMB))
    }

    fun resume() {
        if (_state.value != EngineState.PAUSED) return
        _state.value = EngineState.RUNNING
        val cfg = _activeConfiguration.value
        if (cfg.enableCPUStress) cpuBurner.start(cfg.threadCount, cfg.cpuIntensityPercent)
        if (cfg.enableGPUStress && gpuBurner.isAvailable) gpuBurner.start(cfg.gpuBufferMB, cfg.gpuIntensityPercent)
        _liveStatusMessage.value = "Resumed"
        logEvent(EventCategory.lifecycle, EventSeverity.info, "Resumed", "")
    }

    fun stop(reason: String = "User Stopped") {
        if (!_state.value.isActive || _state.value == EngineState.STOPPING) return
        stopReason = reason
        shouldStopRun = true
        _state.value = EngineState.STOPPING
        _liveStatusMessage.value = "Stopping ($reason)..."
        stressJob?.cancel()
    }

    fun emergencyReleaseAll() {
        stopReason = "Emergency Release"
        shouldStopRun = true
        cpuBurner.stop()
        gpuBurner.stop()
        simulatedLeakPool?.releaseAll()
        simulatedLeakPool = null
        pool.releaseAll()
        _currentTargetMB.value = 0.0
        if (_state.value == EngineState.RUNNING || _state.value == EngineState.PAUSED) {
            _state.value = EngineState.STOPPING
            stressJob?.cancel()
        }
        logEvent(EventCategory.lifecycle, EventSeverity.warning, "Emergency Release Triggered", "Freed all native allocations immediately.")
    }

    private suspend fun executeModeLoop(cfg: StressConfiguration, sessionId: String) {
        when (cfg.mode) {
            StressMode.fixed -> runFixedMode(cfg)
            StressMode.stepRamp -> runStepRampMode(cfg)
            StressMode.pulse -> runPulseMode(cfg)
            StressMode.endurance -> runEnduranceMode(cfg)
            StressMode.leakDetection -> runLeakDetectionMode(cfg)
            StressMode.fragmentation -> runFragmentationMode(cfg)
            StressMode.lowMemoryBehavior -> runLowMemoryMode(cfg)
            StressMode.oomBoundary -> runOOMBoundaryMode(cfg, sessionId)
            StressMode.customScript -> runCustomScriptMode(cfg)
        }
    }

    private suspend fun runFixedMode(cfg: StressConfiguration) {
        _currentTargetMB.value = cfg.targetMB.toDouble()
        _liveStatusMessage.value = "Allocating ${cfg.targetMB} MB..."
        allocateToTargetMB(cfg.targetMB, cfg)
        val totalSecs = max(1, cfg.durationSeconds).toDouble()
        _liveStatusMessage.value = "Holding ${cfg.targetMB} MB (${cfg.accessPattern.rawValue})..."
        sustainWithPattern(totalSecs, cfg, 0.1, 0.9)
    }

    private suspend fun runStepRampMode(cfg: StressConfiguration) {
        val target = max(1, cfg.targetMB)
        val step = max(1, cfg.stepIncrementMB)
        val interval = max(0.2, cfg.stepIntervalSeconds)
        var currentGoal = 0

        while (currentGoal < target && !shouldStopRun && scope.isActive) {
            waitWhilePaused()
            if (shouldStopRun) break
            currentGoal = min(target, currentGoal + step)
            _currentTargetMB.value = currentGoal.toDouble()
            _liveStatusMessage.value = "Stepping to $currentGoal / $target MB..."
            allocateToTargetMB(currentGoal, cfg)
            _progressFraction.value = min(0.85, (currentGoal.toDouble() / target.toDouble()) * 0.85)
            sleepCheckingPause(interval, cfg)
        }

        if (!shouldStopRun) {
            val holdRemain = max(3.0, cfg.durationSeconds * 0.25)
            _liveStatusMessage.value = "Holding peak $currentGoal MB..."
            sustainWithPattern(holdRemain, cfg, 0.85, 0.15)
        }
    }

    private suspend fun runPulseMode(cfg: StressConfiguration) {
        val cycles = max(1, cfg.pulseCycles)
        val baseMB = max(0, cfg.pulseBaselineMB)
        val peakMB = max(baseMB + 16, cfg.pulsePeakMB)
        _currentTargetMB.value = baseMB.toDouble()
        if (baseMB > 0) allocateToTargetMB(baseMB, cfg)

        for (cycle in 1..cycles) {
            if (shouldStopRun) break
            waitWhilePaused()
            _currentTargetMB.value = peakMB.toDouble()
            _liveStatusMessage.value = "Pulse $cycle/$cycles: Spike -> $peakMB MB"
            logEvent(EventCategory.stress, EventSeverity.info, "Pulse Peak $cycle/$cycles", "Allocating to $peakMB MB")
            allocateToTargetMB(peakMB, cfg)
            sustainWithPattern(cfg.pulseHighSeconds, cfg, (cycle - 1).toDouble() / cycles, 0.5 / cycles)
            if (shouldStopRun) break

            _currentTargetMB.value = baseMB.toDouble()
            _liveStatusMessage.value = "Pulse $cycle/$cycles: Release -> $baseMB MB"
            releaseDownToMB(baseMB)
            sleepCheckingPause(cfg.pulseLowSeconds, cfg)
            _progressFraction.value = cycle.toDouble() / cycles.toDouble()
        }
    }

    private suspend fun runEnduranceMode(cfg: StressConfiguration) {
        _currentTargetMB.value = cfg.targetMB.toDouble()
        _liveStatusMessage.value = "Endurance: Allocating ${cfg.targetMB} MB..."
        allocateToTargetMB(cfg.targetMB, cfg)

        val total = max(5.0, cfg.durationSeconds.toDouble())
        val retouchEvery = max(2.0, cfg.enduranceRetouchIntervalSeconds)
        var elapsedHold = 0.0
        var lastRetouch = 0.0

        while (elapsedHold < total && !shouldStopRun) {
            waitWhilePaused()
            if (shouldStopRun) break
            val slice = min(1.0, total - elapsedHold)
            if (cfg.accessPattern != AccessPattern.idleHold) {
                withContext(Dispatchers.Default) { pool.runAccessBenchmark(cfg.accessPattern, cfg.threadCount) }
            }
            if (elapsedHold - lastRetouch >= retouchEvery && cfg.touchStrategy.nativeId != 0) {
                lastRetouch = elapsedHold
                withContext(Dispatchers.Default) { pool.retouchAll(cfg.touchStrategy) }
            }
            delay((slice * 1000).toLong())
            elapsedHold += slice
            _progressFraction.value = min(1.0, elapsedHold / total)
            _liveStatusMessage.value = String.format(Locale.US, "Endurance %.0f%% (%d / %ds)", _progressFraction.value * 100, elapsedHold.toInt(), total.toInt())
        }
    }

    private suspend fun runLeakDetectionMode(cfg: StressConfiguration) {
        val cycles = max(3, cfg.leakCycles)
        val chunkMB = max(8, cfg.leakChunkMB)
        val settleMs = (max(0.3, cfg.leakSettleSeconds) * 1000).toLong()
        val baselines = mutableListOf<Double>()

        if (cfg.leakSimulateDemo) {
            simulatedLeakPool = AllocationPool()
            logEvent(EventCategory.stress, EventSeverity.info, "Demo Leak Simulation Active", "Retaining 2 MB native memory per cycle.")
        }

        delay(400)
        monitor.sampleNow()
        baselines.add(monitor.latestSample.value?.footprintMB ?: 0.0)

        for (cycle in 1..cycles) {
            if (shouldStopRun) break
            waitWhilePaused()
            _currentTargetMB.value = chunkMB.toDouble()
            _liveStatusMessage.value = "Leak Probe $cycle/$cycles: Alloc $chunkMB MB"
            allocateToTargetMB(chunkMB, cfg)
            delay(350)

            if (cfg.leakSimulateDemo) {
                simulatedLeakPool?.allocateSingleContiguous(2L * 1024L * 1024L, AllocatorKind.malloc, cfg.touchStrategy)
            }

            _currentTargetMB.value = 0.0
            _liveStatusMessage.value = "Leak Probe $cycle/$cycles: Free & Settle..."
            withContext(Dispatchers.Default) { pool.releaseAll() }
            delay(settleMs)
            monitor.sampleNow()
            baselines.add(monitor.latestSample.value?.footprintMB ?: 0.0)
            _progressFraction.value = cycle.toDouble() / cycles.toDouble()
        }

        leakBaselines = baselines
        val analysis = LeakAnalyzer.analyze(baselines)
        logEvent(
            EventCategory.stress,
            if (analysis.verdict.rawValue == "suspectedLeak") EventSeverity.warning else EventSeverity.success,
            "Leak Analysis: ${analysis.verdict.rawValue}",
            String.format(Locale.US, "Slope=%.3f MB/cycle, R²=%.3f, Net=%.2f MB", analysis.slopeMBPerCycle, analysis.rSquared, analysis.netDeltaMB)
        )
    }

    private suspend fun runFragmentationMode(cfg: StressConfiguration) {
        val rounds = max(2, cfg.fragRounds)
        val arenaMB = max(64, cfg.targetMB)
        val baseProbeMB = max(8, cfg.fragProbeMB)
        var maxSucceeded = 0

        for (round in 1..rounds) {
            if (shouldStopRun) break
            waitWhilePaused()
            _currentTargetMB.value = arenaMB.toDouble()
            _liveStatusMessage.value = "Fragmentation $round/$rounds: Mixed Alloc $arenaMB MB"
            allocateToTargetMB(arenaMB, cfg.copy(blockSizeStrategy = BlockSizeStrategy.mixed))

            val freedBytes = withContext(Dispatchers.Default) { pool.releaseOddIndexed() }
            _currentTargetMB.value = pool.allocatedMB
            _liveStatusMessage.value = String.format(Locale.US, "Frag %d/%d: Punched %.0f MB holes, probing...", round, rounds, freedBytes / (1024.0 * 1024.0))

            for (mult in intArrayOf(1, 2, 4)) {
                val probeMB = baseProbeMB * mult
                val ok = withContext(Dispatchers.Default) {
                    pool.allocateSingleContiguous(probeMB.toLong() * 1024L * 1024L, cfg.allocator, cfg.touchStrategy)
                }
                if (ok) maxSucceeded = max(maxSucceeded, probeMB)
            }

            withContext(Dispatchers.Default) { pool.releaseAll() }
            _currentTargetMB.value = 0.0
            delay(300)
            _progressFraction.value = round.toDouble() / rounds.toDouble()
        }

        val (attempts, fails) = pool.stats
        val rate = if (attempts > 0) (fails.toDouble() / attempts.toDouble()) * 100.0 else 0.0
        fragResult = FragmentationAnalysis(rounds, attempts, fails, rate, maxSucceeded)
        logEvent(
            EventCategory.stress,
            if (fails > 0) EventSeverity.warning else EventSeverity.success,
            "Fragmentation Complete",
            String.format(Locale.US, "Failures=%d/%d (%.2f%%), Max Contiguous=%d MB", fails, attempts, rate, maxSucceeded)
        )
    }

    private suspend fun runLowMemoryMode(cfg: StressConfiguration) {
        val maxProbe = max(512, cfg.targetMB)
        val step = max(32, cfg.stepIncrementMB)
        val interval = max(0.5, cfg.stepIntervalSeconds)
        var goal = 0

        while (goal < maxProbe && !shouldStopRun) {
            waitWhilePaused()
            if (shouldStopRun) break
            goal += step
            _currentTargetMB.value = goal.toDouble()
            _liveStatusMessage.value = "Low-Mem Probe: $goal MB (Warnings: ${monitor.memoryWarningCount})"
            allocateToTargetMB(goal, cfg)
            _progressFraction.value = min(0.9, (goal.toDouble() / maxProbe) * 0.9)
            sleepCheckingPause(interval, cfg)
        }

        _liveStatusMessage.value = "Releasing memory & measuring recovery..."
        _currentTargetMB.value = 0.0
        withContext(Dispatchers.Default) { pool.releaseAll() }
        delay(3000)
        _progressFraction.value = 1.0
    }

    private suspend fun runOOMBoundaryMode(cfg: StressConfiguration, sessionId: String) {
        val step = cfg.stepIncrementMB.coerceIn(16, 64)
        val intervalMs = (max(0.3, cfg.stepIntervalSeconds) * 1000).toLong()
        val capMB = max(cfg.targetMB, 24576)
        var goal = 0

        logEvent(
            EventCategory.oom,
            if (cfg.oomSafeMode) EventSeverity.info else EventSeverity.critical,
            if (cfg.oomSafeMode) "OOM Safe Boundary Probe Started" else "UNSAFE True OOM Probe Started",
            "Step=+$step MB, SafeMode=${cfg.oomSafeMode}, MinSysAvail=${cfg.safetyMinHeadroomMB}MB"
        )

        while (goal < capMB && !shouldStopRun) {
            waitWhilePaused()
            if (shouldStopRun) break
            goal += step
            _currentTargetMB.value = goal.toDouble()

            val sampleBefore = monitor.latestSample.value
            _liveStatusMessage.value = String.format(Locale.US, "OOM Probe: %d MB (Sys Avail: %.0f MB)", goal, sampleBefore?.sysAvailableMB ?: 0.0)

            val added = allocateToTargetMB(goal, cfg)
            monitor.sampleNow()
            val sample = monitor.latestSample.value

            oomTracker.updateCheckpoint(
                sessionId = sessionId,
                targetMB = _currentTargetMB.value,
                allocatedMB = pool.allocatedMB,
                latestSample = sample,
                peakFootprintMB = max(sessionSamples.maxOfOrNull { it.footprintMB } ?: 0.0, sample?.footprintMB ?: 0.0),
                peakAllocatedMB = max(sessionSamples.maxOfOrNull { it.allocatedMB } ?: 0.0, pool.allocatedMB),
                peakRSSMB = max(sessionSamples.maxOfOrNull { it.rssMB } ?: 0.0, sample?.rssMB ?: 0.0),
                minSysAvailableMB = min(sessionSamples.minOfOrNull { it.sysAvailableMB } ?: Double.MAX_VALUE, sample?.sysAvailableMB ?: Double.MAX_VALUE),
                memoryWarningCount = monitor.memoryWarningCount,
                criticalPressureCount = monitor.criticalPressureCount,
                samples = sessionSamples.toList(),
                events = _liveEvents.value
            )

            if (added == 0L && pool.stats.second > 0) {
                stopReason = "Native Allocation Failed Near Ceiling"
                break
            }

            if (cfg.oomSafeMode && sample != null && sample.sysAvailableMB > 0.0 && sample.sysAvailableMB <= cfg.safetyMinHeadroomMB) {
                oomEstimatedCeilingMB = sample.footprintMB + sample.sysAvailableMB
                stopReason = "OOM Safe Guard (${sample.sysAvailableMB.toInt()} MB Sys Available)"
                logEvent(
                    EventCategory.oom,
                    EventSeverity.warning,
                    "Safe OOM Guard Triggered",
                    String.format(Locale.US, "Stopped safely at %.1f MB PSS; Est. Ceiling ≈ %.1f MB", sample.footprintMB, oomEstimatedCeilingMB ?: sample.footprintMB)
                )
                break
            }

            _progressFraction.value = min(0.95, goal.toDouble() / capMB.toDouble())
            delay(intervalMs)
        }

        if (oomEstimatedCeilingMB == null) {
            monitor.latestSample.value?.let { s ->
                oomEstimatedCeilingMB = s.footprintMB + s.sysAvailableMB
            }
        }
    }

    private suspend fun runCustomScriptMode(cfg: StressConfiguration) {
        val parsed = CustomScriptParser.parse(cfg.customScriptText)
        if (!parsed.isValid) {
            stopReason = "Script Parse Error"
            logEvent(EventCategory.error, EventSeverity.critical, "Script Error", parsed.errors.firstOrNull()?.message ?: "Invalid script")
            return
        }

        val totalEst = max(1.0, parsed.estimatedDurationSeconds)
        var elapsedScript = 0.0
        var activeTouch = cfg.touchStrategy
        var activePattern = cfg.accessPattern

        for ((index, stage) in parsed.stages.withIndex()) {
            if (shouldStopRun) break
            waitWhilePaused()

            when (stage) {
                is ScriptStage.Alloc -> {
                    stage.touch?.let { activeTouch = it }
                    stage.pattern?.let { activePattern = it }
                    val nextGoal = pool.allocatedMB.roundToInt() + stage.mb
                    _currentTargetMB.value = nextGoal.toDouble()
                    _liveStatusMessage.value = "Script [${index + 1}/${parsed.stages.size}]: ALLOC +${stage.mb} MB"
                    logEvent(EventCategory.stress, EventSeverity.info, "Script ALLOC +${stage.mb} MB", "Total target $nextGoal MB")
                    allocateToTargetMB(nextGoal, cfg.copy(touchStrategy = activeTouch, accessPattern = activePattern))
                }
                is ScriptStage.Hold -> {
                    _liveStatusMessage.value = "Script [${index + 1}/${parsed.stages.size}]: HOLD ${stage.seconds.toInt()}s"
                    sustainWithPattern(stage.seconds, cfg.copy(accessPattern = activePattern), elapsedScript / totalEst, stage.seconds / totalEst)
                    elapsedScript += stage.seconds
                }
                is ScriptStage.Ramp -> {
                    val stageCfg = cfg.copy(touchStrategy = activeTouch, accessPattern = activePattern)
                    var currentGoal = pool.allocatedMB.roundToInt()
                    while (currentGoal < stage.toMB && !shouldStopRun) {
                        currentGoal = min(stage.toMB, currentGoal + stage.stepMB)
                        _currentTargetMB.value = currentGoal.toDouble()
                        _liveStatusMessage.value = "Script RAMP -> $currentGoal/${stage.toMB} MB"
                        allocateToTargetMB(currentGoal, stageCfg)
                        delay((stage.everySeconds * 1000).toLong())
                        elapsedScript += stage.everySeconds
                        _progressFraction.value = min(1.0, elapsedScript / totalEst)
                    }
                }
                is ScriptStage.Pulse -> {
                    val stageCfg = cfg.copy(touchStrategy = activeTouch, accessPattern = activePattern)
                    val baseline = pool.allocatedMB.roundToInt()
                    for (c in 1..stage.cycles) {
                        if (shouldStopRun) break
                        _currentTargetMB.value = stage.peakMB.toDouble()
                        _liveStatusMessage.value = "Script PULSE $c/${stage.cycles}: ${stage.peakMB} MB"
                        allocateToTargetMB(stage.peakMB, stageCfg)
                        sustainWithPattern(stage.highSeconds, stageCfg, elapsedScript / totalEst, stage.highSeconds / totalEst)
                        elapsedScript += stage.highSeconds

                        _currentTargetMB.value = baseline.toDouble()
                        releaseDownToMB(baseline)
                        delay((stage.lowSeconds * 1000).toLong())
                        elapsedScript += stage.lowSeconds
                    }
                }
                is ScriptStage.Compute -> {
                    if (stage.cpuPercent > 0) cpuBurner.start(cfg.threadCount, stage.cpuPercent) else cpuBurner.stop()
                    if (stage.gpuPercent > 0 && gpuBurner.isAvailable) gpuBurner.start(cfg.gpuBufferMB, stage.gpuPercent) else gpuBurner.stop()
                    logEvent(EventCategory.stress, EventSeverity.info, "Script Compute", "CPU=${stage.cpuPercent}%, GPU=${stage.gpuPercent}%")
                }
                is ScriptStage.Free -> {
                    if (stage.mb != null) {
                        val nextGoal = max(0, pool.allocatedMB.roundToInt() - stage.mb)
                        _currentTargetMB.value = nextGoal.toDouble()
                        _liveStatusMessage.value = "Script FREE ${stage.mb} MB"
                        releaseDownToMB(nextGoal)
                    } else {
                        _currentTargetMB.value = 0.0
                        _liveStatusMessage.value = "Script FREE ALL"
                        withContext(Dispatchers.Default) { pool.releaseAll() }
                    }
                }
            }
            _progressFraction.value = min(1.0, elapsedScript / totalEst)
        }
    }

    private suspend fun allocateToTargetMB(targetMB: Int, cfg: StressConfiguration): Long {
        val targetBytes = max(0, targetMB).toLong() * 1024L * 1024L
        val curBytes = pool.allocatedBytes
        if (targetBytes <= curBytes) return 0L
        val toAdd = targetBytes - curBytes
        val batch = withContext(Dispatchers.Default) {
            pool.allocate(
                bytesToAdd = toAdd,
                blockStrategy = cfg.blockSizeStrategy,
                customBlockSizeKB = cfg.customBlockSizeKB,
                allocator = cfg.allocator,
                touchStrategy = cfg.touchStrategy,
                threadCount = cfg.threadCount
            )
        }
        if (batch.failures > 0) {
            logEvent(EventCategory.error, EventSeverity.warning, "Allocation Failure", "Failed ${batch.failures}/${batch.attempts} chunks at $targetMB MB")
        }
        return batch.bytesAdded
    }

    private suspend fun releaseDownToMB(targetMB: Int) {
        val targetBytes = max(0, targetMB).toLong() * 1024L * 1024L
        val cur = pool.allocatedBytes
        if (cur <= targetBytes) return
        withContext(Dispatchers.Default) { pool.release(cur - targetBytes) }
    }

    private suspend fun sustainWithPattern(durationSec: Double, cfg: StressConfiguration, progressBase: Double, progressSpan: Double) {
        val total = max(0.2, durationSec)
        var elapsed = 0.0
        while (elapsed < total && !shouldStopRun) {
            waitWhilePaused()
            if (shouldStopRun) break
            val step = min(0.5, total - elapsed)
            if (cfg.accessPattern != AccessPattern.idleHold) {
                withContext(Dispatchers.Default) { pool.runAccessBenchmark(cfg.accessPattern, cfg.threadCount) }
            }
            delay((step * 1000).toLong())
            elapsed += step
            _progressFraction.value = min(1.0, progressBase + (elapsed / total) * progressSpan)
        }
    }

    private suspend fun sleepCheckingPause(seconds: Double, cfg: StressConfiguration) {
        var remaining = max(0.0, seconds)
        while (remaining > 0.0 && !shouldStopRun) {
            waitWhilePaused()
            if (shouldStopRun) break
            val slice = min(0.25, remaining)
            if (cfg.accessPattern != AccessPattern.idleHold) {
                withContext(Dispatchers.Default) { pool.runAccessBenchmark(cfg.accessPattern, cfg.threadCount) }
            }
            delay((slice * 1000).toLong())
            remaining -= slice
        }
    }

    private suspend fun waitWhilePaused() {
        while (_state.value == EngineState.PAUSED && !shouldStopRun) {
            delay(200)
        }
    }

    private fun handleNewSample(sample: MetricSample) {
        if (!_state.value.isActive) return
        sessionSamples.add(sample)

        if (sample.thermalLevel > lastThermalLevel && sample.thermalLevel >= 2) {
            val label = if (sample.thermalLevel == 3) "Critical" else "Serious"
            logEvent(
                EventCategory.thermal,
                if (sample.thermalLevel == 3) EventSeverity.critical else EventSeverity.warning,
                "Thermal -> $label",
                String.format(Locale.US, "PSS %.1f MB, CPU %.1f%%, Temp %.1f°C", sample.footprintMB, sample.appCPUPercent, sample.temperatureC)
            )
        }
        lastThermalLevel = sample.thermalLevel

        val cfg = _activeConfiguration.value
        if (cfg.safetyStopOnThermalCritical && sample.thermalLevel >= 3) {
            stop("Safety Stop: Thermal Critical")
            return
        }
        if (cfg.mode != StressMode.oomBoundary && cfg.safetyMinHeadroomMB > 0 && sample.sysAvailableMB > 0.0 && sample.sysAvailableMB <= cfg.safetyMinHeadroomMB) {
            stop("Safety Stop: Low Sys Avail (${sample.sysAvailableMB.toInt()} MB)")
        }
    }

    private fun handleMemoryWarning() {
        val s = monitor.latestSample.value
        logEvent(
            EventCategory.warning,
            EventSeverity.warning,
            "onTrimMemory (Moderate/Low)",
            String.format(Locale.US, "PSS=%.1f MB, SysAvail=%.1f MB", s?.footprintMB ?: 0.0, s?.sysAvailableMB ?: 0.0)
        )
        val cfg = _activeConfiguration.value
        if (_state.value.isActive && cfg.safetyStopOnMemoryWarning && cfg.mode != StressMode.oomBoundary) {
            stop("Safety Stop: Memory Trim Warning")
        }
    }

    private fun handleCriticalPressure() {
        val s = monitor.latestSample.value
        logEvent(
            EventCategory.pressure,
            EventSeverity.critical,
            "Critical Memory Pressure / onLowMemory",
            String.format(Locale.US, "SysAvail=%.1f MB", s?.sysAvailableMB ?: 0.0)
        )
        val cfg = _activeConfiguration.value
        if (_state.value.isActive && cfg.safetyStopOnCriticalPressure) {
            if (cfg.mode != StressMode.oomBoundary || cfg.oomSafeMode) {
                stop("Safety Stop: Critical Memory Pressure")
            }
        }
    }

    private fun handleThermalCritical() {
        logEvent(EventCategory.thermal, EventSeverity.critical, "Thermal Critical Status", "")
        if (_state.value.isActive && _activeConfiguration.value.safetyStopOnThermalCritical) {
            stop("Safety Stop: Thermal Critical")
        }
    }

    private suspend fun finalizeSession(cfg: StressConfiguration, sessionId: String, device: DeviceSnapshot) {
        cpuBurner.stop()
        gpuBurner.stop()
        simulatedLeakPool?.releaseAll()
        simulatedLeakPool = null
        withContext(Dispatchers.Default) { pool.releaseAll() }
        _currentTargetMB.value = 0.0

        val endedMs = System.currentTimeMillis()
        val duration = ((endedMs - sessionStartedMs) / 1000.0).coerceAtLeast(0.1)
        val samples = sessionSamples.toList().ifEmpty {
            listOfNotNull(monitor.latestSample.value)
        }

        logEvent(
            EventCategory.lifecycle,
            EventSeverity.success,
            "Session Finished ($stopReason)",
            String.format(Locale.US, "Duration %.1fs, Samples=%d", duration, samples.size)
        )

        val report = buildReport(sessionId, cfg, device, endedMs, duration, samples)
        reportStore.save(report)
        oomTracker.markEndedNormally(sessionId)

        _progressFraction.value = 1.0
        _state.value = EngineState.IDLE
        _liveStatusMessage.value = "Ready ($stopReason)"
        onRunCompleted?.invoke(report)
    }

    private fun buildReport(
        id: String,
        cfg: StressConfiguration,
        device: DeviceSnapshot,
        endedMs: Long,
        duration: Double,
        samples: List<MetricSample>
    ): TestReport {
        val count = samples.size.coerceAtLeast(1).toDouble()
        val bwSamples = samples.filter { it.bandwidthMBps > 0.0 }
        val latSamples = samples.filter { it.latencyNs > 0.0 }
        val (attempts, failures) = pool.stats

        val summary = ReportSummary(
            peakAllocatedMB = samples.maxOfOrNull { it.allocatedMB } ?: 0.0,
            peakFootprintMB = samples.maxOfOrNull { it.footprintMB } ?: 0.0,
            averageFootprintMB = samples.sumOf { it.footprintMB } / count,
            peakRSSMB = samples.maxOfOrNull { it.rssMB } ?: 0.0,
            peakVSZMB = samples.maxOfOrNull { it.vszMB } ?: 0.0,
            peakCompressedMB = samples.maxOfOrNull { it.appCompressedMB } ?: 0.0,
            minSystemAvailableMB = samples.minOfOrNull { it.sysAvailableMB } ?: 0.0,
            minProcAvailableMB = samples.minOfOrNull { it.procAvailableMB } ?: 0.0,
            peakSwapUsedMB = samples.maxOfOrNull { it.swapUsedMB } ?: 0.0,
            totalPageouts = samples.sumOf { it.pageoutsDelta },
            averageAppCPUPercent = samples.sumOf { it.appCPUPercent } / count,
            peakAppCPUPercent = samples.maxOfOrNull { it.appCPUPercent } ?: 0.0,
            averageFPS = if (samples.isEmpty()) 60.0 else samples.sumOf { it.fps } / count,
            minFPS = samples.minOfOrNull { it.fps } ?: 60.0,
            totalDroppedFrames = samples.sumOf { it.droppedFramesDelta },
            totalJankCount = samples.sumOf { it.jankCountDelta },
            peakBandwidthMBps = bwSamples.maxOfOrNull { it.bandwidthMBps } ?: 0.0,
            averageBandwidthMBps = if (bwSamples.isEmpty()) 0.0 else bwSamples.sumOf { it.bandwidthMBps } / bwSamples.size.toDouble(),
            averageLatencyNs = if (latSamples.isEmpty()) 0.0 else latSamples.sumOf { it.latencyNs } / latSamples.size.toDouble(),
            peakThermalLevel = samples.maxOfOrNull { it.thermalLevel } ?: 0,
            peakTemperatureC = samples.maxOfOrNull { it.temperatureC } ?: -1.0,
            startBatteryPercent = samples.firstOrNull()?.batteryPercent ?: -1.0,
            endBatteryPercent = samples.lastOrNull()?.batteryPercent ?: -1.0,
            memoryWarningCount = monitor.memoryWarningCount,
            criticalPressureCount = monitor.criticalPressureCount,
            allocationAttempts = attempts,
            allocationFailures = failures,
            terminatedByOOM = false,
            stopReason = stopReason
        )

        val leakAnalysis = if (cfg.mode == StressMode.leakDetection && leakBaselines.size >= 2) {
            LeakAnalyzer.analyze(leakBaselines)
        } else null

        val oomAnalysis = if (cfg.mode == StressMode.oomBoundary) {
            OOMAnalysis(
                safeModeUsed = cfg.oomSafeMode,
                estimatedCeilingMB = oomEstimatedCeilingMB ?: summary.peakFootprintMB,
                confirmedCrashFootprintMB = null,
                memoryWarningsReceived = monitor.memoryWarningCount
            )
        } else null

        return TestReport(
            id = id,
            title = cfg.name.ifBlank { cfg.mode.rawValue },
            startedAt = sessionStartedIso,
            endedAt = Instant.ofEpochMilli(endedMs).toString(),
            durationSeconds = duration,
            configuration = cfg,
            device = device,
            summary = summary,
            leakAnalysis = leakAnalysis,
            fragmentationAnalysis = fragResult,
            oomAnalysis = oomAnalysis,
            samples = samples,
            events = _liveEvents.value
        )
    }

    fun logEvent(category: EventCategory, severity: EventSeverity, title: String, detail: String) {
        val elapsed = if (_state.value.isActive) (System.currentTimeMillis() - sessionStartedMs) / 1000.0 else 0.0
        val ev = TimelineEvent(
            timestamp = Instant.now().toString(),
            elapsedSeconds = elapsed,
            category = category,
            severity = severity,
            title = title,
            detail = detail
        )
        _liveEvents.value = listOf(ev) + _liveEvents.value
    }
}
