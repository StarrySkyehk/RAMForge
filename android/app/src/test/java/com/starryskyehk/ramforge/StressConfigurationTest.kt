package com.starryskyehk.ramforge

import com.starryskyehk.ramforge.models.AccessPattern
import com.starryskyehk.ramforge.models.StressConfiguration
import com.starryskyehk.ramforge.models.StressMode
import com.starryskyehk.ramforge.models.StressPreset
import com.starryskyehk.ramforge.models.TouchPageStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StressConfigurationTest {
    @Test
    fun jsonAndDeepLinkRoundTrip() {
        val cfg = StressPreset.medium.configuration.copy(
            targetMB = 640,
            threadCount = 4,
            touchStrategy = TouchPageStrategy.fullRandom,
            accessPattern = AccessPattern.memcpyBench
        )
        val json = cfg.toCompactJSON()
        val fromJson = StressConfiguration.fromJSON(json)
        assertEquals(cfg, fromJson)

        val link = cfg.toDeepLinkURL(autoStart = true)
        val parsed = StressConfiguration.fromDeepLinkURL(link)
        assertNotNull(parsed)
        assertTrue(parsed!!.autoStart)
        assertEquals(StressMode.stepRamp, parsed.config.mode)
        assertEquals(640, parsed.config.targetMB)
        assertEquals(4, parsed.config.threadCount)
        assertEquals(TouchPageStrategy.fullRandom, parsed.config.touchStrategy)
        assertEquals(AccessPattern.memcpyBench, parsed.config.accessPattern)
    }

    @Test
    fun deepLinkQueryOverrides() {
        val link = "ramforge://run?mode=pulse&targetMB=512&duration=45&touch=page&pattern=randRead&autostart=0&export=csv"
        val parsed = StressConfiguration.fromDeepLinkURL(link)
        assertNotNull(parsed)
        assertFalse(parsed!!.autoStart)
        assertEquals("csv", parsed.exportFormat)
        assertEquals(StressMode.pulse, parsed.config.mode)
        assertEquals(512, parsed.config.targetMB)
        assertEquals(45, parsed.config.durationSeconds)
        assertEquals(TouchPageStrategy.writePerPage, parsed.config.touchStrategy)
        assertEquals(AccessPattern.randomRead, parsed.config.accessPattern)
    }
}
