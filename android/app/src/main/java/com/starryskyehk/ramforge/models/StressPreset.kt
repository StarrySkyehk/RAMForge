package com.starryskyehk.ramforge.models

enum class StressPreset(val rawValue: String, val badgeText: String) {
    light("light", "256 MB · 30s"),
    medium("medium", "768 MB · 60s"),
    heavy("heavy", "1.5 GB · 90s"),
    endurance1h("endurance1h", "512 MB · 1h"),
    leakDetection("leakDetection", "15 Cycles"),
    fragmentation("fragmentation", "Mixed · 10x"),
    lowMemory("lowMemory", "Ramp · Safe"),
    oomSafe("oomSafe", "Ceiling Probe");

    val localizationKey: String get() = "preset.$rawValue"

    val configuration: StressConfiguration
        get() = when (this) {
            light -> StressConfiguration(
                name = "Light Warmup",
                mode = StressMode.fixed,
                targetMB = 256,
                durationSeconds = 30,
                blockSizeStrategy = BlockSizeStrategy.medium2MB,
                touchStrategy = TouchPageStrategy.writePerPage,
                threadCount = 2,
                accessPattern = AccessPattern.sequentialWrite
            )
            medium -> StressConfiguration(
                name = "Medium Load",
                mode = StressMode.stepRamp,
                targetMB = 768,
                stepIncrementMB = 64,
                stepIntervalSeconds = 1.5,
                durationSeconds = 60,
                blockSizeStrategy = BlockSizeStrategy.medium2MB,
                touchStrategy = TouchPageStrategy.writePerPage,
                threadCount = 4,
                accessPattern = AccessPattern.mixedRW
            )
            heavy -> StressConfiguration(
                name = "Heavy Pressure",
                mode = StressMode.pulse,
                targetMB = 1536,
                pulseBaselineMB = 256,
                pulsePeakMB = 1536,
                pulseHighSeconds = 4.0,
                pulseLowSeconds = 2.0,
                pulseCycles = 8,
                blockSizeStrategy = BlockSizeStrategy.large32MB,
                touchStrategy = TouchPageStrategy.fullRandom,
                threadCount = 4,
                accessPattern = AccessPattern.memcpyBench,
                enableCPUStress = true,
                cpuIntensityPercent = 70,
                enableGPUStress = true,
                gpuIntensityPercent = 60
            )
            endurance1h -> StressConfiguration(
                name = "1h Endurance",
                mode = StressMode.endurance,
                targetMB = 512,
                durationSeconds = 3600,
                enduranceRetouchIntervalSeconds = 15.0,
                blockSizeStrategy = BlockSizeStrategy.medium2MB,
                touchStrategy = TouchPageStrategy.writePerPage,
                threadCount = 2,
                accessPattern = AccessPattern.mixedRW
            )
            leakDetection -> StressConfiguration(
                name = "Leak Probe",
                mode = StressMode.leakDetection,
                leakCycles = 15,
                leakChunkMB = 64,
                leakSettleSeconds = 1.0,
                leakSimulateDemo = false,
                blockSizeStrategy = BlockSizeStrategy.medium2MB,
                touchStrategy = TouchPageStrategy.writePerPage,
                threadCount = 2
            )
            fragmentation -> StressConfiguration(
                name = "Fragmentation Stress",
                mode = StressMode.fragmentation,
                targetMB = 384,
                fragRounds = 10,
                fragProbeMB = 32,
                blockSizeStrategy = BlockSizeStrategy.mixed,
                touchStrategy = TouchPageStrategy.writePerPage,
                threadCount = 2
            )
            lowMemory -> StressConfiguration(
                name = "Low-Memory Behavior",
                mode = StressMode.lowMemoryBehavior,
                targetMB = 4096,
                stepIncrementMB = 64,
                stepIntervalSeconds = 1.5,
                durationSeconds = 120,
                blockSizeStrategy = BlockSizeStrategy.medium2MB,
                touchStrategy = TouchPageStrategy.writePerPage,
                safetyStopOnMemoryWarning = false,
                safetyStopOnCriticalPressure = true,
                safetyMinHeadroomMB = 128
            )
            oomSafe -> StressConfiguration(
                name = "OOM Safe Probe",
                mode = StressMode.oomBoundary,
                targetMB = 8192,
                stepIncrementMB = 32,
                stepIntervalSeconds = 0.6,
                durationSeconds = 180,
                blockSizeStrategy = BlockSizeStrategy.medium2MB,
                touchStrategy = TouchPageStrategy.writePerPage,
                safetyStopOnMemoryWarning = false,
                safetyStopOnCriticalPressure = true,
                safetyMinHeadroomMB = 128,
                oomSafeMode = true
            )
        }
}
