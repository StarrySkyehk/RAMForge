package com.starryskyehk.ramforge

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starryskyehk.ramforge.automation.AutomationController
import com.starryskyehk.ramforge.engine.EngineState
import com.starryskyehk.ramforge.engine.MemoryStressEngine
import com.starryskyehk.ramforge.localization.LocalizationManager
import com.starryskyehk.ramforge.models.AppSettings
import com.starryskyehk.ramforge.models.TestReport
import com.starryskyehk.ramforge.reporting.ReportStore
import com.starryskyehk.ramforge.ui.screens.DashboardScreen
import com.starryskyehk.ramforge.ui.screens.GuideScreen
import com.starryskyehk.ramforge.ui.screens.ReportsScreen
import com.starryskyehk.ramforge.ui.screens.SettingsScreen
import com.starryskyehk.ramforge.ui.screens.StressScreen
import com.starryskyehk.ramforge.ui.theme.AmberAccent
import com.starryskyehk.ramforge.ui.theme.CoralRed
import com.starryskyehk.ramforge.ui.theme.EmeraldAccent
import com.starryskyehk.ramforge.ui.theme.RAMForgeTheme
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var settings: AppSettings
    private lateinit var l10n: LocalizationManager
    private lateinit var reportStore: ReportStore
    private lateinit var engine: MemoryStressEngine
    private lateinit var automation: AutomationController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        settings = AppSettings(applicationContext)
        l10n = LocalizationManager(applicationContext)
        reportStore = ReportStore(applicationContext)
        engine = MemoryStressEngine(applicationContext, settings, reportStore)
        automation = AutomationController(applicationContext, engine, l10n)
        automation.handleIntent(intent)

        setContent {
            val appearance by settings.appearanceMode.collectAsState()
            val langState by l10n.language.collectAsState()
            val engineState by engine.state.collectAsState()
            val keepAwake by settings.keepScreenAwake.collectAsState()

            LaunchedEffect(engineState, keepAwake) {
                if (engineState.isActive && keepAwake) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            // Recompose reactively on language changes
            @Suppress("UNUSED_EXPRESSION")
            langState

            RAMForgeTheme(appearanceMode = appearance) {
                RAMForgeRootApp(engine = engine, l10n = l10n)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        automation.handleIntent(intent)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::engine.isInitialized) {
            engine.monitor.handleTrimMemory(level)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::engine.isInitialized) {
            engine.monitor.handleLowMemory()
        }
    }

    override fun onDestroy() {
        if (::engine.isInitialized) {
            engine.emergencyReleaseAll()
            engine.monitor.stop()
        }
        super.onDestroy()
    }
}

@Composable
private fun RAMForgeRootApp(
    engine: MemoryStressEngine,
    l10n: LocalizationManager
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var inspectedReport by remember { mutableStateOf<TestReport?>(null) }
    val engineState by engine.state.collectAsState()
    val statusMsg by engine.liveStatusMessage.collectAsState()
    val latestSample by engine.monitor.latestSample.collectAsState()

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Filled.MonitorHeart, contentDescription = null) },
                    label = { Text(l10n.t("tab.monitor"), fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Filled.Bolt, contentDescription = null) },
                    label = { Text(l10n.t("tab.stress"), fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Filled.Description, contentDescription = null) },
                    label = { Text(l10n.t("tab.reports"), fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                    label = { Text(l10n.t("tab.guide"), fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    label = { Text(l10n.t("tab.settings"), fontSize = 11.sp) }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (engineState.isActive) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedTab = 0 }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(if (engineState == EngineState.PAUSED) AmberAccent else EmeraldAccent)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(statusMsg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                latestSample?.let { s ->
                                    Text(
                                        String.format(Locale.US, "%.0f MB PSS · %.0f FPS · CPU %.0f%%", s.footprintMB, s.fps, s.appCPUPercent),
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (engineState == EngineState.RUNNING) {
                                OutlinedButton(onClick = { engine.pause() }) { Text(l10n.t("common.pause"), fontSize = 11.sp) }
                            } else if (engineState == EngineState.PAUSED) {
                                OutlinedButton(onClick = { engine.resume() }) { Text(l10n.t("common.resume"), fontSize = 11.sp) }
                            }
                            Button(
                                onClick = { engine.emergencyReleaseAll() },
                                colors = ButtonDefaults.buttonColors(containerColor = CoralRed)
                            ) {
                                Text(l10n.t("common.stop"), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                when (selectedTab) {
                    0 -> DashboardScreen(
                        engine = engine,
                        l10n = l10n,
                        onOpenStress = { selectedTab = 1 },
                        onViewReport = { rep ->
                            inspectedReport = rep
                            selectedTab = 2
                        }
                    )
                    1 -> StressScreen(
                        engine = engine,
                        l10n = l10n,
                        onStarted = { selectedTab = 0 }
                    )
                    2 -> ReportsScreen(
                        engine = engine,
                        l10n = l10n,
                        externalSelectedReport = inspectedReport,
                        onClearExternalSelected = { inspectedReport = null },
                        onRerunStarted = { selectedTab = 0 }
                    )
                    3 -> GuideScreen(engine = engine, l10n = l10n)
                    else -> SettingsScreen(engine = engine, l10n = l10n)
                }
            }
        }
    }
}
