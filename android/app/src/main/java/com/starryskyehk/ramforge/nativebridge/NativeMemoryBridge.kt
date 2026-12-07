package com.starryskyehk.ramforge.nativebridge

data class NativeTelemetrySnapshot(
    val pssBytes: Long,
    val rssBytes: Long,
    val vszBytes: Long,
    val swapPssBytes: Long,
    val privateDirtyBytes: Long,
    val memTotalBytes: Long,
    val memAvailableBytes: Long,
    val swapTotalBytes: Long,
    val swapUsedBytes: Long,
    val swapCachedBytes: Long,
    val sysCpuTotalTicks: Long,
    val sysCpuIdleTicks: Long,
    val procCpuTicks: Long,
    val osPageSize: Long,
    val clockTicksPerSecond: Long,
    val isValid: Boolean
)

object NativeMemoryBridge {
    @Volatile
    var isNativeLoaded: Boolean = false
        private set

    init {
        isNativeLoaded = try {
            System.loadLibrary("ramforge_native")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    @JvmStatic
    external fun nativePageSize(): Long

    @JvmStatic
    external fun nativeBlockAlloc(sizeBytes: Long, allocator: Int): Long

    @JvmStatic
    external fun nativeBlockFree(address: Long, sizeBytes: Long, allocator: Int)

    @JvmStatic
    external fun nativeBlockTouch(address: Long, sizeBytes: Long, policy: Int, seed: Long): Long

    @JvmStatic
    external fun nativeRwBenchmark(
        address: Long,
        scratchAddress: Long,
        sizeBytes: Long,
        pattern: Int,
        seed: Long,
        outMetrics: DoubleArray
    ): Long

    @JvmStatic
    external fun nativeReadTelemetry(outLongs: LongArray): Int

    @JvmStatic
    external fun nativeGetGpuRenderer(): String

    @JvmStatic
    external fun nativeGpuComputePass(bufferMB: Int, iterations: Int): Int

    @JvmStatic
    external fun nativeGpuRelease()

    fun pageSize(): Long = if (isNativeLoaded) nativePageSize() else 4096L

    fun readTelemetry(): NativeTelemetrySnapshot {
        if (!isNativeLoaded) {
            return NativeTelemetrySnapshot(
                pssBytes = 0, rssBytes = 0, vszBytes = 0, swapPssBytes = 0,
                privateDirtyBytes = 0, memTotalBytes = 0, memAvailableBytes = 0,
                swapTotalBytes = 0, swapUsedBytes = 0, swapCachedBytes = 0,
                sysCpuTotalTicks = 0, sysCpuIdleTicks = 0, procCpuTicks = 0,
                osPageSize = 4096, clockTicksPerSecond = 100, isValid = false
            )
        }
        val arr = LongArray(15)
        val ok = nativeReadTelemetry(arr)
        return NativeTelemetrySnapshot(
            pssBytes = arr[0],
            rssBytes = arr[1],
            vszBytes = arr[2],
            swapPssBytes = arr[3],
            privateDirtyBytes = arr[4],
            memTotalBytes = arr[5],
            memAvailableBytes = arr[6],
            swapTotalBytes = arr[7],
            swapUsedBytes = arr[8],
            swapCachedBytes = arr[9],
            sysCpuTotalTicks = arr[10],
            sysCpuIdleTicks = arr[11],
            procCpuTicks = arr[12],
            osPageSize = arr[13].coerceAtLeast(4096L),
            clockTicksPerSecond = arr[14].coerceAtLeast(1L),
            isValid = ok != 0
        )
    }
}
