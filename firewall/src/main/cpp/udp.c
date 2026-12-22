/* UDP flows: not carried yet (Task E4). Every datagram gets ICMP port unreachable, so nothing is dropped silently. */
#include "engine.h"

u8_t uflow_packet(struct pbuf *p, const uint8_t *head, size_t hlen, size_t l4off) {
    (void)l4off;
    ipx_icmp(head, hlen, 3, 3, 1, 4);
    COUNT(ADZ_REFUSED_OTHER);
    pbuf_free(p);
    return 1;
}

void uflow_verdict(struct flow *f, int allow) { (void)allow, f->state = F_DEAD; }
void uflow_events(struct flow *f, short revents) { (void)f, (void)revents; }
void uflow_expire(struct flow *f) { f->state = F_DEAD; }
