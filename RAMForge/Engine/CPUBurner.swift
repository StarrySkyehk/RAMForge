import Foundation
import os

final class CPUBurner: @unchecked Sendable {
    private struct State {
        var running: Bool = false
        var intensityPercent: Int = 50
        var workerCount: Int = 2
    }

    private let lock = OSAllocatedUnfairLock(initialState: State())

    var isRunning: Bool {
        lock.withLock { $0.running }
    }

    func start(workers: Int, intensityPercent: Int) {
        let clampedWorkers = max(1, min(workers, ProcessInfo.processInfo.activeProcessorCount))
        let clampedIntensity = max(5, min(100, intensityPercent))

        let alreadyRunning = lock.withLock { st -> Bool in
            st.intensityPercent = clampedIntensity
            st.workerCount = clampedWorkers
            if st.running { return true }
            st.running = true
            return false
        }

        if alreadyRunning { return }

        for idx in 0..<clampedWorkers {
            DispatchQueue.global(qos: .userInitiated).async { [weak self] in
                self?.workerLoop(seed: UInt64(idx + 1) * 0x9E3779B97F4A7C15)
            }
        }
    }

    func updateIntensity(_ percent: Int) {
        let clamped = max(0, min(100, percent))
        if clamped == 0 {
            stop()
            return
        }
        lock.withLock { $0.intensityPercent = clamped }
    }

    func stop() {
        lock.withLock { $0.running = false }
    }

    private func workerLoop(seed: UInt64) {
        var x: Double = 1.000123 + Double(seed & 0xFF) * 0.001
        var y: UInt64 = seed

        while true {
            let (running, intensity) = lock.withLock { ($0.running, $0.intensityPercent) }
            if !running { break }

            // Duty-cycle burst inside a 50ms quantum
            let quantumUs: Double = 50_000.0
            let activeNs = UInt64((quantumUs * Double(intensity) / 100.0) * 1_000.0)
            let restUs = useconds_t(max(0.0, quantumUs * Double(100 - intensity) / 100.0))

            let start = DispatchTime.now().uptimeNanoseconds
            while DispatchTime.now().uptimeNanoseconds - start < activeNs {
                for _ in 0..<256 {
                    x = x.addingProduct(1.0000013, 0.0000007)
                    if x > 1e6 { x -= 1e6 }
                    y ^= y >> 12
                    y ^= y << 25
                    y ^= y >> 27
                    y &*= 0x2545F4914F6CDD1D
                }
            }

            if restUs > 100 {
                usleep(restUs)
            }
        }

        // Prevent dead-code elimination
        if x == -9999.0 && y == 123456 {
            print(x, y)
        }
    }
}
