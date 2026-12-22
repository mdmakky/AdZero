/* Host-test harness: a socketpair stands in for the tun, and the test plays the apps on the other end. */
#ifndef ADZ_TUN_PAIR_H
#define ADZ_TUN_PAIR_H
#include <pthread.h>
#include <stddef.h>
#include <stdint.h>

struct adz_engine;

/* AF_UNIX SOCK_DGRAM: fds[0] acts as the tun, fds[1] is the "app" side that writes and reads raw IP packets.
 * macOS caps a unix datagram at net.local.dgram.maxdgram (2048 here) unless SO_SNDBUF is raised, and its
 * default receive space (net.local.dgram.recvspace, 4096) holds one or two packets. Both buffers are raised
 * to 4 MiB, so 65535-byte datagrams pass; the tests use tun MTU 1500 unless they say otherwise. */
int tun_pair_open(int fds[2]);

/* ---- packets the app side sends and receives ---- */
#define F_FIN 0x01
#define F_SYN 0x02
#define F_RST 0x04
#define F_PSH 0x08
#define F_ACK 0x10

struct pkt {                 /* a parsed packet read from the tun */
    int fam;                 /* 4 or 6 */
    uint8_t proto;           /* upper protocol; 44 for a v6 fragment */
    uint8_t src[16], dst[16];
    size_t len, l4off;
    int frag;                /* v4 MF or offset, or a v6 Fragment header */
    uint16_t sport, dport;
    uint32_t seq, ack;
    uint8_t flags;
    uint16_t win;
    const uint8_t *payload;  /* TCP or UDP payload; for ICMP, the bytes after the 8-byte ICMP header */
    size_t plen;
    uint8_t icmp_type, icmp_code;
};

size_t pkt_tcp(uint8_t *out, int fam, const uint8_t *src, const uint8_t *dst, uint16_t sport, uint16_t dport,
               uint32_t seq, uint32_t ack, uint8_t flags, const void *data, size_t len);
size_t pkt_udp(uint8_t *out, int fam, const uint8_t *src, const uint8_t *dst, uint16_t sport, uint16_t dport,
               const void *data, size_t len);
/* An ICMP (v4) or ICMPv6 message with an 8-byte header and the given body. */
size_t pkt_icmp(uint8_t *out, int fam, const uint8_t *src, const uint8_t *dst, uint8_t type, uint8_t code,
                const void *body, size_t len);
/* Raw IP with any protocol number (v4 only) and an arbitrary payload. */
size_t pkt_raw4(uint8_t *out, const uint8_t *src, const uint8_t *dst, uint8_t proto, const void *data, size_t len);
/* Splits an IP packet (no options, no extension headers) into fragments carrying at most `chunk` payload bytes
 * each (a multiple of 8). Returns the number of fragments written into frags[i] with lengths lens[i]. */
int pkt_fragment(const uint8_t *packet, size_t len, size_t chunk, uint8_t frags[][2048], size_t lens[]);

int app_send(int fd, const uint8_t *packet, size_t len);
/* Reads one packet, or returns 0 after timeout_ms. Every packet's checksums are verified (counted in csum_*). */
size_t app_recv(int fd, uint8_t *buf, size_t cap, int timeout_ms);
int pkt_parse(const uint8_t *b, size_t n, struct pkt *p);
/* Reassembles fragments as they are read: returns the whole datagram's length in out once complete, else 0. */
size_t reass_add(const uint8_t *b, size_t n, uint8_t *out);
extern long csum_checked, csum_bad;
extern long app_sent, app_received; /* packets the app side wrote and read */

/* ---- a minimal TCP client on the app side: lossless channel, no retransmission ---- */
struct tcpc {
    int fd, fam;
    uint8_t src[16], dst[16];
    uint16_t sport, dport;
    uint32_t snd_nxt, snd_una, rcv_nxt, peer_wnd;
    int got_fin, got_rst;
};
void tcpc_init(struct tcpc *c, int fd, int fam, const uint8_t *src, const uint8_t *dst, uint16_t sport, uint16_t dport);
int tcpc_syn(struct tcpc *c);
/* 1 = SYN-ACK (ACK sent back), -1 = RST, 0 = nothing within timeout_ms. */
int tcpc_wait_synack(struct tcpc *c, int timeout_ms);
/* Sends `total` pattern bytes and reads the same bytes back, byte-exact. 0 on success. */
int tcpc_echo(struct tcpc *c, size_t total, int timeout_ms);
/* Waits for an RST: 1 if one arrives within timeout_ms. */
int tcpc_wait_rst(struct tcpc *c, int timeout_ms);

/* ---- a loopback echo server ---- */
struct echo_server {
    int lfd, fam;
    uint16_t port;
    pthread_t thread;
    int running;
    int max_conns;
};
int echo_listen(struct echo_server *s, int fam);
void echo_start(struct echo_server *s, int max_conns); /* accepts and echoes in a thread until max_conns closed; 0 = unlimited */
void echo_close(struct echo_server *s);

/* ---- a loopback UDP echo server ---- */
struct udp_echo {
    int fd, fam;
    uint16_t port;
    pthread_t thread;
    int running;
};
int udp_echo_start(struct udp_echo *s, int fam);
void udp_echo_stop(struct udp_echo *s);

/* ---- engine test hooks (engine.c, ADZ_HOST_TESTS only) ---- */
extern int64_t adz_test_clock_offset_ms;
uint64_t adz_test_loops(struct adz_engine *e);
uint64_t adz_test_bound_network(void);
void adz_test_kick(struct adz_engine *e);
#endif
