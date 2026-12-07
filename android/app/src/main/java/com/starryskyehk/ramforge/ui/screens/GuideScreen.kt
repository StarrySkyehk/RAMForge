package com.starryskyehk.ramforge.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starryskyehk.ramforge.engine.MemoryStressEngine
import com.starryskyehk.ramforge.localization.LocalizationManager
import com.starryskyehk.ramforge.ui.theme.CyanAccent
import com.starryskyehk.ramforge.ui.theme.EmeraldAccent
import java.util.Locale

private data class GlossaryItem(
    val enTitle: String,
    val zhTitle: String,
    val enBody: String,
    val zhBody: String,
    val enFormula: String,
    val zhFormula: String
)

private val GLOSSARY_ITEMS = listOf(
    GlossaryItem(
        "PSS (Proportional Set Size) vs RSS & VSZ",
        "PSS 比例集大小 vs RSS 与 VSZ",
        "Android's Linux kernel calculates PSS via /proc/self/smaps_rollup: private dirty pages + shared pages divided by sharing process count. Unlike VSZ (reserved virtual ranges) or RSS (counts full shared libraries), PSS is the exact metric used by Android lmkd and Profiler.",
        "Android 内核通过 /proc/self/smaps_rollup 提供真实 PSS（独占脏页 + 按进程数平摊的共享页）。相比只计虚拟映射的 VSZ 或重复计入共享库的 RSS，PSS 是评估应用真实内存成本及 lmkd 杀后台依据的核心标准。",
        "Linux: /proc/self/smaps_rollup -> Pss, Rss, SwapPss",
        "Linux 内核源：/proc/self/smaps_rollup -> Pss, Rss, SwapPss"
    ),
    GlossaryItem(
        "Native Heap vs Dalvik/ART Heap Cap",
        "JNI 原生内存 vs ART/Dalvik 堆上限",
        "Android caps Java/Kotlin ART heaps per app (typically 256–512 MB even with largeHeap=\"true\"). RAMForge allocates blocks in JNI C (malloc / posix_memalign / mmap), bypassing ART GC limits to stress full multi-GB device RAM.",
        "Android 对 Java/Kotlin 层的 ART 堆通常有 256–512MB 限制（即使开启 largeHeap）。RAMForge 通过 JNI C 原生分配（malloc / posix_memalign / mmap）绕过 Dalvik 限制，能够直接压满数 GB 到十数 GB 的真实系统内存。",
        "JNI C mmap/malloc bypasses ART OutOfMemoryError",
        "JNI C 层分配可突破 ART 虚拟机堆上限直达设备物理极限"
    ),
    GlossaryItem(
        "Touch Pages & Android zRAM Compression",
        "Touch Pages 策略与 zRAM 内存压缩",
        "Modern Android devices use zRAM (in-RAM compressed swap via LZ4/zstd). Zero-filled pages (memset 0) compress by >95% and won't trigger real pressure. Writing xorshift64* random entropy per OS page defeats zRAM compression.",
        "现代安卓手机普遍开启 zRAM（在内存中用 LZ4/zstd 压缩匿名页充当 Swap）。全零填充极易被压缩，无法制造真实负载。RAMForge 使用 xorshift64* 随机熵写入每页，防止被 zRAM 压缩优化。",
        "Page Size: 4 KB (standard) or 16 KB (Android 15/16/17+)",
        "OS 页大小：4 KB（传统）或 16 KB（Android 15/16/17 新架构）"
    ),
    GlossaryItem(
        "lmkd (Low Memory Killer Daemon) & OOM",
        "lmkd 低内存查杀守护进程与 OOM",
        "When MemAvailable drops below lmkd pressure watermarks, Android sends onTrimMemory warnings to foreground apps, kills cached/background apps by oom_score_adj, and eventually kills the foreground process if pressure persists.",
        "当系统 MemAvailable 降至 lmkd 水位线以下时，系统先向应用派发 onTrimMemory 警告并按优先级清理后台进程；若压力持续逼近极限，则直接强杀前台高压进程。",
        "Monitor MemAvailable & SwapPss together under /proc/meminfo",
        "压测时建议同时关注 /proc/meminfo 中的 MemAvailable 与 SwapPss"
    ),
    GlossaryItem(
        "Bandwidth, Random-Read Latency & FPS Janks",
        "内存带宽、随机读延迟与前台掉帧卡顿",
        "Sequential write/memcpy stresses LPDDR throughput; 64B-strided LCG random reads defeat CPU prefetching to measure DRAM/TLB latency. Choreographer tracks frame intervals up to 120–144Hz to catch zRAM/reclaim UI hitches.",
        "顺序写与 memcpy 测出 LPDDR 带宽吞吐，跨缓存行 LCG 随机读能绕过硬件预取真实测出 DRAM/TLB 延迟；Choreographer 实时监测最高 144Hz 刷新率下的掉帧与卡顿。",
        "Frame budget: 60Hz=16.7ms | 120Hz=8.3ms",
        "帧预算：60Hz=16.7ms | 120Hz=8.3ms"
    )
)

@Composable
fun GuideScreen(
    engine: MemoryStressEngine,
    l10n: LocalizationManager
) {
    var tabIdx by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    val dev by engine.monitor.deviceSnapshot.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(l10n.t("guide.title"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf(
                l10n.t("guide.section.glossary"),
                l10n.t("guide.section.compatibility"),
                l10n.t("guide.section.roadmap")
            ).forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = tabIdx == idx,
                    onClick = { tabIdx = idx },
                    shape = SegmentedButtonDefaults.itemShape(idx, 3)
                ) {
                    Text(label, fontSize = 12.sp)
                }
            }
        }

        when (tabIdx) {
            0 -> {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text(l10n.t("common.search"), fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                val q = search.trim().lowercase()
                GLOSSARY_ITEMS.filter {
                    q.isEmpty() || it.enTitle.lowercase().contains(q) || it.zhTitle.lowercase().contains(q) || it.enBody.lowercase().contains(q) || it.zhBody.lowercase().contains(q)
                }.forEach { item ->
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(if (l10n.isChinese) item.zhTitle else item.enTitle, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = CyanAccent)
                            Text(if (l10n.isChinese) item.zhBody else item.enBody, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (l10n.isChinese) item.zhFormula else item.enFormula, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = EmeraldAccent)
                        }
                    }
                }
            }
            1 -> {
                SectionCard(title = if (l10n.isChinese) "当前 Android 设备实时参数" else "Current Android Capabilities") {
                    CompatRow(if (l10n.isChinese) "设备型号" else "Model", dev.modelDisplayName)
                    CompatRow(if (l10n.isChinese) "系统版本" else "OS Version", "${dev.systemName} ${dev.systemVersion}")
                    CompatRow(if (l10n.isChinese) "总物理内存" else "Physical RAM", String.format(Locale.US, "%.2f GB", dev.physicalMemoryGB))
                    CompatRow(if (l10n.isChinese) "CPU 核心数" else "CPU Cores", "${dev.processorCount}")
                    CompatRow("GLES GPU", dev.gpuName)
                    CompatRow(if (l10n.isChinese) "OS 页大小" else "OS Page Size", "${dev.osPageSizeBytes / 1024} KB")
                    CompatRow(if (l10n.isChinese) "Dalvik 常规/大堆上限" else "ART Heap / LargeHeap", "${dev.dalvikHeapMB} MB / ${dev.dalvikLargeHeapMB} MB")
                    CompatRow(if (l10n.isChinese) "刷新率" else "Refresh Rate", "${dev.maxRefreshRateHz} Hz")
                }
                SectionCard(title = if (l10n.isChinese) "Android 平台内存机制说明" else "Android Memory Architecture Notes") {
                    Text(
                        if (l10n.isChinese) {
                            "• 本应用已配置 largeHeap=\"true\" 且全部核心内存分配在 JNI C 层执行（malloc/posix_memalign/mmap），不受 256–512MB Java 堆上限约束。\n" +
                                "• 底层原生库已开启 16KB ELF 对齐与 16KB zipalign，原生兼容 Android 15/16/17 16KB 页大小设备。\n" +
                                "• 不同厂商定制系统（MIUI/ColorOS/OneUI/EMUI）的 zRAM 大小与 lmkd 杀进程策略阈值各异，建议使用本应用实测对比。"
                        } else {
                            "• All stress allocations execute in JNI C (malloc/posix_memalign/mmap), bypassing ART/Dalvik heap caps.\n" +
                                "• Native libraries use 16KB ELF alignment & 16KB zipalign for Android 15/16/17 16KB-page devices.\n" +
                                "• OEM ROMs tune zRAM compression ratios and lmkd kill watermarks differently — benchmark across devices and compare JSON reports."
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            2 -> {
                SectionCard(title = "Phase 1 · MVP Core (Shipped)") {
                    Text(
                        if (l10n.isChinese) "固定占用 (256MB/1GB/自定义)、阶梯加压、脉冲峰值、1小时持续稳定、分配块可调、xorshift64* Touch Pages、多线程读写带宽压测。"
                        else "Fixed hold, Step Ramp, Pulse/Spike, 1h Endurance, configurable chunk sizes, xorshift64* Touch Pages, multi-threaded R/W benchmarks.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SectionCard(title = "Phase 2 · Observability & Reports (Shipped)") {
                    Text(
                        if (l10n.isChinese) "Linux /proc PSS/RSS/VSZ/zRAM/CPU 实时采集、Choreographer 144Hz 帧率卡顿、多曲线叠加图、PDF/CSV/JSON 导出与跨设备/跨平台报告对比。"
                        else "/proc PSS/RSS/VSZ/zRAM/CPU telemetry, Choreographer FPS/janks, multi-series Canvas charts, PDF/CSV/JSON export, and cross-platform report comparison.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SectionCard(title = "Phase 3 · Differentiated Pro Lab (Shipped)") {
                    Text(
                        if (l10n.isChinese) "OLS 线性回归泄漏检测、碎片化探针、OOM 安全模式与重启恢复、CPU + OpenGL ES 3.1 Compute 联合压力、DSL/JSON 自定义脚本。"
                        else "OLS linear regression Leak Detector, Fragmentation probe, OOM Safe Mode + crash recovery, CPU + GLES 3.1 Compute load, DSL/JSON custom curves.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SectionCard(title = "Phase 4 · CI & Fleet Automation (Shipped)") {
                    Text(
                        if (l10n.isChinese) "GitHub Actions 自动构建签名 APK 与 iOS IPA、ADB ramforge:// 深链接触发、ramforge-cli run-android 与 verify-report 自动化门禁。"
                        else "Automated GitHub Actions APK + IPA builds, ADB ramforge:// automation, and ramforge-cli run-android / verify-report CI gates.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CompatRow(k: String, v: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(v, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
