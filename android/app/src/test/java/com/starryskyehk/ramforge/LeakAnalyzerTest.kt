package com.starryskyehk.ramforge

import com.starryskyehk.ramforge.engine.LeakAnalyzer
import com.starryskyehk.ramforge.models.LeakVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LeakAnalyzerTest {
    @Test
    fun noLeakFlatBaseline() {
        val analysis = LeakAnalyzer.analyze(listOf(42.0, 42.2, 41.9, 42.1, 42.0, 42.1, 42.0))
        assertEquals(LeakVerdict.noLeak, analysis.verdict)
        assertTrue(abs(analysis.slopeMBPerCycle) < 0.1)
    }

    @Test
    fun minorDriftVerdict() {
        val analysis = LeakAnalyzer.analyze(listOf(40.0, 40.5, 41.1, 41.6, 42.2, 42.7, 43.3, 43.9, 44.5, 45.0))
        assertEquals(LeakVerdict.minorDrift, analysis.verdict)
        assertTrue(analysis.slopeMBPerCycle > 0.25)
    }

    @Test
    fun suspectedLeakLinearRegression() {
        val analysis = LeakAnalyzer.analyze(listOf(50.0, 52.0, 54.1, 56.0, 58.2, 60.1, 62.0, 64.1, 66.0))
        assertEquals(LeakVerdict.suspectedLeak, analysis.verdict)
        assertTrue(analysis.slopeMBPerCycle > 1.8)
        assertTrue(analysis.rSquared > 0.99)
        assertEquals(16.0, analysis.netDeltaMB, 0.1)
    }
}
