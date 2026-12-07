package com.starryskyehk.ramforge.engine

import com.starryskyehk.ramforge.nativebridge.NativeMemoryBridge
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class GPUBurner {
    private val running = AtomicBoolean(false)
    private val intensityPercent = AtomicInteger(50)
    private val bufferSizeMB = AtomicInteger(64)

    val isAvailable: Boolean
        get() = NativeMemoryBridge.isNativeLoaded

    fun start(bufferMB: Int, intensity: Int) {
        if (!isAvailable) return
        bufferSizeMB.set(bufferMB.coerceIn(8, 256))
        intensityPercent.set(intensity.coerceIn(5, 100))
        if (running.getAndSet(true)) return

        Thread({
            try {
                while (running.get()) {
                    val pct = intensityPercent.get().coerceIn(5, 100)
                    val buf = bufferSizeMB.get()
                    val iter = (pct * 2).coerceAtLeast(8)
                    val ok = NativeMemoryBridge.nativeGpuComputePass(buf, iter)
                    if (ok == 0) {
                        running.set(false)
                        break
                    }
                    val sleepMs = ((100 - pct) * 4L).coerceAtLeast(2L)
                    runCatching { Thread.sleep(sleepMs) }
                }
            } finally {
                NativeMemoryBridge.nativeGpuRelease()
            }
        }, "RAMForge-GLES-Compute").start()
    }

    fun updateIntensity(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        if (clamped == 0) stop() else intensityPercent.set(clamped)
    }

    fun stop() {
        running.set(false)
    }
}
