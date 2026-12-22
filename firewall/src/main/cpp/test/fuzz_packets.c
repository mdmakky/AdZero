/*
 * Mutation fuzzer for the packet input path (tun read, checks, reassembly, classification, replies), under ASan
 * and UBSan. This Mac's clang has no libFuzzer runtime, so it is a plain loop: mutate a built-in seed, write it
 * to the app side, answer every new flow with a random verdict, and every 1,000 packets prove the engine still
 * forwards with a TCP echo. Usage: adzfwd_fuzz <iterations> <seed>
 */
#include <errno.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <unistd.h>

#include "adz.h"
#include "tun_pair.h"

static struct adz_engine *eng;
static int fds[2];
static uint64_t rng_main, rng_engine;
static uint16_t live_sport; /* the liveness flow: always allowed */

static uint32_t next(uint64_t *s) { /* xorshift64*, per thread */
    *s ^= *s >> 12, *s ^= *s << 25, *s ^= *s >> 27;
    return (uint32_t)((*s * 2685821657736338717ULL) >> 32);
}

static const uint8_t APP4[4] = {10, 0, 0, 2}, LO4[4] = {127, 0, 0, 1}, DNS4[4] = {10, 215, 174, 2};
static const uint8_t APP6[16] = {0xfd, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2};
static const uint8_t LO6[16] = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1};
static const uint8_t DNS6[16] = {0xfd, 0x4a, 0x6f, 0x3c, 0x91, 0xd3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2};

/* Allowed flows may only reach loopback: a mutated destination must never become real traffic. */
static void on_flow(void *ctx, const struct adz_flow *f) {
    (void)ctx;
    int loop = f->family == 4 ? f->dst[0] == 127 : memcmp(f->dst, LO6, 16) == 0;
    int live = f->proto == 6 && f->sport == __atomic_load_n(&live_sport, __ATOMIC_RELAXED);
    adz_verdict(eng, f->id, live || (loop && (next(&rng_engine) & 1)), 10000 + (int32_t)(next(&rng_engine) % 8));
}
static void on_dns(void *ctx, const uint8_t *p, size_t n) { (void)ctx, (void)p, (void)n; }

static uint8_t seeds[32][2048];
static size_t seed_len[32];
static int nseeds;

static void add(size_t n) { seed_len[nseeds++] = n; }

static void build_seeds(uint16_t tcp_port, uint16_t udp_port) {
    static uint8_t data[3000], big[4000], frags[8][2048];
    size_t lens[8];
    for (size_t i = 0; i < sizeof data; i++) data[i] = (uint8_t)i;
    for (int fam = 4; fam <= 6; fam += 2) {
        const uint8_t *app = fam == 4 ? APP4 : APP6, *lo = fam == 4 ? LO4 : LO6, *dns = fam == 4 ? DNS4 : DNS6;
        add(pkt_tcp(seeds[nseeds], fam, app, lo, 50001, tcp_port, 1000, 0, F_SYN, NULL, 0));
        add(pkt_tcp(seeds[nseeds], fam, app, lo, 50002, tcp_port, 1001, 77, F_ACK | F_PSH, data, 200));
        add(pkt_tcp(seeds[nseeds], fam, app, lo, 50003, 9, 5, 0, F_SYN, NULL, 0));
        add(pkt_tcp(seeds[nseeds], fam, app, dns, 50004, 853, 5, 0, F_SYN, NULL, 0));
        add(pkt_tcp(seeds[nseeds], fam, app, dns, 50005, 53, 5, 0, F_SYN, NULL, 0));
        add(pkt_udp(seeds[nseeds], fam, app, lo, 50006, udp_port, data, 100));
        add(pkt_udp(seeds[nseeds], fam, app, dns, 50007, 53, data, 40));
        add(pkt_icmp(seeds[nseeds], fam, app, lo, fam == 4 ? 8 : 128, 0, data, 16));
        add(pkt_icmp(seeds[nseeds], fam, app, lo, fam == 4 ? 3 : 1, 1, data, 28));
        size_t n = pkt_udp(big, fam, app, lo, 50008, udp_port, data, sizeof data);
        int nf = pkt_fragment(big, n, 1232, frags, lens);
        for (int i = 0; i < nf; i++) {
            memcpy(seeds[nseeds], frags[i], lens[i]);
            add(lens[i]);
        }
    }
    add(pkt_raw4(seeds[nseeds], APP4, LO4, 47, data, 24));
}

static void put16(uint8_t *b, unsigned v) { b[0] = (uint8_t)(v >> 8), b[1] = (uint8_t)v; }

static size_t mutate(uint8_t *b, size_t n) {
    int rounds = 1 + (int)(next(&rng_main) % 4);
    for (int r = 0; r < rounds && n > 0; r++) {
        size_t l4 = (b[0] >> 4) == 4 ? (b[0] & 15) * 4u : 40;
        unsigned special[6] = {0, 0xFFFF, (unsigned)n - 1, (unsigned)n + 1, (unsigned)n, next(&rng_main) & 0xFFFF};
        unsigned v = special[next(&rng_main) % 6];
        switch (next(&rng_main) % 8) {
        case 0: case 1: b[next(&rng_main) % n] ^= (uint8_t)(1 << (next(&rng_main) % 8)); break;
        case 2: n = next(&rng_main) % (n + 1); break;
        case 3: if (n >= 4) put16(b + 2, v); break;                     /* v4 total length / v6 flow label */
        case 4: if (n >= 6) put16(b + 4, v); break;                     /* v6 payload length / v4 id */
        case 5: if (n >= l4 + 6) put16(b + l4 + 4, v); break;           /* UDP length / TCP seq */
        case 6: if (n >= 8) put16(b + 6, next(&rng_main) & 0xFFFF); break; /* v4 flags and fragment offset */
        case 7: if (n >= 44 && b[6] == 44) put16(b + 42, next(&rng_main) & 0xFFFF); /* v6 fragment offset */
                else if (n >= l4 + 13) b[l4 + 12] = (uint8_t)(next(&rng_main) & 0xF0); /* TCP data offset */
                break;
        }
    }
    return n;
}

static void drain(void) {
    static uint8_t b[65536];
    while (recv(fds[1], b, sizeof b, MSG_DONTWAIT) > 0) {}
}

static void *run_engine(void *arg) {
    (void)arg;
    int r = adz_run(eng);
    if (r != 0) fprintf(stderr, "adz_run returned %d\n", r);
    return NULL;
}

int main(int argc, char **argv) {
    long iterations = argc > 1 ? atol(argv[1]) : 100000;
    uint64_t seed = argc > 2 ? strtoull(argv[2], NULL, 0) : 1;
    rng_main = seed * 0x9E3779B97F4A7C15ULL | 1;
    rng_engine = rng_main ^ 0xD1B54A32D192ED03ULL;
    struct echo_server tcp;
    struct udp_echo udp;
    if (echo_listen(&tcp, 4) < 0 || udp_echo_start(&udp, 4) < 0 || tun_pair_open(fds) < 0) return 2;
    echo_start(&tcp, 0);
    build_seeds(tcp.port, udp.port);
    struct adz_config c = {.mtu = 1500, .dns4 = {10, 215, 174, 2}, .max_tcp = 1024, .max_udp = 512};
    memcpy(c.dns6, DNS6, 16);
    struct adz_callbacks cb = {.new_flow = on_flow, .dns = on_dns};
    eng = adz_create(fds[0], &c, &cb);
    pthread_t t;
    if (eng == NULL || pthread_create(&t, NULL, run_engine, NULL) != 0) return 2;
    static uint8_t b[65536];
    long checks = 0;
    for (long i = 0; i < iterations; i++) {
        int k = (int)(next(&rng_main) % (uint32_t)nseeds);
        memcpy(b, seeds[k], seed_len[k]);
        size_t n = mutate(b, seed_len[k]);
        while (send(fds[1], b, n, MSG_DONTWAIT) < 0 && (errno == EAGAIN || errno == ENOBUFS)) drain();
        if ((i & 15) == 0) drain();
        if (i % 1000 == 999) {
            /* Alive: a fresh TCP flow to the echo server completes a 1,000-byte echo. */
            struct tcpc tc;
            uint16_t sport = (uint16_t)(20000 + checks % 30000); /* the seeds use 50001.. */
            __atomic_store_n(&live_sport, sport, __ATOMIC_RELAXED);
            tcpc_init(&tc, fds[1], 4, APP4, LO4, sport, tcp.port);
            int ok = tcpc_syn(&tc) == 0 && tcpc_wait_synack(&tc, 2000) == 1 && tcpc_echo(&tc, 1000, 2000) == 0;
            /* Reset it, so the liveness flows do not fill the TCP cap. */
            uint8_t rst[128];
            size_t m = pkt_tcp(rst, 4, APP4, LO4, sport, tcp.port, tc.snd_nxt, tc.rcv_nxt, F_RST | F_ACK, NULL, 0);
            app_send(fds[1], rst, m);
            if (!ok) {
                fprintf(stderr, "engine stopped forwarding after %ld packets\n", i + 1);
                return 1;
            }
            checks++;
        }
    }
    uint64_t ctr[ADZ_COUNTERS];
    adz_counters(eng, ctr);
    adz_stop(eng);
    pthread_join(t, NULL);
    adz_destroy(eng);
    printf("fuzz: %ld packets, seed %llu, %ld liveness echoes; tun reads %llu writes %llu malformed %llu reass ok %llu "
           "failed %llu refused tcp %llu udp %llu other %llu\n",
           iterations, (unsigned long long)seed, checks, (unsigned long long)ctr[ADZ_TUN_READS],
           (unsigned long long)ctr[ADZ_TUN_WRITES], (unsigned long long)ctr[ADZ_MALFORMED],
           (unsigned long long)ctr[ADZ_REASS_OK], (unsigned long long)ctr[ADZ_REASS_FAILED],
           (unsigned long long)ctr[ADZ_REFUSED_TCP], (unsigned long long)ctr[ADZ_REFUSED_UDP],
           (unsigned long long)ctr[ADZ_REFUSED_OTHER]);
    return 0;
}
