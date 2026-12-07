import Foundation
import Metal
import os

final class GPUBurner: @unchecked Sendable {
    private static let shaderSource = """
    #include <metal_stdlib>
    using namespace metal;

    kernel void ramforge_gpu_stress(
        device float4 *buf [[buffer(0)]],
        constant uint &count [[buffer(1)]],
        constant uint &iterations [[buffer(2)]],
        uint gid [[thread_position_in_grid]]
    ) {
        if (gid >= count) return;
        float4 v = buf[gid];
        for (uint i = 0; i < iterations; i++) {
            v = fma(v, float4(1.000123f, 0.999877f, 1.000311f, 0.999689f), float4(0.0001f));
            v = v - floor(v);
        }
        buf[gid] = v;
    }
    """

    private struct State {
        var running: Bool = false
        var intensityPercent: Int = 50
    }

    private let lock = OSAllocatedUnfairLock(initialState: State())
    private let device: MTLDevice?
    private let commandQueue: MTLCommandQueue?
    private let pipelineState: MTLComputePipelineState?
    private var sharedBuffer: MTLBuffer?

    var isAvailable: Bool {
        device != nil && commandQueue != nil && pipelineState != nil
    }

    var isRunning: Bool {
        lock.withLock { $0.running }
    }

    init() {
        let dev = MTLCreateSystemDefaultDevice()
        self.device = dev
        self.commandQueue = dev?.makeCommandQueue()

        if let dev,
           let library = try? dev.makeLibrary(source: Self.shaderSource, options: nil),
           let fn = library.makeFunction(name: "ramforge_gpu_stress") {
            self.pipelineState = try? dev.makeComputePipelineState(function: fn)
        } else {
            self.pipelineState = nil
        }
    }

    deinit {
        stop()
    }

    func start(bufferMB: Int, intensityPercent: Int) {
        guard isAvailable, let device else { return }

        let clampedMB = max(8, min(512, bufferMB))
        let byteSize = clampedMB * 1024 * 1024
        if sharedBuffer == nil || (sharedBuffer?.length ?? 0) != byteSize {
            sharedBuffer = device.makeBuffer(length: byteSize, options: [.storageModeShared])
            if let buf = sharedBuffer {
                let ptr = buf.contents().bindMemory(to: Float.self, capacity: byteSize / MemoryLayout<Float>.size)
                let strideCount = min(4096, byteSize / MemoryLayout<Float>.size)
                for i in 0..<strideCount {
                    ptr[i] = Float(i % 17) * 0.05
                }
            }
        }

        let clampedIntensity = max(5, min(100, intensityPercent))
        let alreadyRunning = lock.withLock { st -> Bool in
            st.intensityPercent = clampedIntensity
            if st.running { return true }
            st.running = true
            return false
        }

        if alreadyRunning { return }

        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            self?.dispatchLoop()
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
        sharedBuffer = nil
    }

    private func dispatchLoop() {
        guard let commandQueue, let pipelineState else {
            lock.withLock { $0.running = false }
            return
        }

        while true {
            let (running, intensity) = lock.withLock { ($0.running, $0.intensityPercent) }
            if !running { break }
            guard let buf = sharedBuffer else { break }

            let float4Count = UInt32(buf.length / (MemoryLayout<Float>.size * 4))
            var countArg = float4Count
            var iterArg = UInt32(max(8, intensity * 2))

            autoreleasepool {
                if let cmdBuf = commandQueue.makeCommandBuffer(),
                   let encoder = cmdBuf.makeComputeCommandEncoder() {
                    encoder.setComputePipelineState(pipelineState)
                    encoder.setBuffer(buf, offset: 0, index: 0)
                    encoder.setBytes(&countArg, length: MemoryLayout<UInt32>.size, index: 1)
                    encoder.setBytes(&iterArg, length: MemoryLayout<UInt32>.size, index: 2)

                    let tgWidth = min(pipelineState.maxTotalThreadsPerThreadgroup, 256)
                    let threadsPerGroup = MTLSize(width: tgWidth, height: 1, depth: 1)
                    let totalThreads = MTLSize(width: Int(float4Count), height: 1, depth: 1)
                    encoder.dispatchThreads(totalThreads, threadsPerThreadgroup: threadsPerGroup)
                    encoder.endEncoding()

                    cmdBuf.commit()
                    cmdBuf.waitUntilCompleted()
                }
            }

            let sleepUs = useconds_t(max(1_000, (100 - intensity) * 450))
            usleep(sleepUs)
        }
    }
}
