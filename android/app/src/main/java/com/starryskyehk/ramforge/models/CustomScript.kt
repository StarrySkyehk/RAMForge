package com.starryskyehk.ramforge.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.math.min

sealed class ScriptStage {
    data class Alloc(val mb: Int, val touch: TouchPageStrategy? = null, val pattern: AccessPattern? = null) : ScriptStage()
    data class Hold(val seconds: Double) : ScriptStage()
    data class Ramp(val stepMB: Int, val everySeconds: Double, val toMB: Int) : ScriptStage()
    data class Pulse(val peakMB: Int, val highSeconds: Double, val lowSeconds: Double, val cycles: Int) : ScriptStage()
    data class Compute(val cpuPercent: Int, val gpuPercent: Int) : ScriptStage()
    data class Free(val mb: Int?) : ScriptStage()
}

data class ScriptParseError(
    val lineNumber: Int,
    val message: String
)

data class PlannedCurvePoint(
    val timeSeconds: Double,
    val plannedMB: Double
)

data class ScriptParseResult(
    val stages: List<ScriptStage>,
    val errors: List<ScriptParseError>,
    val estimatedDurationSeconds: Double,
    val curvePreview: List<PlannedCurvePoint>
) {
    val isValid: Boolean get() = errors.isEmpty() && stages.isNotEmpty()
}

@Serializable
private data class JsonScriptCommand(
    val action: String,
    val mb: Int? = null,
    val touch: String? = null,
    val pattern: String? = null,
    val seconds: Double? = null,
    val stepMB: Int? = null,
    val everySeconds: Double? = null,
    val toMB: Int? = null,
    val peakMB: Int? = null,
    val highSeconds: Double? = null,
    val lowSeconds: Double? = null,
    val cycles: Int? = null,
    val cpuPercent: Int? = null,
    val gpuPercent: Int? = null
)

object CustomScriptTemplates {
    val stepAndPulseCombo = """
        # Step & Pulse Combo Curve
        ALLOC 128MB touch=page pattern=seqWrite
        HOLD 5s
        RAMP +64MB every 2s to 512MB
        PULSE 768MB high 3s low 2s cycles 4
        CPU 60% GPU 40%
        HOLD 5s
        FREE ALL
    """.trimIndent()

    val sawtoothLeakProbe = """
        # Sawtooth Leak & Fragmentation Curve
        ALLOC 256MB touch=full pattern=mixed
        HOLD 4s
        FREE 128MB
        ALLOC 384MB touch=page pattern=randRead
        HOLD 4s
        FREE ALL
        HOLD 3s
        ALLOC 512MB touch=page pattern=memcpy
        HOLD 5s
        FREE ALL
    """.trimIndent()

    val thermalEnduranceCurve = """
        # Thermal & Compute Joint Endurance
        ALLOC 384MB touch=page pattern=mixed
        CPU 80% GPU 70%
        HOLD 30s
        RAMP +64MB every 5s to 640MB
        HOLD 20s
        CPU 0% GPU 0%
        FREE ALL
    """.trimIndent()

    val jsonExample = """
        [
          {"action": "alloc", "mb": 256, "touch": "page", "pattern": "seqWrite"},
          {"action": "hold", "seconds": 5},
          {"action": "ramp", "stepMB": 64, "everySeconds": 2, "toMB": 512},
          {"action": "pulse", "peakMB": 768, "highSeconds": 2, "lowSeconds": 2, "cycles": 3},
          {"action": "free"}
        ]
    """.trimIndent()
}

object CustomScriptParser {
    private val jsonCodec = Json { ignoreUnknownKeys = true }

    fun parse(source: String): ScriptParseResult {
        val trimmed = source.trim()
        if (trimmed.isEmpty()) {
            return ScriptParseResult(
                stages = emptyList(),
                errors = listOf(ScriptParseError(1, "Script is empty.")),
                estimatedDurationSeconds = 0.0,
                curvePreview = emptyList()
            )
        }
        return if (trimmed.startsWith("[")) parseJson(trimmed) else parseDsl(source)
    }

    private fun parseJson(jsonText: String): ScriptParseResult {
        return try {
            val items = jsonCodec.decodeFromString<List<JsonScriptCommand>>(jsonText)
            val stages = mutableListOf<ScriptStage>()
            val errors = mutableListOf<ScriptParseError>()

            items.forEachIndexed { idx, item ->
                val line = idx + 1
                when (item.action.lowercase()) {
                    "alloc" -> {
                        val mb = max(1, item.mb ?: 64)
                        val touch = item.touch?.let { TouchPageStrategy.parse(it) }
                        val pat = item.pattern?.let { AccessPattern.parse(it) }
                        stages.add(ScriptStage.Alloc(mb, touch, pat))
                    }
                    "hold" -> stages.add(ScriptStage.Hold(max(0.5, item.seconds ?: 5.0)))
                    "ramp" -> stages.add(
                        ScriptStage.Ramp(
                            stepMB = max(1, item.stepMB ?: 64),
                            everySeconds = max(0.2, item.everySeconds ?: 1.0),
                            toMB = max(1, item.toMB ?: 512)
                        )
                    )
                    "pulse" -> stages.add(
                        ScriptStage.Pulse(
                            peakMB = max(1, item.peakMB ?: 512),
                            highSeconds = max(0.5, item.highSeconds ?: 2.0),
                            lowSeconds = max(0.5, item.lowSeconds ?: 2.0),
                            cycles = max(1, item.cycles ?: 3)
                        )
                    )
                    "compute" -> stages.add(
                        ScriptStage.Compute(
                            cpuPercent = (item.cpuPercent ?: 0).coerceIn(0, 100),
                            gpuPercent = (item.gpuPercent ?: 0).coerceIn(0, 100)
                        )
                    )
                    "free" -> stages.add(ScriptStage.Free(item.mb?.let { max(1, it) }))
                    else -> errors.add(ScriptParseError(line, "Unknown JSON action '${item.action}'."))
                }
            }

            val (duration, preview) = simulateCurve(stages)
            ScriptParseResult(stages, errors, duration, preview)
        } catch (e: Exception) {
            ScriptParseResult(
                stages = emptyList(),
                errors = listOf(ScriptParseError(1, "JSON decode error: ${e.message}")),
                estimatedDurationSeconds = 0.0,
                curvePreview = emptyList()
            )
        }
    }

    private fun parseDsl(source: String): ScriptParseResult {
        val stages = mutableListOf<ScriptStage>()
        val errors = mutableListOf<ScriptParseError>()
        val lines = source.lines()

        lines.forEachIndexed { idx, rawLine ->
            val lineNum = idx + 1
            val noComment = rawLine.substringBefore("#").trim()
            if (noComment.isEmpty()) return@forEachIndexed

            val tokens = noComment.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val keyword = tokens.firstOrNull()?.uppercase() ?: return@forEachIndexed

            when (keyword) {
                "ALLOC" -> {
                    val mb = tokens.getOrNull(1)?.let { parseMB(it) }
                    if (mb == null) {
                        errors.add(ScriptParseError(lineNum, "Expected ALLOC <N>MB"))
                        return@forEachIndexed
                    }
                    var touch: TouchPageStrategy? = null
                    var pattern: AccessPattern? = null
                    var badOpt = false
                    for (token in tokens.drop(2)) {
                        val eq = token.indexOf('=')
                        if (eq <= 0) {
                            errors.add(ScriptParseError(lineNum, "Expected key=value option, got '$token'"))
                            badOpt = true
                        } else {
                            val k = token.substring(0, eq).lowercase()
                            val v = token.substring(eq + 1)
                            when (k) {
                                "touch" -> {
                                    val parsed = TouchPageStrategy.parse(v)
                                    if (parsed != null) touch = parsed
                                    else {
                                        errors.add(ScriptParseError(lineNum, "Invalid touch policy '$v'"))
                                        badOpt = true
                                    }
                                }
                                "pattern" -> {
                                    val parsed = AccessPattern.parse(v)
                                    if (parsed != null) pattern = parsed
                                    else {
                                        errors.add(ScriptParseError(lineNum, "Invalid pattern '$v'"))
                                        badOpt = true
                                    }
                                }
                                else -> {
                                    errors.add(ScriptParseError(lineNum, "Unknown option '$k'"))
                                    badOpt = true
                                }
                            }
                        }
                    }
                    if (!badOpt) stages.add(ScriptStage.Alloc(mb, touch, pattern))
                }
                "HOLD" -> {
                    val secs = if (tokens.size == 2) parseSeconds(tokens[1]) else null
                    if (secs == null) {
                        errors.add(ScriptParseError(lineNum, "Expected HOLD <N>s"))
                    } else {
                        stages.add(ScriptStage.Hold(max(0.2, secs)))
                    }
                }
                "RAMP" -> {
                    val step = tokens.getOrNull(1)?.replace("+", "")?.let { parseMB(it) }
                    val every = if (tokens.getOrNull(2)?.equals("every", ignoreCase = true) == true) parseSeconds(tokens.getOrNull(3) ?: "") else null
                    val toMB = if (tokens.getOrNull(4)?.equals("to", ignoreCase = true) == true) parseMB(tokens.getOrNull(5) ?: "") else null
                    if (tokens.size == 6 && step != null && every != null && toMB != null) {
                        stages.add(ScriptStage.Ramp(max(1, step), max(0.2, every), max(1, toMB)))
                    } else {
                        errors.add(ScriptParseError(lineNum, "Expected RAMP +<N>MB every <N>s to <N>MB"))
                    }
                }
                "PULSE" -> {
                    val peak = tokens.getOrNull(1)?.let { parseMB(it) }
                    val high = if (tokens.getOrNull(2)?.equals("high", ignoreCase = true) == true) parseSeconds(tokens.getOrNull(3) ?: "") else null
                    val low = if (tokens.getOrNull(4)?.equals("low", ignoreCase = true) == true) parseSeconds(tokens.getOrNull(5) ?: "") else null
                    val cycles = if (tokens.getOrNull(6)?.equals("cycles", ignoreCase = true) == true) tokens.getOrNull(7)?.toIntOrNull() else null
                    if (tokens.size == 8 && peak != null && high != null && low != null && cycles != null && cycles > 0) {
                        stages.add(ScriptStage.Pulse(peak, max(0.2, high), max(0.2, low), cycles))
                    } else {
                        errors.add(ScriptParseError(lineNum, "Expected PULSE <N>MB high <N>s low <N>s cycles <N>"))
                    }
                }
                "CPU" -> {
                    if (tokens.size == 4 && tokens[2].equals("GPU", ignoreCase = true)) {
                        val cpu = parsePercent(tokens[1])
                        val gpu = parsePercent(tokens[3])
                        if (cpu != null && gpu != null) {
                            stages.add(ScriptStage.Compute(cpu, gpu))
                        } else {
                            errors.add(ScriptParseError(lineNum, "Expected CPU <N>% GPU <N>%"))
                        }
                    } else if (tokens.size == 2) {
                        val cpu = parsePercent(tokens[1])
                        if (cpu != null) stages.add(ScriptStage.Compute(cpu, 0))
                        else errors.add(ScriptParseError(lineNum, "Expected CPU <N>%"))
                    } else {
                        errors.add(ScriptParseError(lineNum, "Expected CPU <N>% [GPU <N>%]"))
                    }
                }
                "GPU" -> {
                    val gpu = if (tokens.size == 2) parsePercent(tokens[1]) else null
                    if (gpu != null) stages.add(ScriptStage.Compute(0, gpu))
                    else errors.add(ScriptParseError(lineNum, "Expected GPU <N>%"))
                }
                "FREE" -> {
                    if (tokens.size != 2) {
                        errors.add(ScriptParseError(lineNum, "Expected FREE <N>MB or FREE ALL"))
                    } else if (tokens[1].equals("ALL", ignoreCase = true)) {
                        stages.add(ScriptStage.Free(null))
                    } else {
                        val mb = parseMB(tokens[1])
                        if (mb != null) stages.add(ScriptStage.Free(mb))
                        else errors.add(ScriptParseError(lineNum, "Expected FREE <N>MB or FREE ALL"))
                    }
                }
                else -> errors.add(ScriptParseError(lineNum, "Unknown command '$keyword'"))
            }
        }

        if (stages.isEmpty() && errors.isEmpty()) {
            errors.add(ScriptParseError(1, "No executable commands found."))
        }

        val (duration, preview) = simulateCurve(stages)
        return ScriptParseResult(stages, errors, duration, preview)
    }

    fun simulateCurve(stages: List<ScriptStage>): Pair<Double, List<PlannedCurvePoint>> {
        var t = 0.0
        var currentMB = 0.0
        val points = mutableListOf(PlannedCurvePoint(0.0, 0.0))

        for (stage in stages) {
            when (stage) {
                is ScriptStage.Alloc -> {
                    currentMB += stage.mb
                    points.add(PlannedCurvePoint(t, currentMB))
                }
                is ScriptStage.Hold -> {
                    t += stage.seconds
                    points.add(PlannedCurvePoint(t, currentMB))
                }
                is ScriptStage.Ramp -> {
                    val target = stage.toMB.toDouble()
                    if (currentMB < target) {
                        var safety = 0
                        while (currentMB < target && safety < 500) {
                            safety++
                            t += stage.everySeconds
                            currentMB = min(target, currentMB + stage.stepMB)
                            points.add(PlannedCurvePoint(t, currentMB))
                        }
                    } else {
                        t += stage.everySeconds
                        points.add(PlannedCurvePoint(t, currentMB))
                    }
                }
                is ScriptStage.Pulse -> {
                    val baseline = currentMB
                    val peak = max(baseline, stage.peakMB.toDouble())
                    repeat(stage.cycles) {
                        points.add(PlannedCurvePoint(t, peak))
                        t += stage.highSeconds
                        points.add(PlannedCurvePoint(t, peak))
                        points.add(PlannedCurvePoint(t, baseline))
                        t += stage.lowSeconds
                        points.add(PlannedCurvePoint(t, baseline))
                    }
                }
                is ScriptStage.Compute -> Unit
                is ScriptStage.Free -> {
                    currentMB = if (stage.mb != null) max(0.0, currentMB - stage.mb) else 0.0
                    points.add(PlannedCurvePoint(t, currentMB))
                }
            }
        }
        return t to points
    }

    private fun parseMB(token: String): Int? {
        val lower = token.lowercase()
        return when {
            lower.endsWith("gb") -> lower.dropLast(2).toDoubleOrNull()?.takeIf { it > 0 }?.let { (it * 1024.0).toInt() }
            lower.endsWith("mb") -> lower.dropLast(2).toIntOrNull()?.takeIf { it > 0 }
            else -> lower.toIntOrNull()?.takeIf { it > 0 }
        }
    }

    private fun parseSeconds(token: String): Double? {
        val lower = token.lowercase()
        return when {
            lower.endsWith("ms") -> lower.dropLast(2).toDoubleOrNull()?.takeIf { it > 0 }?.div(1000.0)
            lower.endsWith("m") -> lower.dropLast(1).toDoubleOrNull()?.takeIf { it > 0 }?.times(60.0)
            lower.endsWith("s") -> lower.dropLast(1).toDoubleOrNull()?.takeIf { it > 0 }
            else -> lower.toDoubleOrNull()?.takeIf { it > 0 }
        }
    }

    private fun parsePercent(token: String): Int? {
        val clean = if (token.endsWith("%")) token.dropLast(1) else token
        return clean.toIntOrNull()?.takeIf { it in 0..100 }
    }
}
