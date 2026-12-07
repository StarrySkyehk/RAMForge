import SwiftUI

struct CompatibilityView: View {
    @Environment(LocalizationManager.self) private var l10n
    @Environment(MemoryStressEngine.self) private var engine

    private var dev: DeviceSnapshot { engine.monitor.deviceSnapshot }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                // Live Hardware Probe Card
                VStack(alignment: .leading, spacing: 8) {
                    Label(
                        l10n.isChinese ? "当前设备实时探测" : "Current Device Capabilities",
                        systemImage: "iphone.gen3"
                    )
                    .font(.subheadline.weight(.bold))

                    compatRow(l10n.isChinese ? "设备型号" : "Model", dev.modelDisplayName)
                    compatRow(l10n.isChinese ? "系统版本" : "OS Version", "\(dev.systemName) \(dev.systemVersion)")
                    compatRow(l10n.isChinese ? "物理内存" : "Physical RAM", String(format: "%.2f GB", dev.physicalMemoryGB))
                    compatRow(l10n.isChinese ? "CPU 核心数" : "Active Cores", "\(dev.processorCount)")
                    compatRow("Metal GPU", dev.gpuName)
                    compatRow(l10n.isChinese ? "屏幕最高刷新率" : "Max Display Hz", "\(dev.maxRefreshRateHz) Hz")
                    compatRow(
                        l10n.isChinese ? "预估单进程 Jetsam 上限" : "Live Jetsam Ceiling",
                        dev.estimatedJetsamCeilingMB.map { String(format: "%.0f MB", $0) }
                            ?? (l10n.isChinese ? "模拟器无硬性 Jetsam 限制" : "Unlimited on Simulator")
                    )
                }
                .padding(14)
                .background(Color(.secondarySystemGroupedBackground))
                .clipShape(RoundedRectangle(cornerRadius: 16))

                // Platform Notes
                platformCard(
                    icon: "iphone",
                    tint: .cyan,
                    title: l10n.isChinese ? "iPhone (iOS 17 – iOS 27)" : "iPhone (iOS 17 – iOS 27)",
                    bodyText: l10n.isChinese
                        ? "• 默认单进程内存配额通常约为物理内存的 45%–65%（例如 8GB iPhone 无额外授权时约 3.5–5.5GB，开启 Increased Memory Limit 可进一步提高）。\n• 不开启闪存 Swap，高压下依赖内存压缩与后台强杀。"
                        : "• Default per-app ceiling is typically 45%–65% of physical RAM (e.g. ~3.5–5.5 GB on 8 GB iPhones without Increased Memory Limit entitlement).\n• Disk swap is disabled; pressure relies on RAM compression and background Jetsam kills."
                )

                platformCard(
                    icon: "ipad",
                    tint: .indigo,
                    title: l10n.isChinese ? "iPad (M1 / M2 / M4 / M5 · iPadOS 16+)" : "iPad (M-Series · iPadOS 16+)",
                    bodyText: l10n.isChinese
                        ? "• 支持 Apple 虚拟内存交换 (Virtual Memory Swap)，满足条件的高内存 iPad 单进程最高可扩展至 16 GB。\n• 压测时 Swap / Pageouts 指标会明显变化，适合验证大规模内存换入换出导致的卡顿。"
                        : "• Supports Virtual Memory Swap on M-series iPads, allowing up to 16 GB per foreground app.\n• Monitor Swap and Pageouts curves to observe NVMe swap-induced frame hitches."
                )

                platformCard(
                    icon: "checkmark.seal",
                    tint: .orange,
                    title: l10n.isChinese ? "IPA 签名与权限 (Entitlements) 差异" : "IPA Signing & Entitlement Limits",
                    bodyText: l10n.isChinese
                        ? "• 默认 CI 构建的未签名 IPA 不包含受限 Entitlement，可直接通过 AltStore / SideStore / Sideloadly（免费个人 Apple ID）或 TrollStore 安装。\n• 如需测试突破默认单进程上限，请使用付费开发者账号并参考仓库根目录的 RAMForge.entitlements.example 开启 Increased Memory Limit 与 Extended Virtual Addressing。"
                        : "• CI builds omit restricted entitlements by default so the IPA can be sideloaded via AltStore / SideStore / Sideloadly (free Apple ID) or TrollStore.\n• For paid developer accounts probing maximum hardware RAM, copy RAMForge.entitlements.example to enable Increased Memory Limit and Extended Virtual Addressing."
                )

                platformCard(
                    icon: "desktopcomputer",
                    tint: .green,
                    title: l10n.isChinese ? "Xcode iOS 模拟器注意事项" : "iOS Simulator Notes",
                    bodyText: l10n.isChinese
                        ? "• 在模拟器上 os_proc_available_memory() 返回 0（代表受 macOS 宿主机大内存与 Swap 约束，无 iOS Jetsam 限额）。\n• 建议在真机上执行 OOM 边界与温控测试，模拟器适合功能验证与 CI 自动化回归。"
                        : "• os_proc_available_memory() returns 0 on Simulator (backed by macOS host memory/swap without mobile Jetsam enforcement).\n• Run OOM boundary and thermal tests on physical iOS 27 devices; use Simulator for CI regression and UI checks."
                )
            }
            .padding(14)
        }
    }

    private func compatRow(_ key: String, _ val: String) -> some View {
        HStack {
            Text(key)
                .font(.caption)
                .foregroundStyle(.secondary)
            Spacer()
            Text(val)
                .font(.caption.monospacedDigit().weight(.semibold))
        }
    }

    private func platformCard(icon: String, tint: Color, title: String, bodyText: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Label(title, systemImage: icon)
                .font(.subheadline.weight(.bold))
                .foregroundStyle(tint)
            Text(bodyText)
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 16))
    }
}
