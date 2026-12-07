package com.starryskyehk.ramforge.engine

import com.starryskyehk.ramforge.models.LeakAnalysis
import com.starryskyehk.ramforge.models.LeakVerdict
import kotlin.math.sqrt

object LeakAnalyzer {
    fun analyze(baselinesMB: List<Double>): LeakAnalysis {
        val n = baselinesMB.size
        if (n < 2) {
            return LeakAnalysis(
                baselinesMB = baselinesMB,
                slopeMBPerCycle = 0.0,
                rSquared = 0.0,
                netDeltaMB = 0.0,
                verdict = LeakVerdict.noLeak
            )
        }

        val meanX = (0 until n).sum().toDouble() / n.toDouble()
        val meanY = baselinesMB.sum() / n.toDouble()

        var sumXX = 0.0
        var sumXY = 0.0
        var sumYY = 0.0
        for (i in 0 until n) {
            val dx = i.toDouble() - meanX
            val dy = baselinesMB[i] - meanY
            sumXX += dx * dx
            sumXY += dx * dy
            sumYY += dy * dy
        }

        val slope = if (sumXX > 0.0) sumXY / sumXX else 0.0
        val rSquared = if (sumXX > 0.0 && sumYY > 0.0) {
            val r = sumXY / sqrt(sumXX * sumYY)
            (r * r).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

        val netDelta = baselinesMB.last() - baselinesMB.first()
        val verdict = when {
            slope >= 1.0 && (rSquared >= 0.45 || netDelta >= 12.0) -> LeakVerdict.suspectedLeak
            slope >= 0.25 && netDelta >= 4.0 -> LeakVerdict.minorDrift
            else -> LeakVerdict.noLeak
        }

        return LeakAnalysis(
            baselinesMB = baselinesMB,
            slopeMBPerCycle = slope,
            rSquared = rSquared,
            netDeltaMB = netDelta,
            verdict = verdict
        )
    }
}
