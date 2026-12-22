/* lwIP options for libadzfwd: TCP only (UDP and ICMP are ours), IPv4 + IPv6, one netif (the tun). */
#ifndef ADZERO_LWIPOPTS_H
#define ADZERO_LWIPOPTS_H
#define NO_SYS 1
#define SYS_LIGHTWEIGHT_PROT 0
#define LWIP_SOCKET 0
#define LWIP_NETCONN 0
#define LWIP_SINGLE_NETIF 1
#define LWIP_HAVE_LOOPIF 0
#define LWIP_NETIF_LOOPBACK 0
#define LWIP_STATS 0
#define MEM_LIBC_MALLOC 1
#define MEMP_MEM_MALLOC 1
#define MEM_ALIGNMENT 8
#define LWIP_NETIF_TX_SINGLE_PBUF 1
#define LWIP_TIMERS 1
#define LWIP_CALLBACK_API 1

/* engine.c sees every packet first through raw pcbs (after reassembly), so lwIP's own UDP is unused. */
#define LWIP_RAW 1
#define LWIP_UDP 0
#define LWIP_ARP 0
#define LWIP_ETHERNET 0
#define LWIP_DHCP 0
#define LWIP_AUTOIP 0
#define LWIP_DNS 0
#define LWIP_IGMP 0
/* Only for ip4_frag.c's ICMP time exceeded on a reassembly timeout: ICMP input never reaches lwIP. */
#define LWIP_ICMP 1

#define LWIP_IPV4 1
#define LWIP_IPV6 1
#define LWIP_ICMP6 1
#define LWIP_IPV6_MLD 0
#define LWIP_IPV6_AUTOCONFIG 0
#define LWIP_IPV6_DHCP6 0
#define LWIP_ND6_QUEUEING 0
#define LWIP_ND6_ALLOW_RA_UPDATES 0
/* The tun has no link layer: lwIP must never send RS, NS or MLD on it. */
#define LWIP_IPV6_SEND_ROUTER_SOLICIT 0
#define LWIP_IPV6_DUP_DETECT_ATTEMPTS 0

/* Reassembly before classification; fragmentation of replies larger than the tun MTU. */
#define IP_REASSEMBLY 1
#define IP_FRAG 1
#define LWIP_IPV6_REASS 1
#define LWIP_IPV6_FRAG 1
#define IP_REASS_MAX_PBUFS 64
#define IP_REASS_MAXAGE 5
#define IPV6_REASS_MAXAGE 5
#define IPV6_FRAG_COPYHEADER 1 /* 64-bit pointers do not fit in the Fragment header lwIP reuses */

/* The tun is local and the kernel's checksums are valid: generate, do not verify. */
#define CHECKSUM_CHECK_IP 0
#define CHECKSUM_CHECK_TCP 0
#define CHECKSUM_CHECK_ICMP 0
#define CHECKSUM_CHECK_ICMP6 0
#define LWIP_CHKSUM_ALGORITHM 3

#define LWIP_TCP 1
#define TCP_MSS 16000 /* lwIP caps MSS at 16382: its internal lengths are 16-bit. A smaller tun MTU lowers it per pcb. */
#define LWIP_WND_SCALE 1
#define TCP_RCV_SCALE 3
#define TCP_WND (256 * 1024)
#define TCP_SND_BUF (256 * 1024)
#define TCP_SND_QUEUELEN 1024 /* enough segments for a full TCP_SND_BUF at MSS 1460 (tun MTU 1500) */
#define TCP_SNDLOWAT 1024
#define TCP_OVERSIZE TCP_MSS
#define TCP_LISTEN_BACKLOG 0
#define LWIP_TCP_TIMESTAMPS 0
#endif
