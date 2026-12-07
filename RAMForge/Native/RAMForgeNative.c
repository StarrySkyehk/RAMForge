#include "RAMForgeNative.h"

#include <errno.h>
#include <mach/mach.h>
#include <mach/mach_time.h>
#include <mach/processor_info.h>
#include <mach/task_info.h>
#include <mach/vm_map.h>
#include <os/proc.h>
#include <stdlib.h>
#include <string.h>
#include <sys/sysctl.h>
#include <sys/types.h>
#include <unistd.h>

/* Volatile sink prevents optimizing compilers from eliding benchmark loads/stores. */
static volatile uint64_t rf_blackhole = 0;

/* ABI-identical mirror of Darwin's struct xsw_usage for iOS SDK portability. */
struct rf_xsw_usage {
    uint64_t xsu_total;
    uint64_t xsu_avail;
    uint64_t xsu_used;
    uint32_t xsu_pagesize;
    int32_t xsu_encrypted;
};

static inline uint64_t rf_xorshift64star(uint64_t *state) {
    uint64_t x = *state;
    if (x == 0) {
        x = 0x9E3779B97F4A7C15ULL;
    }
    x ^= x >> 12;
    x ^= x << 25;
    x ^= x >> 27;
    *state = x;
    return x * 0x2545F4914F6CDD1DULL;
}

static uint64_t rf_now_ns(void) {
    static mach_timebase_info_data_t timebase = {0, 0};
    if (timebase.denom == 0) {
        mach_timebase_info(&timebase);
        if (timebase.denom == 0) {
            timebase.numer = 1;
            timebase.denom = 1;
        }
    }
    uint64_t t = mach_absolute_time();
    return (uint64_t)(((__uint128_t)t * timebase.numer) / timebase.denom);
}

size_t rf_page_size(void) {
    long sz = sysconf(_SC_PAGESIZE);
    if (sz <= 0) {
        return 16384;
    }
    return (size_t)sz;
}

int rf_block_alloc(size_t size, rf_allocator_t allocator, void **out_ptr) {
    if (out_ptr == NULL || size == 0) {
        return EINVAL;
    }
    *out_ptr = NULL;

    switch (allocator) {
        case RF_ALLOC_MALLOC: {
            void *p = malloc(size);
            if (p == NULL) {
                return errno != 0 ? errno : ENOMEM;
            }
            *out_ptr = p;
            return 0;
        }
        case RF_ALLOC_POSIX_MEMALIGN: {
            void *p = NULL;
            size_t align = rf_page_size();
            if (align < sizeof(void *)) {
                align = sizeof(void *);
            }
            int rc = posix_memalign(&p, align, size);
            if (rc != 0 || p == NULL) {
                return rc != 0 ? rc : ENOMEM;
            }
            *out_ptr = p;
            return 0;
        }
        case RF_ALLOC_VM_ALLOCATE: {
            vm_address_t addr = 0;
            kern_return_t kr = vm_allocate(mach_task_self(), &addr, (vm_size_t)size, VM_FLAGS_ANYWHERE);
            if (kr != KERN_SUCCESS || addr == 0) {
                return (int)(kr != KERN_SUCCESS ? kr : ENOMEM);
            }
            *out_ptr = (void *)addr;
            return 0;
        }
    }
    return EINVAL;
}

void rf_block_free(void *ptr, size_t size, rf_allocator_t allocator) {
    if (ptr == NULL) {
        return;
    }
    switch (allocator) {
        case RF_ALLOC_MALLOC:
        case RF_ALLOC_POSIX_MEMALIGN:
            free(ptr);
            break;
        case RF_ALLOC_VM_ALLOCATE:
            if (size > 0) {
                vm_deallocate(mach_task_self(), (vm_address_t)ptr, (vm_size_t)size);
            }
            break;
    }
}

uint64_t rf_block_touch(void *ptr, size_t size, rf_touch_t policy, uint64_t seed) {
    if (ptr == NULL || size == 0 || policy == RF_TOUCH_NONE) {
        return 0;
    }

    uint64_t state = seed ^ (uint64_t)(uintptr_t)ptr ^ 0xA5A55A5AF00DFACEULL;
    uint64_t checksum = 0;

    switch (policy) {
        case RF_TOUCH_NONE:
            return 0;

        case RF_TOUCH_ZERO_FILL: {
            memset(ptr, 0, size);
            volatile uint8_t *bytes = (volatile uint8_t *)ptr;
            checksum = (uint64_t)bytes[0] ^ (uint64_t)bytes[size - 1];
            rf_blackhole ^= checksum;
            return checksum;
        }

        case RF_TOUCH_PER_PAGE: {
            size_t page = rf_page_size();
            uint8_t *base = (uint8_t *)ptr;
            if (size < sizeof(uint64_t)) {
                for (size_t i = 0; i < size; i++) {
                    uint8_t v = (uint8_t)(rf_xorshift64star(&state) & 0xFFU);
                    base[i] = v;
                    checksum ^= v;
                }
            } else {
                for (size_t offset = 0; offset < size; offset += page) {
                    uint64_t val = rf_xorshift64star(&state);
                    size_t write_offset = (offset + sizeof(uint64_t) <= size) ? offset : (size - sizeof(uint64_t));
                    volatile uint64_t *slot = (volatile uint64_t *)(base + write_offset);
                    *slot = val;
                    checksum ^= val;
                }
                /* Also touch the tail bytes to ensure the final page is dirty. */
                uint64_t tail_val = rf_xorshift64star(&state);
                volatile uint64_t *tail = (volatile uint64_t *)(base + size - sizeof(uint64_t));
                *tail = tail_val;
                checksum ^= tail_val;
            }
            rf_blackhole ^= checksum;
            return checksum;
        }

        case RF_TOUCH_FULL_RANDOM: {
            uint8_t *base = (uint8_t *)ptr;
            size_t qwords = size / sizeof(uint64_t);
            volatile uint64_t *words = (volatile uint64_t *)base;
            for (size_t i = 0; i < qwords; i++) {
                uint64_t val = rf_xorshift64star(&state);
                words[i] = val;
                checksum ^= val;
            }
            size_t rem_start = qwords * sizeof(uint64_t);
            for (size_t i = rem_start; i < size; i++) {
                uint8_t b = (uint8_t)(rf_xorshift64star(&state) & 0xFFU);
                base[i] = b;
                checksum ^= b;
            }
            rf_blackhole ^= checksum;
            return checksum;
        }
    }
    return 0;
}

void rf_rw_benchmark(
    void *ptr,
    void *scratch_ptr,
    size_t size,
    rf_rw_pattern_t pattern,
    uint64_t seed,
    rf_rw_result_t *out_result
) {
    if (out_result == NULL) {
        return;
    }
    memset(out_result, 0, sizeof(*out_result));

    if (ptr == NULL || size < 64 || pattern == RF_RW_IDLE) {
        return;
    }

    uint64_t state = seed ^ (uint64_t)(uintptr_t)ptr ^ 0x517CC1B727220A95ULL;
    uint64_t checksum = 0;
    uint64_t bytes_processed = 0;
    uint64_t ops = 0;

    uint64_t t0 = rf_now_ns();

    switch (pattern) {
        case RF_RW_IDLE:
            break;

        case RF_RW_SEQ_WRITE: {
            size_t qwords = size / sizeof(uint64_t);
            volatile uint64_t *words = (volatile uint64_t *)ptr;
            uint64_t val = rf_xorshift64star(&state);
            for (size_t i = 0; i < qwords; i++) {
                val = val * 6364136223846793005ULL + 1442695040888963407ULL;
                words[i] = val;
            }
            checksum = val;
            bytes_processed = (uint64_t)qwords * sizeof(uint64_t);
            ops = (uint64_t)qwords;
            break;
        }

        case RF_RW_RANDOM_READ: {
            /* Stride across 64-byte cache lines using an LCG index to defeat spatial prefetch. */
            size_t line_stride = 64;
            size_t num_lines = size / line_stride;
            if (num_lines == 0) {
                num_lines = 1;
            }
            const volatile uint64_t *words = (const volatile uint64_t *)ptr;
            size_t steps = num_lines < 131072 ? num_lines : 131072;
            uint64_t idx_state = state;
            for (size_t i = 0; i < steps; i++) {
                idx_state = idx_state * 6364136223846793005ULL + 1ULL;
                size_t line_idx = (size_t)(idx_state % num_lines);
                size_t word_idx = (line_idx * line_stride) / sizeof(uint64_t);
                checksum += words[word_idx];
            }
            bytes_processed = (uint64_t)steps * sizeof(uint64_t);
            ops = (uint64_t)steps;
            break;
        }

        case RF_RW_MEMCPY: {
            if (scratch_ptr != NULL && scratch_ptr != ptr) {
                memcpy(scratch_ptr, ptr, size);
                volatile uint8_t *dst = (volatile uint8_t *)scratch_ptr;
                checksum = (uint64_t)dst[0] ^ (uint64_t)dst[size - 1];
                bytes_processed = (uint64_t)size * 2ULL; /* Read + Write traffic */
                ops = (uint64_t)(size / 64);
            } else {
                size_t half = size / 2;
                uint8_t *base = (uint8_t *)ptr;
                memcpy(base + half, base, half);
                volatile uint8_t *dst = (volatile uint8_t *)(base + half);
                checksum = (uint64_t)dst[0] ^ (uint64_t)dst[half - 1];
                bytes_processed = (uint64_t)half * 2ULL;
                ops = (uint64_t)(half / 64);
            }
            break;
        }

        case RF_RW_MEMSET: {
            int fill_byte = (int)((rf_xorshift64star(&state) & 0xFEU) | 1U);
            memset(ptr, fill_byte, size);
            volatile uint8_t *base = (volatile uint8_t *)ptr;
            checksum = (uint64_t)base[0] ^ (uint64_t)base[size - 1];
            bytes_processed = (uint64_t)size;
            ops = (uint64_t)(size / 64);
            break;
        }

        case RF_RW_MIXED: {
            size_t line_stride = 64;
            size_t num_lines = size / line_stride;
            if (num_lines == 0) {
                num_lines = 1;
            }
            volatile uint64_t *words = (volatile uint64_t *)ptr;
            size_t steps = num_lines < 98304 ? num_lines : 98304;
            uint64_t idx_state = state;
            for (size_t i = 0; i < steps; i++) {
                idx_state = idx_state * 6364136223846793005ULL + 1ULL;
                size_t line_idx = (size_t)(idx_state % num_lines);
                size_t word_idx = (line_idx * line_stride) / sizeof(uint64_t);
                if ((i & 1U) == 0U) {
                    uint64_t w = idx_state ^ 0xCAFEBABEDEADBEEFULL;
                    words[word_idx] = w;
                    checksum ^= w;
                } else {
                    checksum += words[word_idx];
                }
            }
            bytes_processed = (uint64_t)steps * sizeof(uint64_t);
            ops = (uint64_t)steps;
            break;
        }
    }

    uint64_t t1 = rf_now_ns();
    rf_blackhole ^= checksum;

    uint64_t elapsed_ns = (t1 > t0) ? (t1 - t0) : 1ULL;
    double elapsed_sec = (double)elapsed_ns / 1e9;
    double mb = (double)bytes_processed / (1024.0 * 1024.0);

    out_result->bandwidth_mbps = (elapsed_sec > 0.0) ? (mb / elapsed_sec) : 0.0;
    out_result->avg_latency_ns = (ops > 0) ? ((double)elapsed_ns / (double)ops) : 0.0;
    out_result->bytes_processed = bytes_processed;
    out_result->operations = ops;
    out_result->checksum = checksum;
}

int rf_read_telemetry(rf_telemetry_t *out_telemetry) {
    if (out_telemetry == NULL) {
        return 0;
    }
    memset(out_telemetry, 0, sizeof(*out_telemetry));
    out_telemetry->os_page_size = (uint64_t)rf_page_size();

    /* 1. Process VM footprint (phys_footprint, RSS, VSZ, compressed) */
    task_vm_info_data_t vm_info;
    memset(&vm_info, 0, sizeof(vm_info));
    mach_msg_type_number_t vm_count = TASK_VM_INFO_COUNT;
    kern_return_t kr_vm = task_info(mach_task_self(), TASK_VM_INFO, (task_info_t)&vm_info, &vm_count);
    if (kr_vm == KERN_SUCCESS) {
        out_telemetry->phys_footprint_bytes = (uint64_t)vm_info.phys_footprint;
        out_telemetry->resident_size_bytes = (uint64_t)vm_info.resident_size;
        out_telemetry->virtual_size_bytes = (uint64_t)vm_info.virtual_size;
        out_telemetry->internal_bytes = (uint64_t)vm_info.internal;
        out_telemetry->compressed_bytes = (uint64_t)vm_info.compressed;
        out_telemetry->telemetry_valid = 1;
    }

    /* 2. Jetsam remaining headroom for current process */
    out_telemetry->proc_available_bytes = (uint64_t)os_proc_available_memory();

    /* 3. Host-wide VM statistics */
    vm_size_t host_psize = 0;
    if (host_page_size(mach_host_self(), &host_psize) != KERN_SUCCESS || host_psize == 0) {
        host_psize = (vm_size_t)out_telemetry->os_page_size;
    }

    vm_statistics64_data_t host_vm;
    memset(&host_vm, 0, sizeof(host_vm));
    mach_msg_type_number_t host_count = HOST_VM_INFO64_COUNT;
    kern_return_t kr_host = host_statistics64(mach_host_self(), HOST_VM_INFO64, (host_info64_t)&host_vm, &host_count);
    if (kr_host == KERN_SUCCESS) {
        uint64_t p = (uint64_t)host_psize;
        out_telemetry->sys_free_bytes = (uint64_t)host_vm.free_count * p;
        out_telemetry->sys_active_bytes = (uint64_t)host_vm.active_count * p;
        out_telemetry->sys_inactive_bytes = (uint64_t)host_vm.inactive_count * p;
        out_telemetry->sys_wired_bytes = (uint64_t)host_vm.wire_count * p;
        out_telemetry->sys_compressed_bytes = (uint64_t)host_vm.compressor_page_count * p;
        out_telemetry->sys_speculative_bytes = (uint64_t)host_vm.speculative_count * p;
        out_telemetry->pageouts = (uint64_t)host_vm.pageouts;
        out_telemetry->swapins = (uint64_t)host_vm.swapins;
        out_telemetry->swapouts = (uint64_t)host_vm.swapouts;
    }

    /* 4. Swap usage via sysctlbyname("vm.swapusage") */
    struct rf_xsw_usage xsw;
    memset(&xsw, 0, sizeof(xsw));
    size_t xsw_len = sizeof(xsw);
    if (sysctlbyname("vm.swapusage", &xsw, &xsw_len, NULL, 0) == 0 && xsw_len >= sizeof(xsw)) {
        out_telemetry->swap_total_bytes = xsw.xsu_total;
        out_telemetry->swap_used_bytes = xsw.xsu_used;
    }

    /* 5. Per-app CPU usage across Mach threads (must vm_deallocate thread_list) */
    thread_act_array_t thread_list = NULL;
    mach_msg_type_number_t thread_count = 0;
    if (task_threads(mach_task_self(), &thread_list, &thread_count) == KERN_SUCCESS && thread_list != NULL) {
        double total_cpu = 0.0;
        for (mach_msg_type_number_t i = 0; i < thread_count; i++) {
            thread_basic_info_data_t thinfo;
            mach_msg_type_number_t th_count = THREAD_BASIC_INFO_COUNT;
            if (thread_info(thread_list[i], THREAD_BASIC_INFO, (thread_info_t)&thinfo, &th_count) == KERN_SUCCESS) {
                if ((thinfo.flags & TH_FLAGS_IDLE) == 0) {
                    total_cpu += ((double)thinfo.cpu_usage / (double)TH_USAGE_SCALE) * 100.0;
                }
            }
        }
        out_telemetry->app_cpu_percent = total_cpu;
        vm_deallocate(
            mach_task_self(),
            (vm_address_t)thread_list,
            (vm_size_t)thread_count * sizeof(thread_act_t)
        );
    }

    /* 6. Host CPU ticks across all cores (must vm_deallocate cpu_info) */
    processor_info_array_t cpu_info = NULL;
    mach_msg_type_number_t num_cpu_info = 0;
    natural_t num_cpus = 0;
    if (host_processor_info(mach_host_self(), PROCESSOR_CPU_LOAD_INFO, &num_cpus, &cpu_info, &num_cpu_info) == KERN_SUCCESS && cpu_info != NULL) {
        processor_cpu_load_info_t load = (processor_cpu_load_info_t)cpu_info;
        uint64_t user_ticks = 0;
        uint64_t sys_ticks = 0;
        uint64_t nice_ticks = 0;
        uint64_t idle_ticks = 0;
        for (natural_t i = 0; i < num_cpus; i++) {
            user_ticks += (uint64_t)load[i].cpu_ticks[CPU_STATE_USER];
            sys_ticks += (uint64_t)load[i].cpu_ticks[CPU_STATE_SYSTEM];
            nice_ticks += (uint64_t)load[i].cpu_ticks[CPU_STATE_NICE];
            idle_ticks += (uint64_t)load[i].cpu_ticks[CPU_STATE_IDLE];
        }
        out_telemetry->cpu_user_ticks = user_ticks;
        out_telemetry->cpu_system_ticks = sys_ticks;
        out_telemetry->cpu_nice_ticks = nice_ticks;
        out_telemetry->cpu_idle_ticks = idle_ticks;
        vm_deallocate(
            mach_task_self(),
            (vm_address_t)cpu_info,
            (vm_size_t)num_cpu_info * sizeof(integer_t)
        );
    }

    return out_telemetry->telemetry_valid;
}
