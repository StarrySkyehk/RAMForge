package com.starryskyehk.ramforge.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.starryskyehk.ramforge.engine.MemoryStressEngine
import com.starryskyehk.ramforge.localization.LocalizationManager
import com.starryskyehk.ramforge.models.AccessPattern
import com.starryskyehk.ramforge.models.AllocatorKind
import com.starryskyehk.ramforge.models.BlockSizeStrategy
import com.starryskyehk.ramforge.models.CustomScriptParser
import com.starryskyehk.ramforge.models.CustomScriptTemplates
import com.starryskyehk.ramforge.models.StressConfiguration
import com.starryskyehk.ramforge.models.StressMode
import com.starryskyehk.ramforge.models.StressPreset
import com.starryskyehk.ramforge.models.TouchPageStrategy
import com.starryskyehk.ramforge.ui.components.ScriptPreviewChart
import com.starryskyehk.ramforge.ui.theme.CoralRed
import com.starryskyehk.ramforge.ui.theme.CyanAccent
import com.starryskyehk.ramforge.ui.theme.EmeraldAccent
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun StressScreen(
    engine: MemoryStressEngine,
    l10n: LocalizationManager,
    onStarted: () -> Unit
) {
    val context = LocalContext.current
    val cfg by engine.activeConfiguration.collectAsState()
    val engineState by engine.state.collectAsState()

    var showScriptDialog by remember { mutableStateOf(false) }
    var showUnsafeOOMDialog by remember { mutableStateOf(false) }
    var feedbackMsg by remember { mutableStateOf<String?>(null) }

    fun update(block: (StressConfiguration) -> StressConfiguration) {
        engine.updateConfiguration(block(cfg))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(l10n.t("stress.title"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        // Presets
        SectionCard(title = l10n.t("stress.presets")) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StressPreset.entries.forEach { preset ->
                    Surface(
                        onClick = { engine.loadPreset(preset) },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                            Text(l10n.t(preset.localizationKey), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text(preset.badgeText, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Mode Picker
        SectionCard(title = l10n.t("stress.mode")) {
            EnumDropdown(
                label = l10n.t("stress.mode"),
                selected = cfg.mode,
                options = StressMode.entries,
                labelProvider = { l10n.t(it.localizationKey) },
                onSelect = { m -> update { it.copy(mode = m) } }
            )
            Text(
                l10n.t(cfg.mode.descriptionKey),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Mode Parameters
        SectionCard(title = l10n.t("stress.parameters")) {
            when (cfg.mode) {
                StressMode.fixed -> {
                    TargetMBControl(cfg, l10n) { mb -> update { it.copy(targetMB = mb) } }
                    DurationControl(cfg, l10n, false) { sec -> update { it.copy(durationSeconds = sec) } }
                }
                StressMode.stepRamp -> {
                    TargetMBControl(cfg, l10n) { mb -> update { it.copy(targetMB = mb) } }
                    IntStepperRow(l10n.t("param.step_inc_mb"), "+${cfg.stepIncrementMB} MB", cfg.stepIncrementMB, 16, 1024, 16) { v ->
                        update { it.copy(stepIncrementMB = v) }
                    }
                    DoubleStepperRow(l10n.t("param.step_interval_sec"), String.format(Locale.US, "%.1fs", cfg.stepIntervalSeconds), cfg.stepIntervalSeconds, 0.5, 30.0, 0.5) { v ->
                        update { it.copy(stepIntervalSeconds = v) }
                    }
                    DurationControl(cfg, l10n, false) { sec -> update { it.copy(durationSeconds = sec) } }
                }
                StressMode.pulse -> {
                    IntStepperRow(l10n.t("param.pulse_base_mb"), "${cfg.pulseBaselineMB} MB", cfg.pulseBaselineMB, 0, 4096, 32) { v -> update { it.copy(pulseBaselineMB = v) } }
                    IntStepperRow(l10n.t("param.pulse_peak_mb"), "${cfg.pulsePeakMB} MB", cfg.pulsePeakMB, 64, 12288, 64) { v -> update { it.copy(pulsePeakMB = v) } }
                    DoubleStepperRow(l10n.t("param.pulse_high_sec"), String.format(Locale.US, "%.1fs", cfg.pulseHighSeconds), cfg.pulseHighSeconds, 0.5, 30.0, 0.5) { v -> update { it.copy(pulseHighSeconds = v) } }
                    DoubleStepperRow(l10n.t("param.pulse_low_sec"), String.format(Locale.US, "%.1fs", cfg.pulseLowSeconds), cfg.pulseLowSeconds, 0.5, 30.0, 0.5) { v -> update { it.copy(pulseLowSeconds = v) } }
                    IntStepperRow(l10n.t("param.pulse_cycles"), "${cfg.pulseCycles}", cfg.pulseCycles, 1, 100, 1) { v -> update { it.copy(pulseCycles = v) } }
                }
                StressMode.endurance -> {
                    TargetMBControl(cfg, l10n) { mb -> update { it.copy(targetMB = mb) } }
                    DurationControl(cfg, l10n, true) { sec -> update { it.copy(durationSeconds = sec) } }
                    DoubleStepperRow(l10n.t("param.retouch_sec"), String.format(Locale.US, "%.0fs", cfg.enduranceRetouchIntervalSeconds), cfg.enduranceRetouchIntervalSeconds, 5.0, 120.0, 5.0) { v ->
                        update { it.copy(enduranceRetouchIntervalSeconds = v) }
                    }
                }
                StressMode.leakDetection -> {
                    IntStepperRow(l10n.t("param.leak_cycles"), "${cfg.leakCycles}", cfg.leakCycles, 5, 60, 1) { v -> update { it.copy(leakCycles = v) } }
                    IntStepperRow(l10n.t("param.leak_chunk_mb"), "${cfg.leakChunkMB} MB", cfg.leakChunkMB, 16, 512, 16) { v -> update { it.copy(leakChunkMB = v) } }
                    DoubleStepperRow(l10n.t("param.leak_settle_sec"), String.format(Locale.US, "%.1fs", cfg.leakSettleSeconds), cfg.leakSettleSeconds, 0.5, 10.0, 0.5) { v -> update { it.copy(leakSettleSeconds = v) } }
                    SwitchRow(l10n.t("param.leak_sim_demo"), cfg.leakSimulateDemo) { v -> update { it.copy(leakSimulateDemo = v) } }
                }
                StressMode.fragmentation -> {
                    TargetMBControl(cfg, l10n) { mb -> update { it.copy(targetMB = mb) } }
                    IntStepperRow(l10n.t("param.frag_rounds"), "${cfg.fragRounds}", cfg.fragRounds, 2, 50, 1) { v -> update { it.copy(fragRounds = v) } }
                    IntStepperRow(l10n.t("param.frag_probe_mb"), "${cfg.fragProbeMB} MB", cfg.fragProbeMB, 4, 256, 4) { v -> update { it.copy(fragProbeMB = v) } }
                }
                StressMode.lowMemoryBehavior -> {
                    TargetMBControl(cfg, l10n) { mb -> update { it.copy(targetMB = mb) } }
                    IntStepperRow(l10n.t("param.step_inc_mb"), "+${cfg.stepIncrementMB} MB", cfg.stepIncrementMB, 16, 512, 16) { v -> update { it.copy(stepIncrementMB = v) } }
                    DoubleStepperRow(l10n.t("param.step_interval_sec"), String.format(Locale.US, "%.1fs", cfg.stepIntervalSeconds), cfg.stepIntervalSeconds, 0.5, 15.0, 0.5) { v -> update { it.copy(stepIntervalSeconds = v) } }
                }
                StressMode.oomBoundary -> {
                    IntStepperRow(l10n.t("param.step_inc_mb"), "+${cfg.stepIncrementMB} MB", cfg.stepIncrementMB, 16, 64, 16) { v -> update { it.copy(stepIncrementMB = v) } }
                    DoubleStepperRow(l10n.t("param.step_interval_sec"), String.format(Locale.US, "%.1fs", cfg.stepIntervalSeconds), cfg.stepIntervalSeconds, 0.3, 5.0, 0.2) { v -> update { it.copy(stepIntervalSeconds = v) } }
                    SwitchRow(l10n.t("param.oom_safe_mode"), cfg.oomSafeMode) { next ->
                        if (!next) showUnsafeOOMDialog = true else update { it.copy(oomSafeMode = true) }
                    }
                }
                StressMode.customScript -> {
                    val parsed = remember(cfg.customScriptText) { CustomScriptParser.parse(cfg.customScriptText) }
                    OutlinedButton(onClick = { showScriptDialog = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(l10n.t("stress.edit_script"))
                    }
                    if (parsed.isValid) {
                        Text(
                            l10n.f("script.syntax_ok", parsed.stages.count(), parsed.estimatedDurationSeconds),
                            fontSize = 12.sp,
                            color = EmeraldAccent
                        )
                    } else {
                        parsed.errors.firstOrNull()?.let { err ->
                            Text("Line ${err.lineNumber}: ${err.message}", fontSize = 12.sp, color = CoralRed)
                        }
                    }
                }
            }
        }

        // Allocation & Touch Strategy
        SectionCard(title = l10n.t("stress.memory_strategy")) {
            EnumDropdown(l10n.t("param.block_size"), cfg.blockSizeStrategy, BlockSizeStrategy.entries, { l10n.t(it.localizationKey) }) { v ->
                update { it.copy(blockSizeStrategy = v) }
            }
            if (cfg.blockSizeStrategy == BlockSizeStrategy.custom) {
                IntStepperRow(l10n.t("param.custom_block_kb"), "${cfg.customBlockSizeKB} KB", cfg.customBlockSizeKB, 16, 65536, 128) { v ->
                    update { it.copy(customBlockSizeKB = v) }
                }
            }
            EnumDropdown(l10n.t("param.allocator"), cfg.allocator, AllocatorKind.entries, { l10n.t(it.localizationKey) }) { v ->
                update { it.copy(allocator = v) }
            }
            EnumDropdown(l10n.t("param.touch_strategy"), cfg.touchStrategy, TouchPageStrategy.entries, { l10n.t(it.localizationKey) }) { v ->
                update { it.copy(touchStrategy = v) }
            }
        }

        // Concurrency & R/W Pattern
        SectionCard(title = l10n.t("stress.concurrency_rw")) {
            IntStepperRow(l10n.t("param.threads"), "${cfg.threadCount}", cfg.threadCount, 1, 16, 1) { v ->
                update { it.copy(threadCount = v) }
            }
            EnumDropdown(l10n.t("param.access_pattern"), cfg.accessPattern, AccessPattern.entries, { l10n.t(it.localizationKey) }) { v ->
                update { it.copy(accessPattern = v) }
            }
        }

        // Joint CPU & GPU
        SectionCard(title = l10n.t("stress.joint_compute")) {
            SwitchRow(l10n.t("param.enable_cpu"), cfg.enableCPUStress) { v -> update { it.copy(enableCPUStress = v) } }
            if (cfg.enableCPUStress) {
                Text("${l10n.t("param.cpu_intensity")}: ${cfg.cpuIntensityPercent}%", fontSize = 12.sp)
                Slider(
                    value = cfg.cpuIntensityPercent.toFloat(),
                    onValueChange = { v -> update { it.copy(cpuIntensityPercent = v.roundToInt()) } },
                    valueRange = 10f..100f
                )
            }
            SwitchRow(l10n.t("param.enable_gpu"), cfg.enableGPUStress) { v -> update { it.copy(enableGPUStress = v) } }
            if (cfg.enableGPUStress) {
                Text("${l10n.t("param.gpu_intensity")}: ${cfg.gpuIntensityPercent}%", fontSize = 12.sp)
                Slider(
                    value = cfg.gpuIntensityPercent.toFloat(),
                    onValueChange = { v -> update { it.copy(gpuIntensityPercent = v.roundToInt()) } },
                    valueRange = 10f..100f
                )
                IntStepperRow(l10n.t("param.gpu_buffer_mb"), "${cfg.gpuBufferMB} MB", cfg.gpuBufferMB, 16, 256, 16) { v ->
                    update { it.copy(gpuBufferMB = v) }
                }
            }
        }

        // Safety Guards
        SectionCard(title = l10n.t("stress.safety_guards")) {
            SwitchRow(l10n.t("param.stop_warning"), cfg.safetyStopOnMemoryWarning) { v -> update { it.copy(safetyStopOnMemoryWarning = v) } }
            SwitchRow(l10n.t("param.stop_critical"), cfg.safetyStopOnCriticalPressure) { v -> update { it.copy(safetyStopOnCriticalPressure = v) } }
            IntStepperRow(l10n.t("param.min_headroom_mb"), "${cfg.safetyMinHeadroomMB} MB", cfg.safetyMinHeadroomMB, 0, 1024, 32) { v ->
                update { it.copy(safetyMinHeadroomMB = v) }
            }
            SwitchRow(l10n.t("param.stop_thermal"), cfg.safetyStopOnThermalCritical) { v -> update { it.copy(safetyStopOnThermalCritical = v) } }
        }

        // Config Reproducibility
        SectionCard(title = l10n.t("stress.config_sharing")) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        copyText(context, "RAMForge Config", cfg.toPrettyJSON())
                        feedbackMsg = l10n.t("common.copied")
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(l10n.t("stress.copy_json"), fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = {
                        copyText(context, "RAMForge Link", cfg.toDeepLinkURL(true))
                        feedbackMsg = l10n.t("common.copied")
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(l10n.t("stress.copy_deeplink"), fontSize = 11.sp)
                }
            }
            OutlinedButton(
                onClick = {
                    val clip = readClipboard(context)
                    val parsedJson = clip?.let { StressConfiguration.fromJSON(it) }
                    val parsedLink = clip?.let { StressConfiguration.fromDeepLinkURL(it)?.config }
                    when {
                        parsedJson != null -> {
                            engine.updateConfiguration(parsedJson)
                            feedbackMsg = "Config JSON loaded"
                        }
                        parsedLink != null -> {
                            engine.updateConfiguration(parsedLink)
                            feedbackMsg = "Deep link config loaded"
                        }
                        else -> feedbackMsg = "No valid RAMForge config in clipboard"
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(l10n.t("stress.paste_json"), fontSize = 12.sp)
            }
            feedbackMsg?.let { Text(it, fontSize = 11.sp, color = CyanAccent) }
        }

        // Primary CTA
        if (engineState.isActive) {
            Button(
                onClick = { engine.emergencyReleaseAll() },
                colors = ButtonDefaults.buttonColors(containerColor = CoralRed),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(l10n.t("common.emergency_release"), fontWeight = FontWeight.Bold)
            }
        } else {
            Button(
                onClick = {
                    engine.start()
                    onStarted()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(l10n.t("common.start"), fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    if (showUnsafeOOMDialog) {
        AlertDialog(
            onDismissRequest = { showUnsafeOOMDialog = false },
            title = { Text(l10n.t("oom.unsafe_alert.title")) },
            text = { Text(l10n.t("oom.unsafe_alert.body")) },
            confirmButton = {
                TextButton(onClick = {
                    update { it.copy(oomSafeMode = false) }
                    showUnsafeOOMDialog = false
                }) {
                    Text(l10n.t("oom.unsafe_alert.confirm"), color = CoralRed)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    update { it.copy(oomSafeMode = true) }
                    showUnsafeOOMDialog = false
                }) {
                    Text(l10n.t("common.cancel"))
                }
            }
        )
    }

    if (showScriptDialog) {
        ScriptEditorDialog(
            scriptText = cfg.customScriptText,
            l10n = l10n,
            onSave = { nextText ->
                update { it.copy(customScriptText = nextText) }
                showScriptDialog = false
            },
            onDismiss = { showScriptDialog = false }
        )
    }
}

@Composable
private fun ScriptEditorDialog(
    scriptText: String,
    l10n: LocalizationManager,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf(scriptText) }
    val parsed = remember(draft) { CustomScriptParser.parse(draft) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(l10n.t("script.title"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { onSave(draft) }) { Text(l10n.t("common.done"), fontWeight = FontWeight.Bold) }
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(onClick = { draft = CustomScriptTemplates.stepAndPulseCombo }) { Text("Step & Pulse", fontSize = 11.sp) }
                    OutlinedButton(onClick = { draft = CustomScriptTemplates.sawtoothLeakProbe }) { Text("Sawtooth Leak", fontSize = 11.sp) }
                    OutlinedButton(onClick = { draft = CustomScriptTemplates.thermalEnduranceCurve }) { Text("Thermal", fontSize = 11.sp) }
                    OutlinedButton(onClick = { draft = CustomScriptTemplates.jsonExample }) { Text("JSON", fontSize = 11.sp) }
                }

                if (parsed.isValid) {
                    Text(
                        l10n.f("script.syntax_ok", parsed.stages.size, parsed.estimatedDurationSeconds),
                        fontSize = 12.sp,
                        color = EmeraldAccent
                    )
                } else {
                    parsed.errors.forEach { err ->
                        Text("Line ${err.lineNumber}: ${err.message}", fontSize = 12.sp, color = CoralRed)
                    }
                }

                if (parsed.curvePreview.size >= 2) {
                    Text(l10n.t("script.preview_chart"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    ScriptPreviewChart(
                        points = parsed.curvePreview,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(130.dp)
                    )
                }

                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(230.dp)
                )

                Text(
                    "Commands: ALLOC <N>MB [touch=none|page|full|zero] [pattern=idle|seqWrite|randRead|memcpy|memset|mixed], HOLD <N>s, RAMP +<N>MB every <N>s to <N>MB, PULSE <N>MB high <N>s low <N>s cycles <N>, CPU <N>% GPU <N>%, FREE <N>MB | FREE ALL",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun TargetMBControl(cfg: StressConfiguration, l10n: LocalizationManager, onChange: (Int) -> Unit) {
    var text by remember(cfg.targetMB) { mutableStateOf(cfg.targetMB.toString()) }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(l10n.t("param.target_mb"), fontSize = 13.sp)
        OutlinedTextField(
            value = text,
            onValueChange = { next ->
                text = next
                next.toIntOrNull()?.takeIf { it > 0 }?.let(onChange)
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.width(120.dp),
            suffix = { Text("MB", fontSize = 11.sp) }
        )
    }
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(128, 256, 512, 1024, 1536, 2048, 4096).forEach { mb ->
            val label = if (mb >= 1024) "${if (mb % 1024 == 0) "${mb / 1024}" else String.format(Locale.US, "%.1f", mb / 1024.0)} GB" else "$mb MB"
            FilterChip(
                selected = cfg.targetMB == mb,
                onClick = { onChange(mb) },
                label = { Text(label, fontSize = 11.sp) }
            )
        }
    }
}

@Composable
private fun DurationControl(cfg: StressConfiguration, l10n: LocalizationManager, enduranceChoices: Boolean, onChange: (Int) -> Unit) {
    IntStepperRow(l10n.t("param.duration_sec"), "${cfg.durationSeconds}s", cfg.durationSeconds, 5, 86400, 15, onChange)
    val choices = if (enduranceChoices) listOf(60, 600, 1800, 3600) else listOf(15, 30, 60, 300, 600, 3600)
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        choices.forEach { sec ->
            val label = when {
                sec >= 3600 -> "${sec / 3600}h"
                sec >= 60 -> "${sec / 60}m"
                else -> "${sec}s"
            }
            FilterChip(selected = cfg.durationSeconds == sec, onClick = { onChange(sec) }, label = { Text(label, fontSize = 11.sp) })
        }
    }
}

@Composable
fun SectionCard(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = CyanAccent)
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> EnumDropdown(
    label: String,
    selected: T,
    options: List<T>,
    labelProvider: (T) -> String,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
        OutlinedTextField(
            value = labelProvider(selected),
            onValueChange = {},
            readOnly = true,
            label = { Text(label, fontSize = 12.sp) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(labelProvider(opt), fontSize = 13.sp) },
                    onClick = {
                        onSelect(opt)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun IntStepperRow(label: String, valueText: String, value: Int, minVal: Int, maxVal: Int, step: Int, onChange: (Int) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("$label: $valueText", fontSize = 13.sp, modifier = Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { onChange((value - step).coerceIn(minVal, maxVal)) }) { Text("-") }
            OutlinedButton(onClick = { onChange((value + step).coerceIn(minVal, maxVal)) }) { Text("+") }
        }
    }
}

@Composable
private fun DoubleStepperRow(label: String, valueText: String, value: Double, minVal: Double, maxVal: Double, step: Double, onChange: (Double) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("$label: $valueText", fontSize = 13.sp, modifier = Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { onChange((value - step).coerceIn(minVal, maxVal)) }) { Text("-") }
            OutlinedButton(onClick = { onChange((value + step).coerceIn(minVal, maxVal)) }) { Text("+") }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}

fun readClipboard(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    return cm?.primaryClip?.getItemAt(0)?.text?.toString()
}
