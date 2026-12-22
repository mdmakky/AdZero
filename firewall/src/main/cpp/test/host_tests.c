/* Host tests for libadzfwd: plain main(), CHECK macros, the engine on its own pthread. */
#include <pthread.h>
#include <stdio.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "adz.h"
#include "tun_pair.h"

static int failed, passed, cur_failed;
#define CHECK(c) do { if (!(c)) { fprintf(stderr, "  FAIL %s:%d: %s\n", __FILE__, __LINE__, #c); cur_failed = 1; return; } } while (0)

static long long now_ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000LL + t.tv_nsec / 1000000;
}

/* ---- per-test fixture ---- */
static struct {
    int fds[2];
    struct adz_engine *e;
    pthread_t thread;
    int run_result;
} T;

static void *engine_main(void *arg) {
    (void)arg;
    T.run_result = adz_run(T.e);
    return NULL;
}

static struct adz_config default_config(void) {
    struct adz_config c = {.mtu = 1500, .dns4 = {10, 215, 174, 2}, .max_tcp = 1024, .max_udp = 512};
    static const uint8_t dns6[16] = {0xfd, 0x4a, 0x6f, 0x3c, 0x91, 0xd3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2};
    memcpy(c.dns6, dns6, 16);
    return c;
}

static int start(const struct adz_config *c) {
    static const struct adz_callbacks cb = {0};
    if (tun_pair_open(T.fds) < 0) return -1;
    T.e = adz_create(T.fds[0], c, &cb);
    if (T.e == NULL) return -1;
    return pthread_create(&T.thread, NULL, engine_main, NULL);
}

static void finish(void) {
    if (T.e) {
        adz_stop(T.e);
        pthread_join(T.thread, NULL);
        adz_destroy(T.e);
        T.e = NULL;
    }
    close(T.fds[0]);
    close(T.fds[1]);
}

/* ---- tests ---- */
static void engine_starts_and_stops(void) {
    struct adz_config c = default_config();
    CHECK(start(&c) == 0);
    usleep(20000);
    long long t0 = now_ms();
    adz_stop(T.e);
    pthread_join(T.thread, NULL);
    CHECK(now_ms() - t0 < 100);
    CHECK(T.run_result == 0);
    adz_destroy(T.e);
    T.e = NULL;
}

#define TEST(f) { #f, f }
static const struct { const char *name; void (*fn)(void); } tests[] = {
    TEST(engine_starts_and_stops),
};

int main(int argc, char **argv) {
    for (size_t i = 0; i < sizeof tests / sizeof tests[0]; i++) {
        if (argc > 1 && strstr(tests[i].name, argv[1]) == NULL) continue;
        memset(&T, 0, sizeof T);
        cur_failed = 0;
        tests[i].fn();
        finish();
        printf("%s %s\n", cur_failed ? "FAIL" : "ok  ", tests[i].name);
        if (cur_failed) failed++; else passed++;
    }
    printf("%d passed, %d failed\n", passed, failed);
    return failed != 0;
}
