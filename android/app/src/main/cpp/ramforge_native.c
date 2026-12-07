#define _GNU_SOURCE
#include <errno.h>
#include <inttypes.h>
#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>

#ifdef __ANDROID__
#include <EGL/egl.h>
#include <GLES3/gl31.h>
#endif

static volatile uint64_t rf_blackhole = 0;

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
    struct timespec ts;
#ifdef CLOCK_MONOTONIC_RAW
    if (clock_gettime(CLOCK_MONOTONIC_RAW, &ts) == 0) {
        return (uint64_t)ts.tv_sec * 1000000000ULL + (uint64_t)ts.tv_nsec;
    }
#endif
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000ULL + (uint64_t)ts.tv_nsec;
}

static size_t rf_page_size(void) {
    long sz = sysconf(_SC_PAGESIZE);
    return (sz > 0) ? (size_t)sz : 4096U;
}

JNIEXPORT jlong JNICALL
Java_com_starryskyehk_ramforge_nativebridge_NativeMemoryBridge_nativePageSize(
    JNIEnv *env,
    jclass clazz
) {
    (void)env;
    (void)clazz;
    return (jlong)rf_page_size();
}

JNIEXPORT jlong JNICALL
Java_com_starryskyehk_ramforge_nativebridge_NativeMemoryBridge_nativeBlockAlloc(
    JNIEnv *env,
    jclass clazz,
    jlong size_bytes,
    jint allocator
) {
    (void)env;
    (void)clazz;
    if (size_bytes <= 0) {
        return 0;
    }
    size_t sz = (size_t)size_bytes;

    switch (allocator) {
        case 0: { /* malloc */
            void *p = malloc(sz);
            return (jlong)(uintptr_t)p;
        }
        case 1: { /* posix_memalign */
            void *p = NULL;
            size_t align = rf_page_size();
            if (align < sizeof(void *)) {
                align = sizeof(void *);
            }
            if (posix_memalign(&p, align, sz) != 0 || p == NULL) {
                return 0;
            }
            return (jlong)(uintptr_t)p;
        }
        case 2: { /* mmap anonymous */
            void *p = mmap(NULL, sz, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
            if (p == MAP_FAILED || p == NULL) {
                return 0;
            }
            return (jlong)(uintptr_t)p;
        }
        default:
            return 0;
    }
}

JNIEXPORT void JNICALL
Java_com_starryskyehk_ramforge_nativebridge_NativeMemoryBridge_nativeBlockFree(
    JNIEnv *env,
    jclass clazz,
    jlong address,
    jlong size_bytes,
    jint allocator
) {
    (void)env;
    (void)clazz;
    void *ptr = (void *)(uintptr_t)address;
    if (ptr == NULL) {
        return;
    }
    if (allocator == 2) {
        if (size_bytes > 0) {
            munmap(ptr, (size_t)size_bytes);
        }
    } else {
        free(ptr);
    }
}

JNIEXPORT jlong JNICALL
Java_com_starryskyehk_ramforge_nativebridge_NativeMemoryBridge_nativeBlockTouch(
    JNIEnv *env,
    jclass clazz,
    jlong address,
    jlong size_bytes,
    jint policy,
    jlong seed
) {
    (void)env;
    (void)clazz;
    void *ptr = (void *)(uintptr_t)address;
    if (ptr == NULL || size_bytes <= 0 || policy == 0) {
        return 0;
    }

    size_t size = (size_t)size_bytes;
    uint64_t state = (uint64_t)seed ^ (uint64_t)(uintptr_t)ptr ^ 0xA5A55A5AF00DFACEULL;
    uint64_t checksum = 0;

    switch (policy) {
        case 1: { /* RF_TOUCH_PER_PAGE */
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
                uint64_t tail_val = rf_xorshift64star(&state);
                volatile uint64_t *tail = (volatile uint64_t *)(base + size - sizeof(uint64_t));
                *tail = tail_val;
                checksum ^= tail_val;
            }
            rf_blackhole ^= checksum;
            return (jlong)checksum;
        }
        case 2: { /* RF_TOUCH_FULL_RANDOM */
            uint8_t *base = (uint8_t *)ptr;
            size_t qwords = size / sizeof(uint64_t);
            volatile uint64_t *words = (volatile uint64_t *)base;
            for (size_t i = 0; i < qwords; i++) {
                uint64_t val = rf_xorshift64star(&state);
                words[i] = val;
                checksum ^= val;
            }
            for (size_t i = qwords * sizeof(uint64_t); i < size; i++) {
                uint8_t b = (uint8_t)(rf_xorshift64star(&state) & 0xFFU);
                base[i] = b;
                checksum ^= b;
            }
            rf_blackhole ^= checksum;
            return (jlong)checksum;
        }
        case 3: { /* RF_TOUCH_ZERO_FILL */
            memset(ptr, 0, size);
            volatile uint8_t *bytes = (volatile uint8_t *)ptr;
            checksum = (uint64_t)bytes[0] ^ (uint64_t)bytes[size - 1];
            rf_blackhole ^= checksum;
            return (jlong)checksum;
        }
        default:
            return 0;
    }
}

JNIEXPORT jlong JNICALL
Java_com_starryskyehk_ramforge_nativebridge_NativeMemoryBridge_nativeRwBenchmark(
    JNIEnv *env,
    jclass clazz,
    jlong address,
    jlong scratch_address,
    jlong size_bytes,
    jint pattern,
    jlong seed,
    jdoubleArray out_metrics
) {
    (void)clazz;
    void *ptr = (void *)(uintptr_t)address;
    void *scratch = (void *)(uintptr_t)scratch_address;
    if (ptr == NULL || size_bytes < 64 || pattern == 0) {
        return 0;
    }

    size_t size = (size_t)size_bytes;
    uint64_t state = (uint64_t)seed ^ (uint64_t)(uintptr_t)ptr ^ 0x517CC1B727220A95ULL;
    uint64_t checksum = 0;
    uint64_t bytes_processed = 0;
    uint64_t ops = 0;

    uint64_t t0 = rf_now_ns();

    switch (pattern) {
        case 1: { /* SEQ_WRITE */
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
        case 2: { /* RANDOM_READ */
            size_t line_stride = 64;
            size_t num_lines = size / line_stride;
            if (num_lines == 0) num_lines = 1;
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
        case 3: { /* MEMCPY */
            if (scratch != NULL && scratch != ptr) {
                memcpy(scratch, ptr, size);
                volatile uint8_t *dst = (volatile uint8_t *)scratch;
                checksum = (uint64_t)dst[0] ^ (uint64_t)dst[size - 1];
                bytes_processed = (uint64_t)size * 2ULL;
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
        case 4: { /* MEMSET */
            int fill_byte = (int)((rf_xorshift64star(&state) & 0xFEU) | 1U);
            memset(ptr, fill_byte, size);
            volatile uint8_t *base = (volatile uint8_t *)ptr;
            checksum = (uint64_t)base[0] ^ (uint64_t)base[size - 1];
            bytes_processed = (uint64_t)size;
            ops = (uint64_t)(size / 64);
            break;
        }
        case 5: { /* MIXED_RW */
            size_t line_stride = 64;
            size_t num_lines = size / line_stride;
            if (num_lines == 0) num_lines = 1;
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
        default:
            break;
    }

    uint64_t t1 = rf_now_ns();
    rf_blackhole ^= checksum;

    uint64_t elapsed_ns = (t1 > t0) ? (t1 - t0) : 1ULL;
    double elapsed_sec = (double)elapsed_ns / 1e9;
    double mb = (double)bytes_processed / (1024.0 * 1024.0);
    double bw = (elapsed_sec > 0.0) ? (mb / elapsed_sec) : 0.0;
    double lat = (ops > 0) ? ((double)elapsed_ns / (double)ops) : 0.0;

    if (out_metrics != NULL && (*env)->GetArrayLength(env, out_metrics) >= 2) {
        jdouble buf[2] = { bw, lat };
        (*env)->SetDoubleArrayRegion(env, out_metrics, 0, 2, buf);
    }

    return (jlong)ops;
}

static uint64_t parse_kb_value(const char *line, const char *key) {
    size_t klen = strlen(key);
    if (strncmp(line, key, klen) == 0) {
        uint64_t kb = 0;
        if (sscanf(line + klen, "%" SCNu64, &kb) == 1) {
            return kb * 1024ULL;
        }
    }
    return 0;
}

JNIEXPORT jint JNICALL
Java_com_starryskyehk_ramforge_nativebridge_NativeMemoryBridge_nativeReadTelemetry(
    JNIEnv *env,
    jclass clazz,
    jlongArray out_longs
) {
    (void)clazz;
    if (out_longs == NULL || (*env)->GetArrayLength(env, out_longs) < 15) {
        return 0;
    }

    jlong res[15];
    memset(res, 0, sizeof(res));

    uint64_t pss_bytes = 0;
    uint64_t rss_bytes = 0;
    uint64_t vsz_bytes = 0;
    uint64_t swap_pss_bytes = 0;
    uint64_t private_dirty_bytes = 0;
    uint64_t vm_swap_bytes = 0;

    /* 1. /proc/self/smaps_rollup for true Linux PSS / RSS / SwapPss */
    FILE *f_smaps = fopen("/proc/self/smaps_rollup", "r");
    if (f_smaps != NULL) {
        char line[256];
        while (fgets(line, sizeof(line), f_smaps) != NULL) {
            uint64_t v = 0;
            if ((v = parse_kb_value(line, "Pss:")) > 0) pss_bytes = v;
            else if ((v = parse_kb_value(line, "Rss:")) > 0) rss_bytes = v;
            else if ((v = parse_kb_value(line, "SwapPss:")) > 0) swap_pss_bytes = v;
            else if ((v = parse_kb_value(line, "Private_Dirty:")) > 0) private_dirty_bytes = v;
        }
        fclose(f_smaps);
    }

    /* 2. /proc/self/status for VmSize / VmRSS / VmSwap fallback */
    FILE *f_status = fopen("/proc/self/status", "r");
    if (f_status != NULL) {
        char line[256];
        while (fgets(line, sizeof(line), f_status) != NULL) {
            uint64_t v = 0;
            if ((v = parse_kb_value(line, "VmSize:")) > 0) vsz_bytes = v;
            else if (rss_bytes == 0 && (v = parse_kb_value(line, "VmRSS:")) > 0) rss_bytes = v;
            else if ((v = parse_kb_value(line, "VmSwap:")) > 0) vm_swap_bytes = v;
        }
        fclose(f_status);
    }
    if (pss_bytes == 0) pss_bytes = rss_bytes;
    if (swap_pss_bytes == 0) swap_pss_bytes = vm_swap_bytes;

    /* 3. /proc/meminfo for system available RAM and zRAM/Swap */
    uint64_t mem_total = 0;
    uint64_t mem_avail = 0;
    uint64_t mem_free = 0;
    uint64_t swap_total = 0;
    uint64_t swap_free = 0;
    uint64_t swap_cached = 0;

    FILE *f_mem = fopen("/proc/meminfo", "r");
    if (f_mem != NULL) {
        char line[256];
        while (fgets(line, sizeof(line), f_mem) != NULL) {
            uint64_t v = 0;
            if ((v = parse_kb_value(line, "MemTotal:")) > 0) mem_total = v;
            else if ((v = parse_kb_value(line, "MemAvailable:")) > 0) mem_avail = v;
            else if ((v = parse_kb_value(line, "MemFree:")) > 0) mem_free = v;
            else if ((v = parse_kb_value(line, "SwapTotal:")) > 0) swap_total = v;
            else if ((v = parse_kb_value(line, "SwapFree:")) > 0) swap_free = v;
            else if ((v = parse_kb_value(line, "SwapCached:")) > 0) swap_cached = v;
        }
        fclose(f_mem);
    }
    if (mem_avail == 0) mem_avail = mem_free;
    uint64_t swap_used = (swap_total >= swap_free) ? (swap_total - swap_free) : 0;

    /* 4. /proc/stat for system CPU ticks */
    uint64_t sys_cpu_total = 0;
    uint64_t sys_cpu_idle = 0;
    FILE *f_stat = fopen("/proc/stat", "r");
    if (f_stat != NULL) {
        char line[512];
        if (fgets(line, sizeof(line), f_stat) != NULL && strncmp(line, "cpu ", 4) == 0) {
            uint64_t c[10] = {0};
            int n = sscanf(
                line + 4,
                "%" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64,
                &c[0], &c[1], &c[2], &c[3], &c[4], &c[5], &c[6], &c[7], &c[8], &c[9]
            );
            for (int i = 0; i < n; i++) {
                sys_cpu_total += c[i];
            }
            if (n >= 4) sys_cpu_idle += c[3];
            if (n >= 5) sys_cpu_idle += c[4]; /* iowait */
        }
        fclose(f_stat);
    }

    /* 5. /proc/self/stat for process utime + stime ticks */
    uint64_t proc_cpu_ticks = 0;
    FILE *f_pstat = fopen("/proc/self/stat", "r");
    if (f_pstat != NULL) {
        char buf[1024];
        size_t nr = fread(buf, 1, sizeof(buf) - 1, f_pstat);
        fclose(f_pstat);
        if (nr > 0) {
            buf[nr] = '\0';
            char *rparen = strrchr(buf, ')');
            if (rparen != NULL) {
                char state_ch = 0;
                uint64_t d[12] = {0};
                /* After ') ': state(3), ppid(4)..majflt(12), utime(14), stime(15) */
                int matched = sscanf(
                    rparen + 2,
                    "%c %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64 " %" SCNu64,
                    &state_ch, &d[0], &d[1], &d[2], &d[3], &d[4], &d[5], &d[6], &d[7], &d[8], &d[9], &d[10], &d[11]
                );
                if (matched >= 13) {
                    proc_cpu_ticks = d[10] + d[11];
                }
            }
        }
    }

    long clk_tck = sysconf(_SC_CLK_TCK);

    res[0] = (jlong)pss_bytes;
    res[1] = (jlong)rss_bytes;
    res[2] = (jlong)vsz_bytes;
    res[3] = (jlong)swap_pss_bytes;
    res[4] = (jlong)private_dirty_bytes;
    res[5] = (jlong)mem_total;
    res[6] = (jlong)mem_avail;
    res[7] = (jlong)swap_total;
    res[8] = (jlong)swap_used;
    res[9] = (jlong)swap_cached;
    res[10] = (jlong)sys_cpu_total;
    res[11] = (jlong)sys_cpu_idle;
    res[12] = (jlong)proc_cpu_ticks;
    res[13] = (jlong)rf_page_size();
    res[14] = (jlong)((clk_tck > 0) ? clk_tck : 100L);

    (*env)->SetLongArrayRegion(env, out_longs, 0, 15, res);
    return 1;
}

#ifdef __ANDROID__
typedef struct {
    EGLDisplay display;
    EGLSurface surface;
    EGLContext context;
    GLuint program;
    GLuint ssbo;
    size_t ssbo_bytes;
    int initialized;
    char renderer[128];
} rf_gpu_ctx_t;

static __thread rf_gpu_ctx_t g_gpu = {
    EGL_NO_DISPLAY, EGL_NO_SURFACE, EGL_NO_CONTEXT, 0, 0, 0, 0, {0}
};

static const char *kComputeShader =
    "#version 310 es\n"
    "layout(local_size_x = 128, local_size_y = 1, local_size_z = 1) in;\n"
    "layout(std430, binding = 0) buffer DataBuf { vec4 items[]; };\n"
    "uniform uint uCount;\n"
    "uniform uint uIter;\n"
    "void main() {\n"
    "    uint gid = gl_GlobalInvocationID.x;\n"
    "    if (gid >= uCount) return;\n"
    "    vec4 v = items[gid];\n"
    "    for (uint i = 0u; i < uIter; i++) {\n"
    "        v = v * vec4(1.000123, 0.999877, 1.000311, 0.999689) + vec4(0.0001);\n"
    "        v = v - floor(v);\n"
    "    }\n"
    "    items[gid] = v;\n"
    "}\n";

static int rf_gpu_init(void) {
    if (g_gpu.initialized) {
        return g_gpu.program != 0 ? 1 : 0;
    }
    g_gpu.initialized = 1;

    EGLDisplay dpy = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (dpy == EGL_NO_DISPLAY || !eglInitialize(dpy, NULL, NULL)) {
        return 0;
    }

    const EGLint cfg_attrs[] = {
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_NONE
    };
    EGLConfig cfg;
    EGLint num_cfg = 0;
    if (!eglChooseConfig(dpy, cfg_attrs, &cfg, 1, &num_cfg) || num_cfg < 1) {
        eglTerminate(dpy);
        return 0;
    }

    const EGLint pb_attrs[] = { EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE };
    EGLSurface surf = eglCreatePbufferSurface(dpy, cfg, pb_attrs);
    if (surf == EGL_NO_SURFACE) {
        eglTerminate(dpy);
        return 0;
    }

    const EGLint ctx_attrs[] = {
        EGL_CONTEXT_CLIENT_VERSION, 3,
        EGL_NONE
    };
    EGLContext ctx = eglCreateContext(dpy, cfg, EGL_NO_CONTEXT, ctx_attrs);
    if (ctx == EGL_NO_CONTEXT) {
        eglDestroySurface(dpy, surf);
        eglTerminate(dpy);
        return 0;
    }

    if (!eglMakeCurrent(dpy, surf, surf, ctx)) {
        eglDestroyContext(dpy, ctx);
        eglDestroySurface(dpy, surf);
        eglTerminate(dpy);
        return 0;
    }

    const char *ren = (const char *)glGetString(GL_RENDERER);
    if (ren != NULL) {
        snprintf(g_gpu.renderer, sizeof(g_gpu.renderer), "%s", ren);
    }

    GLint major = 0, minor = 0;
    glGetIntegerv(GL_MAJOR_VERSION, &major);
    glGetIntegerv(GL_MINOR_VERSION, &minor);
    if (major < 3 || (major == 3 && minor < 1)) {
        eglMakeCurrent(dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        eglDestroyContext(dpy, ctx);
        eglDestroySurface(dpy, surf);
        eglTerminate(dpy);
        return 0;
    }

    GLuint shader = glCreateShader(GL_COMPUTE_SHADER);
    glShaderSource(shader, 1, &kComputeShader, NULL);
    glCompileShader(shader);
    GLint compiled = 0;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &compiled);
    if (!compiled) {
        glDeleteShader(shader);
        eglMakeCurrent(dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        eglDestroyContext(dpy, ctx);
        eglDestroySurface(dpy, surf);
        eglTerminate(dpy);
        return 0;
    }

    GLuint prog = glCreateProgram();
    glAttachShader(prog, shader);
    glLinkProgram(prog);
    glDeleteShader(shader);
    GLint linked = 0;
    glGetProgramiv(prog, GL_LINK_STATUS, &linked);
    if (!linked) {
        glDeleteProgram(prog);
        eglMakeCurrent(dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        eglDestroyContext(dpy, ctx);
        eglDestroySurface(dpy, surf);
        eglTerminate(dpy);
        return 0;
    }

    g_gpu.display = dpy;
    g_gpu.surface = surf;
    g_gpu.context = ctx;
    g_gpu.program = prog;
    return 1;
}

static void rf_gpu_cleanup(void) {
    if (g_gpu.display == EGL_NO_DISPLAY) {
        g_gpu.initialized = 0;
        return;
    }
    eglMakeCurrent(g_gpu.display, g_gpu.surface, g_gpu.surface, g_gpu.context);
    if (g_gpu.ssbo != 0) {
        glDeleteBuffers(1, &g_gpu.ssbo);
        g_gpu.ssbo = 0;
        g_gpu.ssbo_bytes = 0;
    }
    if (g_gpu.program != 0) {
        glDeleteProgram(g_gpu.program);
        g_gpu.program = 0;
    }
    eglMakeCurrent(g_gpu.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(g_gpu.display, g_gpu.context);
    eglDestroySurface(g_gpu.display, g_gpu.surface);
    eglTerminate(g_gpu.display);
    g_gpu.display = EGL_NO_DISPLAY;
    g_gpu.surface = EGL_NO_SURFACE;
    g_gpu.context = EGL_NO_CONTEXT;
    g_gpu.initialized = 0;
}
#endif

JNIEXPORT jstring JNICALL
Java_com_starryskyehk_ramforge_nativebridge_NativeMemoryBridge_nativeGetGpuRenderer(
    JNIEnv *env,
    jclass clazz
) {
    (void)clazz;
#ifdef __ANDROID__
    if (!rf_gpu_init()) {
        return (*env)->NewStringUTF(env, "GLES Compute Unavailable");
    }
    jstring out = (*env)->NewStringUTF(env, g_gpu.renderer[0] ? g_gpu.renderer : "OpenGL ES 3.1 GPU");
    rf_gpu_cleanup();
    return out;
#else
    return (*env)->NewStringUTF(env, "Host JVM");
#endif
}

JNIEXPORT jint JNICALL
Java_com_starryskyehk_ramforge_nativebridge_NativeMemoryBridge_nativeGpuComputePass(
    JNIEnv *env,
    jclass clazz,
    jint buffer_mb,
    jint iterations
) {
    (void)env;
    (void)clazz;
#ifdef __ANDROID__
    if (!rf_gpu_init()) {
        return 0;
    }
    eglMakeCurrent(g_gpu.display, g_gpu.surface, g_gpu.surface, g_gpu.context);

    int clamped_mb = buffer_mb < 4 ? 4 : (buffer_mb > 256 ? 256 : buffer_mb);
    size_t target_bytes = (size_t)clamped_mb * 1024U * 1024U;
    if (g_gpu.ssbo == 0 || g_gpu.ssbo_bytes != target_bytes) {
        if (g_gpu.ssbo == 0) {
            glGenBuffers(1, &g_gpu.ssbo);
        }
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, g_gpu.ssbo);
        glBufferData(GL_SHADER_STORAGE_BUFFER, (GLsizeiptr)target_bytes, NULL, GL_DYNAMIC_COPY);
        g_gpu.ssbo_bytes = target_bytes;
    }

    GLuint vec4_count = (GLuint)(target_bytes / (sizeof(float) * 4U));
    GLuint iter_count = (GLuint)(iterations < 4 ? 4 : iterations);

    glUseProgram(g_gpu.program);
    glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, g_gpu.ssbo);
    GLint loc_count = glGetUniformLocation(g_gpu.program, "uCount");
    GLint loc_iter = glGetUniformLocation(g_gpu.program, "uIter");
    glUniform1ui(loc_count, vec4_count);
    glUniform1ui(loc_iter, iter_count);

    GLuint groups = (vec4_count + 127U) / 128U;
    glDispatchCompute(groups, 1, 1);
    glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);
    glFinish();
    return 1;
#else
    (void)buffer_mb;
    (void)iterations;
    return 0;
#endif
}

JNIEXPORT void JNICALL
Java_com_starryskyehk_ramforge_nativebridge_NativeMemoryBridge_nativeGpuRelease(
    JNIEnv *env,
    jclass clazz
) {
    (void)env;
    (void)clazz;
#ifdef __ANDROID__
    rf_gpu_cleanup();
#endif
}
