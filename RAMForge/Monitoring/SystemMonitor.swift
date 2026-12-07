import Foundation
import Observation
import UIKit

@Observable
@MainActor
final class SystemMonitor {
    private(set) var latestSample: MetricSample?
    private(set) var liveSamples: [MetricSample] = []
    private(set) var deviceSnapshot: DeviceSnapshot
    private(set) var memoryWarningCount: Int = 0
    private(set) var criticalPressureCount: Int = 0
    private(set) var currentPressureLevel: String = "Normal"

    var onMemoryWarning: (() -> Void)?
    var onMemoryPressure: ((DispatchSource.MemoryPressureEvent) -> Void)?
    var onThermalStateChange: ((ProcessInfo.ThermalState) -> Void)?

    private let frameMonitor = FrameRateMonitor()
    private var timer: Timer?
    private var pressureSource: DispatchSourceMemoryPressure?
    private var observers: [NSObjectProtocol] = []

    private var prevUserTicks: UInt64 = 0
    private var prevSysTicks: UInt64 = 0
    private var prevNiceTicks: UInt64 = 0
    private var prevIdleTicks: UInt64 = 0
    private var prevPageouts: UInt64 = 0
    private var hasPrevTicks = false

    private var startTime = Date()
    private var externalTargetMBProvider: () -> Double = { 0 }
    private var externalAllocatedMBProvider: () -> Double = { 0 }
    private var externalBenchmarkProvider: () -> (bandwidthMBps: Double, latencyNs: Double) = { (0, 0) }
    private var onNewSample: ((MetricSample) -> Void)?

    init() {
        self.deviceSnapshot = DeviceInspector.snapshot()
    }

    func configureProviders(
        targetMB: @escaping () -> Double,
        allocatedMB: @escaping () -> Double,
        benchmark: @escaping () -> (bandwidthMBps: Double, latencyNs: Double),
        onSample: ((MetricSample) -> Void)? = nil
    ) {
        self.externalTargetMBProvider = targetMB
        self.externalAllocatedMBProvider = allocatedMB
        self.externalBenchmarkProvider = benchmark
        self.onNewSample = onSample
    }

    func resetSessionClock() {
        startTime = Date()
        memoryWarningCount = 0
        criticalPressureCount = 0
        liveSamples.removeAll()
    }

    func start(interval: Double = 0.5) {
        stop()
        UIDevice.current.isBatteryMonitoringEnabled = true
        deviceSnapshot = DeviceInspector.snapshot()
        frameMonitor.start(maxRefreshRateHz: deviceSnapshot.maxRefreshRateHz)
        setupNotificationObservers()
        setupMemoryPressureSource()

        sampleNow()

        let clampedInterval = max(0.2, min(2.0, interval))
        let newTimer = Timer.scheduledTimer(withTimeInterval: clampedInterval, repeats: true) { [weak self] _ in
            Task { @MainActor in
                self?.sampleNow()
            }
        }
        RunLoop.main.add(newTimer, forMode: .common)
        self.timer = newTimer
    }

    func updateSamplingInterval(_ interval: Double) {
        start(interval: interval)
    }

    func stop() {
        timer?.invalidate()
        timer = nil
        frameMonitor.stop()
        pressureSource?.cancel()
        pressureSource = nil
        for token in observers {
            NotificationCenter.default.removeObserver(token)
        }
        observers.removeAll()
    }

    func sampleNow() {
        var raw = rf_telemetry_t()
        let ok = rf_read_telemetry(&raw)
        guard ok != 0 else { return }

        let mbFactor = 1024.0 * 1024.0
        let footprintMB = Double(raw.phys_footprint_bytes) / mbFactor
        let rssMB = Double(raw.resident_size_bytes) / mbFactor
        let vszMB = Double(raw.virtual_size_bytes) / mbFactor
        let appCompMB = Double(raw.compressed_bytes) / mbFactor
        let procAvailMB = Double(raw.proc_available_bytes) / mbFactor

        let sysAvailableBytes = raw.sys_free_bytes + raw.sys_inactive_bytes + raw.sys_speculative_bytes
        let sysAvailMB = Double(sysAvailableBytes) / mbFactor
        let sysCompMB = Double(raw.sys_compressed_bytes) / mbFactor

        // Combine kernel vm.swapusage with compressed memory indicator when swapusage is 0 on iPhones
        let swapMB = Double(raw.swap_used_bytes) / mbFactor

        let pageoutsDelta: UInt64
        if hasPrevTicks && raw.pageouts >= prevPageouts {
            pageoutsDelta = raw.pageouts - prevPageouts
        } else {
            pageoutsDelta = 0
        }
        prevPageouts = raw.pageouts

        // System CPU delta
        var sysCPUPercent = 0.0
        if hasPrevTicks {
            let dUser = raw.cpu_user_ticks >= prevUserTicks ? raw.cpu_user_ticks - prevUserTicks : 0
            let dSys = raw.cpu_system_ticks >= prevSysTicks ? raw.cpu_system_ticks - prevSysTicks : 0
            let dNice = raw.cpu_nice_ticks >= prevNiceTicks ? raw.cpu_nice_ticks - prevNiceTicks : 0
            let dIdle = raw.cpu_idle_ticks >= prevIdleTicks ? raw.cpu_idle_ticks - prevIdleTicks : 0
            let total = dUser + dSys + dNice + dIdle
            if total > 0 {
                sysCPUPercent = (Double(dUser + dSys + dNice) / Double(total)) * 100.0
            }
        }
        prevUserTicks = raw.cpu_user_ticks
        prevSysTicks = raw.cpu_system_ticks
        prevNiceTicks = raw.cpu_nice_ticks
        prevIdleTicks = raw.cpu_idle_ticks
        hasPrevTicks = true

        let frameDelta = frameMonitor.consumeDelta()
        let thermal = thermalLevelInt(ProcessInfo.processInfo.thermalState)

        let rawBat = UIDevice.current.batteryLevel
        let batteryPercent = rawBat >= 0 ? Double(rawBat * 100.0) : -1.0
        let batState = UIDevice.current.batteryState
        let charging = (batState == .charging || batState == .full)

        let bench = externalBenchmarkProvider()

        let sample = MetricSample(
            timestamp: Date(),
            elapsedSeconds: Date().timeIntervalSince(startTime),
            targetMB: externalTargetMBProvider(),
            allocatedMB: externalAllocatedMBProvider(),
            footprintMB: footprintMB,
            rssMB: rssMB,
            vszMB: vszMB,
            appCompressedMB: appCompMB,
            procAvailableMB: procAvailMB,
            sysAvailableMB: sysAvailMB,
            sysCompressedMB: sysCompMB,
            swapUsedMB: swapMB,
            pageoutsDelta: pageoutsDelta,
            appCPUPercent: min(Double(max(1, deviceSnapshot.processorCount)) * 100.0, raw.app_cpu_percent),
            sysCPUPercent: min(100.0, max(0.0, sysCPUPercent)),
            fps: frameDelta.fps,
            frameTimeMs: frameDelta.frameTimeMs,
            droppedFramesDelta: frameDelta.droppedDelta,
            jankCountDelta: frameDelta.jankDelta,
            thermalLevel: thermal,
            batteryPercent: batteryPercent,
            batteryCharging: charging,
            bandwidthMBps: bench.bandwidthMBps,
            latencyNs: bench.latencyNs
        )

        self.latestSample = sample
        self.liveSamples.append(sample)
        if self.liveSamples.count > 240 {
            self.liveSamples.removeFirst(self.liveSamples.count - 240)
        }
        if raw.proc_available_bytes > 0 {
            self.deviceSnapshot.estimatedJetsamCeilingMB = footprintMB + procAvailMB
        }
        self.onNewSample?(sample)
    }

    private func setupNotificationObservers() {
        let nc = NotificationCenter.default

        let memWarn = nc.addObserver(
            forName: UIApplication.didReceiveMemoryWarningNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                guard let self else { return }
                self.memoryWarningCount += 1
                self.onMemoryWarning?()
            }
        }

        let thermalObs = nc.addObserver(
            forName: ProcessInfo.thermalStateDidChangeNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                guard let self else { return }
                let state = ProcessInfo.processInfo.thermalState
                self.onThermalStateChange?(state)
            }
        }

        observers.append(contentsOf: [memWarn, thermalObs])
    }

    private func setupMemoryPressureSource() {
        let source = DispatchSource.makeMemoryPressureSource(
            eventMask: [.normal, .warning, .critical],
            queue: .main
        )
        source.setEventHandler { [weak self] in
            guard let self else { return }
            let event = source.data
            if event.contains(.critical) {
                self.currentPressureLevel = "Critical"
                self.criticalPressureCount += 1
            } else if event.contains(.warning) {
                self.currentPressureLevel = "Warning"
            } else {
                self.currentPressureLevel = "Normal"
            }
            self.onMemoryPressure?(event)
        }
        source.resume()
        self.pressureSource = source
    }

    private func thermalLevelInt(_ state: ProcessInfo.ThermalState) -> Int {
        switch state {
        case .nominal: return 0
        case .fair: return 1
        case .serious: return 2
        case .critical: return 3
        @unknown default: return 0
        }
    }
}
