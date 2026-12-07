package com.starryskyehk.ramforge.monitoring

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import com.starryskyehk.ramforge.models.DeviceSnapshot
import com.starryskyehk.ramforge.nativebridge.NativeMemoryBridge

object DeviceInspector {
    @Volatile
    private var cachedGpuName: String? = null

    fun isEmulator(): Boolean {
        return Build.FINGERPRINT.startsWith("generic")
            || Build.FINGERPRINT.lowercase().contains("vbox")
            || Build.FINGERPRINT.lowercase().contains("test-keys")
            || Build.MODEL.contains("Emulator")
            || Build.MODEL.contains("Android SDK built for")
            || Build.HARDWARE.contains("goldfish")
            || Build.HARDWARE.contains("ranchu")
            || Build.PRODUCT.contains("sdk_gphone")
    }

    fun maxRefreshRateHz(context: Context): Int {
        return try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            val rate = display?.refreshRate ?: 60f
            rate.toInt().coerceAtLeast(60)
        } catch (_: Throwable) {
            60
        }
    }

    fun gpuName(): String {
        cachedGpuName?.let { return it }
        val resolved = if (NativeMemoryBridge.isNativeLoaded) {
            runCatching { NativeMemoryBridge.nativeGetGpuRenderer() }.getOrElse { "OpenGL ES GPU" }
        } else {
            "Host JVM"
        }
        cachedGpuName = resolved
        return resolved
    }

    fun snapshot(context: Context): DeviceSnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mi)

        val telemetry = NativeMemoryBridge.readTelemetry()
        val totalBytes = if (mi.totalMem > 0) mi.totalMem else telemetry.memTotalBytes
        val physicalGB = totalBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)

        val mfg = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        val displayModel = if (Build.MODEL.startsWith(mfg, ignoreCase = true)) Build.MODEL else "$mfg ${Build.MODEL}"

        return DeviceSnapshot(
            deviceName = displayModel,
            modelIdentifier = Build.DEVICE,
            modelDisplayName = displayModel,
            systemName = "Android",
            systemVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            physicalMemoryGB = physicalGB,
            processorCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            gpuName = gpuName(),
            maxRefreshRateHz = maxRefreshRateHz(context),
            isSimulator = isEmulator(),
            estimatedJetsamCeilingMB = (totalBytes.toDouble() * 0.72) / (1024.0 * 1024.0),
            osPageSizeBytes = telemetry.osPageSize,
            dalvikHeapMB = am?.memoryClass ?: 256,
            dalvikLargeHeapMB = am?.largeMemoryClass ?: 512
        )
    }
}
