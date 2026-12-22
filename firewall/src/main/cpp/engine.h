/* Internals shared by engine.c, tcp.c, udp.c and ip.c. Everything here runs on the engine thread. */
#ifndef ADZ_ENGINE_H
#define ADZ_ENGINE_H
#include <poll.h>
#include <pthread.h>
#include <sys/socket.h>

#include "adz.h"
#include "lwip/ip_addr.h"
#include "lwip/netif.h"
#include "lwip/pbuf.h"

#define PARK_MAX 8                 /* packets parked per flow while it waits for its verdict */
#define PARK_BYTES (64 * 1024)
#define HASH_SIZE 4096             /* flow table buckets; the caps keep chains short */
#define CMD_MAX 65536              /* queued commands; a verdict beyond it is lost and the flow times out */
#define PENDING_MS 30000           /* a flow with no verdict after this is refused */
#define TCP_IDLE_MS (10 * 60 * 1000)
#define TCP_ACCEPT_MS 30000        /* allowed flow whose app never completes the handshake */
#define UDP_IDLE_MS 120000
#define UDP_DNS_IDLE_MS 10000
#define UDP_REFUSED_MS 30000
#define BULK_BYTES (256 * 1024)    /* read coalescing, as in the spike: after this many bytes per flow, */
#define COALESCE_BYTES (32 * 1024) /* a read shorter than this pauses the flow's reads for 1 ms */

enum { F_PENDING, F_CONNECTING, F_OPEN, F_REFUSED, F_DEAD };

struct flow {
    struct adz_flow k;           /* id, tuple, fd (-1 once closed) */
    int state, has_verdict;
    int32_t uid;
    uint64_t bytes_in, bytes_out; /* in: remote to app; out: app to remote */
    uint64_t deadline;           /* adz_now_ms() when the flow times out in its current state */
    struct pbuf *parked[PARK_MAX];
    int nparked;
    size_t parked_bytes;
    struct flow *hnext;
    /* TCP only */
    struct tcp_pcb *pcb;         /* NULL until lwIP accepts, and again once lwIP has freed it */
    struct pbuf *pending;        /* app bytes not yet written to the socket */
    int app_closed, remote_eof, out_shut, accepted, rst_upstream;
    uint8_t syn[120];            /* the SYN's headers, for an RST before lwIP knows the flow */
    size_t syn_len;
    uint64_t bulk, resume_at;
};

struct cmd {
    int type;
    uint64_t id, net;
    int allow;
    int32_t uid;
    size_t n;
    int32_t *uids;
    struct cmd *next;
};

struct adz_engine {
    int tun, wake[2];
    struct adz_config cfg;
    struct adz_callbacks cb;
    struct netif nif;
    struct raw_pcb *raw[4];
    struct tcp_pcb **listeners;  /* one per destination port, made when the first allowed flow needs it */
    struct flow **flows;         /* every live flow, max_tcp + max_udp */
    struct pollfd *pfd;          /* tun, wake pipe, then one per flow */
    int nflows, ntcp, nudp;
    struct flow *hash[HASH_SIZE];
    uint64_t next_id, net, reass_until, loops;
    uint64_t ctr[ADZ_COUNTERS];
    int stop, closing, feeding_fragment;
    pthread_mutex_t mu;          /* guards cmds and ncmds */
    struct cmd *cmds, **cmds_tail;
    int ncmds;
    uint8_t buf[65536];          /* tun reads */
    uint8_t out[65536];          /* socket reads, DNS copies */
    uint8_t wbuf[65536];         /* a long pbuf chain flattened for one tun write */
};

extern struct adz_engine *E;     /* lwIP is one global stack, so there is one engine */

/* Count before sending the reply a count describes, so whoever sees the reply also sees the count. */
#define COUNT(i) __atomic_fetch_add(&E->ctr[i], 1, __ATOMIC_RELAXED)
#define COUNT_N(i, n) __atomic_fetch_add(&E->ctr[i], (n), __ATOMIC_RELAXED)

uint64_t adz_now_ms(void);
/* Flow table (engine.c). */
struct flow *flow_find(const struct adz_flow *key);
struct flow *flow_new(const struct adz_flow *key, int fd);
void flow_park(struct flow *f, struct pbuf *p);
void flow_kill(struct flow *f);  /* aborts: TCP gets RST, UDP is closed silently */
int flow_socket(int family, int type); /* non-blocking, bound to the current network */
/* ip.c */
size_t ipx_head(struct pbuf *p, uint8_t *out, size_t cap);
void ipx_addr(ip_addr_t *a, int family, const uint8_t *raw);
void ipx_icmp(const uint8_t *pkt, size_t len, uint8_t type4, uint8_t code4, uint8_t type6, uint8_t code6);
void ipx_prohibited(const uint8_t *pkt, size_t len);
void ipx_rst(const uint8_t *pkt, size_t len);
size_t ipx_l4off(const uint8_t *pkt);
void ipx_key(struct adz_flow *k, const uint8_t *head, size_t l4off, uint8_t proto);
int ipx_is_dns(int family, const uint8_t *addr);
void ipx_sockaddr(const struct adz_flow *k, struct sockaddr_storage *ss, socklen_t *len);
/* tcp.c */
u8_t tflow_packet(struct pbuf *p, const uint8_t *head, size_t hlen, size_t l4off);
void tflow_verdict(struct flow *f, int allow);
void tflow_events(struct flow *f, short revents);
short tflow_poll(struct flow *f, uint64_t now, uint64_t *next);
void tflow_check(struct flow *f, uint64_t now);
void tflow_kill(struct flow *f);
void tflow_free(struct flow *f);
void tflow_shutdown_all(void);
/* udp.c */
u8_t uflow_packet(struct pbuf *p, const uint8_t *head, size_t hlen, size_t l4off);
void uflow_verdict(struct flow *f, int allow);
void uflow_events(struct flow *f, short revents);
void uflow_expire(struct flow *f);
#endif
