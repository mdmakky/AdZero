/* The engine loop: one thread polls the tun and a wake pipe until adz_stop. */
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "adz.h"
#include "lwip/arch.h"

u32_t sys_now(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (u32_t)(t.tv_sec * 1000 + t.tv_nsec / 1000000);
}

struct adz_engine {
    int tun, wake[2];
    struct adz_config cfg;
    struct adz_callbacks cb;
    volatile int stop;
    uint64_t ctr[ADZ_COUNTERS];
};

struct adz_engine *adz_create(int tun_fd, const struct adz_config *config, const struct adz_callbacks *cb) {
    struct adz_engine *e = calloc(1, sizeof *e);
    if (e == NULL) return NULL;
    if (pipe(e->wake) < 0) {
        free(e);
        return NULL;
    }
    fcntl(e->wake[0], F_SETFL, O_NONBLOCK);
    fcntl(e->wake[1], F_SETFL, O_NONBLOCK);
    fcntl(tun_fd, F_SETFL, fcntl(tun_fd, F_GETFL) | O_NONBLOCK);
    e->tun = tun_fd;
    e->cfg = *config;
    e->cb = *cb;
    return e;
}

int adz_run(struct adz_engine *e) {
    static unsigned char packet[65536];
    while (!__atomic_load_n(&e->stop, __ATOMIC_ACQUIRE)) {
        struct pollfd fds[2] = {{.fd = e->tun, .events = POLLIN}, {.fd = e->wake[0], .events = POLLIN}};
        if (poll(fds, 2, -1) < 0 && errno != EINTR) return -errno;
        char drain[64];
        while (read(e->wake[0], drain, sizeof drain) > 0) {}
        if (fds[0].revents & POLLIN) {
            while (read(e->tun, packet, sizeof packet) > 0) e->ctr[ADZ_TUN_READS]++;
        }
    }
    return 0;
}

void adz_stop(struct adz_engine *e) {
    __atomic_store_n(&e->stop, 1, __ATOMIC_RELEASE);
    (void)!write(e->wake[1], "x", 1);
}

void adz_destroy(struct adz_engine *e) {
    close(e->wake[0]);
    close(e->wake[1]);
    free(e);
}

void adz_verdict(struct adz_engine *e, uint64_t flow_id, int allow, int32_t uid) { (void)e, (void)flow_id, (void)allow, (void)uid; }
void adz_set_network(struct adz_engine *e, uint64_t net_handle) { (void)e, (void)net_handle; }
void adz_reset_upstream(struct adz_engine *e) { (void)e; }
void adz_abort_uids(struct adz_engine *e, const int32_t *uids, size_t n) { (void)e, (void)uids, (void)n; }

void adz_counters(struct adz_engine *e, uint64_t out[ADZ_COUNTERS]) {
    for (int i = 0; i < ADZ_COUNTERS; i++) out[i] = __atomic_load_n(&e->ctr[i], __ATOMIC_RELAXED);
}
