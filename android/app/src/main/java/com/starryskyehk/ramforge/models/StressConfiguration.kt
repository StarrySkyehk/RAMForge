package com.starryskyehk.ramforge.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import kotlin.math.min

@Serializable
enum class StressMode(val rawValue: String) {
    fixed("fixed"),
    stepRamp("stepRamp"),
    pulse("pulse"),
    endurance("endurance"),
    leakDetection("leakDetection"),
    fragmentation("fragmentation"),
    lowMemoryBehavior("lowMemoryBehavior"),
    oomBoundary("oomBoundary"),
    customScript("customScript");

    val localizationKey: String get() = "mode.$rawValue"
    val descriptionKey: String get() = "mode.desc.$rawValue"
}

@Serializable
enum class BlockSizeStrategy(val rawValue: String) {
    small64KB("small64KB"),
    medium2MB("medium2MB"),
    large32MB("large32MB"),
    mixed("mixed"),
    custom("custom");

    val localizationKey: String get() = "block.$rawValue"

    fun nextChunkSizeBytes(customKB: Int, remainingBytes: Long): Int {
        val customBytes = customKB.coerceIn(16, 512 * 1024).toLong() * 1024L
        val maxRem = min(remainingBytes, Int.MAX_VALUE.toLong()).toInt()
        return when (this) {
            small64KB -> min(64 * 1024, maxRem)
            medium2MB -> min(2 * 1024 * 1024, maxRem)
            large32MB -> min(32 * 1024 * 1024, maxRem)
            custom -> min(customBytes.toInt(), maxRem)
            mixed -> {
                val palette = intArrayOf(
                    64 * 1024,
                    512 * 1024,
                    2 * 1024 * 1024,
                    8 * 1024 * 1024,
                    16 * 1024 * 1024
                )
                min(palette.random(), maxRem)
            }
        }
    }
}

@Serializable
enum class AllocatorKind(val rawValue: String, val nativeId: Int) {
    malloc("malloc", 0),
    posixMemalign("posixMemalign", 1),
    mmap("mmap", 2);

    val localizationKey: String get() = "alloc.$rawValue"
}

@Serializable
enum class TouchPageStrategy(val rawValue: String, val nativeId: Int) {
    none("none", 0),
    writePerPage("writePerPage", 1),
    fullRandom("fullRandom", 2),
    zeroFill("zeroFill", 3);

    val localizationKey: String get() = "touch.$rawValue"

    companion object {
        fun parse(token: String): TouchPageStrategy? = when (token.lowercase()) {
            "none", "virtual" -> none
            "page", "writeperpage", "perpage", "per-page" -> writePerPage
            "full", "fullrandom", "random" -> fullRandom
            "zero", "zerofill", "memset0" -> zeroFill
            else -> null
        }
    }
}

@Serializable
enum class AccessPattern(val rawValue: String, val nativeId: Int) {
    idleHold("idleHold", 0),
    sequentialWrite("sequentialWrite", 1),
    randomRead("randomRead", 2),
    memcpyBench("memcpyBench", 3),
    memsetBench("memsetBench", 4),
    mixedRW("mixedRW", 5);

    val localizationKey: String get() = "rw.$rawValue"

    companion object {
        fun parse(token: String): AccessPattern? = when (token.lowercase()) {
            "idle", "idlehold", "hold" -> idleHold
            "seqwrite", "sequentialwrite", "seq" -> sequentialWrite
            "randread", "randomread", "rand" -> randomRead
            "memcpy", "memcpybench" -> memcpyBench
            "memset", "memsetbench" -> memsetBench
            "mixed", "mixedrw" -> mixedRW
            else -> null
        }
    }
}

@Serializable
data class StressConfiguration(
    var name: String = "Custom Run",
    var mode: StressMode = StressMode.fixed,
    var targetMB: Int = 256,
    var durationSeconds: Int = 60,
    var stepIncrementMB: Int = 64,
    var stepIntervalSeconds: Double = 2.0,
    var pulseBaselineMB: Int = 128,
    var pulsePeakMB: Int = 512,
    var pulseHighSeconds: Double = 3.0,
    var pulseLowSeconds: Double = 2.0,
    var pulseCycles: Int = 6,
    var enduranceRetouchIntervalSeconds: Double = 15.0,
    var leakCycles: Int = 15,
    var leakChunkMB: Int = 64,
    var leakSettleSeconds: Double = 1.0,
    var leakSimulateDemo: Boolean = false,
    var fragRounds: Int = 10,
    var fragProbeMB: Int = 32,
    var blockSizeStrategy: BlockSizeStrategy = BlockSizeStrategy.medium2MB,
    var customBlockSizeKB: Int = 1024,
    var allocator: AllocatorKind = AllocatorKind.malloc,
    var touchStrategy: TouchPageStrategy = TouchPageStrategy.writePerPage,
    var threadCount: Int = 2,
    var accessPattern: AccessPattern = AccessPattern.sequentialWrite,
    var enableCPUStress: Boolean = false,
    var cpuIntensityPercent: Int = 60,
    var enableGPUStress: Boolean = false,
    var gpuIntensityPercent: Int = 50,
    var gpuBufferMB: Int = 64,
    var safetyStopOnMemoryWarning: Boolean = true,
    var safetyStopOnCriticalPressure: Boolean = true,
    var safetyMinHeadroomMB: Int = 128,
    var safetyStopOnThermalCritical: Boolean = true,
    var oomSafeMode: Boolean = true,
    var customScriptText: String = CustomScriptTemplates.stepAndPulseCombo
) {
    fun toCompactJSON(): String = compactJson.encodeToString(this)

    fun toPrettyJSON(): String = prettyJson.encodeToString(this)

    fun toDeepLinkURL(autoStart: Boolean = true): String {
        val rawBytes = toCompactJSON().toByteArray(Charsets.UTF_8)
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(rawBytes)
        return "ramforge://run?mode=${mode.rawValue}&targetMB=$targetMB&duration=$durationSeconds&autostart=${if (autoStart) "1" else "0"}&config=$b64"
    }

    companion object {
        private val compactJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        private val prettyJson = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

        fun fromJSON(jsonString: String): StressConfiguration? {
            return runCatching { compactJson.decodeFromString<StressConfiguration>(jsonString) }.getOrNull()
        }

        data class ParsedDeepLink(
            val config: StressConfiguration,
            val autoStart: Boolean,
            val exportFormat: String?
        )

        fun fromDeepLinkURL(urlString: String): ParsedDeepLink? {
            val trimmed = urlString.trim()
            if (!trimmed.lowercase().startsWith("ramforge://run")) return null
            val query = trimmed.substringAfter("?", "")
            val map = mutableMapOf<String, String>()
            if (query.isNotEmpty()) {
                for (pair in query.split("&")) {
                    val idx = pair.indexOf('=')
                    if (idx > 0) {
                        val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8").lowercase()
                        val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                        map[k] = v
                    }
                }
            }

            var cfg = StressConfiguration()
            map["config"]?.let { b64 ->
                runCatching {
                    val decodedBytes = Base64.getUrlDecoder().decode(b64)
                    val decoded = fromJSON(String(decodedBytes, Charsets.UTF_8))
                    if (decoded != null) cfg = decoded
                }
            }

            map["preset"]?.let { presetRaw ->
                StressPreset.entries.firstOrNull { it.rawValue.equals(presetRaw, ignoreCase = true) }?.let {
                    cfg = it.configuration
                }
            }
            map["mode"]?.let { modeRaw ->
                StressMode.entries.firstOrNull { it.rawValue.equals(modeRaw, ignoreCase = true) }?.let {
                    cfg = cfg.copy(mode = it)
                }
            }
            map["targetmb"]?.toIntOrNull()?.let { cfg = cfg.copy(targetMB = it.coerceAtLeast(1)) }
            map["duration"]?.toIntOrNull()?.let { cfg = cfg.copy(durationSeconds = it.coerceAtLeast(1)) }
            map["stepmb"]?.toIntOrNull()?.let { cfg = cfg.copy(stepIncrementMB = it.coerceAtLeast(1)) }
            map["stepinterval"]?.toDoubleOrNull()?.let { cfg = cfg.copy(stepIntervalSeconds = it.coerceAtLeast(0.2)) }
            map["threads"]?.toIntOrNull()?.let { cfg = cfg.copy(threadCount = it.coerceIn(1, 16)) }
            map["touch"]?.let { TouchPageStrategy.parse(it)?.let { parsed -> cfg = cfg.copy(touchStrategy = parsed) } }
            map["pattern"]?.let { AccessPattern.parse(it)?.let { parsed -> cfg = cfg.copy(accessPattern = parsed) } }
            map["blocksize"]?.let { raw ->
                BlockSizeStrategy.entries.firstOrNull { it.rawValue.equals(raw, ignoreCase = true) }?.let {
                    cfg = cfg.copy(blockSizeStrategy = it)
                }
            }
            map["oomsafe"]?.let { v ->
                cfg = cfg.copy(oomSafeMode = v == "1" || v.equals("true", ignoreCase = true))
            }

            val autoStart = map["autostart"]?.let { it != "0" && !it.equals("false", ignoreCase = true) } ?: true
            val exportFormat = map["export"]
            return ParsedDeepLink(cfg, autoStart, exportFormat)
        }
    }
}
