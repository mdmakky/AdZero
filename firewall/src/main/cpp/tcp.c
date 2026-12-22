/*
 * TCP flows. A SYN is parked outside lwIP while the caller decides. On allow, the upstream socket connects
 * first; only then is the parked SYN fed to lwIP, whose listener sends the SYN-ACK. So an app never sees a
 * handshake complete to a host that refused it, and a refused flow never touches the network.
 * The data path is the spike's (spike/firewall/src/main/cpp/fwd.c): lwIP's window only opens by the bytes
 * the socket accepted, and socket reads stop while lwIP's send buffer is full.
 */
#include <errno.h>
#include <string.h>
#include <sys/socket.h>
#include <unistd.h>

#include "engine.h"
#include "lwip/priv/tcp_priv.h"
#include "lwip/tcp.h"

#ifndef MSG_NOSIGNAL
#define MSG_NOSIGNAL 0 /* macOS: SO_NOSIGPIPE is set on the socket instead */
#endif

static void detach(struct flow *f) {
    tcp_arg(f->pcb, NULL);
    tcp_recv(f->pcb, NULL);
    tcp_err(f->pcb, NULL);
    f->pcb = NULL;
}

/* Sends an RST to the app from the SYN's headers, for a flow lwIP has not accepted. */
static void refuse(struct flow *f) {
    ipx_rst(f->syn, f->syn_len);
    f->state = F_DEAD;
}

void tflow_kill(struct flow *f) {
    if (f->pcb) {
        struct tcp_pcb *pcb = f->pcb;
        detach(f);
        tcp_abort(pcb); /* RST to the app */
    } else if (!f->accepted && f->state != F_DEAD) {
        ipx_rst(f->syn, f->syn_len);
    }
    f->state = F_DEAD;
}

void tflow_free(struct flow *f) {
    if (f->pcb) tflow_kill(f);
    if (f->pending) pbuf_free(f->pending);
    f->pending = NULL;
    if (f->rst_upstream && f->k.fd >= 0) { /* the app reset: reset the remote too, not a FIN */
        struct linger l = {.l_onoff = 1, .l_linger = 0};
        setsockopt(f->k.fd, SOL_SOCKET, SO_LINGER, &l, sizeof l);
    }
}

/* Bytes lwIP can take now: its send buffer, its segment queue, and tcp_write's u16 length. */
static u32_t room(struct flow *f) {
    u32_t r = tcp_sndbuf(f->pcb);
    int q = TCP_SND_QUEUELEN - (int)tcp_sndqueuelen(f->pcb) - 1;
    if (q <= 0) return 0;
    u32_t qr = (u32_t)q * tcp_mss(f->pcb);
    if (qr < r) r = qr;
    return r > 0xFFFF ? 0xFFFF : r;
}

/* Writes what the socket takes; opens the app's window by the same amount. */
static int flush(struct flow *f) {
    while (f->pending) {
        if (f->pending->len == 0) { /* lwIP can leave empty pbufs in a chain */
            struct pbuf *q = f->pending;
            f->pending = q->next;
            q->next = NULL;
            pbuf_free(q);
            continue;
        }
        ssize_t n = send(f->k.fd, f->pending->payload, f->pending->len, MSG_NOSIGNAL);
        if (n < 0) return errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR ? 0 : -1;
        if (f->pcb) tcp_recved(f->pcb, (u16_t)n);
        f->pending = pbuf_free_header(f->pending, (u16_t)n);
    }
    if (f->app_closed && !f->out_shut) {
        shutdown(f->k.fd, SHUT_WR);
        f->out_shut = 1;
    }
    return 0;
}

static void on_err(void *arg, err_t err) {
    (void)err;
    struct flow *f = arg;
    if (f == NULL) return;
    f->pcb = NULL; /* lwIP has freed it */
    f->rst_upstream = 1;
    f->state = F_DEAD;
}

static err_t on_recv(void *arg, struct tcp_pcb *pcb, struct pbuf *p, err_t err) {
    (void)err;
    struct flow *f = arg;
    if (p == NULL) {
        f->app_closed = 1;
    } else {
        f->bytes_out += p->tot_len;
        f->deadline = adz_now_ms() + TCP_IDLE_MS;
        if (f->pending) pbuf_cat(f->pending, p);
        else f->pending = p;
    }
    if (flush(f) < 0) {
        detach(f);
        tcp_abort(pcb);
        f->state = F_DEAD;
        return ERR_ABRT;
    }
    return ERR_OK;
}

static err_t on_accept(void *arg, struct tcp_pcb *pcb, err_t err) {
    (void)arg;
    if (err != ERR_OK || pcb == NULL) return ERR_VAL;
    struct adz_flow k = {.proto = 6, .family = IP_IS_V6(&pcb->remote_ip) ? 6 : 4};
    if (k.family == 4) {
        memcpy(k.src, &ip_2_ip4(&pcb->remote_ip)->addr, 4);
        memcpy(k.dst, &ip_2_ip4(&pcb->local_ip)->addr, 4);
    } else {
        memcpy(k.src, ip_2_ip6(&pcb->remote_ip)->addr, 16);
        memcpy(k.dst, ip_2_ip6(&pcb->local_ip)->addr, 16);
    }
    k.sport = pcb->remote_port;
    k.dport = pcb->local_port;
    struct flow *f = flow_find(&k);
    /* Only a flow that was allowed and connected may complete a handshake; lwIP resets anything else. */
    if (f == NULL || f->state != F_OPEN || f->accepted) return ERR_VAL;
    f->pcb = pcb;
    f->accepted = 1;
    f->deadline = adz_now_ms() + TCP_IDLE_MS;
    tcp_arg(pcb, f);
    tcp_recv(pcb, on_recv);
    tcp_err(pcb, on_err);
    tcp_nagle_disable(pcb);
    return ERR_OK;
}

/* The upstream accepted: let lwIP answer the parked SYN. */
static void connected(struct flow *f) {
    struct tcp_pcb **l = &E->listeners[f->k.dport];
    if (*l == NULL) {
        struct tcp_pcb *pcb = tcp_new_ip_type(IPADDR_TYPE_ANY);
        if (pcb == NULL || tcp_bind(pcb, IP_ANY_TYPE, f->k.dport) != ERR_OK) {
            if (pcb) tcp_close(pcb);
            refuse(f);
            return;
        }
        struct tcp_pcb *lp = tcp_listen(pcb);
        if (lp == NULL) {
            tcp_close(pcb);
            refuse(f);
            return;
        }
        tcp_accept(lp, on_accept);
        *l = lp;
    }
    f->state = F_OPEN;
    f->deadline = adz_now_ms() + TCP_ACCEPT_MS;
    COUNT(ADZ_TCP_OPENED);
    for (int i = 0; i < f->nparked; i++) {
        struct pbuf *p = f->parked[i];
        f->parked[i] = NULL;
        if (E->nif.input(p, &E->nif) != ERR_OK) pbuf_free(p);
    }
    f->nparked = 0;
    f->parked_bytes = 0;
}

u8_t tflow_packet(struct pbuf *p, const uint8_t *head, size_t hlen, size_t l4off) {
    if (hlen < l4off + 20) {
        COUNT(ADZ_MALFORMED);
        pbuf_free(p);
        return 1;
    }
    struct adz_flow k;
    ipx_key(&k, head, l4off, 6);
    uint8_t flags = head[l4off + 13];
    if (ipx_is_dns(k.family, k.dst)) {
        if (k.dport == 53) {
            size_t n = pbuf_copy_partial(p, E->out, p->tot_len, 0);
            if (E->cb.dns) E->cb.dns(E->cb.ctx, E->out, n);
        } else {
            /* PD1: the virtual DNS only serves port 53, so Private DNS "Automatic" fails fast and falls back. */
            ipx_rst(head, hlen);
            COUNT(ADZ_REFUSED_TCP);
        }
        pbuf_free(p);
        return 1;
    }
    struct flow *f = flow_find(&k);
    if (f) {
        if (f->state == F_PENDING || f->state == F_CONNECTING) {
            flow_park(f, p);
            return 1;
        }
        return 0; /* lwIP's */
    }
    if ((flags & (TCP_SYN | TCP_ACK | TCP_RST)) != TCP_SYN) return 0; /* no flow: lwIP answers with an RST */
    if (E->ntcp >= E->cfg.max_tcp) {
        ipx_rst(head, hlen);
        COUNT(ADZ_CAP_TCP);
        pbuf_free(p);
        return 1;
    }
    int fd = flow_socket(k.family, SOCK_STREAM);
    f = fd < 0 ? NULL : flow_new(&k, fd);
    if (f == NULL) {
        if (fd >= 0) close(fd);
        ipx_rst(head, hlen);
        COUNT(ADZ_REFUSED_TCP);
        pbuf_free(p);
        return 1;
    }
    f->syn_len = hlen < sizeof f->syn ? hlen : sizeof f->syn;
    memcpy(f->syn, head, f->syn_len);
    flow_park(f, p);
    if (E->cb.new_flow) E->cb.new_flow(E->cb.ctx, &f->k);
    return 1;
}

void tflow_verdict(struct flow *f, int allow) {
    if (!allow) {
        refuse(f);
        COUNT(ADZ_REFUSED_TCP);
        return;
    }
    struct sockaddr_storage ss;
    socklen_t len;
    ipx_sockaddr(&f->k, &ss, &len);
    if (connect(f->k.fd, (struct sockaddr *)&ss, len) == 0) {
        connected(f);
    } else if (errno == EINPROGRESS) {
        f->state = F_CONNECTING;
        f->deadline = adz_now_ms() + PENDING_MS;
    } else {
        refuse(f);
    }
}

short tflow_poll(struct flow *f, uint64_t now, uint64_t *next) {
    if (f->state == F_CONNECTING) return POLLOUT;
    if (f->state != F_OPEN || f->pcb == NULL) return 0;
    short ev = f->pending ? POLLOUT : 0;
    if (!f->remote_eof) {
        if (f->resume_at > now) {
            if (f->resume_at < *next) *next = f->resume_at;
        } else if (room(f) > 0) {
            ev |= POLLIN;
        }
    }
    return ev;
}

static void remote_readable(struct flow *f) {
    u32_t r = room(f);
    if (r == 0) return;
    ssize_t n = recv(f->k.fd, E->out, r, 0);
    if (n < 0) {
        if (errno != EAGAIN && errno != EWOULDBLOCK && errno != EINTR) tflow_kill(f);
        return;
    }
    COUNT(ADZ_SOCK_READS);
    if (n == 0) {
        f->remote_eof = 1;
        tcp_shutdown(f->pcb, 0, 1);
        tcp_output(f->pcb);
        return;
    }
    uint64_t now = adz_now_ms();
    COUNT_N(ADZ_SOCK_READ_BYTES, (uint64_t)n);
    f->bytes_in += (uint64_t)n;
    f->bulk += (uint64_t)n;
    if (f->bulk > BULK_BYTES && n < COALESCE_BYTES) f->resume_at = now + 1;
    f->deadline = now + TCP_IDLE_MS;
    if (tcp_write(f->pcb, E->out, (u16_t)n, TCP_WRITE_FLAG_COPY) != ERR_OK) {
        tflow_kill(f); /* never drop bytes already read: reset instead */
        return;
    }
    tcp_output(f->pcb);
}

void tflow_events(struct flow *f, short re) {
    if (f->state == F_CONNECTING) {
        int err = 0;
        socklen_t len = sizeof err;
        getsockopt(f->k.fd, SOL_SOCKET, SO_ERROR, &err, &len);
        if (err) refuse(f);
        else connected(f);
        return;
    }
    if (f->pcb == NULL) return;
    if ((re & POLLOUT) && flush(f) < 0) {
        tflow_kill(f);
        return;
    }
    if (f->pcb && !f->remote_eof && (re & (POLLIN | POLLHUP | POLLERR))) remote_readable(f);
}

void tflow_check(struct flow *f, uint64_t now) {
    if (f->pcb && f->app_closed && f->remote_eof && f->pending == NULL) {
        /* Both sides closed and everything written: lwIP finishes the close on its own. */
        struct tcp_pcb *pcb = f->pcb;
        detach(f);
        if (tcp_close(pcb) != ERR_OK) tcp_abort(pcb);
        f->state = F_DEAD;
        return;
    }
    if (now < f->deadline) return;
    if (f->state == F_PENDING) COUNT(ADZ_REFUSED_TCP); /* no verdict in time */
    tflow_kill(f);
}

void tflow_shutdown_all(void) {
    for (int i = 0; i < 65536; i++)
        if (E->listeners[i]) {
            tcp_close(E->listeners[i]);
            E->listeners[i] = NULL;
        }
    /* lwIP keeps connections in SYN_RCVD, closing states and TIME_WAIT after we let go of them. */
    while (tcp_active_pcbs) tcp_abort(tcp_active_pcbs);
    while (tcp_tw_pcbs) tcp_abort(tcp_tw_pcbs);
}
