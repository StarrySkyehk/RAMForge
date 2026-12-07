import SwiftUI

private struct GlossaryEntry: Identifiable {
    let id: String
    let icon: String
    let enTitle: String
    let zhTitle: String
    let enSummary: String
    let zhSummary: String
    let enFormula: String
    let zhFormula: String
}

struct EducationGlossaryView: View {
    @Environment(LocalizationManager.self) private var l10n
    @State private var query: String = ""

    private static let entries: [GlossaryEntry] = [
        GlossaryEntry(
            id: "footprint",
            icon: "memorychip",
            enTitle: "Physical Footprint (iOS PSS Equivalent)",
            zhTitle: "物理足迹 phys_footprint（iOS 等效 PSS）",
            enSummary: "Apple's Jetsam kernel daemon tracks dirty anonymous memory, purgeable nonvolatile pages, and compressed pages via task_vm_info.phys_footprint. iOS does not expose Linux smaps PSS; phys_footprint is the authoritative metric deciding when an app gets killed.",
            zhSummary: "iOS 内核 Jetsam 守护进程通过 task_vm_info.phys_footprint 统计应用的脏内存、不可清理缓存与压缩页。由于 Darwin 不提供 Linux smaps 的 PSS 字段，phys_footprint 即是 iOS 平台上决定是否触发 OOM 的真实内存账单。",
            enFormula: "Includes: Dirty Heap + Compressed Task Pages + Shared GPU Buffers (IOSurface/Metal)",
            zhFormula: "包含：匿名脏页 + 应用压缩内存 + Metal/IOSurface 共享缓冲区"
        ),
        GlossaryEntry(
            id: "rss_vsz",
            icon: "square.stack.3d.up",
            enTitle: "RSS vs VSZ",
            zhTitle: "RSS 常驻集 vs VSZ 虚拟地址空间",
            enSummary: "VSZ (virtual_size) counts all mapped virtual address ranges—including untouched reservations and shared dyld caches. RSS (resident_size) counts physical frames currently mapped in RAM (including shared clean libraries).",
            zhSummary: "VSZ 是进程声明的所有虚拟地址区间总和（含尚未写入的保留地址与共享动态库）；RSS 是当前真实驻留在物理 RAM 中的页大小（含只读共享系统库）。仅用 malloc 不写入时，VSZ 上升而 RSS/Footprint 几乎不变。",
            enFormula: "Tip: Compare Touch=None vs Touch=WritePerPage to observe lazy paging.",
            zhFormula: "提示：可对比「仅虚拟保留」与「写入每页」观察惰性分页差异。"
        ),
        GlossaryEntry(
            id: "touch_compressor",
            icon: "archivebox.fill",
            enTitle: "Touch Pages & Apple VM Compressor",
            zhTitle: "Touch Pages 策略与苹果内存压缩",
            enSummary: "iOS uses an aggressive LZ4/WKdm in-RAM VM Compressor. Allocating zeros (memset 0) compresses down by ~95% and barely consumes physical RAM. Writing xorshift64* non-compressible entropy per 16KB OS page forces genuine dirty physical pages.",
            zhSummary: "iOS 拥有极激进的内存压缩器（WKdm/LZ4）。若只用全零填充，系统会将其高度压缩或映射为零页，无法形成真实压力。RAMForge 默认使用不可压缩的 xorshift64* 随机熵写入每个 16KB 物理页，确保真实占住内存。",
            enFormula: "iOS arm64 OS Page Size = 16 KB (16,384 bytes)",
            zhFormula: "iOS arm64 默认物理页大小 = 16 KB (16,384 字节)"
        ),
        GlossaryEntry(
            id: "jetsam",
            icon: "flame.fill",
            enTitle: "os_proc_available_memory & Jetsam OOM",
            zhTitle: "Jetsam 强杀机制与剩余配额",
            enSummary: "Unlike desktop OSes with large disk swap, iOS enforces per-process high-water memory ceilings via Jetsam. os_proc_available_memory() reports remaining bytes before termination. Exceeding it causes an immediate SIGKILL (JetsamEvent) with no catchable exception.",
            zhSummary: "与桌面系统不同，iPhone 默认不依赖大磁盘 Swap，而是通过 Jetsam 对每个应用施加硬性上限。os_proc_available_memory() 可实时查询距离被杀还剩多少字节；一旦越界内核会直接 SIGKILL 强杀。",
            enFormula: "Est. App Ceiling ≈ phys_footprint + os_proc_available_memory()",
            zhFormula: "预估进程上限 ≈ phys_footprint + os_proc_available_memory()"
        ),
        GlossaryEntry(
            id: "swap_comp",
            icon: "arrow.left.arrow.right.square",
            enTitle: "Swap, Pageouts & VM Compression",
            zhTitle: "Swap 交换、Pageouts 与内存压缩",
            enSummary: "Standard iPhones keep vm.swapusage at 0 and rely on in-RAM compression + Jetsam eviction. M-series iPads (iPadOS 16+) enable Virtual Memory Swap up to 16 GB per app using NVMe flash storage.",
            zhSummary: "普通 iPhone 上 vm.swapusage 通常为 0，系统优先通过内存压缩与杀后台释放空间；搭载 M 系列芯片的 iPad（iPadOS 16+）支持虚拟内存 Swap，可用闪存扩展单应用配额至 16GB。",
            enFormula: "host_statistics64 -> compressor_page_count, pageouts, swapins/outs",
            zhFormula: "通过 host_statistics64 采集压缩页数、换出页与 Swap 状态"
        ),
        GlossaryEntry(
            id: "bw_lat",
            icon: "bolt.horizontal.fill",
            enTitle: "Memory Bandwidth & Random-Read Latency",
            zhTitle: "内存带宽与随机读取延迟",
            enSummary: "Sequential write/memcpy measures peak LPDDR memory controller throughput (GB/s), while LCG-strided random reads across 64-byte cache lines defeat CPU spatial prefetchers to reveal true DRAM + TLB miss latency in nanoseconds.",
            zhSummary: "顺序写与 memcpy 反映 LPDDR 内存控制器极限吞吐（MB/s）；基于 LCG 步进跨 64B 缓存行的随机读取能够绕开 CPU 硬件预取器，精准测出 DRAM 与 TLB 缺失时的纳秒级延迟。",
            enFormula: "Bandwidth = Bytes / ElapsedSeconds; Latency = ElapsedNs / Operations",
            zhFormula: "带宽 = 处理字节 / 耗时；延迟 = 总纳秒 / 随机访存次数"
        ),
        GlossaryEntry(
            id: "fps_jank",
            icon: "speedometer",
            enTitle: "Foreground FPS, Frame Time & Janks",
            zhTitle: "前台帧率、帧耗时与卡顿掉帧",
            enSummary: "Tracked via CADisplayLink at up to 120Hz ProMotion. Under severe memory pressure, kernel page-reclamation stalls, decompression spikes, or CPU/GPU contention stretch frame intervals beyond 1.5x nominal budget, registering dropped frames and UI hitches.",
            zhSummary: "通过 CADisplayLink 监控高达 120Hz ProMotion 刷新率。当高压导致内核频繁压缩/解压内存、页面回收或 CPU/GPU 争抢时，帧间隔会超过正常预算的 1.5 倍，触发掉帧与卡顿统计。",
            enFormula: "60Hz budget = 16.67 ms | 120Hz ProMotion budget = 8.33 ms",
            zhFormula: "60Hz 帧预算 = 16.67 ms | 120Hz 自适应刷新率预算 = 8.33 ms"
        ),
        GlossaryEntry(
            id: "thermal",
            icon: "thermometer.high",
            enTitle: "Thermal States & Throttling",
            zhTitle: "温控状态与性能降频",
            enSummary: "ProcessInfo.thermalState progresses through Nominal, Fair, Serious, and Critical. In Serious/Critical states, iOS clocks down CPU/GPU frequencies and lowers frame rate ceilings to protect battery and SoC thermals.",
            zhSummary: "系统温控分为 正常 / 温热 / 过热降频 / 严重过热 四个等级。进入过热状态后，iOS 会主动降低 CPU/GPU 主频与显示帧率以控制发热与功耗。",
            enFormula: "Enable Safety Stop on Thermal Critical for long endurance runs.",
            zhFormula: "长时间稳定性压测建议开启「严重过热自动停止」保护。"
        )
    ]

    private var filtered: [GlossaryEntry] {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if q.isEmpty { return Self.entries }
        return Self.entries.filter {
            $0.enTitle.lowercased().contains(q)
                || $0.zhTitle.lowercased().contains(q)
                || $0.enSummary.lowercased().contains(q)
                || $0.zhSummary.lowercased().contains(q)
        }
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                HStack {
                    Image(systemName: "magnifyingglass")
                        .foregroundStyle(.secondary)
                    TextField(l10n.t("common.search"), text: $query)
                }
                .padding(10)
                .background(Color(.secondarySystemGroupedBackground))
                .clipShape(RoundedRectangle(cornerRadius: 12))

                ForEach(filtered) { item in
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Image(systemName: item.icon)
                                .foregroundStyle(.cyan)
                            Text(l10n.isChinese ? item.zhTitle : item.enTitle)
                                .font(.subheadline.weight(.bold))
                        }
                        Text(l10n.isChinese ? item.zhSummary : item.enSummary)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Text(l10n.isChinese ? item.zhFormula : item.enFormula)
                            .font(.caption2.monospaced())
                            .foregroundStyle(.cyan)
                            .padding(.top, 2)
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
