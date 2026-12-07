import Foundation
import os

struct AllocatedChunk: Sendable {
    let id: UInt64
    let address: UInt
    let size: Int
    let allocator: AllocatorKind
}

struct AllocationBatchResult: Sendable {
    let bytesAdded: UInt64
    let attempts: Int
    let failures: Int
}

final class AllocationPool: @unchecked Sendable {
    private struct State {
        var chunks: [AllocatedChunk] = []
        var nextId: UInt64 = 1
        var totalBytes: UInt64 = 0
        var totalAttempts: Int = 0
        var totalFailures: Int = 0
        var lastBandwidthMBps: Double = 0
        var lastLatencyNs: Double = 0
    }

    private let lock = OSAllocatedUnfairLock(initialState: State())

    deinit {
        releaseAll()
    }

    var allocatedBytes: UInt64 {
        lock.withLock { $0.totalBytes }
    }

    var allocatedMB: Double {
        Double(allocatedBytes) / (1024.0 * 1024.0)
    }

    var chunkCount: Int {
        lock.withLock { $0.chunks.count }
    }

    var stats: (attempts: Int, failures: Int) {
        lock.withLock { ($0.totalAttempts, $0.totalFailures) }
    }

    var latestBenchmark: (bandwidthMBps: Double, latencyNs: Double) {
        lock.withLock { ($0.lastBandwidthMBps, $0.lastLatencyNs) }
    }

    func resetCounters() {
        lock.withLock {
            $0.totalAttempts = 0
            $0.totalFailures = 0
            $0.lastBandwidthMBps = 0
            $0.lastLatencyNs = 0
        }
    }

    func allocate(
        bytesToAdd: UInt64,
        blockStrategy: BlockSizeStrategy,
        customBlockSizeKB: Int,
        allocator: AllocatorKind,
        touchStrategy: TouchPageStrategy,
        threadCount: Int
    ) -> AllocationBatchResult {
        guard bytesToAdd > 0 else {
            return AllocationBatchResult(bytesAdded: 0, attempts: 0, failures: 0)
        }

        // Plan chunk sizes up front
        var plannedSizes: [Int] = []
        var remaining = Int(min(bytesToAdd, UInt64(Int.max)))
        while remaining > 0 {
            let nextSizes = blockStrategy.chunkSizesBytes(customKB: customBlockSizeKB, remainingBytes: remaining)
            guard let first = nextSizes.first, first > 0 else { break }
            plannedSizes.append(first)
            remaining -= first
            if plannedSizes.count >= 65536 { break }
        }

        let workers = max(1, min(threadCount, plannedSizes.count))
        let group = DispatchGroup()
        let queue = DispatchQueue(label: "com.starryskyehk.ramforge.alloc", qos: .userInitiated, attributes: .concurrent)

        let resultsLock = OSAllocatedUnfairLock(initialState: (chunks: [AllocatedChunk](), added: UInt64(0), attempts: 0, failures: 0))
        let baseSeed = UInt64(Date().timeIntervalSince1970 * 1_000_000)

        for workerIdx in 0..<workers {
            group.enter()
            queue.async {
                var localChunks: [AllocatedChunk] = []
                var localAdded: UInt64 = 0
                var localAttempts = 0
                var localFailures = 0

                var idx = workerIdx
                while idx < plannedSizes.count {
                    let sz = plannedSizes[idx]
                    localAttempts += 1
                    var rawPtr: UnsafeMutableRawPointer?
                    let rc = rf_block_alloc(sz, allocator.cValue, &rawPtr)
                    if rc == 0, let ptr = rawPtr {
                        if touchStrategy != .none {
                            _ = rf_block_touch(ptr, sz, touchStrategy.cValue, baseSeed ^ UInt64(idx))
                        }
                        let chunk = AllocatedChunk(
                            id: UInt64(idx + 1),
                            address: UInt(bitPattern: ptr),
                            size: sz,
                            allocator: allocator
                        )
                        localChunks.append(chunk)
                        localAdded += UInt64(sz)
                    } else {
                        localFailures += 1
                    }
                    idx += workers
                }

                let chunksToCommit = localChunks
                let addedToCommit = localAdded
                let attemptsToCommit = localAttempts
                let failuresToCommit = localFailures

                resultsLock.withLock { st in
                    st.chunks.append(contentsOf: chunksToCommit)
                    st.added += addedToCommit
                    st.attempts += attemptsToCommit
                    st.failures += failuresToCommit
                }
                group.leave()
            }
        }

        group.wait()

        let finalResult = resultsLock.withLock { $0 }
        lock.withLock { st in
            for ch in finalResult.chunks {
                let assigned = AllocatedChunk(
                    id: st.nextId,
                    address: ch.address,
                    size: ch.size,
                    allocator: ch.allocator
                )
                st.nextId += 1
                st.chunks.append(assigned)
            }
            st.totalBytes += finalResult.added
            st.totalAttempts += finalResult.attempts
            st.totalFailures += finalResult.failures
        }

        return AllocationBatchResult(
            bytesAdded: finalResult.added,
            attempts: finalResult.attempts,
            failures: finalResult.failures
        )
    }

    func allocateSingleContiguous(
        sizeBytes: Int,
        allocator: AllocatorKind,
        touchStrategy: TouchPageStrategy
    ) -> Bool {
        guard sizeBytes > 0 else { return false }
        var rawPtr: UnsafeMutableRawPointer?
        let rc = rf_block_alloc(sizeBytes, allocator.cValue, &rawPtr)
        guard rc == 0, let ptr = rawPtr else {
            lock.withLock {
                $0.totalAttempts += 1
                $0.totalFailures += 1
            }
            return false
        }

        if touchStrategy != .none {
            _ = rf_block_touch(ptr, sizeBytes, touchStrategy.cValue, UInt64(Date().timeIntervalSince1970 * 1000))
        }

        let addr = UInt(bitPattern: ptr)
        lock.withLock { st in
            let chunk = AllocatedChunk(
                id: st.nextId,
                address: addr,
                size: sizeBytes,
                allocator: allocator
            )
            st.nextId += 1
            st.chunks.append(chunk)
            st.totalBytes += UInt64(sizeBytes)
            st.totalAttempts += 1
        }
        return true
    }

    func retouchAll(policy: TouchPageStrategy) {
        guard policy != .none else { return }
        let snapshot = lock.withLock { $0.chunks }
        let seed = UInt64(Date().timeIntervalSince1970 * 1000)
        for (i, ch) in snapshot.enumerated() {
            if let ptr = UnsafeMutableRawPointer(bitPattern: ch.address) {
                _ = rf_block_touch(ptr, ch.size, policy.cValue, seed ^ UInt64(i))
            }
        }
    }

    func release(bytes: UInt64) {
        guard bytes > 0 else { return }
        let removed: [AllocatedChunk] = lock.withLock { st in
            var freed: UInt64 = 0
            var toFree: [AllocatedChunk] = []
            while freed < bytes, let last = st.chunks.popLast() {
                toFree.append(last)
                freed += UInt64(last.size)
                st.totalBytes = st.totalBytes >= UInt64(last.size) ? st.totalBytes - UInt64(last.size) : 0
            }
            return toFree
        }

        for ch in removed {
            if let ptr = UnsafeMutableRawPointer(bitPattern: ch.address) {
                rf_block_free(ptr, ch.size, ch.allocator.cValue)
            }
        }
    }

    @discardableResult
    func releaseOddIndexed() -> UInt64 {
        let removed: [AllocatedChunk] = lock.withLock { st in
            var kept: [AllocatedChunk] = []
            var toFree: [AllocatedChunk] = []
            kept.reserveCapacity(st.chunks.count / 2 + 1)

            for (idx, ch) in st.chunks.enumerated() {
                if idx % 2 == 1 {
                    toFree.append(ch)
                    st.totalBytes = st.totalBytes >= UInt64(ch.size) ? st.totalBytes - UInt64(ch.size) : 0
                } else {
                    kept.append(ch)
                }
            }
            st.chunks = kept
            return toFree
        }

        var freed: UInt64 = 0
        for ch in removed {
            if let ptr = UnsafeMutableRawPointer(bitPattern: ch.address) {
                rf_block_free(ptr, ch.size, ch.allocator.cValue)
                freed += UInt64(ch.size)
            }
        }
        return freed
    }

    func releaseAll() {
        let removed: [AllocatedChunk] = lock.withLock { st in
            let copy = st.chunks
            st.chunks.removeAll()
            st.totalBytes = 0
            st.lastBandwidthMBps = 0
            st.lastLatencyNs = 0
            return copy
        }

        for ch in removed {
            if let ptr = UnsafeMutableRawPointer(bitPattern: ch.address) {
                rf_block_free(ptr, ch.size, ch.allocator.cValue)
            }
        }
    }

    func runAccessBenchmark(pattern: AccessPattern, threadCount: Int) -> (bandwidthMBps: Double, latencyNs: Double) {
        guard pattern != .idleHold else {
            lock.withLock {
                $0.lastBandwidthMBps = 0
                $0.lastLatencyNs = 0
            }
            return (0, 0)
        }

        let snapshot = lock.withLock { $0.chunks }
        guard !snapshot.isEmpty else {
            return (0, 0)
        }

        let workers = max(1, min(threadCount, snapshot.count))
        let maxSliceBytes = 16 * 1024 * 1024
        let startIdx = Int.random(in: 0..<snapshot.count)

        var selectedChunks: [AllocatedChunk] = []
        for offset in 0..<workers {
            selectedChunks.append(snapshot[(startIdx + offset) % snapshot.count])
        }

        let group = DispatchGroup()
        let queue = DispatchQueue(label: "com.starryskyehk.ramforge.rwbench", qos: .userInitiated, attributes: .concurrent)
        let aggLock = OSAllocatedUnfairLock(initialState: (sumBW: 0.0, sumLat: 0.0, count: 0))
        let seed = UInt64(Date().timeIntervalSince1970 * 1_000_000)

        for (i, ch) in selectedChunks.enumerated() {
            group.enter()
            queue.async {
                guard let ptr = UnsafeMutableRawPointer(bitPattern: ch.address) else {
                    group.leave()
                    return
                }
                let sliceSize = min(ch.size, maxSliceBytes)
                var scratchPtr: UnsafeMutableRawPointer?
                if pattern == .memcpyBench && sliceSize >= 4096 {
                    _ = rf_block_alloc(sliceSize, RF_ALLOC_MALLOC, &scratchPtr)
                }

                var res = rf_rw_result_t()
                rf_rw_benchmark(ptr, scratchPtr, sliceSize, pattern.cValue, seed ^ UInt64(i * 977), &res)

                if let sp = scratchPtr {
                    rf_block_free(sp, sliceSize, RF_ALLOC_MALLOC)
                }

                if res.operations > 0 {
                    let bw = res.bandwidth_mbps
                    let lat = res.avg_latency_ns
                    aggLock.withLock { st in
                        st.sumBW += bw
                        st.sumLat += lat
                        st.count += 1
                    }
                }
                group.leave()
            }
        }

        group.wait()

        let agg = aggLock.withLock { $0 }
        let totalBW = agg.sumBW
        let avgLat = agg.count > 0 ? agg.sumLat / Double(agg.count) : 0.0

        lock.withLock {
            $0.lastBandwidthMBps = totalBW
            $0.lastLatencyNs = avgLat
        }
        return (totalBW, avgLat)
    }
}
