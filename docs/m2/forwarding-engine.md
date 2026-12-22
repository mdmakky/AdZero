# M2 production forwarding engine

Status: design, not built. It is based on the spike (`spike/REPORT.md`, commits `8cc5134` and `2405c11`). This doc says what has been proven and what still needs proof.

## Goal

When the firewall is on, every app's traffic goes through AdZero:

- TCP, UDP and DNS, over IPv4 and IPv6;
- an allow or block decision for each app (UID), made once per new flow;
- fragmented packets reassembled and carried, never dropped silently;
- M1's DNS filtering unchanged and never bypassed.

CPU budget: ≤ 20 ms per MiB forwarded on the Galaxy S20, release build. The lwIP benchmark reached 11.

## Modes

| Firewall | Tunnel | Engine |
|---|---|---|
| Off | M1's tunnel: only the virtual DNS addresses are routed | M1 `TunLoop` + `TunnelProcessor`, unchanged |
| On | Full tunnel: `0.0.0.0/0` and `::/0`, MTU 65535 | Native forwarder below. DNS is still handled by M1's `TunnelProcessor` |

Changing modes rebuilds the tunnel, and open connections are reset (`ui-plan.md` T1). M1's code path is not modified: the firewall only adds a second way of feeding the same `TunnelProcessor`.

## Components

```
            tun fd (MTU 65535)
                 │
   ┌─────────────▼──────────────┐   new flow: (proto, src, dst, socket fd)   ┌──────────────────────┐
   │ fwd thread (C, libadzfwd)  │ ─────────────────────────────────────────▶ │ decision thread (Kt) │
   │  · reassembly (lwIP)       │ ◀───────────────────────────────────────── │  getConnectionOwner- │
   │  · TCP: lwIP, v4 + v6      │   verdict: allow (protected) or refuse     │  Uid, policy, protect│
   │  · UDP: own NAT table      │                                            └──────────────────────┘
   │  · ICMP replies, counters  │   DNS packets to the virtual servers       ┌──────────────────────┐
   │  · poll() over all sockets │ ─────────────────────────────────────────▶ │ M1 TunnelProcessor   │
   └────────────────────────────┘ ◀── replies are written to the tun ─────── │ (DnsEngine, DoH)     │
                                                                            └──────────────────────┘
```

Three threads:

1. **Forwarding thread (C).** It owns the tun fd, lwIP and every upstream socket, in one `poll()` loop. No other thread touches lwIP.
2. **Decision thread (Kotlin).** It handles one request per new flow. It looks up the UID, checks the policy snapshot, calls `VpnService.protect(fd)` and returns a verdict. The UID lookup took up to 16 ms on the S20, so it must never run on the forwarding thread.
3. **M1's DNS coroutines**, as today. DNS replies are written straight to the tun. A `write()` on a tun fd sends one whole packet, so the two writers never interleave.

Packets cross JNI only for DNS: about 1 KB, a few per second. Bulk data never crosses it.

### New-flow handshake

1. A TCP SYN, or the first datagram of a new UDP 4-tuple, arrives. C creates a non-blocking socket, binds it to the current underlying network (`android_setsocknetwork` with the handle from `Network.getNetworkHandle()`), and parks the flow. It holds up to 8 packets or 64 KiB; beyond that it drops the oldest and counts the drop.
2. C sends `(flow id, proto, src, dst, fd)` to the decision thread through a pipe.
3. Kotlin calls `getConnectionOwnerUid` and checks the policy, then:
   - allowed: calls `protect(fd)` and sends `allow`;
   - blocked, or `protect` failed: sends `refuse`.
4. C acts on the verdict:
   - `allow`: connects the socket. A TCP flow gets its SYN-ACK only after the remote accepts, as in the spike.
   - `refuse`: TCP gets RST|ACK. UDP gets ICMP administratively prohibited (v4 type 3 code 13, v6 type 1 code 1).
   - C closes the socket either way.

This was validated in the spike's Kotlin engine: 92/92 controlled flows attributed correctly, and blocked flows never touched the network. The asynchronous handshake across threads is new and must be proven again.

### TCP

lwIP 2.2.1 (BSD-3-Clause), raw API, `NO_SYS=1`, built with both IPv4 and IPv6.

- `ip4_input` and `ip6_input` are patched to accept every destination address, as `spike/fetch-lwip.sh` does for IPv4.
- One listener per destination port, created on the first SYN to it.
- Window scaling, a 256 KiB window and a 256 KiB send buffer.
- 1 ms read coalescing for bulk flows (measured: it cuts syscalls by about 75 %).
- lwIP's 16-bit internal lengths cap its MSS at 16,382 bytes.

For production, lwIP is vendored at a pinned release, with its licence and both patches, instead of being fetched at build time.

### UDP

UDP uses its own NAT table, not lwIP: one connected, protected socket per app 4-tuple. Payloads are copied once in each direction, and the reply headers are built in place. Flows idle for 2 minutes are closed, or 10 s for DNS-like ports. At most 512 flows; beyond that, ICMP port unreachable.

### Fragments

Fragments go through lwIP's reassembly (`ip4_reass`, `ip6_reass`, declared in `lwip/ip4_frag.h` and `lwip/ip6_frag.h`) **before** anything else looks at the packet. A whole datagram is then handled like any other. Limits: 64 KiB per datagram, at most 64 datagrams being reassembled, and a 5 s timeout.

The first fragment of a datagram that fails or times out gets an ICMP reply: v4 time exceeded, code 1; v6 time exceeded, code 1. Every failure is counted.

The tun MTU of 65535 means apps almost never send fragments to the tunnel. Tests still force fragments by starting the tunnel with MTU 1500.

### IPv4 and IPv6

- Both families are always routed, so nothing can go around the firewall.
- While the underlying network has no IPv6 default route, AAAA queries get an empty NOERROR answer. Validated on the S20: no IPv6 connect failures.
- Upstream sockets use the remote's address family. A v4-only network never sees v6 sockets, because apps never learn v6 addresses.

### DNS and Private DNS

DNS packets to the virtual servers (`10.215.174.2`, `fd4a:6f3c:91d3::2`) go to M1's `TunnelProcessor`, unchanged: the same filter, DoH upstream and activity log. Per-app blocking first checks the querying UID (the resolver tags sockets with the app's UID). A blocked app gets REFUSED, never a cacheable NXDOMAIN.

**PD1 decision: the system resolver (UID 1051, AID_DNS) may only reach the virtual DNS.** Every other flow from UID 1051 is refused at the SYN or first datagram. Measured on the Android 15 emulator, with the full tunnel:

| Private DNS setting | Without the rule | With the rule |
|---|---|---|
| Off | filtered | filtered |
| Automatic (the Android default) | filtered: the probe to the virtual DNS on 853 fails and the resolver falls back | filtered, unchanged |
| Hostname (`dns.google`, `one.one.one.one`) | **DoT to 853 and DoH3 to UDP 443 are forwarded, so `ad.doubleclick.net` resolves: filtering is bypassed** | lookups fail, as in M1 today |

- This keeps M1's behaviour, and the filter is never bypassed. Home's existing warning (`home_private_dns`, from `LinkProperties.privateDnsServerName`) applies in both modes.
- C answers TCP to the virtual DNS on any port except 53 with an RST at once, so the "Automatic" probe fails fast.
- Not covered, as in M1: DoH that an app does itself (for example a browser's secure DNS) looks like ordinary HTTPS to a public server. A later blocklist of known DoH endpoints could catch it.

### Other traffic

- ICMP echo and other protocols: ICMP administratively prohibited. `getConnectionOwnerUid` only supports TCP and UDP, so they cannot be attributed to an app.
- Multicast: ignored and counted. Answering it with ICMP errors was wrong (spike fix).

### Policy

The policy is an immutable snapshot (`FirewallPolicy`, see `data-model.md`), swapped atomically when rules, the profile, the screen state or the network change. It is read only on the decision thread.

On a change, Kotlin sends C the UIDs that are now blocked. C resets their open flows. C records each flow's UID at decision time, so this needs no new lookup.

Unknown UID (-1) and system UIDs follow `data-model.md`: unknown is allowed by default, and UIDs below 10000 cannot be blocked. UID 1051 follows only the rule above.

### Networks

- `requestNetwork(INTERNET, NOT_VPN)` tracks the underlying network, and `setUnderlyingNetworks` reports it, so metered status and the status bar are correct.
- New sockets are bound to the tracked network.
- When it is lost, every upstream flow is reset, so apps reconnect at once.

Validated on the emulator (`upstream-reset=1` after Wi-Fi is disabled, and the policy held). It still needs a phone with mobile data.

### Lifecycle

- **Start:** the policy is loaded before `establish()`, so no flow is decided before rules exist.
- **Revoke or stop:** the C loop is woken through its pipe and closes every socket. The app is then fail-open: this is documented, and lockdown is the user's choice.
- **Process death:** M1's `WatchdogJob` and `RestoreReceiver` restart it, as for DNS.

### Observability

- C keeps counters: I/O, refusals by reason, reassembly, caps.
- Kotlin gets the flow open event with the decision, and a close event with byte counts, batched every second, for the bounded flow log in `data-model.md`. No payloads or URLs are kept.
- `dumpsys` prints the counters, as the spike does.

## Memory safety and testing of the C code

C is limited to packet handling and stays small. The spike's TCP-only version is about 300 lines.

| Test | What it covers |
|---|---|
| Host test harness (CMake, macOS and Linux) | Drives the C loop with a socketpair as the tun: TCP and UDP both ways on v4 and v6, refusals, reassembly with fragments in random order, the caps |
| AddressSanitizer and UBSan | The host harness, on every run |
| libFuzzer | The packet input path: tun read through classification and reassembly |
| JVM | The decision thread, the policy and the DNS hand-off (the spike's `ForwarderTest` pattern) |
| Device | The spike's `FirewallTest`, ported, plus Private DNS (all three modes), forced fragments (MTU 1500, 8,000-byte UDP), and the `test-plan.md` cases |
| Performance | `spike/bench.sh` on the S20 release build, ≤ 20 ms/MiB |

## Build order

1. **C core with the host harness:** tun loop, lwIP TCP v4 and v6, UDP NAT, reassembly, ICMP replies. Proven on the host, under ASan.
2. **Android glue:** JNI decision channel, protect and bind, DNS hand-off, policy and counters.
3. **Device validation:** the ported `FirewallTest` on the emulator and the S20, Private DNS, fragments, network switches, and the benchmark.
4. **Integration** into `:vpn`, behind the firewall switch. This is done only after step 3 passes and you approve it.

## Proven and not yet proven

| Item | Status |
|---|---|
| UID attribution, policy at SYN or first datagram, REFUSED for DNS | Proven on the emulator and the S20 (Kotlin spike engine) |
| Private DNS rule | Proven on the emulator: JVM test and three modes on the device |
| AAAA suppression, network tracking | S20 and emulator / emulator only |
| lwIP TCP throughput and CPU | Benchmark only (IPv4, S20) |
| lwIP IPv6, UDP NAT in C, reassembly, async decision channel | Not built yet |
| Mobile data, other OEMs, Android 10–12 / 14 / 16, battery over hours | Not tested |
