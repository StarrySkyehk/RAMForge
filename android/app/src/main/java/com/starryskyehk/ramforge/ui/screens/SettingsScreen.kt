package com.starryskyehk.ramforge.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starryskyehk.ramforge.BuildConfig
import com.starryskyehk.ramforge.engine.MemoryStressEngine
import com.starryskyehk.ramforge.localization.AppLanguage
import com.starryskyehk.ramforge.localization.LocalizationManager
import com.starryskyehk.ramforge.models.AppearanceMode
import com.starryskyehk.ramforge.models.DashboardDensity
import com.starryskyehk.ramforge.ui.theme.CoralRed
import com.starryskyehk.ramforge.ui.theme.CyanAccent
import com.starryskyehk.ramforge.ui.theme.EmeraldAccent
import java.util.Locale

@Composable
fun SettingsScreen(
    engine: MemoryStressEngine,
    l10n: LocalizationManager
) {
    val context = LocalContext.current
    val appearance by engine.settings.appearanceMode.collectAsState()
    val lang by l10n.language.collectAsState()
    val density by engine.settings.dashboardDensity.collectAsState()
    val sampling by engine.settings.samplingInterval.collectAsState()
    val keepAwake by engine.settings.keepScreenAwake.collectAsState()
    val oomCount by engine.settings.cumulativeOOMCount.collectAsState()
    val lastOomMB by engine.settings.lastOOMFootprintMB.collectAsState()

    var copiedMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(l10n.t("settings.title"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        SectionCard(title = l10n.t("settings.appearance")) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                AppearanceMode.entries.forEachIndexed { idx, mode ->
                    SegmentedButton(
                        selected = appearance == mode,
                        onClick = { engine.settings.setAppearanceMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(idx, AppearanceMode.entries.size)
                    ) {
                        Text(l10n.t(mode.localizationKey), fontSize = 11.sp)
                    }
                }
            }

            Text(l10n.t("settings.language"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppLanguage.entries.forEach { appLang ->
                    FilterChip(
                        selected = lang == appLang,
                        onClick = { l10n.setLanguage(appLang) },
                        label = { Text(appLang.displayName, fontSize = 11.sp) }
                    )
                }
            }

            Text(l10n.t("settings.dashboard_density"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                DashboardDensity.entries.forEachIndexed { idx, d ->
                    SegmentedButton(
                        selected = density == d,
                        onClick = { engine.settings.setDashboardDensity(d) },
                        shape = SegmentedButtonDefaults.itemShape(idx, DashboardDensity.entries.size)
                    ) {
                        Text(l10n.t(d.localizationKey), fontSize = 12.sp)
                    }
                }
            }
        }

        SectionCard(title = l10n.t("settings.sampling")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.25 to "0.25s", 0.5 to "0.50s", 1.0 to "1.00s").forEach { (sec, label) ->
                    FilterChip(
                        selected = sampling == sec,
                        onClick = {
                            engine.settings.setSamplingInterval(sec)
                            engine.updateSamplingInterval(sec)
                        },
                        label = { Text(label, fontSize = 12.sp) }
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(l10n.t("settings.keep_awake"), fontSize = 13.sp, modifier = Modifier.weight(1f))
                Switch(checked = keepAwake, onCheckedChange = { engine.settings.setKeepScreenAwake(it) })
            }
        }

        SectionCard(title = l10n.t("settings.oom_stats")) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(l10n.t("metric.oom_count"), fontSize = 13.sp)
                Text("$oomCount", fontWeight = FontWeight.Bold)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Last OOM PSS", fontSize = 13.sp)
                Text(if (lastOomMB > 0) String.format(Locale.US, "%.1f MB", lastOomMB) else "—")
            }
            OutlinedButton(
                onClick = { engine.settings.resetOOMStats() },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralRed),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(l10n.t("settings.reset_oom"), fontSize = 12.sp)
            }
        }

        SectionCard(title = l10n.t("settings.automation")) {
            val sampleLink = "ramforge://run?mode=stepRamp&targetMB=512&stepMB=64&duration=30&touch=page&pattern=mixed&autostart=1"
            val sampleAdb = "adb shell am start -a android.intent.action.VIEW -d \"$sampleLink\""
            Text(sampleLink, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = CyanAccent)
            OutlinedButton(onClick = {
                copyText(context, "Deep Link", sampleLink)
                copiedMsg = l10n.t("common.copied")
            }) { Text("Copy Deep Link", fontSize = 11.sp) }

            Text(sampleAdb, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = {
                copyText(context, "ADB Command", sampleAdb)
                copiedMsg = l10n.t("common.copied")
            }) { Text("Copy ADB Command", fontSize = 11.sp) }

            copiedMsg?.let { Text(it, fontSize = 11.sp, color = EmeraldAccent) }
        }

        SectionCard(title = l10n.t("settings.about")) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Application ID", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(BuildConfig.APPLICATION_ID, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Version", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${BuildConfig.VERSION_NAME} (Android NDK)", fontSize = 12.sp)
            }
        }
    }
}
