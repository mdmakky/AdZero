#include "tun_pair.h"

#include <sys/socket.h>

int tun_pair_open(int fds[2]) {
    if (socketpair(AF_UNIX, SOCK_DGRAM, 0, fds) < 0) return -1;
    int size = 4 << 20;
    for (int i = 0; i < 2; i++) {
        setsockopt(fds[i], SOL_SOCKET, SO_SNDBUF, &size, sizeof size);
        setsockopt(fds[i], SOL_SOCKET, SO_RCVBUF, &size, sizeof size);
    }
    return 0;
}
