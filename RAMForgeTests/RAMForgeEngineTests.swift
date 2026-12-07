import XCTest
@testable import RAMForge

final class RAMForgeEngineTests: XCTestCase {
    func testAllocationPoolTouchStrategiesAndRelease() {
        let pool = AllocationPool()
        let strategies: [TouchPageStrategy] = [.none, .writePerPage, .fullRandom, .zeroFill]

        for strat in strategies {
            let batch = pool.allocate(
                bytesToAdd: 4 * 1024 * 1024,
                blockStrategy: .medium2MB,
                customBlockSizeKB: 1024,
                allocator: .malloc,
                touchStrategy: strat,
                threadCount: 2
            )
            XCTAssertEqual(batch.failures, 0, "Expected zero allocation failures for \(strat)")
            XCTAssertEqual(batch.bytesAdded, 4 * 1024 * 1024)
            XCTAssertGreaterThan(pool.chunkCount, 0)

            pool.releaseAll()
            XCTAssertEqual(pool.allocatedBytes, 0)
            XCTAssertEqual(pool.chunkCount, 0)
        }
    }

    func testFragmentationOddIndexRelease() {
        let pool = AllocationPool()
        let batch = pool.allocate(
            bytesToAdd: 8 * 1024 * 1024,
            blockStrategy: .small64KB,
            customBlockSizeKB: 64,
            allocator: .posixMemalign,
            touchStrategy: .writePerPage,
            threadCount: 2
        )
        XCTAssertEqual(batch.bytesAdded, 8 * 1024 * 1024)
        let beforeCount = pool.chunkCount
        XCTAssertGreaterThanOrEqual(beforeCount, 64)

        let freed = pool.releaseOddIndexed()
        XCTAssertGreaterThan(freed, 0)
        XCTAssertLessThan(pool.chunkCount, beforeCount)

        pool.releaseAll()
        XCTAssertEqual(pool.allocatedBytes, 0)
    }

    func testReadWriteBenchmarks() {
        let pool = AllocationPool()
        _ = pool.allocate(
            bytesToAdd: 8 * 1024 * 1024,
            blockStrategy: .medium2MB,
            customBlockSizeKB: 2048,
            allocator: .vmAllocate,
            touchStrategy: .writePerPage,
            threadCount: 2
        )

        let patterns: [AccessPattern] = [.sequentialWrite, .randomRead, .memcpyBench, .memsetBench, .mixedRW]
        for pattern in patterns {
            let res = pool.runAccessBenchmark(pattern: pattern, threadCount: 2)
            XCTAssertGreaterThan(res.bandwidthMBps, 0.0, "Bandwidth must be > 0 for \(pattern)")
            XCTAssertGreaterThan(res.latencyNs, 0.0, "Latency must be > 0 for \(pattern)")
        }

        pool.releaseAll()
    }

    func testNativeMachTelemetrySnapshot() {
        var telemetry = rf_telemetry_t()
        let ok = rf_read_telemetry(&telemetry)
        XCTAssertEqual(ok, 1)
        XCTAssertGreaterThan(telemetry.phys_footprint_bytes, 0)
        XCTAssertGreaterThan(telemetry.resident_size_bytes, 0)
        XCTAssertGreaterThan(telemetry.virtual_size_bytes, 0)
        XCTAssertGreaterThan(telemetry.os_page_size, 0)
    }
}
