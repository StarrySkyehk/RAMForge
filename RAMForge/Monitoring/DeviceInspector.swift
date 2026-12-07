import Foundation
import Metal
import UIKit

enum DeviceInspector {
    static func modelIdentifier() -> String {
        var systemInfo = utsname()
        uname(&systemInfo)
        let machine = systemInfo.machine
        let capacity = MemoryLayout.size(ofValue: machine)
        return withUnsafePointer(to: machine) { ptr in
            ptr.withMemoryRebound(to: CChar.self, capacity: capacity) { cPtr in
                String(cString: cPtr)
            }
        }
    }

    static var isSimulator: Bool {
        #if targetEnvironment(simulator)
        return true
        #else
        return false
        #endif
    }

    static func modelDisplayName(for identifier: String) -> String {
        let map: [String: String] = [
            "iPhone15,2": "iPhone 14 Pro",
            "iPhone15,3": "iPhone 14 Pro Max",
            "iPhone15,4": "iPhone 15",
            "iPhone15,5": "iPhone 15 Plus",
            "iPhone16,1": "iPhone 15 Pro",
            "iPhone16,2": "iPhone 15 Pro Max",
            "iPhone17,1": "iPhone 16 Pro",
            "iPhone17,2": "iPhone 16 Pro Max",
            "iPhone17,3": "iPhone 16",
            "iPhone17,4": "iPhone 16 Plus",
            "iPhone17,5": "iPhone 16e",
            "iPhone18,1": "iPhone 17 Pro",
            "iPhone18,2": "iPhone 17 Pro Max",
            "iPhone18,3": "iPhone 17",
            "iPhone18,4": "iPhone Air",
            "iPhone18,5": "iPhone 17e",
            "iPhone19,1": "iPhone 18 Pro",
            "iPhone19,2": "iPhone 18 Pro Max",
            "iPad14,3": "iPad Pro 11-inch (M2)",
            "iPad14,5": "iPad Pro 12.9-inch (M2)",
            "iPad16,3": "iPad Pro 11-inch (M4)",
            "iPad16,5": "iPad Pro 13-inch (M4)"
        ]
        if isSimulator {
            let simName = ProcessInfo.processInfo.environment["SIMULATOR_DEVICE_NAME"] ?? "iOS Simulator"
            return "\(simName) (\(identifier))"
        }
        return map[identifier] ?? identifier
    }

    @MainActor
    static func maxRefreshRateHz() -> Int {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        return scenes.first?.screen.maximumFramesPerSecond ?? 60
    }

    @MainActor
    static func snapshot() -> DeviceSnapshot {
        let identifier = modelIdentifier()
        let physicalGB = Double(ProcessInfo.processInfo.physicalMemory) / (1024.0 * 1024.0 * 1024.0)
        let gpuName = MTLCreateSystemDefaultDevice()?.name ?? "Unavailable"

        var t = rf_telemetry_t()
        let ok = rf_read_telemetry(&t)
        let ceilingMB: Double?
        if ok != 0 && t.proc_available_bytes > 0 {
            ceilingMB = Double(t.phys_footprint_bytes + t.proc_available_bytes) / (1024.0 * 1024.0)
        } else {
            ceilingMB = nil
        }

        return DeviceSnapshot(
            deviceName: UIDevice.current.name,
            modelIdentifier: identifier,
            modelDisplayName: modelDisplayName(for: identifier),
            systemName: UIDevice.current.systemName,
            systemVersion: UIDevice.current.systemVersion,
            physicalMemoryGB: physicalGB,
            processorCount: ProcessInfo.processInfo.activeProcessorCount,
            gpuName: gpuName,
            maxRefreshRateHz: maxRefreshRateHz(),
            isSimulator: isSimulator,
            estimatedJetsamCeilingMB: ceilingMB
        )
    }
}
