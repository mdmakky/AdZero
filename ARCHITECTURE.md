# AdZero architecture

Items marked **[verify]** are design assumptions to be proven on a device in the named milestone, not facts. **[verified M1]** means proven on the Android 15 emulator.

## Platform facts the design depends on

| Fact | Consequence |
|---|---|
| Android allows one active VPN per user | DNS filtering and the firewall must share one `VpnService` |
| An address family with no address, route or DNS server is blocked ([Builder](https://developer.android.com/reference/android/net/VpnService.Builder)) | Always configure both IPv4 and IPv6 |
| `addDisallowedApplication` apps use the network "as if the VPN wasn't running" | Exclusion is a bypass, never a block |
| Allowed and disallowed lists cannot be combined, and are fixed at `establish()` | Changing them means re-establishing the tunnel |
| `getConnectionOwnerUid` needs API 29, supports TCP and UDP only, and only the active VPN may call it ([docs](https://developer.android.com/reference/android/net/ConnectivityManager)) | `minSdk` is 29 |
| VPNs are metered by default for apps targeting API 29+ | Call `setMetered(false)` to inherit the real network's state |
| A configured VPN app may use the `systemExempted` foreground service type ([docs](https://developer.android.com/develop/background-work/services/fgs/service-types)) | Declare it with `FOREGROUND_SERVICE_SYSTEM_EXEMPTED`; start only after `VpnService.prepare()` returns null |
| `establish()` returns null when consent has been revoked | Treat as "off" and tell the user |

`compileSdk` is 37.1 and `targetSdk` is 36. Apps targeting 37 need a runtime permission to reach the local network, which would break upstream resolvers on a home router.

## Modules

Modules are added when they gain real code. There are no empty placeholders.

| Module | Holds | From |
|---|---|---|
| `:app` | Activity, navigation, Hilt root | M0 |
| `:core:design` | Colour, type and shape tokens, `ZeroMark` | M0 |
| `:core:data` | Settings (DataStore); Room from M1 | M0 |
| `:feature:home`, `:feature:onboarding`, `:feature:settings` | Stateless screens | M0 |
| `:feature:activity`, `:feature:filters` | Lookup history; blocklists and rules | M1 |
| `:engine` | Pure Kotlin/JVM: IP, UDP and TCP codecs, DNS codec, DoH client, cache, rule matching. No Android imports, so it is tested on the JVM | M1 |
| `:vpn` | `VpnService`, tunnel lifecycle, protected upstream sockets | M1 |

Features depend on `core` modules, never on each other. `:app` connects them. `build-logic` holds the shared Gradle setup.

## M1: DNS engine

### Tunnel

AdZero advertises a virtual DNS server for each family and routes **only those two addresses** (`/32` and `/128`) into the TUN. All other traffic stays on the normal network, so AdZero cannot discard it. This also keeps battery cost low.

```
app -> Android resolver -> TUN (virtual DNS address)
     -> decode IP / UDP or TCP -> decode DNS question
     -> user rules -> blocklists -> cache -> DoH or DoT upstream
     -> encode reply -> TUN
```

- **UDP 53:** one reply per query. Replies larger than the client's EDNS size are truncated with TC set, so the client retries over TCP.
- **TCP 53:** a minimal TCP endpoint that serves only the virtual address, with a connection limit and idle timeout.
- **Any other port on the virtual address:** actively refused (TCP RST or ICMP unreachable). Port 853 matters: Android's automatic Private DNS probes it and must fail fast. **[verified M1]**
- **Traffic outside the two routes** falls through to the underlying network. **[verified M1]**
- **"Block connections without VPN" is incompatible with a DNS-only tunnel.** It cuts off all traffic the tunnel does not carry. **[verified M1]** M1 declared `SUPPORTS_ALWAYS_ON=false` for that reason. M2 removes it: under lockdown the service always runs the full tunnel, and with the firewall off that tunnel allows every app. `VpnService.isLockdownEnabled()` answers false until a tunnel is established, so the first tunnel after lockdown is turned on is DNS-only and is rebuilt within 5 s (the service polls, because Android sends no event). **[verified M2, Android 15 emulator]**
- **A Private DNS hostname** makes Android send lookups to that host through the tunnel, where they fail. **[verified M1]** The home screen says so.

### Verdicts

User rules beat blocklists. When several user rules match, the most specific domain wins. Every rule and list entry covers its subdomains. Blocked A and AAAA queries get `0.0.0.0` and `::`; other types get an empty answer. CNAME targets in upstream replies are checked too, to catch cloaked trackers.

### Upstream

DoH only for now (Cloudflare or Quad9), using OkHttp. DoT is not implemented. Sockets go through `VpnService.protect()` so they do not loop into the tunnel. Resolver addresses are pinned to avoid needing DNS to find the DNS server. If every encrypted upstream fails, queries get SERVFAIL and the interface says so. AdZero does not silently fall back to plain DNS.

### Cache

Bounded LRU keyed by name, type and class. Positive entries expire at the lowest record TTL; negative entries follow RFC 2308. TTLs in cached replies are reduced by their age and capped at 60 seconds, because Android keeps its own DNS cache that AdZero cannot clear: the cap bounds how long a rule change takes to apply.

### Lifecycle

A single service coroutine scope owns the TUN descriptor. Stop, `onRevoke()`, failure and network change all pass through one teardown path. The descriptor is closed exactly once.

If the tunnel breaks it is rebuilt with increasing delays, up to five times. `START_STICKY` does not reliably restart a VPN service whose process was killed, so `WatchdogJob` checks every 15 minutes, `RestoreReceiver` runs after a reboot or update, and opening the app checks too. **[verified M1]** None of them will displace another VPN that has taken over.

### Bounds

| Data | Limit |
|---|---|
| In-flight upstream queries | Fixed cap, then SERVFAIL |
| Activity log | Row cap and age cap, enforced by the write path |
| Activity log values | 5,000 rows and 7 days |
| Blocklist download | 32 MB; validated in a temporary file, then swapped |

## M2: firewall and UID attribution

Routes apply to the whole VPN, not to one app. Blocking one app's direct IP traffic therefore means routing **everyone's** traffic through the TUN, and forwarding what is allowed through a userspace TCP/UDP stack. That is the largest risk in the project. M2 starts with a time-boxed spike that compares:

1. **DNS-level app blocking:** refuse lookups from selected UIDs. Cheap, but leaves direct IP connections open, so it can only be called "DNS blocking".
2. **Full tunnel with an existing userspace stack:** real blocking. Costs battery and native code; licence must be compatible.
3. **Full tunnel with our own stack:** most control, highest correctness risk.

UID attribution is a separate subsystem behind one function (protocol, local address, remote address to UID or unknown), with its own tests. Whether queries sent by Android's shared resolver report the original app's UID is an open question. **[verify M2]** "Unknown" is always shown as unknown.

## Testing

- `:engine` and `:core:*`: JVM unit tests, with malformed-packet cases for every decoder.
- `:app`: Compose UI flow on a device or emulator.
- `:vpn`: instrumented tests plus a manual matrix (Wi-Fi, mobile, IPv6-only, Private DNS modes, always-on, lockdown).
- An emulator pass is reported as an emulator pass. M1 and M2 are not complete without a physical phone.
