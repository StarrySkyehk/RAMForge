package com.starryskyehk.ramforge.engine

import com.starryskyehk.ramforge.models.AccessPattern
import com.starryskyehk.ramforge.models.AllocatorKind
import com.starryskyehk.ramforge.models.BlockSizeStrategy
import com.starryskyehk.ramforge.models.TouchPageStrategy
import com.starryskyehk.ramforge.nativebridge.NativeMemoryBridge
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.min

data class AllocatedChunk(
    val id: Long,
    val address: Long,
    val sizeBytes: Long,
    val allocator: AllocatorKind
)

data class AllocationBatchResult(
    val bytesAdded: Long,
    val attempts: Int,
    val failures: Int
)

class AllocationPool {
    private val lock = ReentrantLock()
    private val chunks = mutableListOf<AllocatedChunk>()
    private var nextId: Long = 1L
    private var totalBytes: Long = 0L
    private var totalAttempts: Int = 0
    private var totalFailures: Int = 0
    private var lastBandwidthMBps: Double = 0.0
    private var lastLatencyNs: Double = 0.0

    val allocatedBytes: Long
        get() = lock.withLock { totalBytes }

    val allocatedMB: Double
        get() = allocatedBytes.toDouble() / (1024.0 * 1024.0)

    val chunkCount: Int
        get() = lock.withLock { chunks.size }

    val stats: Pair<Int, Int>
        get() = lock.withLock { totalAttempts to totalFailures }

    val latestBenchmark: Pair<Double, Double>
        get() = lock.withLock { lastBandwidthMBps to lastLatencyNs }

    fun resetCounters() {
        lock.withLock {
            totalAttempts = 0
            totalFailures = 0
            lastBandwidthMBps = 0.0
            lastLatencyNs = 0.0
        }
    }

    fun allocate(
        bytesToAdd: Long,
        blockStrategy: BlockSizeStrategy,
        customBlockSizeKB: Int,
        allocator: AllocatorKind,
        touchStrategy: TouchPageStrategy,
        threadCount: Int
    ): AllocationBatchResult {
        if (bytesToAdd <= 0L || !NativeMemoryBridge.isNativeLoaded) {
            return AllocationBatchResult(0L, 0, 0)
        }

        val plannedSizes = mutableListOf<Long>()
        var remaining = bytesToAdd
        while (remaining > 0L && plannedSizes.size < 65536) {
            val next = blockStrategy.nextChunkSizeBytes(customBlockSizeKB, remaining).toLong()
            if (next <= 0L) break
            plannedSizes.add(next)
            remaining -= next
        }

        val workers = threadCount.coerceIn(1, plannedSizes.size.coerceAtLeast(1))
        val pool = Executors.newFixedThreadPool(workers)
        val futures = mutableListOf<Future<Triple<List<AllocatedChunk>, Long, Pair<Int, Int>>>>()
        val baseSeed = System.nanoTime()

        for (workerIdx in 0 until workers) {
            futures.add(pool.submit<Triple<List<AllocatedChunk>, Long, Pair<Int, Int>>> {
                val localChunks = mutableListOf<AllocatedChunk>()
                var localAdded = 0L
                var localAttempts = 0
                var localFailures = 0

                var idx = workerIdx
                while (idx < plannedSizes.size) {
                    val sz = plannedSizes[idx]
                    localAttempts++
                    val addr = NativeMemoryBridge.nativeBlockAlloc(sz, allocator.nativeId)
                    if (addr != 0L) {
                        if (touchStrategy != TouchPageStrategy.none) {
                            NativeMemoryBridge.nativeBlockTouch(addr, sz, touchStrategy.nativeId, baseSeed xor idx.toLong())
                        }
                        localChunks.add(AllocatedChunk(0L, addr, sz, allocator))
                        localAdded += sz
                    } else {
                        localFailures++
                    }
                    idx += workers
                }
                Triple(localChunks, localAdded, localAttempts to localFailures)
            })
        }

        var sumAdded = 0L
        var sumAttempts = 0
        var sumFailures = 0
        val collected = mutableListOf<AllocatedChunk>()
        for (f in futures) {
            val (list, added, counts) = f.get()
            collected.addAll(list)
            sumAdded += added
            sumAttempts += counts.first
            sumFailures += counts.second
        }
        pool.shutdown()

        lock.withLock {
            for (ch in collected) {
                chunks.add(ch.copy(id = nextId++))
            }
            totalBytes += sumAdded
            totalAttempts += sumAttempts
            totalFailures += sumFailures
        }

        return AllocationBatchResult(sumAdded, sumAttempts, sumFailures)
    }

    fun allocateSingleContiguous(
        sizeBytes: Long,
        allocator: AllocatorKind,
        touchStrategy: TouchPageStrategy
    ): Boolean {
        if (sizeBytes <= 0L || !NativeMemoryBridge.isNativeLoaded) return false
        val addr = NativeMemoryBridge.nativeBlockAlloc(sizeBytes, allocator.nativeId)
        if (addr == 0L) {
            lock.withLock {
                totalAttempts++
                totalFailures++
            }
            return false
        }
        if (touchStrategy != TouchPageStrategy.none) {
            NativeMemoryBridge.nativeBlockTouch(addr, sizeBytes, touchStrategy.nativeId, System.nanoTime())
        }
        lock.withLock {
            chunks.add(AllocatedChunk(nextId++, addr, sizeBytes, allocator))
            totalBytes += sizeBytes
            totalAttempts++
        }
        return true
    }

    fun retouchAll(policy: TouchPageStrategy) {
        if (policy == TouchPageStrategy.none || !NativeMemoryBridge.isNativeLoaded) return
        val snapshot = lock.withLock { chunks.toList() }
        val seed = System.nanoTime()
        snapshot.forEachIndexed { idx, ch ->
            NativeMemoryBridge.nativeBlockTouch(ch.address, ch.sizeBytes, policy.nativeId, seed xor idx.toLong())
        }
    }

    fun release(bytes: Long) {
        if (bytes <= 0L) return
        val toFree = lock.withLock {
            val list = mutableListOf<AllocatedChunk>()
            var freed = 0L
            while (freed < bytes && chunks.isNotEmpty()) {
                val last = chunks.removeAt(chunks.lastIndex)
                list.add(last)
                freed += last.sizeBytes
                totalBytes = (totalBytes - last.sizeBytes).coerceAtLeast(0L)
            }
            list
        }
        if (NativeMemoryBridge.isNativeLoaded) {
            for (ch in toFree) {
                NativeMemoryBridge.nativeBlockFree(ch.address, ch.sizeBytes, ch.allocator.nativeId)
            }
        }
    }

    fun releaseOddIndexed(): Long {
        val toFree = lock.withLock {
            val kept = mutableListOf<AllocatedChunk>()
            val removed = mutableListOf<AllocatedChunk>()
            chunks.forEachIndexed { idx, ch ->
                if (idx % 2 == 1) {
                    removed.add(ch)
                    totalBytes = (totalBytes - ch.sizeBytes).coerceAtLeast(0L)
                } else {
                    kept.add(ch)
                }
            }
            chunks.clear()
            chunks.addAll(kept)
            removed
        }
        var freed = 0L
        if (NativeMemoryBridge.isNativeLoaded) {
            for (ch in toFree) {
                NativeMemoryBridge.nativeBlockFree(ch.address, ch.sizeBytes, ch.allocator.nativeId)
                freed += ch.sizeBytes
            }
        }
        return freed
    }

    fun releaseAll() {
        val toFree = lock.withLock {
            val copy = chunks.toList()
            chunks.clear()
            totalBytes = 0L
            lastBandwidthMBps = 0.0
            lastLatencyNs = 0.0
            copy
        }
        if (NativeMemoryBridge.isNativeLoaded) {
            for (ch in toFree) {
                NativeMemoryBridge.nativeBlockFree(ch.address, ch.sizeBytes, ch.allocator.nativeId)
            }
        }
    }

    fun runAccessBenchmark(pattern: AccessPattern, threadCount: Int): Pair<Double, Double> {
        if (pattern == AccessPattern.idleHold || !NativeMemoryBridge.isNativeLoaded) {
            lock.withLock {
                lastBandwidthMBps = 0.0
                lastLatencyNs = 0.0
            }
            return 0.0 to 0.0
        }

        val snapshot = lock.withLock { chunks.toList() }
        if (snapshot.isEmpty()) return 0.0 to 0.0

        val workers = threadCount.coerceIn(1, snapshot.size)
        val maxSliceBytes = 16L * 1024L * 1024L
        val startIdx = (0 until snapshot.size).random()
        val selected = (0 until workers).map { snapshot[(startIdx + it) % snapshot.size] }

        val pool = Executors.newFixedThreadPool(workers)
        val futures = mutableListOf<Future<Pair<Double, Double>?>>()
        val seed = System.nanoTime()

        selected.forEachIndexed { i, ch ->
            futures.add(pool.submit<Pair<Double, Double>?> {
                val sliceSize = min(ch.sizeBytes, maxSliceBytes)
                var scratchAddr = 0L
                if (pattern == AccessPattern.memcpyBench && sliceSize >= 4096L) {
                    scratchAddr = NativeMemoryBridge.nativeBlockAlloc(sliceSize, AllocatorKind.malloc.nativeId)
                }
                val metrics = DoubleArray(2)
                val ops = NativeMemoryBridge.nativeRwBenchmark(
                    ch.address,
                    scratchAddr,
                    sliceSize,
                    pattern.nativeId,
                    seed xor (i * 977L),
                    metrics
                )
                if (scratchAddr != 0L) {
                    NativeMemoryBridge.nativeBlockFree(scratchAddr, sliceSize, AllocatorKind.malloc.nativeId)
                }
                if (ops > 0L) metrics[0] to metrics[1] else null
            })
        }

        var sumBW = 0.0
        var sumLat = 0.0
        var count = 0
        for (f in futures) {
            val res = f.get()
            if (res != null) {
                sumBW += res.first
                sumLat += res.second
                count++
            }
        }
        pool.shutdown()

        val avgLat = if (count > 0) sumLat / count.toDouble() else 0.0
        lock.withLock {
            lastBandwidthMBps = sumBW
            lastLatencyNs = avgLat
        }
        return sumBW to avgLat
    }
}
