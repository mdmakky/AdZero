/* Host-test harness: a socketpair stands in for the tun, and the test plays the apps on the other end. */
#ifndef ADZ_TUN_PAIR_H
#define ADZ_TUN_PAIR_H
#include <stddef.h>
#include <stdint.h>

/* AF_UNIX SOCK_DGRAM: fds[0] acts as the tun, fds[1] is the "app" side that writes and reads raw IP packets.
 * macOS caps a unix datagram at net.local.dgram.maxdgram (2048 here) unless SO_SNDBUF is raised, and its
 * default receive space (4096) holds one or two packets. Both buffers are raised to 4 MiB, so 65535-byte
 * datagrams pass; the tests still use tun MTU 1500 unless they say otherwise. */
int tun_pair_open(int fds[2]);
#endif
