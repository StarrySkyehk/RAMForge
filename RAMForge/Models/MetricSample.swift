import Foundation

struct MetricSample: Codable, Identifiable, Hashable, Sendable {
    var id: UUID = UUID()
    var timestamp: Date = Date()
    var elapsedSeconds: Double

    // Pressure & Memory (MB)
    var targetMB: Double
    var allocatedMB: Double
    var footprintMB: Double       // iOS Jetsam phys_footprint (PSS equivalent)
    var rssMB: Double             // Mach resident_size
    var vszMB: Double             // Mach virtual_size
    var appCompressedMB: Double   // Task compressed pages
    var procAvailableMB: Double   // os_proc_available_memory
    var sysAvailableMB: Double    // host free + speculative + inactive
    var sysCompressedMB: Double   // host compressor_page_count
    var swapUsedMB: Double        // vm.swapusage used
    var pageoutsDelta: UInt64

    // Compute & Rendering
    var appCPUPercent: Double
    var sysCPUPercent: Double
    var fps: Double
    var frameTimeMs: Double
    var droppedFramesDelta: Int
    var jankCountDelta: Int

    // Environment & Bandwidth
    var thermalLevel: Int         // 0=nominal, 1=fair, 2=serious, 3=critical
    var batteryPercent: Double    // -1 if unavailable
    var batteryCharging: Bool
    var bandwidthMBps: Double
    var latencyNs: Double
}
