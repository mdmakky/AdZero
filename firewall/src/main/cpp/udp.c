/*
 * UDP flows: our own NAT table, not lwIP. One connected socket per app 4-tuple; the payload is copied once
 * each way, and replies get their UDP header in front of the received bytes (lwIP adds the IP header and
 * fragments anything larger than the tun MTU).
 */
#include <errno.h>
#include <string.h>
#include <sys/socket.h>
#include <unistd.h>

#include "engine.h"
#include "lwip/inet_chksum.h"
#include "lwip/ip.h"

#ifndef MSG_NOSIGNAL
#define MSG_NOSIGNAL 0
#endif

static unsigned get16(const uint8_t *b) { return (unsigned)b[0] << 8 | b[1]; }

static void port_unreachable(const uint8_t *head, size_t hlen) { ipx_icmp(head, hlen, 3, 3, 1, 4); }

static uint64_t idle_ms(const struct flow *f) { return f->k.dport == 53 ? UDP_DNS_IDLE_MS : UDP_IDLE_MS; }

/* Sends a datagram from the app upstream. */
static void send_up(struct flow *f, struct pbuf *p) {
    uint8_t head[64];
    size_t hlen = ipx_head(p, head, sizeof head), l4 = ipx_l4off(head);
    unsigned ulen = hlen >= l4 + 8 ? get16(head + l4 + 4) : 0;
    if (ulen < 8 || l4 + ulen > p->tot_len) {
        COUNT(ADZ_MALFORMED);
        return;
    }
    size_t len = ulen - 8, off = l4 + 8;
    const void *data;
    if (p->len >= off + len) {
        data = (const uint8_t *)p->payload + off;
    } else { /* a reassembled chain */
        pbuf_copy_partial(p, E->out, (u16_t)len, (u16_t)off);
        data = E->out;
    }
    // ponytail: a send the kernel refuses (full buffer) loses the datagram, as UDP on a congested link would.
    if (send(f->k.fd, data, len, MSG_NOSIGNAL) >= 0) f->bytes_out += len;
    f->deadline = adz_now_ms() + idle_ms(f);
}

u8_t uflow_packet(struct pbuf *p, const uint8_t *head, size_t hlen, size_t l4off) {
    if (hlen < l4off + 8) {
        COUNT(ADZ_MALFORMED);
        pbuf_free(p);
        return 1;
    }
    struct adz_flow k;
    ipx_key(&k, head, l4off, 17);
    if (ipx_is_dns(k.family, k.dst)) {
        if (k.dport == 53) {
            size_t n = pbuf_copy_partial(p, E->out, p->tot_len, 0);
            if (E->cb.dns) E->cb.dns(E->cb.ctx, E->out, n);
        } else {
            COUNT(ADZ_REFUSED_UDP);
            port_unreachable(head, hlen); /* PD1: DoH3/QUIC to the virtual DNS fails fast */
        }
        pbuf_free(p);
        return 1;
    }
    struct flow *f = flow_find(&k);
    if (f && f->state == F_PENDING) {
        flow_park(f, p);
        return 1;
    }
    if (f && f->state == F_OPEN) {
        send_up(f, p);
    } else if (f) { /* F_REFUSED: refused again without asking */
        COUNT(ADZ_REFUSED_UDP);
        ipx_prohibited(head, hlen);
    } else if (E->nudp >= E->cfg.max_udp) {
        COUNT(ADZ_CAP_UDP);
        port_unreachable(head, hlen);
    } else {
        int fd = flow_socket(k.family, SOCK_DGRAM);
        f = fd < 0 ? NULL : flow_new(&k, fd);
        if (f == NULL) {
            if (fd >= 0) close(fd);
            COUNT(ADZ_REFUSED_UDP);
            port_unreachable(head, hlen);
        } else {
            flow_park(f, p);
            if (E->cb.new_flow) E->cb.new_flow(E->cb.ctx, &f->k);
            return 1;
        }
    }
    pbuf_free(p);
    return 1;
}

/* Answers every parked datagram with an ICMP error and drops them. */
static void reply_parked(struct flow *f, uint8_t type4, uint8_t code4, uint8_t type6, uint8_t code6) {
    for (int i = 0; i < f->nparked; i++) {
        uint8_t head[1280];
        size_t hlen = ipx_head(f->parked[i], head, sizeof head);
        COUNT(ADZ_REFUSED_UDP);
        ipx_icmp(head, hlen, type4, code4, type6, code6);
        pbuf_free(f->parked[i]);
    }
    f->nparked = 0;
    f->parked_bytes = 0;
}

void uflow_verdict(struct flow *f, int allow) {
    struct sockaddr_storage ss;
    socklen_t len;
    ipx_sockaddr(&f->k, &ss, &len);
    if (allow && connect(f->k.fd, (struct sockaddr *)&ss, len) < 0) {
        reply_parked(f, 3, 1, 1, 3); /* host / address unreachable: the network has no route */
        f->state = F_DEAD;
        return;
    }
    if (!allow) {
        /* Later datagrams of this 4-tuple are refused for a while without a new question. */
        reply_parked(f, 3, 13, 1, 1);
        close(f->k.fd);
        f->k.fd = -1;
        f->state = F_REFUSED;
        f->deadline = adz_now_ms() + UDP_REFUSED_MS;
        return;
    }
    f->state = F_OPEN;
    COUNT(ADZ_UDP_OPENED);
    for (int i = 0; i < f->nparked; i++) {
        send_up(f, f->parked[i]);
        pbuf_free(f->parked[i]);
    }
    f->nparked = 0;
    f->parked_bytes = 0;
    f->deadline = adz_now_ms() + idle_ms(f);
}

/* A reply from upstream: UDP header in front of the received bytes, then out through lwIP's IP layer. */
static void reply(struct flow *f, size_t n) {
    struct pbuf *h = pbuf_alloc(PBUF_IP, 8, PBUF_RAM);
    if (h == NULL) return;
    if (n > 0) {
        struct pbuf *d = pbuf_alloc(PBUF_RAW, (u16_t)n, PBUF_REF);
        if (d == NULL) {
            pbuf_free(h);
            return;
        }
        d->payload = E->out;
        pbuf_cat(h, d);
    }
    uint8_t *u = h->payload;
    u[0] = (uint8_t)(f->k.dport >> 8), u[1] = (uint8_t)f->k.dport;
    u[2] = (uint8_t)(f->k.sport >> 8), u[3] = (uint8_t)f->k.sport;
    u[4] = (uint8_t)((n + 8) >> 8), u[5] = (uint8_t)(n + 8);
    u[6] = u[7] = 0;
    ip_addr_t src, dst;
    ipx_addr(&src, f->k.family, f->k.dst);
    ipx_addr(&dst, f->k.family, f->k.src);
    u16_t sum = ip_chksum_pseudo(h, IP_PROTO_UDP, h->tot_len, &src, &dst);
    if (sum == 0) sum = 0xFFFF;
    memcpy(u + 6, &sum, 2);
    ip_output_if_src(h, &src, &dst, 64, 0, IP_PROTO_UDP, &E->nif);
    pbuf_free(h);
}

void uflow_events(struct flow *f, short re) {
    (void)re;
    for (int i = 0; i < 64 && f->state == F_OPEN; i++) { /* at most 64 datagrams per round */
        ssize_t n = recv(f->k.fd, E->out, 65507, 0); /* the largest UDP payload that fits an IPv4 packet */
        if (n < 0) {
            if (errno == EINTR) continue;
            break; /* EAGAIN, or an ICMP error from upstream: UDP carries on */
        }
        COUNT(ADZ_SOCK_READS);
        COUNT_N(ADZ_SOCK_READ_BYTES, (uint64_t)n);
        f->bytes_in += (uint64_t)n;
        f->deadline = adz_now_ms() + idle_ms(f);
        reply(f, (size_t)n);
    }
}

void uflow_expire(struct flow *f) {
    if (f->state == F_PENDING) reply_parked(f, 3, 13, 1, 1); /* no verdict in time */
    f->state = F_DEAD;
}
