<div align="center">

<img src="docs/assets/icon.png" alt="RAMForge App Icon" width="96" height="96" />

# RAMForge for iOS 27

**开源原生 iOS 27 / iPadOS 内存压力测试软件与 Mach 内核遥测实验室**  
*Open-source Native iOS Memory Stress Test, Jetsam OOM Probe & Mach Telemetry Lab (Free IPA)*

<p>
  <a href="https://github.com/StarrySkyehk/RAMForge_Ios/releases/tag/v1.0.0"><img src="https://img.shields.io/github/v/release/StarrySkyehk/RAMForge_Ios?color=22d3ee&label=Release&style=for-the-badge" alt="Release v1.0.0" /></a>
  <a href="https://github.com/StarrySkyehk/RAMForge_Ios/releases"><img src="https://img.shields.io/github/downloads/StarrySkyehk/RAMForge_Ios/total?color=34d399&label=IPA%20Downloads&style=for-the-badge" alt="Downloads" /></a>
  <a href="https://github.com/StarrySkyehk/RAMForge_Ios/actions/workflows/build-ipa.yml"><img src="https://img.shields.io/github/actions/workflow/status/StarrySkyehk/RAMForge_Ios/build-ipa.yml?branch=main&label=Xcode%2027%20CI&style=for-the-badge" alt="Xcode 27 CI" /></a>
  <img src="https://img.shields.io/badge/iOS-17%20--%2027%2B%20%7C%20iPadOS-0a84ff?style=for-the-badge" alt="iOS 17-27+" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-f59e0b?style=for-the-badge" alt="MIT License" /></a>
</p>

**[⬇ Download IPA (`v1.0.0`)](https://github.com/StarrySkyehk/RAMForge_Ios/releases/download/v1.0.0/RAMForge-iOS27-unsigned.ipa)** ·
**[🌐 Official Website](https://starryskyehk.github.io/RAMForge_Ios/)** ·
**[📦 AltStore / SideStore Source](https://starryskyehk.github.io/RAMForge_Ios/altstore-source.json)** ·
**[📊 Submit Device Benchmark](https://github.com/StarrySkyehk/RAMForge_Ios/issues/new?template=device_benchmark.yml)**

</div>

---

<p align="center">
  <img src="docs/assets/preview-showcase.png" alt="RAMForge iOS 27 Live Telemetry, Stress Forge, and Report Comparison Preview" width="100%" />
</p>

**RAMForge** 是一款专为 **iOS 27（兼容 iOS 17–27+ / iPadOS）** 打造的原生内存与系统综合压力实验室（SwiftUI + C/Mach 内核遥测 + Metal Compute + GitHub Actions macOS 云端构建 `.ipa`）。

A native **iOS 27** memory stress & system telemetry laboratory built with SwiftUI, C/Mach kernel instrumentation, Metal GPU compute kernels, and automated GitHub Actions macOS `.ipa` CI packaging.

---

## 适用场景 / Who Is RAMForge For?

| 检索需求 / Search Intent | RAMForge 解决的问题 / How RAMForge Helps |
| --- | --- |
| **iOS 内存压力测试软件 / iOS memory stress test IPA** | 无需越狱、无需 Mac 编译，下载 Release `.ipa` 即可在真机进行 256MB / 1GB / 自定义精准加压。 |
| **iPhone 杀后台 / Jetsam OOM 边界实测** | 实时读取 `os_proc_available_memory()` 与 `phys_footprint`，安全模式防崩推算上限，或关闭安全模式实测真机强杀点并重启自动恢复报告。 |
| **iOS 内存泄漏线性回归检测 / iOS leak detection** | 循环分配释放并静置基线采样，通过 OLS 线性回归计算斜率（MB/cycle）与 $R^2$ 自动判定泄漏。 |
| **iPadOS M 系列 Swap & 压缩压测** | 利用 `xorshift64*` 不可压缩写页穿透 Apple VM Compressor，实时观测 `vm.swapusage`、`pageouts` 与 120Hz 掉帧影响。 |
| **iOS 开发者 CI 自动化内存回归** | 通过 `ramforge://` 深链接、`--ramforge-auto-run` 与配套 `cli/ramforge-cli` 进行自动化压测并执行 FPS/Jank/OOM 门禁校验。 |

---

## 核心功能矩阵 / Feature Checklist

### 1. 核心压测引擎 (Core Stress Engine)
- **固定内存占用 (Fixed Memory)**：支持 128 MB / 256 MB / 512 MB / 1 GB / 2 GB 快捷或自定义精确分配并保持。
- **阶梯加压 (Step Ramp)**：每 N 秒步进增加 X MB，直到目标值或触发安全保护阈值。
- **脉冲/峰值测试 (Pulse / Spike)**：交替高/低基线脉冲分配与释放，模拟真实业务流量突增。
- **持续稳定测试 (Endurance Hold)**：支持 10 分钟 / 30 分钟 / 1 小时及自定义长稳压测，定期重触页面防止系统压缩回收。
- **分配块与分配器可调**：小块 (64 KB) / 中块 (2 MB) / 大块 (32 MB) / 混合块 / 自定义块大小；支持 `malloc`、`posix_memalign`、`vm_allocate`。
- **Touch Pages 策略**：
  - `None`：仅保留虚拟地址（观察 VSZ 与 RSS 惰性分页差异）
  - `WritePerPage`：使用不可压缩的 `xorshift64*` 随机熵写入每个 16 KB 物理页，穿透 Apple VM Compressor 真正占住内存
  - `FullRandom`：全量随机填充不可压缩页
  - `ZeroFill`：`memset 0` 对比系统零页与压缩器优化行为
- **多线程与读写混合**：1–16 并发线程；支持顺序写、LCG 跨缓存行随机读（测真实 DRAM 延迟）、`memcpy`、`memset` 与混合读写带宽测试。

### 2. 实时监控与可视化 (Real-Time Telemetry & Visualization)
- **Mach 内核遥测**：`phys_footprint`（iOS Jetsam 等效 PSS）、`RSS`、`VSZ`、应用压缩页、`os_proc_available_memory()` Jetsam 剩余配额、系统可用内存、`vm.swapusage` / `pageouts`、应用与系统 CPU%、温控状态、电池电量。
- **前台帧率与卡顿监测**：基于 `CADisplayLink`（支持最高 120Hz ProMotion）实时监测 FPS、帧耗时（ms）、掉帧与卡顿（Jank）数。
- **实时叠加曲线 (Swift Charts)**：目标压力 + 实际足迹 + 系统可用内存 + 可开关叠加 RSS/Swap/CPU/FPS，并自动在曲线上标注低内存警告与停止事件线。
- **事件时间线 (Event Timeline)**：支持按生命周期、低内存警告、内核压力、温控、OOM 分类过滤。

### 3. 测试报告、导出与跨设备对比 (Reporting & Reproducibility)
- **自动生成报告**：完整保存设备型号、iOS 版本、参数配置、峰值/均值、FPS、带宽/延迟、温控、耗时与 OOM 状态。
- **一键导出与分享**：支持 **PDF（含 CoreGraphics 矢量压力曲线图）**、**CSV**、**JSON** 文件生成并通过 `ShareLink` / iOS「文件」App（`UIFileSharingEnabled`）导出。
- **历史对比与导入**：支持同设备不同系统版本、或跨设备导入 JSON 报告进行叠加曲线与指标差异（Delta）对比。
- **一键复现**：支持复制/粘贴配置 JSON 与 `ramforge://run?...` 深链接 URL。

### 4. 进阶差异化能力 (Advanced Differentiators)
- **内存泄漏检测**：循环分配释放后静置采样，通过 OLS 线性回归计算基线斜率（MB/cycle）与 $R^2$ 自动判定是否泄漏（含演示模式开关）。
- **碎片化测试**：混合块分配后隔块释放制造棋盘空洞，统计连续大块探测分配失败率。
- **低内存行为观测 & OOM 边界逼近**：支持「OOM 安全模式」（在 Jetsam 临界前保护停机并估算上限），也支持关闭安全模式进行真实崩溃极限探测，并在下一次启动时**自动从原子检查点恢复崩溃前的内存上限报告**。
- **CPU / Metal GPU 联合压力**：多核 FP64/位运算负载 + Metal `.storageModeShared` 并行计算内核。
- **自定义脚本模式**：支持行式 DSL（`ALLOC` / `HOLD` / `RAMP` / `PULSE` / `CPU` / `FREE`）与 JSON 脚本编辑及**实时加载曲线预览**。
- **CLI / Shortcuts / CI 自动化**：AppIntents 快捷指令、`ramforge://` 深链接、`--ramforge-auto-run` 启动参数及配套 `cli/ramforge-cli`。

### 5. 产品体验 (UX & Education)
- 深色 / 浅色 / 跟随系统模式，简体中文 / English 实时切换，简洁 / 全部仪表盘切换。
- 内置指标原理解析库、iPhone / iPadOS Swap / Entitlements 平台限制实时检测，以及**建议的 MVP 演进路线**。

---

## 下载与安装 / Download & Install IPA

### 方式 1：直接下载 Release IPA（推荐）
从 [GitHub Releases](https://github.com/StarrySkyehk/RAMForge_Ios/releases/tag/v1.0.0) 下载 **`RAMForge-iOS27-unsigned.ipa`**（SHA-256 见 `SHA256SUMS.txt`）：
- **免费个人 Apple ID**：通过 **AltStore**、**SideStore** 或 **Sideloadly** 重签名安装至 iPhone / iPad（iOS 17–27+）。
- **AltStore / SideStore 订阅源**：添加源地址自动获取更新：
  ```text
  https://starryskyehk.github.io/RAMForge_Ios/altstore-source.json
  ```
- **巨魔 / 企业 / 开发者证书**：支持 TrollStore 直接安装；或在 GitHub Secrets 配置 `BUILD_CERTIFICATE_BASE64`、`P12_PASSWORD`、`BUILD_PROVISION_PROFILE_BASE64`、`KEYCHAIN_PASSWORD` 自动输出已签名 `.ipa`。
- **高内存上限 Entitlements（可选）**：默认构建不包含受限权限以保证个人免费证书可侧载；付费开发者账号可参考 `RAMForge.entitlements.example` 启用 `com.apple.developer.kernel.increased-memory-limit`。

### 方式 2：GitHub Actions 云端自编译
本项目已配置 [.github/workflows/build-ipa.yml](.github/workflows/build-ipa.yml)，使用 GitHub 官方 **`xcode-27` (macOS 27 arm64 + Xcode 27.2 + iOS 27.2 SDK)** runner 自动完成：
1. 安装 `xcodegen` 并由 `project.yml` 生成 `RAMForge.xcodeproj`
2. 动态查找最新的 iOS 27.x Simulator 并运行全部 `RAMForgeTests` 单元测试
3. 编译 arm64 Release 产物并打包验证 `.ipa`（包含 `SHA256SUMS.txt`）
4. 上传构建产物 **`RAMForge-iOS27-IPA`**（可在 GitHub Repository → **Actions** → 对应运行记录 → **Artifacts** 下载）

---

## 常见问题 / FAQ

- **为什么普通分配内存测试不到 iOS 真机上限？**  
  iOS 采用 WKdm/LZ4 内存压缩器，全零或重复字节会被内核高度压缩。RAMForge 默认在每 16 KB 物理页写入不可压缩的 `xorshift64*` 数据，确保 `task_vm_info.phys_footprint` 真实增长。
- **在 iOS 模拟器上为什么显示没有 Jetsam 上限？**  
  Apple 在模拟器上让 `os_proc_available_memory()` 返回 `0`，代表受 macOS 宿主机内存约束；建议在真机进行 OOM 边界与温控测试。
- **如果想要对比不同机型或不同 iOS 版本的表现怎么办？**  
  在「报告」页导出 JSON 分享到另一台设备并点击「导入 JSON」，即可开启「对比」模式查看叠加曲线和各项 Delta 差异；也欢迎通过 [Device Benchmark Issue](https://github.com/StarrySkyehk/RAMForge_Ios/issues/new?template=device_benchmark.yml) 分享实测数据。

---

## CLI 与自动化 API / Automation Reference

### 1. Deep Link (`ramforge://`)
```text
ramforge://run?mode=stepRamp&targetMB=512&stepMB=64&duration=30&touch=page&pattern=mixed&autostart=1
```

### 2. Companion CLI (`cli/ramforge-cli`)
```bash
# 生成复现链接
./cli/ramforge-cli deep-link --preset medium --target-mb 512 --duration 30

# 在已启动的 iOS 27 模拟器自动运行并导出 JSON 报告
./cli/ramforge-cli run-sim --udid booted --preset light --export-format json

# 在连接的 iOS 27 真机运行
./cli/ramforge-cli run-device --device <UDID> --mode fixed --target-mb 512 --duration 60

# CI 卡口校验（非零退出码表示未达标）
./cli/ramforge-cli verify-report ./report.json --min-fps 45 --max-janks 20 --fail-on-oom --fail-on-leak
```

---

## 建议的 MVP 路线 / Recommended MVP Roadmap

| 阶段 | 目标 | 状态 |
| --- | --- | --- |
| **Phase 1: MVP 核心** | 固定占用、阶梯加压、脉冲、长稳、块策略、Touch Pages、多线程与 R/W 带宽 | ✅ 已内置 |
| **Phase 2: 监控与报告** | Mach `phys_footprint`/RSS/VSZ/Swap/CPU/FPS/温控曲线、时间线、PDF/CSV/JSON 导出与对比 | ✅ 已内置 |
| **Phase 3: 差异化进阶** | 泄漏线性回归、碎片化探针、OOM 边界安全模式与崩溃恢复、Metal GPU 联合负载、自定义 DSL/JSON 脚本 | ✅ 已内置 |
| **Phase 4: CI 与高配额拓展** | GitHub Actions `xcode-27` `.ipa` 流水线、`ramforge-cli`、可选付费 Entitlements 与 MetricKit | ✅ 已就绪 |

---

## License

Released under the [MIT License](LICENSE).