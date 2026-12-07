#ifndef RAMForgeNative_h
#define RAMForgeNative_h

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef enum {
    RF_ALLOC_MALLOC = 0,
    RF_ALLOC_POSIX_MEMALIGN = 1,
    RF_ALLOC_VM_ALLOCATE = 2
} rf_allocator_t;

typedef enum {
    RF_TOUCH_NONE = 0,
    RF_TOUCH_PER_PAGE = 1,
    RF_TOUCH_FULL_RANDOM = 2,
    RF_TOUCH_ZERO_FILL = 3
} rf_touch_t;

typedef enum {
    RF_RW_IDLE = 0,
    RF_RW_SEQ_WRITE = 1,
    RF_RW_RANDOM_READ = 2,
    RF_RW_MEMCPY = 3,
    RF_RW_MEMSET = 4,
    RF_RW_MIXED = 5
} rf_rw_pattern_t;

typedef struct {
    double bandwidth_mbps;
    double avg_latency_ns;
    uint64_t bytes_processed;
    uint64_t operations;
    uint64_t checksum;
} rf_rw_result_t;

typedef struct {
    uint64_t phys_footprint_bytes;
    uint64_t resident_size_bytes;
    uint64_t virtual_size_bytes;
    uint64_t internal_bytes;
    uint64_t compressed_bytes;
    uint64_t proc_available_bytes;

    uint64_t sys_free_bytes;
    uint64_t sys_active_bytes;
    uint64_t sys_inactive_bytes;
    uint64_t sys_wired_bytes;
    uint64_t sys_compressed_bytes;
    uint64_t sys_speculative_bytes;

    uint64_t pageouts;
    uint64_t swapins;
    uint64_t swapouts;

    uint64_t swap_total_bytes;
    uint64_t swap_used_bytes;

    double app_cpu_percent;
    uint64_t cpu_user_ticks;
    uint64_t cpu_system_ticks;
    uint64_t cpu_nice_ticks;
    uint64_t cpu_idle_ticks;

    uint64_t os_page_size;
    int32_t telemetry_valid;
} rf_telemetry_t;

size_t rf_page_size(void);

int rf_block_alloc(size_t size, rf_allocator_t allocator, void **out_ptr);

void rf_block_free(void *ptr, size_t size, rf_allocator_t allocator);

uint64_t rf_block_touch(void *ptr, size_t size, rf_touch_t policy, uint64_t seed);

void rf_rw_benchmark(
    void *ptr,
    void *scratch_ptr,
    size_t size,
    rf_rw_pattern_t pattern,
    uint64_t seed,
    rf_rw_result_t *out_result
);

int rf_read_telemetry(rf_telemetry_t *out_telemetry);

#ifdef __cplusplus
}
#endif

#endif /* RAMForgeNative_h */
