package com.starryskyehk.ramforge.engine

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class CPUBurner {
    private val running = AtomicBoolean(false)
    private val intensityPercent = AtomicInteger(50)

    @Volatile
    var blackhole: Double = 0.0

    fun start(workers: Int, intensity: Int) {
        val clampedWorkers = workers.coerceIn(1, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
        intensityPercent.set(intensity.coerceIn(5, 100))
        if (running.getAndSet(true)) return

        repeat(clampedWorkers) { idx ->
            Thread({
                var x = 1.000123 + idx * 0.001
                var y = (idx + 1L) * -7046029254386353131L
                while (running.get()) {
                    val pct = intensityPercent.get().coerceIn(5, 100)
                    val quantumNs = 50_000_000L
                    val activeNs = (quantumNs * pct) / 100L
                    val restMs = ((quantumNs - activeNs) / 1_000_000L).coerceAtLeast(0L)

                    val start = System.nanoTime()
                    while (System.nanoTime() - start < activeNs && running.get()) {
                        for (i in 0 until 256) {
                            x = x * 1.0000013 + 0.0000007
                            if (x > 1e6) x -= 1e6
                            y = y xor (y ushr 12)
                            y = y xor (y shl 25)
                            y = y xor (y ushr 27)
                            y *= 2685821657736338717L
                        }
                    }
                    if (restMs > 0L) {
                        runCatching { Thread.sleep(restMs) }
                    }
                }
                blackhole = x + y.toDouble()
            }, "RAMForge-CPU-$idx").apply {
                priority = Thread.NORM_PRIORITY
                start()
            }
        }
    }

    fun updateIntensity(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        if (clamped == 0) {
            stop()
        } else {
            intensityPercent.set(clamped)
        }
    }

    fun stop() {
        running.set(false)
    }
}
