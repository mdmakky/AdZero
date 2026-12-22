# M2 per-app firewall: execution plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to carry out this plan task by task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a production per-app firewall. With the firewall on, every app's TCP and UDP traffic, over IPv4 and IPv6, is allowed or refused per app (UID). Fragments are reassembled, and M1's DNS filtering is unchanged and never bypassed.

**Architecture:** one native forwarding thread (C, lwIP 2.2.1 for TCP, its own UDP table) owns the full-tunnel fd. A Kotlin decision thread answers once per new flow: it looks up the UID, checks the policy snapshot and protects the socket. DNS packets go up to M1's `TunnelProcessor`, unchanged. With the firewall off, M1's DNS-only tunnel runs exactly as it does today.

**Tech stack:** C11 + lwIP 2.2.1 (BSD-3-Clause), NDK 28.2.13676358, CMake 3.22.1, Kotlin 2.4.21, Hilt 2.61, Room 2.8.5, DataStore, Compose BOM 2026.12.00, JUnit 4, AndroidX Test.

**Specs (read these first):**
- [forwarding-engine.md](forwarding-engine.md): engine design and the PD1 decision.
- `data-model.md`, `ui-plan.md`, `test-plan.md`, `draft/FirewallEntities.kt`, `draft/FirewallDomain.kt`: on branch `m2/prep` (`16b375c`).
- [spike/REPORT.md](../../spike/REPORT.md): measured facts, limits and reproduction steps.
- Reference code (not production): `spike/firewall/` on `spike/m2-firewall`.

## Global constraints

Every task includes these:

- Do not change M1 behaviour. With `firewall_enabled = false`, the service must establish exactly M1's tunnel: routes `10.215.173.2/32` and `fd4a:6f3c:91d2::2/128`, MTU 1500, `TunLoop` + `TunnelProcessor`. M1's 35 unit tests and 3 emulator device tests must pass after every task.
- Never drop unrelated packets silently. Every packet the engine cannot carry gets an RST, an ICMP reply or a counter, as the design says.
- Do not use VPN exclusion (`addDisallowedApplication`) to block an app.
- DNS: a blocked app gets `REFUSED`, never NXDOMAIN. UID 1051 (AID_DNS) may only reach the virtual DNS addresses.
- Keep no packet payloads, URLs or browsing content. The flow log holds at most 5,000 rows and 7 days.
- No root, no account, no backend, no ad or analytics SDKs, and no new third-party dependencies except lwIP.
- `minSdk 29`, `targetSdk 36`, `compileSdk 37.1`. Kotlin style follows M1: concrete `@Singleton` classes and no single-implementation interfaces. JNI is the only exception (see Task E1).
- Native code: C11. Use `-Wall -Wextra -Werror` for AdZero's files only, not lwIP. Every allocation has a cap. The host tests run under ASan and UBSan.
- CPU: ≤ 20 ms per MiB forwarded on the Galaxy S20, release build, measured with `spike/bench.sh`.
- Claims: a feature is "done" only when its device test passes on the emulator **and** the S20, or the gap is written down. A successful build proves nothing.
- Pin devices with `ANDROID_SERIAL`: the emulator is `emulator-5554` (AVD `adzero_api35`, Android 15), the phone `RFCN2001MLV` (S20, Android 13).
- Commit messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Branches

- Production work goes on a new branch `m2/main`, created from `main` (`ef0fa74`). `main` is not touched until M2 is accepted.
- Task 0 brings in the docs from `m2/prep` and `docs/m2/forwarding-engine.md` from `spike/m2-firewall`, as copies. Nothing is merged.
- Each task runs on its own branch or worktree, `m2/<task-id>`, and is merged into `m2/main` after review.
- `spike/m2-firewall` stays as a read-only reference.

## Dependency graph and lanes

```
Task 0 ─┬─ Lane E (native engine)   E1 ─ E2 ─┬─ E3 (TCP v6) ──┐
        │                                     ├─ E4 (UDP) ─────┼─ E6 (caps, timers, counters) ─ E7 (fuzz)
        │                                     └─ E5 (reassembly, ICMP) ┘
        │
        ├─ Lane D (data and policy)  D1 (FirewallPolicy) ─┬─ D3 (InstalledApps + FirewallRepository) ─ D4 (FlowLog)
        │                            D2 (Room v2) ────────┘
        │                            D5 (settings keys)
        │
        ├─ Lane K (engine glue, Kotlin + JNI)  needs E2 + D1:  K1 (JNI + decisions) ─┬─ K2 (DNS gate)
        │                                                                             ├─ K3 (network binding)
        │                                                                             └─ K4 (policy push, flow events) needs D3
        │
        ├─ Lane U (UI)  needs D3's signatures:  U1 (module + app list) ─ U2 (detail) ─ U3 (defaults + copy) ─ U4 (UI tests)
        │
        └─ Lane I (integration)  I1 (service mode switch) needs K1–K3, D5
                                 I2 (device state + re-evaluation) needs I1, K4
                                 I3 (package receiver) needs I1, D3
                                 I4 (device test suite) needs I1; it grows with each feature
                                 I5 (lockdown) needs I1
                                 I6 (validation matrix + benchmark) needs everything
```

**Parallel from the start:**
- Lane E (E1–E2 first);
- Lane D (D1, D2 and D5 are independent);
- the probe-app move in I4a.

**Parallel after E2:**
- E3, E4 and E5;
- K1, once D1 exists.

**Lane U** starts as soon as D3's public signatures are merged. It does not need the engine.

**Critical path:** E1, E2, K1, I1, I4, I6. The rest fits around it.

## Integration points (the only places production code meets M1)

| # | Where | Change | Guard |
|---|---|---|---|
| P1 | `settings.gradle.kts` | `include(":firewall", ":feature:firewall", ":testing:probe")` | — |
| P2 | `vpn/src/main/kotlin/app/adzero/vpn/AdZeroVpnService.kt` `runTunnel()` | One branch: if `firewall_enabled`, establish the full tunnel and run `FirewallSession`; otherwise run today's code unchanged | The M1 device tests run in both modes |
| P3 | `engine/.../TunnelProcessor.kt` | **No change.** `FirewallSession` calls `onPacket` and passes the same `write` lambda | — |
| P4 | `core/data` `Database.kt` | Version 1 → 2, additive `AutoMigration` with `SeedDefaultProfile` | Migration test |
| P5 | `core/data` `SettingsRepository` | Keys `firewall_enabled`, `block_unknown_traffic`, `active_profile_id` | Extended `SettingsRepositoryTest` |
| P6 | `vpn/src/main/AndroidManifest.xml` | `ACCESS_NETWORK_STATE`, `CHANGE_NETWORK_STATE`, `QUERY_ALL_PACKAGES` | — |
| P7 | `app` navigation | Routes `firewall`, `firewall/app/{uid}`, `firewall/defaults` | `AppFlowTest` extended |
| P8 | `vpn` `Protection.kt` | `ProtectionStatus` gains `firewall: FirewallStatus?` (null when off) | Home shows nothing new when it is null |

---

## Task 0: branch and specs

**Files:**
- Create: `docs/m2/` (copied from `m2/prep`), `docs/m2/forwarding-engine.md`, `docs/m2/execution-plan.md` (copied from `spike/m2-firewall`)

- [ ] **Step 1:** `git switch -c m2/main main`
- [ ] **Step 2:** `git checkout m2/prep -- docs/m2 && git checkout spike/m2-firewall -- docs/m2/forwarding-engine.md docs/m2/execution-plan.md`
- [ ] **Step 3:** `git commit -m "M2: specs for the per-app firewall"`

**Acceptance:** `git diff main --stat` lists only `docs/m2/*`.

---

## Lane E: native engine (`:firewall`)

### Task E1: module, vendored lwIP and host-test scaffold

**Files:**
- Create: `firewall/build.gradle.kts`, `firewall/src/main/AndroidManifest.xml` (empty manifest)
- Create: `firewall/src/main/cpp/CMakeLists.txt`, `firewall/src/main/cpp/third_party/lwip/` (vendored from tag `STABLE-2_2_1_RELEASE`, commit `77dcd25`, with `COPYING`)
- Create: `firewall/src/main/cpp/third_party/PATCHES.md`, `firewall/src/main/cpp/port/lwipopts.h`, `firewall/src/main/cpp/port/arch/cc.h`
- Create: `firewall/src/main/cpp/adz.h` (the C API below), `firewall/src/main/cpp/test/host_tests.c`, `firewall/src/main/cpp/test/tun_pair.c/.h`
- Modify: `settings.gradle.kts` (P1, `:firewall` only for now)

**Interfaces, produced (`adz.h`; every later C task codes against it):**

```c
#include <stddef.h>
#include <stdint.h>

/* One engine owns one tun fd. Every function except adz_run may be called from any thread. */
struct adz_engine;

struct adz_flow {            /* a new flow waiting for a verdict */
    uint64_t id;
    uint8_t proto;           /* 6 TCP, 17 UDP */
    uint8_t family;          /* 4 or 6 */
    uint8_t src[16], dst[16];/* network order; IPv4 uses the first 4 bytes */
    uint16_t sport, dport;   /* host order */
    int fd;                  /* the upstream socket, created and bound but not yet connected */
};

struct adz_callbacks {
    void *ctx;
    /* Called on the engine thread. Must not block: queue the flow and answer later with adz_verdict. */
    void (*new_flow)(void *ctx, const struct adz_flow *flow);
    /* A packet addressed to a virtual DNS server, to UDP 53 or TCP 53. Called on the engine thread. Must not block. */
    void (*dns)(void *ctx, const uint8_t *packet, size_t len);
    /* A flow that got a verdict has ended. Called on the engine thread. */
    void (*flow_closed)(void *ctx, uint64_t id, uint64_t bytes_in, uint64_t bytes_out);
};

struct adz_config {
    int mtu;                          /* the tun MTU, 1500..65535 */
    uint8_t dns4[4], dns6[16];        /* virtual DNS addresses */
    int max_tcp, max_udp;             /* flow caps; defaults 1024 and 512 */
};

struct adz_engine *adz_create(int tun_fd, const struct adz_config *config, const struct adz_callbacks *cb);
int  adz_run(struct adz_engine *e);    /* blocks until adz_stop; returns 0, or -errno on a fatal tun error */
void adz_stop(struct adz_engine *e);
void adz_destroy(struct adz_engine *e);/* after adz_run has returned */

/* allow: 1 = connect, 0 = refuse (RST, or ICMP admin-prohibited). The uid is kept for adz_abort_uids. */
void adz_verdict(struct adz_engine *e, uint64_t flow_id, int allow, int32_t uid);
void adz_set_network(struct adz_engine *e, uint64_t net_handle);   /* 0 = none; used for new sockets */
void adz_reset_upstream(struct adz_engine *e);                       /* aborts every flow, RST to apps */
void adz_abort_uids(struct adz_engine *e, const int32_t *uids, size_t n);

enum adz_counter {
    ADZ_TUN_READS, ADZ_TUN_WRITES, ADZ_SOCK_READS, ADZ_SOCK_READ_BYTES,
    ADZ_TCP_OPENED, ADZ_UDP_OPENED, ADZ_REFUSED_TCP, ADZ_REFUSED_UDP, ADZ_REFUSED_OTHER,
    ADZ_IGNORED_MULTICAST, ADZ_MALFORMED, ADZ_REASS_OK, ADZ_REASS_FAILED,
    ADZ_CAP_TCP, ADZ_CAP_UDP, ADZ_PENDING_DROPPED, ADZ_UPSTREAM_RESET, ADZ_COUNTERS
};
void adz_counters(struct adz_engine *e, uint64_t out[ADZ_COUNTERS]);
```

**Host test harness:** `tun_pair_open(int fds[2])` returns `socketpair(AF_UNIX, SOCK_DGRAM)`: `fds[0]` acts as the tun, and `fds[1]` is the "app" side that writes and reads raw IP packets. `host_tests.c` is a plain `main()` with `CHECK(cond)` macros: no framework, as ponytail requires. It runs the engine on a pthread.

- [ ] **Step 1:** Vendor lwIP. Copy `src/` and `COPYING` from the tag. Apply the `ip4_input` patch from `spike/fetch-lwip.sh`, plus the same change in `ip6_input` (where `netif == NULL` would discard the packet, set `netif = inp`). Record both patches with their diffs in `PATCHES.md`.
- [ ] **Step 2:** Write `CMakeLists.txt` with two targets.
  - `adzfwd`, a shared library for Android: AdZero sources, the lwIP core plus ipv4 plus ipv6 sources, `-Wall -Wextra -Werror` on AdZero files only.
  - When `ADZ_HOST_TESTS=ON`: `adzfwd_core`, a static library (the same sources minus `jni.c`), and `adzfwd_host_tests`. `ADZ_SANITIZE=ON` adds `-fsanitize=address,undefined -fno-omit-frame-pointer`.
- [ ] **Step 3:** Write `firewall/build.gradle.kts`. Use `id("adzero.library")`, namespace `app.adzero.firewall`, `ndkVersion = "28.2.13676358"`, `externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }`, and `ndk { abiFilters += listOf("arm64-v8a", "x86_64") }`. Depend on `:engine` only.
- [ ] **Step 4:** Write a first host test: create and run an engine on a tun pair, `adz_stop` it, and `adz_run` returns 0 within 100 ms. Run it and watch it fail (no `adz_*` symbols yet).
- [ ] **Step 5:** Write the minimal `engine.c`. `adz_create` allocates and makes a wake pipe. `adz_run` polls the tun and the wake pipe. `adz_stop` writes to the pipe.
- [ ] **Step 6:** Run `cmake -S firewall/src/main/cpp -B /tmp/adz-host -DADZ_HOST_TESTS=ON -DADZ_SANITIZE=ON -DCMAKE_BUILD_TYPE=Debug && cmake --build /tmp/adz-host && /tmp/adz-host/adzfwd_host_tests`. Expected: `1 passed`.
- [ ] **Step 7:** Run `./gradlew :firewall:assembleRelease`. Expected: `libadzfwd.so` for both ABIs.
- [ ] **Step 8:** Commit `"M2 E1: firewall module, vendored lwIP 2.2.1, host-test harness"`.

**Acceptance:** the host test passes under ASan. Both ABIs build. M1 tests are unaffected.

### Task E2: IPv4 TCP through lwIP, with verdicts

The C side of the spike's `fwd.c`, moved behind `adz.h` and the new-flow handshake.

**Files:**
- Create: `firewall/src/main/cpp/engine.c` (loop, command queue, flow table), `tcp.c`/`tcp.h` (lwIP glue), `ip.c`/`ip.h` (classify, build ICMP and RST)
- Test: `firewall/src/main/cpp/test/host_tests.c`

**Behaviour:**
- On a SYN, create a non-blocking socket. Park the SYN and up to 8 packets or 64 KiB per flow; drop beyond that and count `ADZ_PENDING_DROPPED`. Call `new_flow`.
- `adz_verdict(allow = 1)`: connect. When the connect completes, feed the parked SYN to lwIP, which sends the SYN-ACK. A failed connect sends RST|ACK.
- `adz_verdict(allow = 0)`: send RST|ACK with ack = seq + 1, close the fd, count `ADZ_REFUSED_TCP`.
- Commands from other threads (verdict, abort, reset, network) go into a mutex-protected queue. A byte on the wake pipe wakes the loop.
- Data path as in the spike: `tcp_recv` writes to the socket, and `tcp_recved` only for bytes the socket accepted. A readable socket calls `tcp_write` within `tcp_sndbuf`. 1 ms read coalescing after 256 KiB when a read is under 32 KiB. Half-close both ways.
- TCP to a virtual DNS address: port 53 goes to the `dns` callback; any other port gets an RST at once (PD1).

**Host tests (each one is a function in `host_tests.c`):**

```c
/* The harness gives each test: e = engine, app = the app side of the tun pair, server = a loopback listener.
   `decide` is the test's new_flow callback, which records the flow; the test then calls adz_verdict itself. */
static void tcp_allowed_echoes_1_mib_both_ways(void);   /* SYN -> new_flow -> verdict(1) -> SYN-ACK only after server accept; 1 MiB each way, byte-exact */
static void tcp_refused_gets_rst_and_never_connects(void); /* verdict(0) -> RST|ACK ack=seq+1; server.accept() times out at 200 ms */
static void tcp_no_synack_before_upstream_accepts(void);  /* the server delays accept 300 ms; no SYN-ACK arrives before it */
static void tcp_upstream_refused_gives_rst(void);         /* connect to a closed port -> RST to the app */
static void tcp_to_virtual_dns_853_gets_rst(void);        /* PD1 fast-fail; no new_flow call */
static void tcp_to_virtual_dns_53_goes_to_dns_cb(void);
static void every_reply_has_valid_checksums(void);         /* wraps the other tests: IPv4 header + TCP checksum verified on every packet read from the tun */
```

- [ ] **Step 1:** Write the seven tests. Run them and watch them fail.
- [ ] **Step 2:** Implement, porting from the spike's `fwd.c` and `Forwarder.kt` (SYN-ACK after connect, MSS).
- [ ] **Step 3:** Run the host tests under ASan. All pass.
- [ ] **Step 4:** Commit `"M2 E2: IPv4 TCP through lwIP with per-flow verdicts"`.

**Acceptance:** 8/8 host tests pass under ASan and UBSan, with no leaks (`ASAN_OPTIONS=detect_leaks=1`; on macOS use `leaks --atExit` instead).

### Task E3: IPv6 TCP

**Files:** `tcp.c`, `ip.c`, `port/lwipopts.h` (`LWIP_IPV6 1`, `LWIP_IPV6_MLD 0`, `LWIP_IPV6_AUTOCONFIG 0`, `LWIP_ND6_QUEUEING 0`); test: `host_tests.c`

- [ ] **Step 1:** Write failing tests: the four TCP tests from E2 again over `::1`, with IPv6 TCP checksums verified.
- [ ] **Step 2:** Implement. The netif needs a v6 address, and the listener binds `IP_ANY_TYPE`. The `ip6_input` patch is already applied in E1. Neighbour discovery must be off: the tun has no link layer.
- [ ] **Step 3:** Run the host tests. They pass.
- [ ] **Step 4:** Commit `"M2 E3: IPv6 TCP"`.

**Acceptance:** all TCP host tests pass on both families.

### Task E4: UDP table (not lwIP)

**Files:** create `udp.c`/`udp.h`; test: `host_tests.c`

**Behaviour:**
- A new 4-tuple calls `new_flow` with the first datagram parked (up to 8 datagrams or 64 KiB).
- On allow: a connected socket, and the parked datagrams are sent.
- Replies get an IP+UDP header built in place, with a valid checksum.
- On refuse: ICMP admin-prohibited for the first datagram (v4 3/13, v6 1/1), and later datagrams of the same 4-tuple are refused for 30 s without a new `new_flow`.
- Idle timeout 120 s, or 10 s for port 53. At the cap (`max_udp`), ICMP port unreachable and `ADZ_CAP_UDP`.
- UDP to a virtual DNS address, port 53, goes to the `dns` callback. Other ports get ICMP port unreachable.
- Multicast and broadcast destinations are ignored and counted.

**Host tests:**

```c
static void udp_allowed_echo_v4_and_v6(void);            /* 100 B and 8,000 B datagrams, byte-exact, checksums valid */
static void udp_refused_gets_icmp_admin_prohibited(void); /* type/code per family; the ICMP payload quotes the original header */
static void udp_refused_flow_asks_only_once(void);        /* 3 datagrams -> 1 new_flow, 3 ICMP replies */
static void udp_idle_flow_is_closed(void);                /* fake clock; flow_closed called with byte counts */
static void udp_cap_gives_port_unreachable(void);         /* max_udp = 2 */
static void udp_multicast_is_ignored_and_counted(void);
```

- [ ] **Step 1:** Write the tests. They fail.
- [ ] **Step 2:** Implement. The clock is `adz_now_ms()`, which tests can override (`ADZ_TEST_CLOCK`).
- [ ] **Step 3:** Run the host tests. They pass.
- [ ] **Step 4:** Commit `"M2 E4: UDP NAT with per-flow verdicts"`.

### Task E5: fragments and ICMP replies

**Files:** `ip.c`, `port/lwipopts.h` (`IP_REASSEMBLY 1`, `LWIP_IPV6_REASS 1`, `IP_REASS_MAX_PBUFS 64`, `IP_REASS_MAXAGE 5`); test: `host_tests.c`

**Behaviour:**
- Every packet with MF set or a non-zero offset (v4), or a Fragment header (v6), goes through `ip4_reass` / `ip6_reass` before classification. A complete datagram is then handled as a whole.
- On reassembly timeout, the first fragment is answered with ICMP time exceeded, code 1 (both families), and `ADZ_REASS_FAILED` is counted.
- Replies larger than the tun MTU: TCP replies cannot be (the MSS follows the MTU). UDP replies are fragmented with `ip4_frag` / `ip6_frag`, so a 1500-MTU tun still gets an 8,000-byte echo.
- Other protocols get ICMP admin-prohibited, and ICMP echo too: ICMP cannot be attributed to an app. ICMP errors are never answered.

**Host tests:**

```c
static void udp_8000_in_fragments_in_order_v4(void);
static void udp_8000_in_fragments_reversed_v6(void);
static void lost_fragment_times_out_with_icmp_time_exceeded(void); /* fake clock to 6 s */
static void reply_larger_than_mtu_is_fragmented(void);            /* mtu 1500, 8,000 B echo: the app side reassembles it and it is byte-exact */
static void icmp_echo_gets_admin_prohibited(void);
static void icmp_error_is_never_answered(void);
```

- [ ] **Step 1:** Write the tests. They fail.
- [ ] **Step 2:** Implement.
- [ ] **Step 3:** Run the host tests under ASan. They pass.
- [ ] **Step 4:** Commit `"M2 E5: reassembly, fragmentation of large replies, ICMP replies"`.

### Task E6: caps, timers, network and abort commands, counters

**Files:** `engine.c`, `tcp.c`, `udp.c`; test: `host_tests.c`

**Behaviour:**
- `adz_set_network`: new sockets call `android_setsocknetwork` (`<android/multinetwork.h>`, under `#ifdef __ANDROID__`). On the host it is recorded only, and the test reads it back.
- `adz_reset_upstream`: every flow is aborted. TCP gets RST to the app, UDP is closed silently (the app sees a timeout, as on a real network change). Count `ADZ_UPSTREAM_RESET`.
- `adz_abort_uids`: only flows with those UIDs are aborted.
- TCP cap: an RST at the SYN, and `ADZ_CAP_TCP`.
- TCP idle timeout: 10 minutes with no data either way.
- No periodic wakeups while every flow is idle. `poll()` sleeps until the nearest deadline: the lwIP timers when TCP exists, the UDP idle times, or the coalescing pause.

**Host tests:**

```c
static void reset_upstream_rsts_every_tcp_flow(void);
static void abort_uids_touches_only_those_uids(void);
static void tcp_cap_rsts_new_syn(void);
static void idle_engine_sleeps(void);   /* no flows: adz_run makes no syscalls for 2 s (counts loop iterations through a test hook) */
static void counters_match_traffic(void);
```

- [ ] **Step 1:** Write the tests. They fail.
- [ ] **Step 2:** Implement.
- [ ] **Step 3:** Run the host tests. They pass.
- [ ] **Step 4:** Commit `"M2 E6: caps, deadlines, network, reset and abort commands"`.

### Task E7: mutation fuzzing under ASan

This Mac's clang has no libFuzzer runtime, so the driver is a small mutation loop. If Homebrew LLVM is installed later, a `LLVMFuzzerTestOneInput` entry can reuse it.

**Files:** create `firewall/src/main/cpp/test/fuzz_packets.c`, with seeds built in code: SYN, data, UDP, the fragment series and ICMP, for both families.

- [ ] **Step 1:** Write the driver. For each of N iterations, it mutates a seed (bit flips, truncation, length fields set to 0, 0xFFFF and len ± 1, and random fragment offsets) and writes it to the app side. It answers every `new_flow` with a random verdict. After every 1,000 packets, it checks the engine is still alive with a TCP echo.
- [ ] **Step 2:** Run `/tmp/adz-host/adzfwd_fuzz 2000000 <seed>` under ASan and UBSan. Expected: no reports, and it finishes within 60 s (cut N if it is slower).
- [ ] **Step 3:** Fix every finding. Each fix gets a regression test in `host_tests.c`.
- [ ] **Step 4:** Commit `"M2 E7: packet fuzzing under ASan"`.

**Acceptance for lane E:** every host test plus 2,000,000 fuzz packets run clean under ASan and UBSan, three seeds in a row.

---

## Lane D: data and policy (follows `data-model.md` exactly)

### Task D1: `FirewallPolicy` in `:engine`

**Files:**
- Create: `engine/src/main/kotlin/app/adzero/engine/Firewall.kt`, from `draft/FirewallDomain.kt` (`NetworkKind`, `Mask`, `DeviceState`, `FlowVerdict`, `FirewallPolicy`)
- Test: `engine/src/test/kotlin/app/adzero/engine/FirewallPolicyTest.kt`, the cases in `test-plan.md` §1 "Policy evaluation"

**Interfaces, produced:**

```kotlin
class FirewallPolicy(/* as in the draft */) {
    fun decide(uid: Int, state: DeviceState): FlowVerdict
    /** UIDs that `decide` blocks in [state]; used to abort open flows when the state or the policy changes. */
    fun blockedUids(state: DeviceState, among: IntArray): IntArray
}
const val AID_DNS = 1051
```

**Extra rule beyond the draft (PD1):** `decide(AID_DNS, …)` is never consulted for flows. The DNS-address check lives in `K1`'s decision code, where the destination is known. Add a test that `decide` treats 1051 like any other system UID: never blocked.

- [ ] **Step 1:** Write `FirewallPolicyTest` with every case from `test-plan.md`, plus `blockedUids`. Run `./gradlew :engine:test`. Expected: FAIL (unresolved).
- [ ] **Step 2:** Copy the draft and add `blockedUids`.
- [ ] **Step 3:** Run `./gradlew :engine:test`. It passes, and M1's 31 engine tests still pass.
- [ ] **Step 4:** Commit `"M2 D1: firewall policy snapshot"`.

### Task D2: Room version 2

**Files:**
- Modify: `core/data/.../Database.kt` (P4)
- Create: `core/data/.../Firewall.kt` (entities and DAOs from `draft/FirewallEntities.kt`), `core/data/schemas/.../2.json` (generated)
- Modify: `core/data/build.gradle.kts`: `room-testing`, and the schemas as androidTest assets
- Test: `core/data/src/androidTest/.../MigrationTest.kt`, `FirewallDaoTest.kt` (`test-plan.md` §1 "Room migration and DAOs")

- [ ] **Step 1:** Write `MigrationTest`. Version 1 with M1 rows migrates to 2. Rules, lists and events survive. Profile 1 exists, and `event.uid` is null. Write `FirewallDaoTest` too. Run them on the emulator; they fail.
- [ ] **Step 2:** Add the entities, DAOs, `AutoMigration(1, 2, SeedDefaultProfile::class)`, and the seed in `DefaultBlocklist.onCreate`.
- [ ] **Step 3:** `ANDROID_SERIAL=emulator-5554 ./gradlew :core:data:connectedDebugAndroidTest`. It passes.
- [ ] **Step 4:** Commit `"M2 D2: Room v2: profiles, app rules, flow log"`, with `2.json`.

### Task D3: `InstalledApps` and `FirewallRepository`

**Files:** create `core/data/.../InstalledApps.kt`, `FirewallRepository.kt`; test: `core/data/src/test/.../FirewallRepositoryTest.kt` (`test-plan.md` §1 "Snapshot compilation")

**Interfaces, produced (UI and integration use these):**

```kotlin
@Singleton class InstalledApps @Inject constructor(@ApplicationContext context: Context) {
    val packages: StateFlow<List<InstalledPackage>>     // refreshed by refresh()
    fun refresh()
}
@Singleton class FirewallRepository @Inject constructor(db: AdZeroDatabase, apps: InstalledApps, settings: SettingsRepository) {
    val policy: Flow<FirewallPolicy>                    // recompiled on any rule, profile, setting or package change
    val groups: Flow<List<AppGroup>>                    // for the UI, sorted by label
    suspend fun setRule(uid: Int, mask: Int)            // writes every package of the group
    suspend fun removeUninstalled(packageName: String)
}
```

- [ ] **Step 1:** Write the tests: shared UID union, uninstalled rows kept, the unknown-UID setting, and profile fallback. The DB is in-memory and `InstalledApps` is fed through its `StateFlow`. They fail.
- [ ] **Step 2:** Implement.
- [ ] **Step 3:** `./gradlew :core:data:test`. It passes.
- [ ] **Step 4:** Commit `"M2 D3: installed apps and the compiled firewall policy"`.

### Task D4: `FlowLog`

**Files:** create `core/data/.../FlowLog.kt`; test: `FlowLogTest.kt`

**Interface:** `fun record(event: FlowEvent)` (non-blocking, queued like `EventLog`), and `suspend fun writeQueued()` with pruning to 5,000 rows and 7 days.

- [ ] **Steps:** test the bounds and the pruning, then implement, run the tests, and commit `"M2 D4: bounded flow log"`.

### Task D5: settings keys

**Files:** `core/data/.../SettingsRepository.kt` (P5); test: `SettingsRepositoryTest.kt`

- [ ] **Steps:** test the defaults (`false`, `false`, `1`) and round-trips, then implement, run the tests, and commit `"M2 D5: firewall settings"`.

---

## Lane K: engine glue (`:firewall` Kotlin side)

### Task K1: JNI bridge and the decision thread

**Files:**
- Create: `firewall/src/main/cpp/jni.c`
- Create: `firewall/src/main/kotlin/app/adzero/firewall/NativeEngine.kt`, `Decisions.kt`
- Test: `firewall/src/test/kotlin/app/adzero/firewall/DecisionsTest.kt` (JVM), `firewall/src/androidTest/.../NativeEngineTest.kt` (emulator, loopback)

**Interfaces, produced:**

```kotlin
/** The C engine. Only this file knows about JNI. */
internal class NativeEngine(tunFd: Int, mtu: Int, private val listener: Listener) : AutoCloseable {
    interface Listener {   // called on the engine thread; implementations must not block
        fun onNewFlow(id: Long, proto: Int, src: InetSocketAddress, dst: InetSocketAddress, fd: Int)
        fun onDns(packet: ByteArray)
        fun onFlowClosed(id: Long, bytesIn: Long, bytesOut: Long)
    }
    fun run(): Int                       // blocks; call on a dedicated thread
    fun verdict(id: Long, allow: Boolean, uid: Int)
    fun setNetwork(handle: Long)
    fun resetUpstream()
    fun abortUids(uids: IntArray)
    fun counters(): LongArray            // indexed like enum adz_counter
    override fun close()                 // adz_stop, join, adz_destroy
}

/** One thread. Owner lookup, policy and protect for each new flow. */
class Decisions(
    private val ownerUid: (proto: Int, src: InetSocketAddress, dst: InetSocketAddress) -> Int,
    private val protect: (fd: Int) -> Boolean,
    private val policy: () -> FirewallPolicy,
    private val state: () -> DeviceState,
    private val dnsServers: Set<InetAddress>,
    private val blockUnknown: () -> Boolean,
    private val verdict: (id: Long, allow: Boolean, uid: Int) -> Unit,
) : AutoCloseable {
    fun submit(id: Long, proto: Int, src: InetSocketAddress, dst: InetSocketAddress, fd: Int)
}
```

**Decision rule (exact order):**
1. Look up the UID; an exception means -1.
2. If `uid == AID_DNS`, allow only when `dst.address in dnsServers`.
3. If `uid == -1`, block if `blockUnknown()`.
4. Otherwise apply `policy().decide(uid, state()).blocked`.
5. If allowed and `protect(fd)` fails, refuse.

**`DecisionsTest` (JVM, fakes for the lambdas):** allowed and protected; blocked by policy; resolver to a real server refused; resolver to a virtual DNS allowed; unknown with each setting; protect failure refused; 1,000 submits answered in order from one thread; no submit blocks for more than 1 ms while `ownerUid` sleeps 20 ms.

- [ ] **Step 1:** Write `DecisionsTest`. It fails.
- [ ] **Step 2:** Implement `Decisions`: a `LinkedBlockingQueue` and one daemon thread.
- [ ] **Step 3:** `./gradlew :firewall:test`. It passes.
- [ ] **Step 4:** Write `jni.c` and `NativeEngine`. `JNI_OnLoad` caches the method IDs. The engine thread is attached once. Callbacks pass a `byte[]` for DNS, and addresses as `byte[]` plus port.
- [ ] **Step 5:** Write `NativeEngineTest` (instrumented, no VPN). Use a socketpair from `Os.socketpair(AF_UNIX, SOCK_DGRAM)` as the tun, and a loopback `ServerSocket`: SYN, verdict allow, and a 1 MiB echo through the real `.so`. Run it on the emulator. It passes.
- [ ] **Step 6:** Commit `"M2 K1: JNI bridge and per-flow decisions"`.

### Task K2: DNS gate

**Files:** create `firewall/src/main/kotlin/app/adzero/firewall/DnsGate.kt`; test: `DnsGateTest.kt` (JVM; reuse the spike's `ForwarderTest` DNS cases)

**Interface:**

```kotlin
/** In front of M1's TunnelProcessor: per-app DNS refusal and AAAA suppression. One thread, so lookups never block the engine. */
class DnsGate(
    private val processor: TunnelProcessor,
    private val ownerUid: (proto: Int, src: InetSocketAddress, dst: InetSocketAddress) -> Int,
    private val blocked: (uid: Int) -> Boolean,
    private val ipv6Upstream: () -> Boolean,
    private val write: (ByteArray) -> Unit,
) : AutoCloseable {
    fun submit(packet: ByteArray)
}
```

**Rules, from the spike:**
- The UID is looked up for UDP queries and TCP SYNs only.
- A blocked UDP query gets `REFUSED`, and a blocked TCP SYN gets an RST.
- A UDP AAAA query while `!ipv6Upstream()` gets NOERROR with no answers.
- Everything else goes to `processor.onPacket`.

- [ ] **Steps:** write the failing tests (REFUSED keeps the ID, the RST, AAAA suppressed and passed, A still filtered by M1's `Filter`), implement, run `./gradlew :firewall:test`, and commit `"M2 K2: DNS gate in front of M1's processor"`.

### Task K3: network binding and IPv6 detection

**Files:** create `firewall/src/main/kotlin/app/adzero/firewall/UnderlyingNetwork.kt`; test: `UnderlyingNetworkTest.kt` (JVM, with fake `LinkProperties` values through a small data class)

**Interface:**

```kotlin
/** Follows the best non-VPN network. Reports it to the engine and the VPN, and resets flows when it is lost. */
class UnderlyingNetwork(
    connectivity: ConnectivityManager,
    private val onChange: (handle: Long, ipv6: Boolean, kind: NetworkKind, roaming: Boolean) -> Unit,
    private val onLost: () -> Unit,
) : AutoCloseable
internal fun hasIpv6(defaultRoutes: List<InetAddress>, addresses: List<InetAddress>): Boolean
```

Behaviour as in the spike's `SpikeVpnService`: `requestNetwork(INTERNET, NOT_VPN)`. `onChange` feeds `adz_set_network(network.networkHandle)`, `setUnderlyingNetworks`, `DnsGate`'s IPv6 flag and `DeviceState`. `onLost` resets upstream.

- [ ] **Steps:** test `hasIpv6` (link-local only gives false; a v6 default route plus a global address gives true) and the kind mapping, implement, run the tests, and commit `"M2 K3: underlying network tracking"`.

### Task K4: policy push and flow events

**Files:** create `firewall/src/main/kotlin/app/adzero/firewall/FirewallSession.kt`; test: `FirewallSessionTest.kt` (JVM, `NativeEngine` replaced by a lambda table)

**Interface (what I1 calls):**

```kotlin
/** Everything the firewall runs while the full tunnel is up. Built by the VPN service, closed when the tunnel closes. */
class FirewallSession(
    tun: ParcelFileDescriptor,
    processor: TunnelProcessor,
    vpn: VpnService,
    connectivity: ConnectivityManager,
    policy: StateFlow<FirewallPolicy>,
    blockUnknown: StateFlow<Boolean>,
    flowLog: FlowLog,
    scope: CoroutineScope,
) : AutoCloseable {
    val status: StateFlow<FirewallStatus>     // counters every 2 s while someone collects it
    suspend fun run()                          // until cancelled, or a fatal tun error
}
data class FirewallStatus(val allowed: Long, val refused: Long, val unknownUid: Long, val openFlows: Int)
```

On every policy or device-state change, `FirewallSession` calls `engine.abortUids(policy.blockedUids(state, openUids))`. Here `openUids` comes from a `uid → open count` map kept from verdicts and `onFlowClosed`. Each verdict and each close becomes a `FlowEvent` (no payload) for `FlowLog`.

- [ ] **Steps:** write failing tests (a newly blocked UID is aborted, the others are not; a state change from Wi-Fi to mobile aborts mobile-blocked UIDs; flow events carry the UID, decision and byte counts), implement, run the tests, and commit `"M2 K4: firewall session, policy re-evaluation, flow events"`.

---

## Lane U: UI (`:feature:firewall`, follows `ui-plan.md`)

Lane U depends only on D3's signatures and `FirewallStatus`. It uses M1's `core/design` components, as `ui-plan.md` § "Components: reuse and new" lists.

| Task | Files | Tests | Commit |
|---|---|---|---|
| U1: module + app list (`firewall`) | `feature/firewall/build.gradle.kts` (`adzero.compose`), `FirewallScreen.kt`, `AppRow.kt`, strings; `app` `FirewallViewModel` + route (P7) | Compose UI test: the list loads, search, filter, and the row toggle writes `setRule` (fake repository fed through the real class with an in-memory DB, as M1 tests do) | `"M2 U1: firewall app list"` |
| U2: detail (`firewall/app/{uid}`) | `AppDetailScreen.kt` | per-network toggles; the shared-UID notice; "Rules differ inside this group" | `"M2 U2: app detail"` |
| U3: defaults, limitation copy, lockdown guidance | `DefaultsScreen.kt`, `AboutFirewallSheet.kt` | the copy matches `ui-plan.md`; the Private DNS line uses `home_private_dns` facts | `"M2 U3: defaults and honest limits"` |
| U4: accessibility + `AppFlowTest` extension | — | TalkBack merge semantics, 200 % font, both themes; `AppFlowTest`: enable the firewall, block probe A, A is refused | `"M2 U4: UI tests"` |

Each task follows the TDD steps used above: a failing test, the implementation, the passing run, the commit. The Compose tests run with `ANDROID_SERIAL=emulator-5554 ./gradlew :feature:firewall:connectedDebugAndroidTest`.

---

## Lane I: integration

### Task I1: service mode switch (P2, P6, P8)

**Files:** modify `vpn/src/main/kotlin/app/adzero/vpn/AdZeroVpnService.kt`, `vpn/build.gradle.kts` (`implementation(project(":firewall"))`), `vpn/src/main/AndroidManifest.xml`, `Protection.kt`

**Change:** inside `runTunnel()`, after `TunnelProcessor` is built:

```kotlin
if (firewallEnabled) {
    // Full tunnel. DNS still goes to the same processor, so M1's filtering is identical.
    FirewallSession(tun, processor, this@AdZeroVpnService, connectivity, policy, blockUnknown, flowLog, this).run()
} else {
    pumpPackets(tun, processor)   // M1, unchanged
}
```

`establish()` gains a `full: Boolean` parameter. When it is true: MTU 65535, routes `0.0.0.0/0` and `::/0`, and the same addresses and DNS servers. A change of `firewall_enabled` restarts the tunnel through the existing recovery loop: `session` is cancelled and rebuilt. The policy and settings are loaded **before** `establish()`.

- [ ] **Step 1:** Extend M1's `ProtectionTest`/device tests: with the firewall off, the routes and behaviour are unchanged (the M1 suite as it is); with it on, the M1 DNS tests pass again through the full tunnel. Run them; the "on" variants fail.
- [ ] **Step 2:** Implement.
- [ ] **Step 3:** Run every M1 test plus the new variants on the emulator. They pass.
- [ ] **Step 4:** Commit `"M2 I1: firewall mode in the VPN service"`.

### Task I2: device state and re-evaluation

**Files:** create `vpn/.../DeviceStateSource.kt`: screen through `ACTION_SCREEN_ON`/`OFF` registered at runtime; network kind and roaming from `UnderlyingNetwork`. Wire it into `FirewallSession`.

- [ ] **Steps:** a device test: block probe A on Wi-Fi only, and A is refused on Wi-Fi. A "block when screen off" rule, then `input keyevent KEYCODE_SLEEP`, and A's open socket is reset within 2 s. Implement, run, and commit `"M2 I2: device state drives the policy"`.

### Task I3: package receiver

**Files:** `vpn/.../PackageChanges.kt`: runtime receiver for `ACTION_PACKAGE_ADDED`/`REMOVED`/`REPLACED`, which calls `InstalledApps.refresh()`.

- [ ] **Steps:** a device test: install probe A while the firewall runs and it follows the default; block A, uninstall it, reinstall it, and it is still blocked. Implement, run, and commit `"M2 I3: package changes rebuild the policy"`.

### Task I4: device test suite

- **I4a (can start on day 1):** move `spike/probe` to `testing/probe`, with the same flavours `a`/`b` and the same ops, and `spike/hostservers.py` to `testing/hostservers.py`. Commit `"M2 I4a: probe apps for device tests"`.
- **I4b:** `vpn/src/androidTest/.../FirewallTest.kt`. Port the spike's 7 tests to the production service, then add the `test-plan.md` §3 matrix:
  - Private DNS, all three modes (PD1 table);
  - forced fragments (`mtu` test override 1500, 8,000-byte UDP v4);
  - IPv6 on the emulator;
  - lifecycle rows (revoke, restart, process death, update);
  - attribution accuracy, logged as the report table.

  Each feature task above adds its rows when it lands.

### Task I5: lockdown

- [ ] **Steps:** remove `SUPPORTS_ALWAYS_ON=false` from the manifest. Run a manual-plus-scripted test on the S20: lockdown on, kill AdZero, and nothing connects; restart, and the policy holds. Add the `ui-plan.md` lockdown guidance. Commit `"M2 I5: always-on and lockdown support"`.

### Task I6: validation matrix and benchmark

| Check | Emulator (Android 15) | S20 (Android 13) |
|---|---|---|
| Full `FirewallTest` matrix | 3 consecutive green runs | 3 consecutive green runs; switch rows need mobile data, otherwise recorded as not run |
| M1 suites | green | green |
| `spike/bench.sh`, ported to production (`--es engine` removed) | — | ≤ 20 ms/MiB at MTU 65535, 3 runs; MTU 1500 recorded |
| Idle CPU, 20 s with flows open | recorded | ≤ 0.5 % of a core |
| PSS after bulk transfer | recorded | ≤ 45 MB |
| Attribution | 100 % of controlled flows | 100 % of controlled flows; unknown-UID rate recorded |

The results go into `docs/m2/validation.md`, with every gap named. Commit `"M2 I6: validation results"`.

---

## Acceptance criteria for M2 as a whole

1. With the firewall off, the app behaves exactly as M1. Every M1 test passes, and the tunnel routes only the virtual DNS addresses.
2. With it on, a blocked app has no TCP or UDP connectivity on any network or family, and another app stays online. Proven by device tests on both devices.
3. DNS: filtering results are identical to M1 for allowed apps. Blocked apps get `REFUSED`. Private DNS in hostname mode never bypasses the filter.
4. Fragments: an 8,000-byte UDP datagram through a 1500-MTU tunnel round-trips, and a lost fragment is answered with ICMP.
5. Network switches: the policy holds and apps recover within 20 s, on the emulator and, with mobile data, on the S20.
6. Revocation and stop: every socket is closed and the state is `OFF_REVOKED`. Fail-open is documented and lockdown is offered.
7. Performance meets the I6 budget on the S20.
8. The native code passes the host tests and 3 fuzz seeds under ASan and UBSan.
9. Every limitation is in the UI copy and in `validation.md`: unknown UIDs, other Android users, app-level DoH, ICMP refused, and the untested OEMs and versions.

## Decisions (confirmed by the product owner on Dec 22)

- **`QUERY_ALL_PACKAGES`** is approved for the sideloaded APK. Document why in the manifest and the README. Keep the `<queries>` launcher fallback working, so a later Play build can drop the permission and show "Unknown app (UID …)" instead (`data-model.md`, package visibility).
- **Profiles UI is deferred to M3.** M2 ships the single default profile (`ui-plan.md` P1).
- **Changing firewall mode rebuilds the tunnel and resets open connections (T1).** The UI must say so before the switch takes effect, for example: "Turning the firewall on or off restarts protection. Open connections will reconnect."
- **The probe apps and host servers move to `testing/`** (done in Task 0). `spike/` stays on its own branch for reference.
