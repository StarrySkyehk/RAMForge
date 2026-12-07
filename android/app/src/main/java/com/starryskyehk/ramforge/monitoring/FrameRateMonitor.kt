package com.starryskyehk.ramforge.monitoring

import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.floor

class FrameRateMonitor {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val lock = Any()

    private var lastFrameNs: Long = 0L
    private var expectedFrameNs: Double = 1_000_000_000.0 / 60.0
    private var currentFPS: Double = 60.0
    private var currentFrameTimeMs: Double = 16.67
    private var pendingDropped: Int = 0
    private var pendingJanks: Int = 0

    private val callback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running.get()) return
            onFrame(frameTimeNanos)
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun start(maxRefreshRateHz: Int = 60) {
        if (running.getAndSet(true)) return
        val hz = maxRefreshRateHz.coerceAtLeast(60)
        synchronized(lock) {
            expectedFrameNs = 1_000_000_000.0 / hz.toDouble()
            currentFPS = hz.toDouble()
            currentFrameTimeMs = expectedFrameNs / 1_000_000.0
            lastFrameNs = 0L
            pendingDropped = 0
            pendingJanks = 0
        }
        mainHandler.post {
            if (running.get()) {
                Choreographer.getInstance().postFrameCallback(callback)
            }
        }
    }

    fun stop() {
        running.set(false)
        mainHandler.post {
            Choreographer.getInstance().removeFrameCallback(callback)
        }
    }

    private fun onFrame(frameTimeNanos: Long) {
        synchronized(lock) {
            if (lastFrameNs == 0L) {
                lastFrameNs = frameTimeNanos
                return
            }
            val dtNs = (frameTimeNanos - lastFrameNs).toDouble()
            lastFrameNs = frameTimeNanos
            if (dtNs <= 0.0 || dtNs > 2_000_000_000.0) return

            val instantFPS = (1_000_000_000.0 / dtNs).coerceIn(1.0, 144.0)
            currentFPS = currentFPS * 0.7 + instantFPS * 0.3
            currentFrameTimeMs = dtNs / 1_000_000.0

            val ratio = dtNs / expectedFrameNs
            if (ratio > 1.5) {
                val dropped = (floor(ratio).toInt() - 1).coerceAtLeast(1)
                pendingDropped += dropped
                if (ratio > 1.8 || currentFrameTimeMs > 35.0) {
                    pendingJanks += 1
                }
            }
        }
    }

    data class FrameDelta(
        val fps: Double,
        val frameTimeMs: Double,
        val droppedDelta: Int,
        val jankDelta: Int
    )

    fun consumeDelta(): FrameDelta = synchronized(lock) {
        val delta = FrameDelta(currentFPS, currentFrameTimeMs, pendingDropped, pendingJanks)
        pendingDropped = 0
        pendingJanks = 0
        delta
    }
}
