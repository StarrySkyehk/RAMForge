package com.starryskyehk.ramforge

import com.starryskyehk.ramforge.models.CustomScriptParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomScriptParserTest {
    @Test
    fun dslValidParsingAndCurvePreview() {
        val dsl = """
            # Comment line
            ALLOC 128MB touch=page pattern=seqWrite
            HOLD 5s
            RAMP +64MB every 2s to 256MB
            PULSE 512MB high 3s low 2s cycles 2
            CPU 60% GPU 40%
            FREE ALL
        """.trimIndent()

        val res = CustomScriptParser.parse(dsl)
        assertTrue(res.isValid)
        assertTrue(res.errors.isEmpty())
        assertEquals(6, res.stages.size)
        assertTrue(res.estimatedDurationSeconds > 15.0)
        assertTrue(res.curvePreview.size > 5)
        assertEquals(0.0, res.curvePreview.last().plannedMB, 0.001)
    }

    @Test
    fun jsonValidParsing() {
        val json = """
            [
              {"action": "alloc", "mb": 256, "touch": "full", "pattern": "mixed"},
              {"action": "hold", "seconds": 4},
              {"action": "free", "mb": 128}
            ]
        """.trimIndent()

        val res = CustomScriptParser.parse(json)
        assertTrue(res.isValid)
        assertEquals(3, res.stages.size)
        assertEquals(128.0, res.curvePreview.last().plannedMB, 0.001)
    }

    @Test
    fun syntaxErrorLineReporting() {
        val bad = """
            ALLOC 128MB
            BADCMD 999
            HOLD oops
        """.trimIndent()

        val res = CustomScriptParser.parse(bad)
        assertFalse(res.isValid)
        assertEquals(listOf(2, 3), res.errors.map { it.lineNumber })
    }
}
