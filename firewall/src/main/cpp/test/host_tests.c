/* Host tests for libadzfwd: plain main(), CHECK macros, the engine on its own pthread. */
#include <poll.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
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
    struct echo_server srv;
} T;

/* What the engine told us, written on the engine thread. */
static struct {
    pthread_mutex_t mu;
    int auto_verdict; /* -1: the test answers; 0 or 1: answered inside new_flow */
    struct adz_flow flows[256];
    int nflows;
    int ndns;
    uint8_t dns[2048];
    size_t dns_len;
    uint64_t closed[256][3];
    int nclosed;
} R = {.mu = PTHREAD_MUTEX_INITIALIZER};

static void cb_new_flow(void *ctx, const struct adz_flow *f) {
    (void)ctx;
    pthread_mutex_lock(&R.mu);
    if (R.nflows < 256) R.flows[R.nflows++] = *f;
    if (R.auto_verdict >= 0) adz_verdict(T.e, f->id, R.auto_verdict, 10000 + (int32_t)(f->id % 4));
    pthread_mutex_unlock(&R.mu);
}

static void cb_dns(void *ctx, const uint8_t *packet, size_t len) {
    (void)ctx;
    pthread_mutex_lock(&R.mu);
    R.ndns++;
    R.dns_len = len < sizeof R.dns ? len : sizeof R.dns;
    memcpy(R.dns, packet, R.dns_len);
    pthread_mutex_unlock(&R.mu);
}

static void cb_flow_closed(void *ctx, uint64_t id, uint64_t bytes_in, uint64_t bytes_out) {
    (void)ctx;
    pthread_mutex_lock(&R.mu);
    if (R.nclosed < 256) {
        R.closed[R.nclosed][0] = id;
        R.closed[R.nclosed][1] = bytes_in;
        R.closed[R.nclosed][2] = bytes_out;
        R.nclosed++;
    }
    pthread_mutex_unlock(&R.mu);
}

static int nflows(void) {
    pthread_mutex_lock(&R.mu);
    int n = R.nflows;
    pthread_mutex_unlock(&R.mu);
    return n;
}

/* Waits until at least n flows were reported; returns the n-th. */
static const struct adz_flow *wait_flow(int n, int timeout_ms) {
    for (long long end = now_ms() + timeout_ms; now_ms() < end; usleep(1000))
        if (nflows() >= n) return &R.flows[n - 1];
    return NULL;
}

static uint64_t counter(int i) {
    uint64_t c[ADZ_COUNTERS];
    adz_counters(T.e, c);
    return c[i];
}

static const uint8_t APP4[4] = {10, 0, 0, 2}, LO4[4] = {127, 0, 0, 1}, DEAD4[4] = {127, 0, 0, 2}, DNS4[4] = {10, 215, 174, 2};
static const uint8_t APP6[16] = {0xfd, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2};
static const uint8_t LO6[16] = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1};
static const uint8_t DNS6[16] = {0xfd, 0x4a, 0x6f, 0x3c, 0x91, 0xd3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2};
static const uint8_t *app_addr(int fam) { return fam == 4 ? APP4 : APP6; }
static const uint8_t *lo_addr(int fam) { return fam == 4 ? LO4 : LO6; }
static const uint8_t *dns_addr(int fam) { return fam == 4 ? DNS4 : DNS6; }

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
    static const struct adz_callbacks cb = {.new_flow = cb_new_flow, .dns = cb_dns, .flow_closed = cb_flow_closed};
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
    echo_close(&T.srv);
    close(T.fds[0]);
    close(T.fds[1]);
}

static int start_default(void) {
    struct adz_config c = default_config();
    return start(&c);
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

/* ---- E2/E3: TCP ---- */
static void tcp_allowed_echo(int fam, uint16_t sport) {
    CHECK(echo_listen(&T.srv, fam) == 0);
    CHECK(start_default() == 0);
    struct tcpc c;
    tcpc_init(&c, T.fds[1], fam, app_addr(fam), lo_addr(fam), sport, T.srv.port);
    CHECK(tcpc_syn(&c) == 0);
    const struct adz_flow *f = wait_flow(1, 1000);
    CHECK(f != NULL);
    CHECK(f->proto == 6 && f->family == fam && f->sport == sport && f->dport == T.srv.port && f->fd >= 0);
    CHECK(memcmp(f->src, app_addr(fam), fam == 4 ? 4 : 16) == 0 && memcmp(f->dst, lo_addr(fam), fam == 4 ? 4 : 16) == 0);
    CHECK(tcpc_wait_synack(&c, 100) == 0); /* nothing before the verdict */
    adz_verdict(T.e, f->id, 1, 10001);
    CHECK(tcpc_wait_synack(&c, 2000) == 1);
    /* The upstream connection is complete (waiting in the server's backlog) before the app saw its SYN-ACK. */
    struct pollfd pf = {.fd = T.srv.lfd, .events = POLLIN};
    CHECK(poll(&pf, 1, 0) == 1);
    echo_start(&T.srv, 1);
    CHECK(tcpc_echo(&c, 1 << 20, 20000) == 0);
    CHECK(counter(ADZ_TCP_OPENED) == 1);
}
static void tcp_allowed_echoes_1_mib_both_ways(void) { tcp_allowed_echo(4, 40001); }

static void tcp_refused(int fam, uint16_t sport) {
    CHECK(echo_listen(&T.srv, fam) == 0);
    CHECK(start_default() == 0);
    struct tcpc c;
    tcpc_init(&c, T.fds[1], fam, app_addr(fam), lo_addr(fam), sport, T.srv.port);
    CHECK(tcpc_syn(&c) == 0);
    const struct adz_flow *f = wait_flow(1, 1000);
    CHECK(f != NULL);
    adz_verdict(T.e, f->id, 0, 10002);
    uint8_t b[65536];
    struct pkt p;
    size_t n = app_recv(T.fds[1], b, sizeof b, 1000);
    CHECK(n > 0 && pkt_parse(b, n, &p) == 0);
    CHECK(p.proto == 6 && p.flags == (F_RST | F_ACK) && p.ack == 1001 && p.dport == sport);
    struct pollfd pf = {.fd = T.srv.lfd, .events = POLLIN};
    CHECK(poll(&pf, 1, 200) == 0);
    CHECK(counter(ADZ_REFUSED_TCP) == 1 && counter(ADZ_TCP_OPENED) == 0);
}
static void tcp_refused_gets_rst_and_never_connects(void) { tcp_refused(4, 40002); }

/* macOS completes a loopback connect() before accept() and ignores the backlog, so "the upstream has not
 * accepted yet" is played by 127.0.0.2, which is routed to lo0 but not assigned: the connect never completes. */
static void tcp_no_synack_before_upstream_accepts(void) {
    CHECK(start_default() == 0);
    struct tcpc c;
    tcpc_init(&c, T.fds[1], 4, APP4, DEAD4, 40003, 9);
    CHECK(tcpc_syn(&c) == 0);
    const struct adz_flow *f = wait_flow(1, 1000);
    CHECK(f != NULL);
    adz_verdict(T.e, f->id, 1, 10003);
    CHECK(tcpc_wait_synack(&c, 300) == 0); /* neither SYN-ACK nor RST */
    CHECK(counter(ADZ_TCP_OPENED) == 0);
}

static void tcp_upstream_refused(int fam, uint16_t sport) {
    CHECK(echo_listen(&T.srv, fam) == 0);
    uint16_t closed_port = T.srv.port;
    echo_close(&T.srv);
    CHECK(start_default() == 0);
    struct tcpc c;
    tcpc_init(&c, T.fds[1], fam, app_addr(fam), lo_addr(fam), sport, closed_port);
    CHECK(tcpc_syn(&c) == 0);
    const struct adz_flow *f = wait_flow(1, 1000);
    CHECK(f != NULL);
    adz_verdict(T.e, f->id, 1, 10004);
    uint8_t b[65536];
    struct pkt p;
    size_t n = app_recv(T.fds[1], b, sizeof b, 2000);
    CHECK(n > 0 && pkt_parse(b, n, &p) == 0);
    CHECK(p.proto == 6 && (p.flags & F_RST) && p.ack == 1001);
}
static void tcp_upstream_refused_gives_rst(void) { tcp_upstream_refused(4, 40004); }

static void tcp_to_virtual_dns(int fam, uint16_t port, uint16_t sport) {
    CHECK(start_default() == 0);
    struct tcpc c;
    tcpc_init(&c, T.fds[1], fam, app_addr(fam), dns_addr(fam), sport, port);
    uint8_t syn[128];
    size_t len = pkt_tcp(syn, fam, app_addr(fam), dns_addr(fam), sport, port, 1000, 0, F_SYN, NULL, 0);
    CHECK(app_send(T.fds[1], syn, len) == 0);
    if (port == 53) {
        for (long long end = now_ms() + 500; R.ndns == 0 && now_ms() < end;) usleep(1000);
        pthread_mutex_lock(&R.mu);
        int ok = R.ndns == 1 && R.dns_len == len && memcmp(R.dns, syn, len) == 0;
        pthread_mutex_unlock(&R.mu);
        CHECK(ok);
    } else {
        CHECK(tcpc_wait_rst(&c, 500) == 1);
    }
    CHECK(nflows() == 0);
}
static void tcp_to_virtual_dns_853_gets_rst(void) { tcp_to_virtual_dns(4, 853, 40005); }
static void tcp_to_virtual_dns_53_goes_to_dns_cb(void) { tcp_to_virtual_dns(4, 53, 40006); }

/* E3: the same over IPv6 (::1). */
static void tcp6_allowed_echoes_1_mib_both_ways(void) { tcp_allowed_echo(6, 40101); }
static void tcp6_refused_gets_rst_and_never_connects(void) { tcp_refused(6, 40102); }
static void tcp6_upstream_refused_gives_rst(void) { tcp_upstream_refused(6, 40104); }
static void tcp6_to_virtual_dns_853_gets_rst(void) { tcp_to_virtual_dns(6, 853, 40105); }
static void tcp6_to_virtual_dns_53_goes_to_dns_cb(void) { tcp_to_virtual_dns(6, 53, 40106); }

/* Runs last: every packet any test read from the tun had its checksums verified in app_recv. */
static void every_reply_has_valid_checksums(void) {
    fprintf(stderr, "  %ld checksums verified\n", csum_checked);
    CHECK(csum_checked > 0);
    CHECK(csum_bad == 0);
}

#define TEST(f) { #f, f }
static const struct { const char *name; void (*fn)(void); } tests[] = {
    TEST(engine_starts_and_stops),
    TEST(tcp_allowed_echoes_1_mib_both_ways),
    TEST(tcp_refused_gets_rst_and_never_connects),
    TEST(tcp_no_synack_before_upstream_accepts),
    TEST(tcp_upstream_refused_gives_rst),
    TEST(tcp_to_virtual_dns_853_gets_rst),
    TEST(tcp_to_virtual_dns_53_goes_to_dns_cb),
    TEST(tcp6_allowed_echoes_1_mib_both_ways),
    TEST(tcp6_refused_gets_rst_and_never_connects),
    TEST(tcp6_upstream_refused_gives_rst),
    TEST(tcp6_to_virtual_dns_853_gets_rst),
    TEST(tcp6_to_virtual_dns_53_goes_to_dns_cb),
    TEST(every_reply_has_valid_checksums),
};

int main(int argc, char **argv) {
    for (size_t i = 0; i < sizeof tests / sizeof tests[0]; i++) {
        if (argc > 1 && strstr(tests[i].name, argv[1]) == NULL) continue;
        memset(&T, 0, sizeof T);
        T.srv.lfd = -1;
        pthread_mutex_lock(&R.mu);
        R.nflows = R.ndns = R.nclosed = 0;
        R.auto_verdict = -1;
        pthread_mutex_unlock(&R.mu);
        cur_failed = 0;
        tests[i].fn();
        finish();
        printf("%s %s\n", cur_failed ? "FAIL" : "ok  ", tests[i].name);
        if (cur_failed) failed++; else passed++;
    }
    printf("%d passed, %d failed\n", passed, failed);
    return failed != 0;
}
