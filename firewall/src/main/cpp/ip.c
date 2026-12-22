/* Packet helpers: addresses, flow keys, and the replies the engine makes itself (RST, ICMP). */
#include <netinet/in.h>
#include <string.h>

#include "engine.h"
#include "lwip/inet_chksum.h"
#include "lwip/ip.h"
#include "lwip/priv/tcp_priv.h"

static unsigned get16(const uint8_t *b) { return (unsigned)b[0] << 8 | b[1]; }
static uint32_t get32(const uint8_t *b) { return (uint32_t)get16(b) << 16 | get16(b + 2); }

size_t ipx_head(struct pbuf *p, uint8_t *out, size_t cap) {
    return pbuf_copy_partial(p, out, (u16_t)(p->tot_len < cap ? p->tot_len : cap), 0);
}

/* IPv6 packets reach here without extension headers: engine.c refuses them, and reassembly removes the
 * Fragment header. */
size_t ipx_l4off(const uint8_t *pkt) { return (pkt[0] >> 4) == 4 ? (pkt[0] & 15) * 4u : 40; }

void ipx_addr(ip_addr_t *a, int family, const uint8_t *raw) {
    if (family == 4) {
        ip_addr_set_zero_ip4(a);
        memcpy(&ip_2_ip4(a)->addr, raw, 4);
    } else {
        ip_addr_set_zero_ip6(a);
        memcpy(ip_2_ip6(a)->addr, raw, 16);
    }
}

/* The flow key of a packet from an app: src is the app, dst the remote. head holds at least l4off + 4 bytes. */
void ipx_key(struct adz_flow *k, const uint8_t *head, size_t l4off, uint8_t proto) {
    memset(k, 0, sizeof *k);
    k->proto = proto;
    k->family = (uint8_t)(head[0] >> 4);
    if (k->family == 4) {
        memcpy(k->src, head + 12, 4);
        memcpy(k->dst, head + 16, 4);
    } else {
        memcpy(k->src, head + 8, 16);
        memcpy(k->dst, head + 24, 16);
    }
    k->sport = (uint16_t)get16(head + l4off);
    k->dport = (uint16_t)get16(head + l4off + 2);
    k->fd = -1;
}

int ipx_is_dns(int family, const uint8_t *addr) {
    return family == 4 ? memcmp(addr, E->cfg.dns4, 4) == 0 : memcmp(addr, E->cfg.dns6, 16) == 0;
}

void ipx_sockaddr(const struct adz_flow *k, struct sockaddr_storage *ss, socklen_t *len) {
    memset(ss, 0, sizeof *ss);
    if (k->family == 4) {
        struct sockaddr_in *a = (struct sockaddr_in *)ss;
        a->sin_family = AF_INET;
        a->sin_port = htons(k->dport);
        memcpy(&a->sin_addr, k->dst, 4);
        *len = sizeof *a;
    } else {
        struct sockaddr_in6 *a = (struct sockaddr_in6 *)ss;
        a->sin6_family = AF_INET6;
        a->sin6_port = htons(k->dport);
        memcpy(&a->sin6_addr, k->dst, 16);
        *len = sizeof *a;
    }
}

/* An ICMP error from pkt's destination back to its source, quoting as much of pkt as the minimum MTU allows. */
void ipx_icmp(const uint8_t *pkt, size_t len, uint8_t type4, uint8_t code4, uint8_t type6, uint8_t code6) {
    int v4 = (pkt[0] >> 4) == 4;
    size_t q = len < (v4 ? 548u : 1232u) ? len : (v4 ? 548u : 1232u);
    struct pbuf *p = pbuf_alloc(PBUF_IP, (u16_t)(8 + q), PBUF_RAM);
    if (p == NULL) return;
    uint8_t *m = p->payload;
    memset(m, 0, 8);
    m[0] = v4 ? type4 : type6;
    m[1] = v4 ? code4 : code6;
    memcpy(m + 8, pkt, q);
    ip_addr_t src, dst;
    ipx_addr(&src, v4 ? 4 : 6, pkt + (v4 ? 16 : 24));
    ipx_addr(&dst, v4 ? 4 : 6, pkt + (v4 ? 12 : 8));
    u16_t sum = v4 ? inet_chksum(m, (u16_t)(8 + q))
                   : ip6_chksum_pseudo(p, IP6_NEXTH_ICMP6, p->tot_len, ip_2_ip6(&src), ip_2_ip6(&dst));
    memcpy(m + 2, &sum, 2);
    ip_output_if_src(p, &src, &dst, 64, 0, v4 ? IP_PROTO_ICMP : IP6_NEXTH_ICMP6, &E->nif);
    pbuf_free(p);
}

/* Administratively prohibited: v4 type 3 code 13, v6 type 1 code 1. */
void ipx_prohibited(const uint8_t *pkt, size_t len) { ipx_icmp(pkt, len, 3, 13, 1, 1); }

/* RST|ACK for a TCP segment from an app: for a SYN, seq 0 and ack = seq + 1. Never answers an RST. */
void ipx_rst(const uint8_t *pkt, size_t len) {
    size_t l4 = ipx_l4off(pkt);
    if (len < l4 + 20) return;
    const uint8_t *t = pkt + l4;
    uint8_t flags = t[13];
    if (flags & TCP_RST) return;
    size_t iplen = (pkt[0] >> 4) == 4 ? get16(pkt + 2) : 40 + get16(pkt + 4);
    size_t hl = l4 + (t[12] >> 4) * 4u;
    uint32_t plen = iplen > hl ? (uint32_t)(iplen - hl) : 0;
    uint32_t seqno = (flags & TCP_ACK) ? get32(t + 8) : 0;
    uint32_t ackno = get32(t + 4) + plen + ((flags & TCP_SYN) ? 1 : 0) + ((flags & TCP_FIN) ? 1 : 0);
    int fam = pkt[0] >> 4;
    ip_addr_t local, remote;
    ipx_addr(&local, fam, pkt + (fam == 4 ? 16 : 24));
    ipx_addr(&remote, fam, pkt + (fam == 4 ? 12 : 8));
    tcp_rst_netif(&E->nif, seqno, ackno, &local, &remote, (u16_t)get16(t + 2), (u16_t)get16(t));
}
