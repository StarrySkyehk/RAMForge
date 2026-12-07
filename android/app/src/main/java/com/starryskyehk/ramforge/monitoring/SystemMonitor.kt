package com.starryskyehk.ramforge.monitoring

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.starryskyehk.ramforge.models.DeviceSnapshot
import com.starryskyehk.ramforge.models.MetricSample
import com.starryskyehk.ramforge.nativebridge.NativeMemoryBridge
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
import java.time.Instant

class SystemMonitor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val frameMonitor = FrameRateMonitor()

    private val _latestSample = MutableStateFlow<MetricSample?>(null)
    val latestSample: StateFlow<MetricSample?> = _latestSample.asStateFlow()

    private val _liveSamples = MutableStateFlow<List<MetricSample>>(emptyList())
    val liveSamples: StateFlow<List<MetricSample>> = _liveSamples.asStateFlow()

    private val _deviceSnapshot = MutableStateFlow(DeviceInspector.snapshot(context))
    val deviceSnapshot: StateFlow<DeviceSnapshot> = _deviceSnapshot.asStateFlow()

    @Volatile
    var memoryWarningCount: Int = 0
        private set

    @Volatile
    var criticalPressureCount: Int = 0
        private set

    var onMemoryWarning: (() -> Unit)? = null
    var onCriticalPressure: (() -> Unit)? = null
    var onThermalCritical: (() -> Unit)? = null

    private var externalTargetMB: () -> Double = { 0.0 }
    private var externalAllocatedMB: () -> Double = { 0.0 }
    private var externalBenchmark: () -> Pair<Double, Double> = { 0.0 to 0.0 }
    private var onNewSample: ((MetricSample) -> Unit)? = null

    private var samplerJob: Job? = null
    private var startEpochMs: Long = System.currentTimeMillis()
    private var prevSysTotal: Long = 0L
    private var prevSysIdle: Long = 0L
    private var prevProcTicks: Long = 0L
    private var prevWallNs: Long = 0L
    private var hasPrevTicks: Boolean = false
    private var lastThermalLevel: Int = 0

    fun configureProviders(
        targetMB: () -> Double,
        allocatedMB: () -> Double,
        benchmark: () -> Pair<Double, Double>,
        onSample: (MetricSample) -> Unit
    ) {
        this.externalTargetMB = targetMB
        this.externalAllocatedMB = allocatedMB
        this.externalBenchmark = benchmark
        this.onNewSample = onSample
    }

    fun resetSessionClock() {
        startEpochMs = System.currentTimeMillis()
        memoryWarningCount = 0
        criticalPressureCount = 0
        _liveSamples.value = emptyList()
    }

    fun start(intervalSeconds: Double = 0.5) {
        stop()
        val snap = DeviceInspector.snapshot(context)
        _deviceSnapshot.value = snap
        frameMonitor.start(snap.maxRefreshRateHz)

        val intervalMs = (intervalSeconds.coerceIn(0.2, 2.0) * 1000.0).toLong()
        samplerJob = scope.launch {
            while (isActive) {
                sampleNow()
                delay(intervalMs)
            }
        }
    }

    fun updateSamplingInterval(intervalSeconds: Double) {
        start(intervalSeconds)
    }

    fun stop() {
        samplerJob?.cancel()
        samplerJob = null
        frameMonitor.stop()
    }

    @Suppress("DEPRECATION")
    fun handleTrimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> {
                criticalPressureCount += 1
                memoryWarningCount += 1
                onCriticalPressure?.invoke()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> {
                memoryWarningCount += 1
                onMemoryWarning?.invoke()
            }
        }
    }

    fun handleLowMemory() {
        memoryWarningCount += 1
        criticalPressureCount += 1
        onCriticalPressure?.invoke()
    }

    fun sampleNow() {
        val raw = NativeMemoryBridge.readTelemetry()
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mi)

        val mb = 1024.0 * 1024.0
        val pssMB = raw.pssBytes / mb
        val rssMB = raw.rssBytes / mb
        val vszMB = raw.vszBytes / mb
        val swapPssMB = raw.swapPssBytes / mb
        val swapUsedMB = raw.swapUsedBytes / mb
        val sysCompMB = raw.swapCachedBytes / mb

        val sysAvailBytes = if (raw.memAvailableBytes > 0) raw.memAvailableBytes else mi.availMem
        val sysAvailMB = sysAvailBytes / mb

        val nowNs = System.nanoTime()
        var sysCpuPct = 0.0
        var appCpuPct = 0.0
        if (hasPrevTicks && raw.isValid) {
            val dTotal = (raw.sysCpuTotalTicks - prevSysTotal).coerceAtLeast(0L)
            val dIdle = (raw.sysCpuIdleTicks - prevSysIdle).coerceAtLeast(0L)
            if (dTotal > 0L) {
                sysCpuPct = (((dTotal - dIdle).toDouble() / dTotal.toDouble()) * 100.0).coerceIn(0.0, 100.0)
            }

            val dProc = (raw.procCpuTicks - prevProcTicks).coerceAtLeast(0L)
            val dWallSec = ((nowNs - prevWallNs).toDouble() / 1_000_000_000.0).coerceAtLeast(0.001)
            val procCpuSec = dProc.toDouble() / raw.clockTicksPerSecond.toDouble()
            val maxCoresPct = _deviceSnapshot.value.processorCount * 100.0
            appCpuPct = ((procCpuSec / dWallSec) * 100.0).coerceIn(0.0, maxCoresPct)
        }
        prevSysTotal = raw.sysCpuTotalTicks
        prevSysIdle = raw.sysCpuIdleTicks
        prevProcTicks = raw.procCpuTicks
        prevWallNs = nowNs
        hasPrevTicks = true

        val frame = frameMonitor.consumeDelta()
        val (batPct, charging, tempC) = readBatteryInfo()
        val thermalLvl = readThermalLevel(tempC)

        if (thermalLvl >= 3 && lastThermalLevel < 3) {
            onThermalCritical?.invoke()
        }
        lastThermalLevel = thermalLvl

        val bench = externalBenchmark()
        val elapsed = (System.currentTimeMillis() - startEpochMs) / 1000.0

        val sample = MetricSample(
            timestamp = Instant.now().toString(),
            elapsedSeconds = elapsed.coerceAtLeast(0.0),
            targetMB = externalTargetMB(),
            allocatedMB = externalAllocatedMB(),
            footprintMB = pssMB,
            rssMB = rssMB,
            vszMB = vszMB,
            appCompressedMB = swapPssMB,
            procAvailableMB = sysAvailMB, // Headroom driven by MemAvailable on Android native C heaps
            sysAvailableMB = sysAvailMB,
            sysCompressedMB = sysCompMB,
            swapUsedMB = swapUsedMB,
            pageoutsDelta = 0L,
            appCPUPercent = appCpuPct,
            sysCPUPercent = sysCpuPct,
            fps = frame.fps,
            frameTimeMs = frame.frameTimeMs,
            droppedFramesDelta = frame.droppedDelta,
            jankCountDelta = frame.jankDelta,
            thermalLevel = thermalLvl,
            temperatureC = tempC,
            batteryPercent = batPct,
            batteryCharging = charging,
            bandwidthMBps = bench.first,
            latencyNs = bench.second
        )

        _latestSample.value = sample
        val updated = (_liveSamples.value + sample).let { list ->
            if (list.size > 240) list.takeLast(240) else list
        }
        _liveSamples.value = updated
        onNewSample?.invoke(sample)
    }

    private fun readBatteryInfo(): Triple<Double, Boolean, Double> {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1

            val pct = if (level >= 0 && scale > 0) (level.toDouble() / scale.toDouble()) * 100.0 else -1.0
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val tempC = if (tempTenths > 0) tempTenths / 10.0 else -1.0
            Triple(pct, charging, tempC)
        } catch (_: Throwable) {
            Triple(-1.0, false, -1.0)
        }
    }

    private fun readThermalLevel(tempC: Double): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                return when (pm.currentThermalStatus) {
                    PowerManager.THERMAL_STATUS_NONE, PowerManager.THERMAL_STATUS_LIGHT -> 0
                    PowerManager.THERMAL_STATUS_MODERATE -> 1
                    PowerManager.THERMAL_STATUS_SEVERE -> 2
                    PowerManager.THERMAL_STATUS_CRITICAL,
                    PowerManager.THERMAL_STATUS_EMERGENCY,
                    PowerManager.THERMAL_STATUS_SHUTDOWN -> 3
                    else -> 0
                }
            }
        }
        return when {
            tempC >= 46.0 -> 3
            tempC >= 42.0 -> 2
            tempC >= 37.0 -> 1
            else -> 0
        }
    }
}
