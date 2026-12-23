/*
 * The engine loop: one thread owns the tun, lwIP and every upstream socket, in one poll().
 *
 * Every packet from the tun is checked here first (version, lengths, multicast, protocol), then fed to lwIP,
 * which reassembles fragments. Raw pcbs see each whole datagram before lwIP's own protocol code: TCP goes to
 * tcp.c (lwIP terminates it once the flow is allowed), UDP to udp.c (our own NAT), ICMP is answered here.
 * Verdicts and other commands from other threads arrive through a mutex-guarded queue and a wake pipe.
 */
#include <errno.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#undef TCP_MSS /* the system's; lwipopts.h has lwIP's */
#include <poll.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/uio.h>
#include <time.h>
#include <unistd.h>
#ifdef __ANDROID__
#include <android/multinetwork.h>
#endif

#include "engine.h"
#include "lwip/init.h"
#include "lwip/ip.h"
#include "lwip/ip4_frag.h"
#include "lwip/ip6_frag.h"
#include "lwip/priv/tcp_priv.h"
#include "lwip/raw.h"
#include "lwip/timeouts.h"

struct adz_engine *E;

enum { CMD_VERDICT, CMD_NETWORK, CMD_RESET, CMD_ABORT, CMD_SNAPSHOT };

#ifdef ADZ_HOST_TESTS
int64_t adz_test_clock_offset_ms;
static uint64_t bound_network;
uint64_t adz_test_loops(struct adz_engine *e) { return __atomic_load_n(&e->loops, __ATOMIC_RELAXED); }
uint64_t adz_test_bound_network(void) { return __atomic_load_n(&bound_network, __ATOMIC_RELAXED); }
void adz_test_kick(struct adz_engine *e) { (void)!write(e->wake[1], "k", 1); }
#endif

uint64_t adz_now_ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    uint64_t ms = (uint64_t)t.tv_sec * 1000 + (uint64_t)t.tv_nsec / 1000000;
#ifdef ADZ_HOST_TESTS
    ms += (uint64_t)__atomic_load_n(&adz_test_clock_offset_ms, __ATOMIC_RELAXED);
#endif
    return ms;
}

u32_t sys_now(void) { return (u32_t)adz_now_ms(); }

static unsigned get16(const uint8_t *b) { return (unsigned)b[0] << 8 | b[1]; }

/* ---- tun output: every packet lwIP or we build ends here ---- */

static void write_packet(struct pbuf *p) {
    if (E->closing) return;
    const uint8_t *b = p->payload;
    /* lwIP sends ICMP time exceeded (fragment reassembly) itself; it is the only sign of a timed-out datagram. */
    if (p->len >= 48 && (((b[0] >> 4) == 4 && b[9] == 1 && b[(b[0] & 15) * 4] == 11 && b[(b[0] & 15) * 4 + 1] == 1) ||
                         ((b[0] >> 4) == 6 && b[6] == 58 && b[40] == 3 && b[41] == 1)))
        COUNT(ADZ_REASS_FAILED);
    struct iovec iov[16];
    int n = 0;
    const struct pbuf *q;
    for (q = p; q && n < 16; q = q->next) iov[n++] = (struct iovec){.iov_base = q->payload, .iov_len = q->len};
    if (q) { /* a chain longer than 16 pbufs: flatten it */
        iov[0] = (struct iovec){.iov_base = E->wbuf, .iov_len = pbuf_copy_partial(p, E->wbuf, p->tot_len, 0)};
        n = 1;
    }
    for (int tries = 0;; tries++) {
        if (writev(E->tun, iov, n) >= 0) {
            COUNT(ADZ_TUN_WRITES);
            return;
        }
        if (errno == EINTR) continue;
        /* A real tun never fills up; the host tests' socketpair can, briefly. */
        // ponytail: a tun write that still fails is lost uncounted; add a counter if it ever shows up on a device.
        if ((errno != EAGAIN && errno != ENOBUFS) || tries > 0) return;
        struct pollfd pf = {.fd = E->tun, .events = POLLOUT};
        poll(&pf, 1, 100);
    }
}

static err_t tun_output4(struct netif *n, struct pbuf *p, const ip4_addr_t *a) {
    (void)n, (void)a;
    write_packet(p);
    return ERR_OK;
}

static err_t tun_output6(struct netif *n, struct pbuf *p, const ip6_addr_t *a) {
    (void)n, (void)a;
    write_packet(p);
    return ERR_OK;
}

static err_t nif_init(struct netif *n) {
    n->name[0] = 't';
    n->name[1] = 'n';
    n->mtu = (u16_t)E->cfg.mtu;
    n->output = tun_output4;
    n->output_ip6 = tun_output6;
    n->flags = NETIF_FLAG_UP | NETIF_FLAG_LINK_UP;
    return ERR_OK;
}

/* ---- flow table ---- */

static unsigned hash_key(const struct adz_flow *k) {
    size_t al = k->family == 4 ? 4 : 16;
    uint32_t h = 2166136261u ^ k->proto ^ ((uint32_t)k->sport << 8) ^ ((uint32_t)k->dport << 16);
    for (size_t i = 0; i < al; i++) h = (h ^ k->src[i]) * 16777619u;
    for (size_t i = 0; i < al; i++) h = (h ^ k->dst[i]) * 16777619u;
    return h % HASH_SIZE;
}

static int same_key(const struct adz_flow *a, const struct adz_flow *b) {
    size_t al = a->family == 4 ? 4 : 16;
    return a->proto == b->proto && a->family == b->family && a->sport == b->sport && a->dport == b->dport &&
           memcmp(a->src, b->src, al) == 0 && memcmp(a->dst, b->dst, al) == 0;
}

struct flow *flow_find(const struct adz_flow *key) {
    for (struct flow *f = E->hash[hash_key(key)]; f; f = f->hnext)
        if (f->state != F_DEAD && same_key(&f->k, key)) return f;
    return NULL;
}

struct flow *flow_new(const struct adz_flow *key, int fd) {
    if (E->nflows >= E->cfg.max_tcp + E->cfg.max_udp) return NULL;
    struct flow *f = calloc(1, sizeof *f);
    if (f == NULL) return NULL;
    f->k = *key;
    f->k.id = ++E->next_id;
    f->k.fd = fd;
    f->state = F_PENDING;
    f->deadline = adz_now_ms() + PENDING_MS;
    unsigned h = hash_key(key);
    f->hnext = E->hash[h];
    E->hash[h] = f;
    E->flows[E->nflows++] = f;
    if (key->proto == 6) E->ntcp++;
    else E->nudp++;
    return f;
}

void flow_park(struct flow *f, struct pbuf *p) {
    if (f->nparked == PARK_MAX || f->parked_bytes + p->tot_len > PARK_BYTES) {
        COUNT(ADZ_PENDING_DROPPED);
        pbuf_free(p);
        return;
    }
    f->parked[f->nparked++] = p;
    f->parked_bytes += p->tot_len;
}

void flow_kill(struct flow *f) {
    if (f->k.proto == 6) tflow_kill(f);
    else f->state = F_DEAD;
}

int flow_socket(int family, int type) {
    int fd = socket(family == 4 ? AF_INET : AF_INET6, type, 0);
    if (fd < 0) return -1;
    fcntl(fd, F_SETFL, fcntl(fd, F_GETFL) | O_NONBLOCK);
    fcntl(fd, F_SETFD, FD_CLOEXEC);
#ifdef SO_NOSIGPIPE
    int one = 1;
    setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &one, sizeof one);
#endif
    if (type == SOCK_STREAM) {
        int on = 1;
        setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &on, sizeof on);
    }
#ifdef __ANDROID__
    /* The caller protects the socket; binding it keeps it on the tracked network, not the default one. */
    if (E->net) android_setsocknetwork((net_handle_t)E->net, fd);
#elif defined(ADZ_HOST_TESTS)
    __atomic_store_n(&bound_network, E->net, __ATOMIC_RELAXED);
#endif
    return fd;
}

static void flow_free(struct flow *f) {
    for (struct flow **pp = &E->hash[hash_key(&f->k)]; *pp; pp = &(*pp)->hnext)
        if (*pp == f) {
            *pp = f->hnext;
            break;
        }
    if (f->has_verdict && E->cb.flow_closed) E->cb.flow_closed(E->cb.ctx, f->k.id, f->bytes_in, f->bytes_out);
    if (f->k.proto == 6) tflow_free(f);
    if (f->k.fd >= 0) close(f->k.fd);
    for (int i = 0; i < f->nparked; i++) pbuf_free(f->parked[i]);
    if (f->k.proto == 6) E->ntcp--;
    else E->nudp--;
    free(f);
}

static void sweep(void) {
    int kept = 0;
    for (int i = 0; i < E->nflows; i++) {
        if (E->flows[i]->state == F_DEAD) flow_free(E->flows[i]);
        else E->flows[kept++] = E->flows[i];
    }
    E->nflows = kept;
}

/* ---- packets from the tun ---- */

static u8_t icmp_packet(struct pbuf *p, const uint8_t *head, size_t hlen, size_t l4off) {
    if (hlen < l4off + 8) {
        COUNT(ADZ_MALFORMED);
    } else {
        int v4 = (head[0] >> 4) == 4;
        uint8_t type = head[l4off];
        int error = v4 ? (type == 3 || type == 4 || type == 5 || type == 11 || type == 12) : type < 128;
        int nd = !v4 && type >= 133 && type <= 137;
        /* ICMP cannot be attributed to an app (getConnectionOwnerUid is TCP and UDP only), so echo and the
         * rest are refused. Errors are never answered with errors, and neighbour discovery has no link here. */
        COUNT(ADZ_REFUSED_OTHER); /* counted before the reply, so a reader of the reply sees the count */
        if (!error && !nd) ipx_prohibited(head, hlen);
    }
    pbuf_free(p);
    return 1;
}

static u8_t on_raw(void *arg, struct raw_pcb *pcb, struct pbuf *p, const ip_addr_t *addr) {
    (void)arg, (void)addr;
    uint8_t head[1280]; /* the headers and what an ICMP reply quotes */
    size_t hlen = ipx_head(p, head, sizeof head);
    size_t l4off = ip_current_header_tot_len();
    if (E->feeding_fragment) COUNT(ADZ_REASS_OK);
    switch (pcb->protocol) {
    case IP_PROTO_TCP: return tflow_packet(p, head, hlen, l4off);
    case IP_PROTO_UDP: return uflow_packet(p, head, hlen, l4off);
    default: return icmp_packet(p, head, hlen, l4off);
    }
}

static void input_packet(const uint8_t *b, size_t n) {
    int v = n ? b[0] >> 4 : 0, frag = 0, first = 1;
    size_t len, l4off;
    uint8_t proto;
    if (v == 4) {
        if (n < 20) goto bad;
        l4off = (b[0] & 15) * 4u;
        len = get16(b + 2);
        if (l4off < 20 || len < l4off || len > n) goto bad;
        unsigned off = get16(b + 6);
        frag = (off & 0x3FFF) != 0;
        first = (off & 0x1FFF) == 0;
        proto = b[9];
        if (b[16] >= 224) goto multicast; /* 224/4 multicast, 240/4 reserved and 255.255.255.255 */
        if (b[12] >= 224) goto bad;       /* lwIP drops these sources */
        static const uint8_t any4[4];
        /* An unspecified destination would make lwIP pick its own source after checksumming (fuzz finding). */
        if (memcmp(b + 16, any4, 4) == 0) goto bad;
    } else if (v == 6) {
        if (n < 40) goto bad;
        l4off = 40;
        len = 40 + get16(b + 4);
        if (len > n || len > 0xFFFF) goto bad;
        proto = b[6];
        if (b[24] == 0xFF) goto multicast;
        static const uint8_t any[16];
        if (b[8] == 0xFF || memcmp(b + 8, any, 16) == 0 || memcmp(b + 24, any, 16) == 0) goto bad;
        if (proto == 44) { /* Fragment header: its next header is the datagram's protocol */
            if (len < 48) goto bad;
            frag = 1;
            proto = b[40];
            first = (get16(b + 42) & 0xFFF8) == 0;
            l4off = 48;
        }
        // ponytail: other extension headers (hop-by-hop, routing, destination options) are refused; apps
        // do not send them. Parse them if a device test ever shows one.
    } else {
        goto bad;
    }
    if (proto != 6 && proto != 17 && proto != (v == 4 ? 1 : 58)) {
        COUNT(ADZ_REFUSED_OTHER);
        if (first) ipx_prohibited(b, len);
        return;
    }
    if (!frag && len < l4off + (proto == 6 ? 20 : 8)) goto bad;
    if (frag) E->reass_until = adz_now_ms() + (IP_REASS_MAXAGE + 2) * 1000;
    struct pbuf *p = pbuf_alloc(PBUF_RAW, (u16_t)len, PBUF_RAM);
    if (p == NULL) goto bad;
    memcpy(p->payload, b, len);
    E->feeding_fragment = frag;
    if (E->nif.input(p, &E->nif) != ERR_OK) pbuf_free(p);
    E->feeding_fragment = 0;
    return;
multicast:
    COUNT(ADZ_IGNORED_MULTICAST);
    return;
bad:
    COUNT(ADZ_MALFORMED);
}

/* ---- commands from other threads ---- */

static void enqueue(struct cmd *c) {
    pthread_mutex_lock(&E->mu);
    if (E->ncmds >= CMD_MAX) { /* the flow it was for times out instead */
        pthread_mutex_unlock(&E->mu);
        free(c->uids);
        free(c);
        return;
    }
    *E->cmds_tail = c;
    E->cmds_tail = &c->next;
    E->ncmds++;
    pthread_mutex_unlock(&E->mu);
    (void)!write(E->wake[1], "c", 1);
}

static struct cmd *new_cmd(int type) {
    struct cmd *c = calloc(1, sizeof *c);
    if (c) c->type = type;
    return c;
}

static void run_commands(void) {
    pthread_mutex_lock(&E->mu);
    struct cmd *c = E->cmds;
    E->cmds = NULL;
    E->cmds_tail = &E->cmds;
    E->ncmds = 0;
    pthread_mutex_unlock(&E->mu);
    while (c) {
        switch (c->type) {
        case CMD_VERDICT:
            // ponytail: linear scan per verdict, O(flows); index by id if the caps grow past a few thousand.
            for (int i = 0; i < E->nflows; i++) {
                struct flow *f = E->flows[i];
                if (f->k.id != c->id) continue;
                if (f->state == F_PENDING) {
                    f->has_verdict = 1;
                    f->uid = c->uid;
                    if (f->k.proto == 6) tflow_verdict(f, c->allow);
                    else uflow_verdict(f, c->allow);
                }
                break;
            }
            break;
        case CMD_NETWORK: E->net = c->net; break;
        case CMD_RESET:
            for (int i = 0; i < E->nflows; i++)
                if (E->flows[i]->state != F_DEAD) flow_kill(E->flows[i]);
            COUNT(ADZ_UPSTREAM_RESET);
            break;
        case CMD_SNAPSHOT: {
            if (!E->cb.flow_bytes) break;
            uint64_t *t = malloc((size_t)E->nflows * 3 * sizeof *t + 1);
            if (t == NULL) break; /* the next request tries again */
            size_t n = 0;
            for (int i = 0; i < E->nflows; i++) {
                struct flow *f = E->flows[i];
                if (f->state == F_DEAD || !f->has_verdict) continue;
                t[n * 3] = f->k.id;
                t[n * 3 + 1] = f->bytes_in;
                t[n * 3 + 2] = f->bytes_out;
                n++;
            }
            E->cb.flow_bytes(E->cb.ctx, t, n);
            free(t);
            break;
        }
        case CMD_ABORT:
            for (int i = 0; i < E->nflows; i++) {
                struct flow *f = E->flows[i];
                if (f->state == F_DEAD || !f->has_verdict) continue;
                for (size_t j = 0; j < c->n; j++)
                    if (c->uids[j] == f->uid) {
                        flow_kill(f);
                        break;
                    }
            }
            break;
        }
        struct cmd *next = c->next;
        free(c->uids);
        free(c);
        c = next;
    }
}

/* ---- the loop ---- */

static void lwip_once(void) { lwip_init(); }

struct adz_engine *adz_create(int tun_fd, const struct adz_config *config, const struct adz_callbacks *cb) {
    static pthread_once_t once = PTHREAD_ONCE_INIT;
    if (E != NULL || config->mtu < 1280 || config->mtu > 65535) return NULL;
    struct adz_engine *e = calloc(1, sizeof *e);
    if (e == NULL) return NULL;
    e->cfg = *config;
    /* Caps bound every per-flow allocation; 16384 each is far above what a phone needs. */
    if (e->cfg.max_tcp <= 0) e->cfg.max_tcp = 1024;
    if (e->cfg.max_udp <= 0) e->cfg.max_udp = 512;
    if (e->cfg.max_tcp > 16384) e->cfg.max_tcp = 16384;
    if (e->cfg.max_udp > 16384) e->cfg.max_udp = 16384;
    int cap = e->cfg.max_tcp + e->cfg.max_udp;
    e->flows = calloc((size_t)cap, sizeof *e->flows);
    e->pfd = calloc((size_t)cap + 2, sizeof *e->pfd);
    e->listeners = calloc(65536, sizeof *e->listeners);
    if (e->flows == NULL || e->pfd == NULL || e->listeners == NULL || pipe(e->wake) < 0) {
        free(e->flows);
        free(e->pfd);
        free(e->listeners);
        free(e);
        return NULL;
    }
    for (int i = 0; i < 2; i++) {
        fcntl(e->wake[i], F_SETFL, O_NONBLOCK);
        fcntl(e->wake[i], F_SETFD, FD_CLOEXEC);
    }
    fcntl(tun_fd, F_SETFL, fcntl(tun_fd, F_GETFL) | O_NONBLOCK);
    e->tun = tun_fd;
    e->cb = *cb;
    pthread_mutex_init(&e->mu, NULL);
    e->cmds_tail = &e->cmds;
    E = e;

    pthread_once(&once, lwip_once);
    /* The netif's own addresses only matter as the source of lwIP's IPv4 ICMP; nothing routes to them. */
    ip4_addr_t a4, m4, g4;
    IP4_ADDR(&a4, 10, 215, 173, 1);
    IP4_ADDR(&m4, 255, 255, 255, 255);
    IP4_ADDR(&g4, 0, 0, 0, 0);
    netif_add(&e->nif, &a4, &m4, &g4, NULL, nif_init, ip_input);
    ip6_addr_t a6;
    IP6_ADDR(&a6, PP_HTONL(0xfd4a6f3cUL), PP_HTONL(0x91d20000UL), 0, PP_HTONL(1));
    netif_ip6_addr_set(&e->nif, 0, &a6);
    netif_ip6_addr_set_state(&e->nif, 0, IP6_ADDR_PREFERRED);
    netif_set_default(&e->nif);
    netif_set_up(&e->nif);
    netif_set_link_up(&e->nif);
    static const u8_t protos[4] = {IP_PROTO_TCP, IP_PROTO_UDP, IP_PROTO_ICMP, IP6_NEXTH_ICMP6};
    for (int i = 0; i < 4; i++) {
        e->raw[i] = raw_new_ip_type(IPADDR_TYPE_ANY, protos[i]);
        if (e->raw[i]) raw_recv(e->raw[i], on_raw, NULL);
    }
    return e;
}

int adz_run(struct adz_engine *e) {
    int ret = 0;
    while (!__atomic_load_n(&e->stop, __ATOMIC_ACQUIRE)) {
        sweep(); /* before poll: a flow that ended must not wait for the next wakeup to close */
        uint64_t now = adz_now_ms(), next = UINT64_MAX;
        int count = e->nflows;
        e->pfd[0] = (struct pollfd){.fd = e->tun, .events = POLLIN};
        e->pfd[1] = (struct pollfd){.fd = e->wake[0], .events = POLLIN};
        for (int i = 0; i < count; i++) {
            struct flow *f = e->flows[i];
            short ev = f->k.proto == 6 ? tflow_poll(f, now, &next) : (f->state == F_OPEN ? POLLIN : 0);
            /* fd -1: poll ignores it, so a hung-up socket we are not reading cannot spin the loop. */
            e->pfd[i + 2] = (struct pollfd){.fd = ev ? f->k.fd : -1, .events = ev};
            if (f->deadline < next) next = f->deadline;
        }
        /* lwIP's timers only matter while TCP or reassembly state exists: an idle engine sleeps in poll(). */
        if (tcp_active_pcbs || tcp_tw_pcbs || now < e->reass_until) {
            u32_t s = sys_timeouts_sleeptime();
            if (s != SYS_TIMEOUTS_SLEEPTIME_INFINITE && now + s < next) next = now + s;
        }
        int timeout = next == UINT64_MAX ? -1 : next <= now ? 0 : next - now > 60000 ? 60000 : (int)(next - now);
        __atomic_fetch_add(&e->loops, 1, __ATOMIC_RELAXED);
        if (poll(e->pfd, (nfds_t)count + 2, timeout) < 0 && errno != EINTR) {
            ret = -errno;
            break;
        }
        char drain[64];
        while (read(e->wake[0], drain, sizeof drain) > 0) {}
        run_commands(); /* before the tun: a command takes effect for every packet read after it was given */
        if (e->pfd[0].revents) {
            /* At most 64 packets per round, so the sockets are served too. */
            for (int k = 0; k < 64; k++) {
                ssize_t n = read(e->tun, e->buf, sizeof e->buf);
                if (n < 0) {
                    if (errno == EAGAIN || errno == EWOULDBLOCK) break;
                    if (errno == EINTR) continue;
                    ret = -errno;
                    goto out;
                }
                COUNT(ADZ_TUN_READS);
                input_packet(e->buf, (size_t)n);
            }
        }
        for (int i = 0; i < count; i++) {
            short re = e->pfd[i + 2].revents;
            struct flow *f = e->flows[i];
            if (!re || f->state == F_DEAD) continue;
            if (f->k.proto == 6) tflow_events(f, re);
            else uflow_events(f, re);
        }
        now = adz_now_ms();
        for (int i = 0; i < e->nflows; i++) {
            struct flow *f = e->flows[i];
            if (f->state == F_DEAD) continue;
            if (f->k.proto == 6) tflow_check(f, now);
            else if (now >= f->deadline) uflow_expire(f);
        }
        if (tcp_active_pcbs || tcp_tw_pcbs || now < e->reass_until) sys_check_timeouts();
    }
out:
    e->closing = 1;
    for (int i = 0; i < e->nflows; i++) flow_kill(e->flows[i]);
    sweep();
    e->closing = 0;
    return ret;
}

void adz_stop(struct adz_engine *e) {
    __atomic_store_n(&e->stop, 1, __ATOMIC_RELEASE);
    (void)!write(e->wake[1], "x", 1);
}

void adz_destroy(struct adz_engine *e) {
    e->closing = 1;
    for (int i = 0; i < e->nflows; i++) flow_kill(e->flows[i]);
    sweep();
    tflow_shutdown_all();
    for (int i = 0; i < 4; i++)
        if (e->raw[i]) raw_remove(e->raw[i]);
    /* Expire every datagram still being reassembled; output is off, so nothing is sent. */
    for (int i = 0; i <= IP_REASS_MAXAGE + IPV6_REASS_MAXAGE; i++) {
        ip_reass_tmr();
        ip6_reass_tmr();
    }
    netif_remove(&e->nif);
    run_commands(); /* frees anything still queued */
    pthread_mutex_destroy(&e->mu);
    close(e->wake[0]);
    close(e->wake[1]);
    free(e->flows);
    free(e->pfd);
    free(e->listeners);
    E = NULL;
    free(e);
}

void adz_verdict(struct adz_engine *e, uint64_t flow_id, int allow, int32_t uid) {
    (void)e;
    struct cmd *c = new_cmd(CMD_VERDICT);
    if (c == NULL) return;
    c->id = flow_id;
    c->allow = allow;
    c->uid = uid;
    enqueue(c);
}

void adz_set_network(struct adz_engine *e, uint64_t net_handle) {
    (void)e;
    struct cmd *c = new_cmd(CMD_NETWORK);
    if (c == NULL) return;
    c->net = net_handle;
    enqueue(c);
}

void adz_reset_upstream(struct adz_engine *e) {
    (void)e;
    struct cmd *c = new_cmd(CMD_RESET);
    if (c) enqueue(c);
}

void adz_abort_uids(struct adz_engine *e, const int32_t *uids, size_t n) {
    (void)e;
    if (n == 0) return;
    if (n > 65536) n = 65536; /* far more UIDs than a device has */
    struct cmd *c = new_cmd(CMD_ABORT);
    if (c == NULL) return;
    c->uids = malloc(n * sizeof *uids);
    if (c->uids == NULL) {
        free(c);
        return;
    }
    memcpy(c->uids, uids, n * sizeof *uids);
    c->n = n;
    enqueue(c);
}

void adz_snapshot(struct adz_engine *e) {
    (void)e;
    struct cmd *c = new_cmd(CMD_SNAPSHOT);
    if (c) enqueue(c);
}

void adz_counters(struct adz_engine *e, uint64_t out[ADZ_COUNTERS]) {
    for (int i = 0; i < ADZ_COUNTERS; i++) out[i] = __atomic_load_n(&e->ctr[i], __ATOMIC_RELAXED);
}
