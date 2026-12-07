import SwiftUI

private struct RoadmapPhase: Identifiable {
    let id: Int
    let badge: String
    let enTitle: String
    let zhTitle: String
    let enItems: [String]
    let zhItems: [String]
    let statusColor: Color
}

struct MVPRoadmapView: View {
    @Environment(LocalizationManager.self) private var l10n

    private static let phases: [RoadmapPhase] = [
        RoadmapPhase(
            id: 1,
            badge: "Phase 1 · MVP Core (Shipped)",
            enTitle: "Core Allocation Engine & Safety Guards",
            zhTitle: "阶段一 · 核心分配引擎与安全保护（已内置）",
            enItems: [
                "Fixed size (256MB / 1GB / Custom), Step Ramp, Pulse/Spike, and 1h Endurance hold",
                "Selectable chunk strategies (64KB / 2MB / 32MB / Mixed / Custom) & malloc / posix_memalign / vm_allocate",
                "xorshift64* Touch Pages strategy to defeat Apple VM zero-page compression",
                "Multi-threaded R/W modes: Sequential Write, Random Read latency, memcpy, memset, Mixed",
                "Automatic safety stops on didReceiveMemoryWarning, critical pressure, headroom floor & thermal critical"
            ],
            zhItems: [
                "固定内存（256MB/1GB/自定义）、阶梯加压、脉冲峰值、1小时持续稳定测试",
                "可调分配块大小（64KB/2MB/32MB/混合/自定义）与三大底层分配器",
                "xorshift64* 不可压缩页写入策略（Touch Pages），杜绝被系统零页优化",
                "多线程并发顺序写、随机读延迟、memcpy/memset 带宽压测",
                "低内存警告、Critical 压力、最小余量与过热自动保护停止"
            ],
            statusColor: .green
        ),
        RoadmapPhase(
            id: 2,
            badge: "Phase 2 · Observability & Reports (Shipped)",
            enTitle: "Live Telemetry, Visualization & Exports",
            zhTitle: "阶段二 · 实时监控可视化与报告导出（已内置）",
            enItems: [
                "Mach phys_footprint (iOS PSS), RSS, VSZ, Compressed, Sys Available, Swap/Pageouts, CPU, Thermal, Battery",
                "CADisplayLink 120Hz ProMotion foreground FPS, frame time & jank/hitch tracking",
                "Overlaid Swift Charts with toggleable curves and vertical warning/stop markers",
                "PDF (with vector charts), CSV, and JSON exports + Cross-device/OS report comparison",
                "One-tap Config JSON & ramforge:// deep-link copying for instant reproduction"
            ],
            zhItems: [
                "基于 Mach 内核实时采集 phys_footprint (iOS PSS)、RSS、VSZ、压缩页、Swap、CPU、温控与电量",
                "CADisplayLink 120Hz 前台帧率与卡顿/掉帧实时监测",
                "多曲线可叠加 Swift Charts，支持在时间轴标注低内存警告与停止事件",
                "一键生成并分享 PDF（含矢量图表）/ CSV / JSON 报告，支持跨设备历史对比",
                "一键复制配置 JSON 与 ramforge:// 复现深链接"
            ],
            statusColor: .cyan
        ),
        RoadmapPhase(
            id: 3,
            badge: "Phase 3 · Differentiated Pro Lab (Shipped)",
            enTitle: "Leak Regression, Fragmentation, OOM & Joint GPU",
            zhTitle: "阶段三 · 进阶压测差异化能力（已内置）",
            enItems: [
                "Linear regression Leak Detector with slope (MB/cycle), R², and verdict classification",
                "Checkerboard Fragmentation stress measuring contiguous allocation failure rates",
                "OOM Boundary probe with Safe Mode & crash-safe checkpoint recovery on relaunch",
                "Joint multi-core CPU + Metal compute GPU stress load",
                "Custom DSL & JSON curve script editor with live preview + Bilingual Dark/Light UI"
            ],
            zhItems: [
                "循环分配释放 + OLS 线性回归检测内存泄漏斜率与 R²",
                "混合块隔块释放制造碎片空洞，统计连续大块分配失败率",
                "OOM 边界渐进探测（默认安全模式 + 强杀重启自动恢复崩溃点报告）",
                "CPU 多核与 Metal Compute GPU 联合综合压力测试",
                "自定义曲线脚本（DSL/JSON）+ 实时预览图表 + 中英双语与深色模式"
            ],
            statusColor: .indigo
        ),
        RoadmapPhase(
            id: 4,
            badge: "Phase 4 · Ecosystem & Fleet CI (Extensible)",
            enTitle: "Automated CI Regression & Developer Signing",
            zhTitle: "阶段四 · CI 自动化流水线与高配额拓展",
            enItems: [
                "GitHub Actions macOS Xcode 27 pipeline producing unit-tested arm64 .ipa artifacts",
                "Companion ramforge-cli for simctl / devicectl automated runs & JSON pass/fail gates",
                "Optional MetricKit MXMetricManager payload collection for overnight field OOM telemetry",
                "Optional paid Apple Developer signing + Increased Memory Limit entitlement for 12–16 GB iPad probes"
            ],
            zhItems: [
                "GitHub Actions macOS Xcode 27 流水线自动完成单测并打包 arm64 .ipa",
                "配套 ramforge-cli 支持 simctl / devicectl 无人值守运行与 CI 阈值卡口判定",
                "可扩展接入 MetricKit 收集长时间后台/线上 Jetsam 诊断负载",
                "配合付费开发者签名与 Entitlements 解锁高配 iPad 16GB 极限探测"
            ],
            statusColor: .orange
        )
    ]

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                ForEach(Self.phases) { phase in
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text(phase.badge)
                                .font(.caption2.bold())
                                .padding(.horizontal, 8)
                                .padding(.vertical, 3)
                                .background(phase.statusColor.opacity(0.18))
                                .foregroundStyle(phase.statusColor)
                                .clipShape(Capsule())
                            Spacer()
                        }
                        Text(l10n.isChinese ? phase.zhTitle : phase.enTitle)
                            .font(.subheadline.weight(.bold))

                        let items = l10n.isChinese ? phase.zhItems : phase.enItems
                        ForEach(Array(items.enumerated()), id: \.offset) { _, line in
                            HStack(alignment: .top, spacing: 6) {
                                Image(systemName: "checkmark.circle.fill")
                                    .font(.caption2)
                                    .foregroundStyle(phase.statusColor)
                                    .padding(.top, 2)
                                Text(line)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }
                    .padding(14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color(.secondarySystemGroupedBackground))
                    .clipShape(RoundedRectangle(cornerRadius: 16))
                }
            }
            .padding(14)
        }
    }
}
