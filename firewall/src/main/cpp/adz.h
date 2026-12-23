/*
 * libadzfwd: the M2 per-app firewall's forwarding engine. One thread runs adz_run over a full-tunnel tun fd:
 * TCP through lwIP, UDP through its own NAT table, and an allow/refuse verdict per new flow from the caller.
 * Design: docs/m2/forwarding-engine.md. Plan: docs/m2/execution-plan.md, Lane E.
 */
#ifndef ADZ_H
#define ADZ_H
#include <stddef.h>
#include <stdint.h>

/* One engine owns one tun fd. Every function except adz_run may be called from any thread.
 * lwIP is a single global stack, so only one engine may exist at a time: adz_create returns NULL otherwise. */
struct adz_engine;

struct adz_flow {            /* a new flow waiting for a verdict */
    uint64_t id;
    uint8_t proto;           /* 6 TCP, 17 UDP */
    uint8_t family;          /* 4 or 6 */
    uint8_t src[16], dst[16];/* network order; IPv4 uses the first 4 bytes */
    uint16_t sport, dport;   /* host order */
    int fd;                  /* the upstream socket, created and bound but not yet connected */
};

struct adz_callbacks {
    void *ctx;
    /* Called on the engine thread. Must not block: queue the flow and answer later with adz_verdict. */
    void (*new_flow)(void *ctx, const struct adz_flow *flow);
    /* A packet addressed to a virtual DNS server, to UDP 53 or TCP 53. Called on the engine thread. Must not block. */
    void (*dns)(void *ctx, const uint8_t *packet, size_t len);
    /* A flow that got a verdict has ended. Called on the engine thread. */
    void (*flow_closed)(void *ctx, uint64_t id, uint64_t bytes_in, uint64_t bytes_out);
    /* M6: the answer to adz_snapshot, n triples of (id, bytes_in, bytes_out) for flows with a verdict that are
     * not dead. Called on the engine thread; the array is freed after the call. May be NULL. */
    void (*flow_bytes)(void *ctx, const uint64_t *triples, size_t n);
};

struct adz_config {
    int mtu;                          /* the tun MTU, 1500..65535 */
    uint8_t dns4[4], dns6[16];        /* virtual DNS addresses */
    int max_tcp, max_udp;             /* flow caps; defaults 1024 and 512 */
};

struct adz_engine *adz_create(int tun_fd, const struct adz_config *config, const struct adz_callbacks *cb);
int  adz_run(struct adz_engine *e);    /* blocks until adz_stop; returns 0, or -errno on a fatal tun error */
void adz_stop(struct adz_engine *e);
void adz_destroy(struct adz_engine *e);/* after adz_run has returned */

/* allow: 1 = connect, 0 = refuse (RST, or ICMP admin-prohibited). The uid is kept for adz_abort_uids. */
void adz_verdict(struct adz_engine *e, uint64_t flow_id, int allow, int32_t uid);
void adz_set_network(struct adz_engine *e, uint64_t net_handle);   /* 0 = none; used for new sockets */
void adz_reset_upstream(struct adz_engine *e);                       /* aborts every flow, RST to apps */
void adz_abort_uids(struct adz_engine *e, const int32_t *uids, size_t n);
void adz_snapshot(struct adz_engine *e);                             /* M6: answered through cb.flow_bytes */

enum adz_counter {
    ADZ_TUN_READS, ADZ_TUN_WRITES, ADZ_SOCK_READS, ADZ_SOCK_READ_BYTES,
    ADZ_TCP_OPENED, ADZ_UDP_OPENED, ADZ_REFUSED_TCP, ADZ_REFUSED_UDP, ADZ_REFUSED_OTHER,
    ADZ_IGNORED_MULTICAST, ADZ_MALFORMED, ADZ_REASS_OK, ADZ_REASS_FAILED,
    ADZ_CAP_TCP, ADZ_CAP_UDP, ADZ_PENDING_DROPPED, ADZ_UPSTREAM_RESET, ADZ_COUNTERS
};
void adz_counters(struct adz_engine *e, uint64_t out[ADZ_COUNTERS]);
#endif
