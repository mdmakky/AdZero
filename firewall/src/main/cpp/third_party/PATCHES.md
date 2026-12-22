# Third-party code

## lwIP 2.2.1

- Source: https://github.com/lwip-tcpip/lwip, tag `STABLE-2_2_1_RELEASE`, commit `77dcd25a72509eb83f72b033d219b1d40cd8eb95`.
- Licence: BSD-3-Clause, `lwip/COPYING`.
- Vendored: `src/core/` and `src/include/` only (`init.h.cmake.in` removed: `init.h` ships in the tag). Nothing else from the tag is built.
- Options: `../port/lwipopts.h`. Port: `../port/arch/cc.h`. `sys_now()` lives in `../engine.c`.

To update: clone the new tag, copy the same two directories and `COPYING`, re-apply the patches below, and run the host tests.

### Patch 1: `ip4_input` accepts every destination

The forwarder terminates TCP for every address the apps connect to, so a packet is never "not for us".

```diff
--- a/src/core/ipv4/ip4.c
+++ b/src/core/ipv4/ip4.c
@@ -648,6 +648,7 @@
     }
   }
 
+  netif = inp; /* AdZero: the tunnel forwarder accepts every destination */
   /* packet not for us? */
   if (netif == NULL) {
     /* packet not for us, route or discard */
```

### Patch 2: `ip6_input` accepts every destination

The same change for IPv6. It also lets `::1` through in the host tests, which lwIP would otherwise treat as link-local
to a loopback interface it does not have. Multicast never reaches `ip6_input`: `engine.c` ignores it first.

```diff
--- a/src/core/ipv6/ip6.c
+++ b/src/core/ipv6/ip6.c
@@ -679,6 +679,7 @@
     goto ip6_input_cleanup;
   }
 
+  netif = inp; /* AdZero: the tunnel forwarder accepts every destination */
   /* packet not for us? */
   if (netif == NULL) {
     /* packet not for us, route or discard */
```
