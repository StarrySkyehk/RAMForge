package com.starryskyehk.ramforge.models

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class MetricSample(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: String = "",
    val elapsedSeconds: Double,
    val targetMB: Double,
    val allocatedMB: Double,
    val footprintMB: Double,      // Android Linux PSS (MB)
    val rssMB: Double,            // Resident Set Size (MB)
    val vszMB: Double,            // Virtual Size (MB)
    val appCompressedMB: Double,  // SwapPss / VmSwap (MB)
    val procAvailableMB: Double,  // Remaining headroom above safety floor
    val sysAvailableMB: Double,   // /proc/meminfo MemAvailable (MB)
    val sysCompressedMB: Double,  // SwapCached / zRAM overhead (MB)
    val swapUsedMB: Double,       // SwapTotal - SwapFree (MB)
    val pageoutsDelta: Long = 0L,
    val appCPUPercent: Double,
    val sysCPUPercent: Double,
    val fps: Double,
    val frameTimeMs: Double,
    val droppedFramesDelta: Int,
    val jankCountDelta: Int,
    val thermalLevel: Int,        // 0=Nominal, 1=Fair, 2=Serious, 3=Critical
    val temperatureC: Double = -1.0,
    val batteryPercent: Double,
    val batteryCharging: Boolean,
    val bandwidthMBps: Double,
    val latencyNs: Double
)
