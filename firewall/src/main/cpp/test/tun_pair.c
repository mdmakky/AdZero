#include "tun_pair.h"

#include <arpa/inet.h>
#include <errno.h>
#include <netinet/in.h>
#include <poll.h>
#include <stdio.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

long csum_checked, csum_bad, app_sent, app_received;

int tun_pair_open(int fds[2]) {
    if (socketpair(AF_UNIX, SOCK_DGRAM, 0, fds) < 0) return -1;
    int size = 4 << 20;
    for (int i = 0; i < 2; i++) {
        setsockopt(fds[i], SOL_SOCKET, SO_SNDBUF, &size, sizeof size);
        setsockopt(fds[i], SOL_SOCKET, SO_RCVBUF, &size, sizeof size);
    }
    return 0;
}

static long long ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000LL + t.tv_nsec / 1000000;
}

static void put16(uint8_t *b, unsigned v) { b[0] = (uint8_t)(v >> 8); b[1] = (uint8_t)v; }
static void put32(uint8_t *b, uint32_t v) { put16(b, v >> 16); put16(b + 2, v & 0xFFFF); }
static unsigned get16(const uint8_t *b) { return (unsigned)b[0] << 8 | b[1]; }
static uint32_t get32(const uint8_t *b) { return (uint32_t)get16(b) << 16 | get16(b + 2); }

static uint32_t sum16(const uint8_t *b, size_t n, uint32_t s) {
    for (size_t i = 0; i + 1 < n; i += 2) s += get16(b + i);
    if (n & 1) s += (uint32_t)b[n - 1] << 8;
    return s;
}
static uint16_t fold(uint32_t s) {
    while (s >> 16) s = (s & 0xFFFF) + (s >> 16);
    return (uint16_t)~s;
}
/* Internet checksum of an L4 segment with the pseudo-header; ICMPv4 has none. */
static uint16_t l4sum(int fam, const uint8_t *src, const uint8_t *dst, uint8_t proto, const uint8_t *l4, size_t len) {
    uint32_t s = 0;
    if (!(fam == 4 && proto == 1)) {
        size_t al = fam == 4 ? 4 : 16;
        s = sum16(src, al, s);
        s = sum16(dst, al, s);
        s += proto + (uint32_t)(len >> 16) + (uint32_t)(len & 0xFFFF);
    }
    return fold(sum16(l4, len, s));
}

static size_t ip_hdr(uint8_t *o, int fam, const uint8_t *src, const uint8_t *dst, uint8_t proto, size_t l4len) {
    static unsigned id = 1;
    if (fam == 4) {
        memset(o, 0, 20);
        o[0] = 0x45;
        put16(o + 2, (unsigned)(20 + l4len));
        put16(o + 4, id++);
        o[8] = 64;
        o[9] = proto;
        memcpy(o + 12, src, 4);
        memcpy(o + 16, dst, 4);
        put16(o + 10, fold(sum16(o, 20, 0)));
        return 20;
    }
    memset(o, 0, 8);
    o[0] = 0x60;
    put16(o + 4, (unsigned)l4len);
    o[6] = proto;
    o[7] = 64;
    memcpy(o + 8, src, 16);
    memcpy(o + 24, dst, 16);
    return 40;
}

size_t pkt_tcp(uint8_t *out, int fam, const uint8_t *src, const uint8_t *dst, uint16_t sport, uint16_t dport,
               uint32_t seq, uint32_t ack, uint8_t flags, const void *data, size_t len) {
    size_t thl = (flags & F_SYN) ? 24 : 20;
    size_t h = ip_hdr(out, fam, src, dst, 6, thl + len);
    uint8_t *t = out + h;
    memset(t, 0, thl);
    put16(t, sport);
    put16(t + 2, dport);
    put32(t + 4, seq);
    put32(t + 8, ack);
    t[12] = (uint8_t)((thl / 4) << 4);
    t[13] = flags;
    put16(t + 14, 65535);
    if (flags & F_SYN) {
        t[20] = 2;
        t[21] = 4;
        put16(t + 22, 1460);
    }
    if (len) memcpy(t + thl, data, len);
    put16(t + 16, l4sum(fam, src, dst, 6, t, thl + len));
    return h + thl + len;
}

size_t pkt_udp(uint8_t *out, int fam, const uint8_t *src, const uint8_t *dst, uint16_t sport, uint16_t dport,
               const void *data, size_t len) {
    size_t h = ip_hdr(out, fam, src, dst, 17, 8 + len);
    uint8_t *u = out + h;
    put16(u, sport);
    put16(u + 2, dport);
    put16(u + 4, (unsigned)(8 + len));
    put16(u + 6, 0);
    if (len) memcpy(u + 8, data, len);
    uint16_t c = l4sum(fam, src, dst, 17, u, 8 + len);
    put16(u + 6, c ? c : 0xFFFF);
    return h + 8 + len;
}

size_t pkt_icmp(uint8_t *out, int fam, const uint8_t *src, const uint8_t *dst, uint8_t type, uint8_t code,
                const void *body, size_t len) {
    uint8_t proto = fam == 4 ? 1 : 58;
    size_t h = ip_hdr(out, fam, src, dst, proto, 8 + len);
    uint8_t *m = out + h;
    memset(m, 0, 8);
    m[0] = type;
    m[1] = code;
    put16(m + 4, 0x1234);
    put16(m + 6, 1);
    if (len) memcpy(m + 8, body, len);
    put16(m + 2, l4sum(fam, src, dst, proto, m, 8 + len));
    return h + 8 + len;
}

size_t pkt_raw4(uint8_t *out, const uint8_t *src, const uint8_t *dst, uint8_t proto, const void *data, size_t len) {
    size_t h = ip_hdr(out, 4, src, dst, proto, len);
    if (len) memcpy(out + h, data, len);
    return h + len;
}

int pkt_fragment(const uint8_t *packet, size_t len, size_t chunk, uint8_t frags[][2048], size_t lens[]) {
    int fam = packet[0] >> 4, n = 0;
    size_t h = fam == 4 ? 20 : 40, plen = len - h;
    for (size_t off = 0; off < plen; off += chunk, n++) {
        size_t piece = plen - off < chunk ? plen - off : chunk;
        int more = off + piece < plen;
        uint8_t *f = frags[n];
        memcpy(f, packet, h);
        if (fam == 4) {
            put16(f + 2, (unsigned)(h + piece));
            put16(f + 6, (unsigned)((more ? 0x2000 : 0) | (off / 8)));
            put16(f + 10, 0);
            put16(f + 10, fold(sum16(f, 20, 0)));
            memcpy(f + h, packet + h + off, piece);
            lens[n] = h + piece;
        } else {
            f[6] = 44;
            put16(f + 4, (unsigned)(8 + piece));
            uint8_t *fh = f + 40;
            fh[0] = packet[6];
            fh[1] = 0;
            put16(fh + 2, (unsigned)(off | (more ? 1 : 0)));
            put32(fh + 4, 0x1234567);
            memcpy(f + 48, packet + h + off, piece);
            lens[n] = 48 + piece;
        }
    }
    return n;
}

int app_send(int fd, const uint8_t *packet, size_t len) {
    for (;;) {
        ssize_t n = send(fd, packet, len, 0);
        if (n == (ssize_t)len) {
            app_sent++;
            return 0;
        }
        if (n < 0 && errno == EINTR) continue;
        perror("app_send");
        return -1;
    }
}

int pkt_parse(const uint8_t *b, size_t n, struct pkt *p) {
    memset(p, 0, sizeof *p);
    if (n < 20) return -1;
    p->fam = b[0] >> 4;
    if (p->fam == 4) {
        size_t ihl = (b[0] & 15) * 4u;
        p->len = get16(b + 2);
        if (p->len > n || ihl < 20 || p->len < ihl) return -1;
        p->proto = b[9];
        p->frag = (get16(b + 6) & 0x3FFF) != 0;
        memcpy(p->src, b + 12, 4);
        memcpy(p->dst, b + 16, 4);
        p->l4off = ihl;
        if (p->frag && (get16(b + 6) & 0x1FFF)) return 0;
    } else if (p->fam == 6) {
        if (n < 40) return -1;
        p->len = 40 + get16(b + 4);
        if (p->len > n) return -1;
        p->proto = b[6];
        memcpy(p->src, b + 8, 16);
        memcpy(p->dst, b + 24, 16);
        p->l4off = 40;
        if (p->proto == 44) {
            p->frag = 1;
            return 0;
        }
    } else {
        return -1;
    }
    const uint8_t *l4 = b + p->l4off;
    size_t l4len = p->len - p->l4off;
    if (p->proto == 6 && l4len >= 20) {
        p->sport = (uint16_t)get16(l4);
        p->dport = (uint16_t)get16(l4 + 2);
        p->seq = get32(l4 + 4);
        p->ack = get32(l4 + 8);
        p->flags = l4[13];
        p->win = (uint16_t)get16(l4 + 14);
        size_t thl = (l4[12] >> 4) * 4u;
        p->payload = l4 + thl;
        p->plen = l4len - thl;
    } else if (p->proto == 17 && l4len >= 8) {
        p->sport = (uint16_t)get16(l4);
        p->dport = (uint16_t)get16(l4 + 2);
        p->payload = l4 + 8;
        p->plen = l4len - 8;
    } else if ((p->proto == 1 || p->proto == 58) && l4len >= 8) {
        p->icmp_type = l4[0];
        p->icmp_code = l4[1];
        p->payload = l4 + 8;
        p->plen = l4len - 8;
    }
    return 0;
}

static void verify(const uint8_t *b, size_t n) {
    struct pkt p;
    if (pkt_parse(b, n, &p) < 0) {
        csum_bad++;
        fprintf(stderr, "  bad packet from the engine (%zu bytes)\n", n);
        return;
    }
    if (p.fam == 4) {
        csum_checked++;
        if (fold(sum16(b, p.l4off, 0)) != 0) {
            csum_bad++;
            fprintf(stderr, "  bad IPv4 header checksum\n");
        }
    }
    if (p.frag) return; /* checked after reassembly */
    if (p.proto == 6 || p.proto == 17 || p.proto == 1 || p.proto == 58) {
        csum_checked++;
        if (l4sum(p.fam, p.src, p.dst, p.proto, b + p.l4off, p.len - p.l4off) != 0) {
            csum_bad++;
            fprintf(stderr, "  bad L4 checksum, proto %d:", p.proto);
            for (size_t i = 0; i < n && i < 80; i++) fprintf(stderr, " %02x", b[i]);
            fprintf(stderr, " (%zu bytes)\n", n);
        }
    }
}

size_t app_recv(int fd, uint8_t *buf, size_t cap, int timeout_ms) {
    struct pollfd pf = {.fd = fd, .events = POLLIN};
    if (poll(&pf, 1, timeout_ms) <= 0) return 0;
    ssize_t n = recv(fd, buf, cap, 0);
    if (n <= 0) return 0;
    app_received++;
    verify(buf, (size_t)n);
    return (size_t)n;
}

size_t reass_add(const uint8_t *b, size_t n, uint8_t *out) {
    static size_t got, total;
    struct pkt p;
    if (pkt_parse(b, n, &p) < 0 || !p.frag) return 0;
    size_t h = p.fam == 4 ? 20 : 40, off, piece;
    const uint8_t *data;
    int more;
    if (p.fam == 4) {
        off = (get16(b + 6) & 0x1FFF) * 8u;
        more = (get16(b + 6) & 0x2000) != 0;
        data = b + 20;
        piece = p.len - 20;
    } else {
        off = get16(b + 42) & 0xFFF8;
        more = get16(b + 42) & 1;
        data = b + 48;
        piece = p.len - 48;
    }
    if (off == 0) {
        memcpy(out, b, h);
        if (p.fam == 6) out[6] = b[40];
    }
    memcpy(out + h + off, data, piece);
    got += piece;
    if (!more) total = off + piece;
    if (total == 0 || got < total) return 0;
    size_t len = h + total;
    if (p.fam == 4) {
        put16(out + 2, (unsigned)len);
        put16(out + 6, 0);
        put16(out + 10, 0);
        put16(out + 10, fold(sum16(out, 20, 0)));
    } else {
        put16(out + 4, (unsigned)total);
    }
    got = total = 0;
    verify(out, len);
    return len;
}

/* ---- the app-side TCP client ---- */
static uint8_t pattern(size_t i) { return (uint8_t)(i * 31 + 7 + i / 251); }

void tcpc_init(struct tcpc *c, int fd, int fam, const uint8_t *src, const uint8_t *dst, uint16_t sport, uint16_t dport) {
    memset(c, 0, sizeof *c);
    c->fd = fd;
    c->fam = fam;
    memcpy(c->src, src, fam == 4 ? 4 : 16);
    memcpy(c->dst, dst, fam == 4 ? 4 : 16);
    c->sport = sport;
    c->dport = dport;
    c->snd_una = c->snd_nxt = 1000;
}

static int tcpc_send(struct tcpc *c, uint8_t flags, const void *data, size_t len) {
    uint8_t b[2048];
    size_t n = pkt_tcp(b, c->fam, c->src, c->dst, c->sport, c->dport, c->snd_nxt, c->rcv_nxt, flags, data, len);
    c->snd_nxt += (uint32_t)len + ((flags & (F_SYN | F_FIN)) ? 1 : 0);
    return app_send(c->fd, b, n);
}

int tcpc_syn(struct tcpc *c) { return tcpc_send(c, F_SYN, NULL, 0); }

/* Reads one packet of this connection; 1 if one was handled, 0 on timeout. */
static int tcpc_read(struct tcpc *c, struct pkt *p, uint8_t *buf, int timeout_ms) {
    long long end = ms() + timeout_ms;
    for (;;) {
        int left = (int)(end - ms());
        size_t n = app_recv(c->fd, buf, 65536, left < 0 ? 0 : left);
        if (n == 0) return 0;
        if (pkt_parse(buf, n, p) == 0 && p->proto == 6 && p->dport == c->sport && p->sport == c->dport) {
            if (p->flags & F_RST) c->got_rst = 1;
            return 1;
        }
    }
}

int tcpc_wait_synack(struct tcpc *c, int timeout_ms) {
    static uint8_t buf[65536];
    struct pkt p;
    while (tcpc_read(c, &p, buf, timeout_ms)) {
        if (p.flags & F_RST) return -1;
        if ((p.flags & (F_SYN | F_ACK)) == (F_SYN | F_ACK)) {
            c->rcv_nxt = p.seq + 1;
            c->snd_una = p.ack;
            c->peer_wnd = p.win;
            return tcpc_send(c, F_ACK, NULL, 0) == 0 ? 1 : 0;
        }
    }
    return 0;
}

int tcpc_wait_rst(struct tcpc *c, int timeout_ms) {
    static uint8_t buf[65536];
    struct pkt p;
    while (tcpc_read(c, &p, buf, timeout_ms))
        if (p.flags & F_RST) return 1;
    return 0;
}

int tcpc_echo(struct tcpc *c, size_t total, int timeout_ms) {
    static uint8_t buf[65536], seg[1400];
    size_t sent = 0, got = 0;
    long long end = ms() + timeout_ms;
    while (got < total) {
        if (ms() > end) {
            fprintf(stderr, "  echo timeout: sent %zu got %zu\n", sent, got);
            return -1;
        }
        uint32_t inflight = c->snd_nxt - c->snd_una;
        size_t len = total - sent < sizeof seg ? total - sent : sizeof seg;
        int can_send = sent < total && inflight + len <= c->peer_wnd;
        if (can_send) {
            for (size_t i = 0; i < len; i++) seg[i] = pattern(sent + i);
            if (tcpc_send(c, F_ACK | F_PSH, seg, len) < 0) return -1;
            sent += len;
        }
        struct pkt p;
        if (!tcpc_read(c, &p, buf, can_send ? 0 : 50)) continue;
        if (p.flags & F_RST) {
            fprintf(stderr, "  echo: RST after sent %zu got %zu\n", sent, got);
            return -1;
        }
        if ((p.flags & F_ACK) && (int32_t)(p.ack - c->snd_una) >= 0) {
            c->snd_una = p.ack;
            c->peer_wnd = p.win;
        }
        if (p.plen) {
            if (p.seq != c->rcv_nxt) {
                fprintf(stderr, "  echo: out of order seq\n");
                return -1;
            }
            for (size_t i = 0; i < p.plen; i++)
                if (p.payload[i] != pattern(got + i)) {
                    fprintf(stderr, "  echo: byte %zu differs\n", got + i);
                    return -1;
                }
            got += p.plen;
            c->rcv_nxt += (uint32_t)p.plen;
        }
        if (p.flags & F_FIN) {
            c->rcv_nxt++;
            c->got_fin = 1;
        }
        if (p.plen || (p.flags & F_FIN)) tcpc_send(c, F_ACK, NULL, 0);
        if (c->got_fin && got < total) return -1;
    }
    return 0;
}

/* ---- echo server ---- */
int echo_listen(struct echo_server *s, int fam) {
    memset(s, 0, sizeof *s);
    s->fam = fam;
    s->lfd = socket(fam == 4 ? AF_INET : AF_INET6, SOCK_STREAM, 0);
    int one = 1;
    setsockopt(s->lfd, SOL_SOCKET, SO_REUSEADDR, &one, sizeof one);
    struct sockaddr_storage ss;
    memset(&ss, 0, sizeof ss);
    socklen_t sl;
    if (fam == 4) {
        struct sockaddr_in *a = (struct sockaddr_in *)&ss;
        a->sin_family = AF_INET;
        a->sin_addr.s_addr = htonl(INADDR_LOOPBACK);
        sl = sizeof *a;
    } else {
        struct sockaddr_in6 *a = (struct sockaddr_in6 *)&ss;
        a->sin6_family = AF_INET6;
        a->sin6_addr = in6addr_loopback;
        sl = sizeof *a;
    }
    if (bind(s->lfd, (struct sockaddr *)&ss, sl) < 0 || listen(s->lfd, 64) < 0) return -1;
    getsockname(s->lfd, (struct sockaddr *)&ss, &sl);
    s->port = fam == 4 ? ntohs(((struct sockaddr_in *)&ss)->sin_port) : ntohs(((struct sockaddr_in6 *)&ss)->sin6_port);
    return 0;
}

static void *echo_conn(void *arg) {
    int fd = (int)(intptr_t)arg;
    char b[65536];
    ssize_t n;
    while ((n = read(fd, b, sizeof b)) > 0) {
        for (ssize_t w = 0; w < n;) {
            ssize_t k = write(fd, b + w, (size_t)(n - w));
            if (k <= 0) goto done;
            w += k;
        }
    }
    shutdown(fd, SHUT_WR);
done:
    close(fd);
    return NULL;
}

/* max_conns 0: unlimited, with detached connection threads (the fuzzer's liveness checks). */
static void *echo_accept(void *arg) {
    struct echo_server *s = arg;
    pthread_t conns[64];
    int n = 0;
    while (__atomic_load_n(&s->running, __ATOMIC_ACQUIRE) && (s->max_conns == 0 || (n < s->max_conns && n < 64))) {
        struct pollfd pf = {.fd = s->lfd, .events = POLLIN};
        if (poll(&pf, 1, 50) <= 0) continue;
        int fd = accept(s->lfd, NULL, NULL);
        if (fd < 0) continue;
        if (s->max_conns == 0) {
            pthread_t t;
            if (pthread_create(&t, NULL, echo_conn, (void *)(intptr_t)fd) == 0) pthread_detach(t);
            else close(fd);
            continue;
        }
        pthread_create(&conns[n++], NULL, echo_conn, (void *)(intptr_t)fd);
    }
    for (int i = 0; i < n; i++) pthread_join(conns[i], NULL);
    return NULL;
}

void echo_start(struct echo_server *s, int max_conns) {
    s->max_conns = max_conns;
    s->running = 1;
    pthread_create(&s->thread, NULL, echo_accept, s);
}

void echo_close(struct echo_server *s) {
    if (s->running) {
        __atomic_store_n(&s->running, 0, __ATOMIC_RELEASE);
        pthread_join(s->thread, NULL);
    }
    if (s->lfd > 0) close(s->lfd);
    s->lfd = -1;
}

/* ---- UDP echo server ---- */
static void *udp_echo_main(void *arg) {
    struct udp_echo *s = arg;
    static char b[65536];
    while (__atomic_load_n(&s->running, __ATOMIC_ACQUIRE)) {
        struct pollfd pf = {.fd = s->fd, .events = POLLIN};
        if (poll(&pf, 1, 50) <= 0) continue;
        struct sockaddr_storage from;
        socklen_t fl = sizeof from;
        ssize_t n = recvfrom(s->fd, b, sizeof b, 0, (struct sockaddr *)&from, &fl);
        if (n >= 0) sendto(s->fd, b, (size_t)n, 0, (struct sockaddr *)&from, fl);
    }
    return NULL;
}

int udp_echo_start(struct udp_echo *s, int fam) {
    memset(s, 0, sizeof *s);
    s->fam = fam;
    s->fd = socket(fam == 4 ? AF_INET : AF_INET6, SOCK_DGRAM, 0);
    int size = 1 << 20;
    setsockopt(s->fd, SOL_SOCKET, SO_SNDBUF, &size, sizeof size);
    setsockopt(s->fd, SOL_SOCKET, SO_RCVBUF, &size, sizeof size);
    struct sockaddr_storage ss;
    memset(&ss, 0, sizeof ss);
    socklen_t sl;
    if (fam == 4) {
        struct sockaddr_in *a = (struct sockaddr_in *)&ss;
        a->sin_family = AF_INET;
        a->sin_addr.s_addr = htonl(INADDR_LOOPBACK);
        sl = sizeof *a;
    } else {
        struct sockaddr_in6 *a = (struct sockaddr_in6 *)&ss;
        a->sin6_family = AF_INET6;
        a->sin6_addr = in6addr_loopback;
        sl = sizeof *a;
    }
    if (bind(s->fd, (struct sockaddr *)&ss, sl) < 0) return -1;
    getsockname(s->fd, (struct sockaddr *)&ss, &sl);
    s->port = fam == 4 ? ntohs(((struct sockaddr_in *)&ss)->sin_port) : ntohs(((struct sockaddr_in6 *)&ss)->sin6_port);
    s->running = 1;
    return pthread_create(&s->thread, NULL, udp_echo_main, s);
}

void udp_echo_stop(struct udp_echo *s) {
    if (!s->running) return;
    __atomic_store_n(&s->running, 0, __ATOMIC_RELEASE);
    pthread_join(s->thread, NULL);
    close(s->fd);
}
