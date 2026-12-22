# Spike S-F: filter compilation

Branch `spike/m5-filter`, based on `m5/main` (`ac7736c`). The spike code is throwaway and is committed only so the runs can be reproduced. Run on 2026-12-23 on the emulator `emulator-5554` (API 35) and on the Galaxy S20 `RFCN2001MLV` (Android 13, Wi-Fi, IPv4).

## Summary

| # | Question | Criterion | Result |
|---|---|---|---|
| 1 | One filter collector in the service (LP-2) | `FirewallTest.turningTheFirewallOffBringsBackM1` 5/5 on the emulator, 3/3 on the S20; the whole `FirewallTest` class passes on the emulator | **GO.** 5/5 on the emulator, 3/3 on the S20, class 2 of 2 runs (10 tests each, 0 failed, 0 skipped) |
| 1a | Why did M3's `shareIn` fail? | Root cause found | **Found on the emulator: a race in the test, not a hang in the service.** The S20 failure recorded in M3 was not reproduced (see below) |
| 2 | Background recompile while the tunnel runs | Blocked median during the compile ≤ M4 + 1 ms (≈ 9 ms on the S20); PSS within 1 MB of the pre-compile value 6 min later | **Latency: GO.** S20: 6 ms during the compile (default list and 1M list). **PSS: formally met, but not proven**: the pre-compile value was not stable (see "PSS") |
| 3 | Per-category cache keeps one compile per changed category | Unit prototype | **GO.** 1/1 test passes |
| 4 | Tunnel start time with and without the change | No regression | **No regression.** S20 median 1895 ms (change) vs 1915 ms (M4). Emulator 964 ms vs 1165 ms |

## 1. One collector, and the M3 `shareIn` failure

### Method

Builds (debug, on top of `m5/main`; every build logs `runTunnel start`, `engine ready +N ms` and `established +N ms`, measured with `SystemClock.elapsedRealtime()` from the start of `runTunnel`):

- **v0**: M4 code, unchanged. It compiles twice per tunnel start (`first()` and `collect`).
- **v1**: M3's `shareIn` (`ee17425`, reverted in `bfc19f4`), applied again.
- **v1t**: v1 with a one-line test change (below).
- **v2**: the one-collector change:

```kotlin
private suspend fun runTunnel(): Boolean = coroutineScope {
    // One collection of the filter per tunnel: its first value builds the engine, later ones replace it.
    val filterUpdates = filters.filter.conflate().produceIn(this)
    try { runTunnel(filterUpdates) } finally { filterUpdates.cancel() }
}
// inside: DnsEngine(..., filterUpdates.receive(), ...) and launch { for (f in filterUpdates) engine.filter = f }
```

Each test run used `am instrument -w -r -e class app.adzero.FirewallTest#turningTheFirewallOffBringsBackM1` with a fresh logcat. S20 runs used `-e host4 192.168.1.4 -e host6 none`.

### Results

| Build | Device | Target test | Compiles per tunnel start | Start to `established` (ms) |
|---|---|---|---|---|
| v0 (M4) | emulator | 5/5 pass | 2 (32 compiles for 16 starts) | median 1165, min 1055, max 1310 (n=16) |
| v1 (`shareIn`) | emulator | **0/5** (all fail at `FirewallTest.kt:204`) | 1 per test run | 1st start 1157 to 1399; restarts **17 to 73** |
| v1t (`shareIn`, test fixed) | emulator | 5/5 pass | 1 per test run | restarts 14 to 85 |
| v2 (one collector) | emulator | 5/5 pass | 1 (16 for 16) | median 964, min 805, max 1066 (n=16) |
| v2, whole `FirewallTest` | emulator | 2 runs × 10 tests, 0 fail, 0 skip | 26 compiles for 26 starts (28 `runTunnel` calls, 2 cancelled before `establish()`) | median 925 (n=26) |
| v0 (M4) | S20 | 3/3 pass | 2 | median 1915, min 1836, max 2205 (n=9) |
| v2 (one collector) | S20 | **3/3 pass** | 1 | median 1895, min 1830, max 2160 (n=9) |
| v1 (`shareIn`) | S20 | 5/5 pass | 1 per test run | restarts 141 to 265 |

Compile time of the default list (91,974 domains): about 0.75 s on the emulator and 1.6 to 1.8 s on the S20. M3 recorded about 3 s on the S20 "under load".

### Root cause of the M3 failure

**Evidence (emulator, v1):** every failure is

```
AssertionError: condition not met within 20 s; ProtectionStatus(state=ON, checked=4, blocked=0, ..., firewall=null, ...)
    at app.adzero.FirewallTest.turningTheFirewallOffBringsBackM1(FirewallTest.kt:204)
```

Line 204 is `eventually { app.protectionStatus.value.state == ProtectionState.STARTING }`. The log for the same run shows that the service did not hang: the DNS-only tunnel was established 18 ms after `runTunnel start` (`engine ready +3 ms`, `established +19 ms full=false`). With `shareIn`, the restart takes its filter from the replay cache instead of compiling it. `STARTING` then lasts about 20 ms. The test polls `protectionStatus.value` every 300 ms, so it never sees `STARTING`, and it waits 20 s for a state that has already passed. The status in the message (`ON`, `firewall=null`) is the new DNS-only tunnel, running.

**Proof:** v1t replaces line 204 with a wait for the new tunnel itself. The DNS-only tunnel has MTU 1500; the firewall tunnel has 65,535:

```kotlin
eventually {
    app.protectionStatus.value.state == ProtectionState.ON && app.protectionStatus.value.firewall == null &&
        shell("dumpsys connectivity").lines().any { "InterfaceName: tun0" in it && "MTU: 1500" in it }
}
```

With that change alone, the same `shareIn` build passes 5/5. With M4 code and with v2, the restart still compiles once before `establish()`, so `STARTING` lasts about 1 s (emulator) to 1.9 s (S20) and the poll sees it.

**The S20 failure recorded in M3: not reproduced, and probably different.** The M3 S20 messages (session log, 2026-12-22 17:03 and 17:15) were `state=ON ... firewall=FirewallStatus(allowed=0, refused=0, unknownUid=0, openFlows=0)`. That status is a running firewall tunnel, not a service stuck before `establish()`. At least one of them came from `@Before` (`turnOn`, `FirewallTest.kt:237`, waiting for probe B to get online), not from line 204. Today the `shareIn` build passed 5/5 on the S20: an S20 restart takes 141 to 265 ms, which a 300 ms poll usually catches. So:

- **Known:** on the emulator, the M3 change fails only through the test's poll race. No run today showed a service that hung before `establish()`. Every `runTunnel` reached `established`, except 2 that were cancelled on purpose by a test.
- **Unknown:** what failed on the S20 in M3. The recorded symptom (probe B not online within 20 s, with the firewall tunnel up) matches the S20 flakiness that M4 already reports (the low-memory killer killing probe apps, `docs/m4/validation.md`). The race at line 204 could also explain the other M3 failures, but that cannot be shown from the logs that were kept.
- **Assumption:** the race does not affect users. It is a test that polls a short-lived state.

## 2. Recompile while the tunnel runs

### Method

- A spike receiver (`SpikeReceiver`, exported, spike build only) sets a new `updatedAt` on list 1 (same content). `blocklists` then re-emits, and M4's `mapLatest` recompiles **every** category. This is the worst case; LP-1 makes it one category.
- For the large list, the receiver writes 1,000,000 synthetic domains (`<word><i>.s<i % 9973>.big.test`, 24.5 MB) to app storage and adds them as an ADS list through the normal `add` path. On the emulator the same file was copied in with `run-as` instead.
- Protection on, firewall off (DNS-only), launcher in front, then 6 min to settle. Then 100 blocked lookups idle, and 100 more while the compiles ran back to back (`touch` repeated N times with a gap of about one compile time). Lookups are probe B resolving unique `b<rand>-<i>.doubleclick.net` names, timed by the probe, broadcast included (the same method as `testing/dns-latency.sh`). Every lookup in the "during" window fell inside the compile chain (checked against the `compile start` and `Compiled ... in N ms` log lines).
- PSS: `dumpsys meminfo app.adzero` TOTAL PSS, as in `testing/bench.sh`. Taken before, right after the probes, and 30 s, 3 min and 6 min later.
- S20: release build (R8), signed with the debug key, as in M4. The S20 was locked with a PIN, so protection was started by the spike receiver (`VpnService.prepare` + `Protection.start()`; Android allowed the background start under `OP_ACTIVATE_VPN`), not through the UI. Emulator: **debug** build, so its PSS is not comparable with M4's release numbers.

### Blocked-lookup latency (ms)

| Device, list | Idle median / p95 / p99 | During compile median / p95 / p99 | Compile time | Window |
|---|---|---|---|---|
| S20, default (92k) | 7 / 12 / 16 | **6 / 10 / 13** | 1592 to 1746 ms, 24 compiles | 13 s, n=100 |
| S20, default + 1M ADS | 7 / 13 / 16 | **6 / 9 / 10** | ADS 20,640 ms, GENERAL 1712 to 1787 ms | 12 s, n=100 (inside one compile) |
| Emulator, default | 4 / 4 / 5 | 4 / 7 / 12 | 706 to 864 ms, 30 compiles | 3 s, n=100 |
| Emulator, default + 1M ADS | 4 / 4 / 5 | 4 / 6 / 8 | ADS 7886 to 8817 ms, GENERAL 652 to 755 ms | 2 s, n=100 |

Criterion: S20 blocked median during a compile ≤ 9 ms (M4 ≈ 8 ms + 1 ms). **Met: 6 ms for both lists.** The idle and "during" medians are within 1 ms of each other, which is the noise of this method. The emulator's tail rises (p99 5 to 12 ms with back-to-back default compiles). Upstream lookups were not measured during a compile (not part of the criterion).

### PSS (KB)

| Device, list | Before | After probes | +30 s | +3 min | +6 min |
|---|---|---|---|---|---|
| S20 release, default | **438,652** | 210,937 | 200,726 | 171,638 | 81,790 |
| S20 release, + 1M ADS | 269,229 | 320,800 | 338,593 | 245,478 | 47,104 |
| Emulator debug, default | 111,462 | 147,451 | 152,470 | 113,847 | 109,219 |
| Emulator debug, + 1M ADS | 211,696 | 217,336 | 229,044 | 215,164 | 157,644 |

**Criterion formally met everywhere (each +6 min value is at or below "before"), but not proven.** On the S20 the "before" value was not a stable baseline:

- A breakdown at about 02:04 (S20, default list, after the compiles): Native Heap PSS 67.9 MB, Dalvik Heap 4.6 MB, TOTAL 81.7 MB. **Native heap size 434 MB, of which 6.8 MB allocated and 423 MB free.** At 02:17 (1M list): Native Heap PSS 18.7 MB with SwapPss 6.4 MB, size still 434 MB, 6.8 MB allocated.
- So in this process something allocated about 430 MB of native memory once, before the first "before" sample, and freed it. The allocator kept the pages. PSS then falls as the kernel reclaims or swaps them, not because the compile's garbage is collected. The compile itself is Java (`DomainSet.of` builds a `LongArray`). The cause of the native peak was not investigated here. **It is a lead for S-M:** a 6-minute-old release process was at 438 MB PSS, far above the 60 MB ceiling. In this spike the process was started by a broadcast and never showed UI, so it may not match M4's 59.7 MB measurement.
- The emulator debug default run is the cleanest: 111.5 MB before, 109.2 MB after 6 min (−2.2 MB). This is not a release number.

The live sets are small next to this. The default list is 0.74 MB; the 1M list is 8 MB as a `LongArray`, about 24 MB more at peak while it is built (doubling buffer plus final copy).

## 3. Per-category cache (prototype)

`core/data/src/test/kotlin/app/adzero/data/CategoryCacheSpikeTest.kt` (JVM, `./gradlew :core:data:testDebugUnitTest --tests '*CategoryCacheSpikeTest*'`): **1 test, 1 pass.** The test checks:

- Lists 1 (GENERAL), 2 and 3 (ADS): 2 compiles. Then list 3 gets a new `updatedAt`: ADS compiles again and GENERAL is the same object (`assertSame`).
- A second collector of the same cache compiles nothing.
- Rows in another order, and list 1 disabled: no compile, GENERAL drops out.

Shape: one cache per `FilterRepository` (a singleton), so every collector shares it. The key is the sorted `(id, updatedAt)` of the category's enabled lists. A `Mutex` makes a second collector wait, then find the cache filled. Each pass replaces the whole map, so a disabled category's set can be collected.

## 4. Tunnel start

See the table in section 1. On the S20, v2 has a median of 1895 ms against 1915 ms for M4 (n=9 each, same test, same day). On the emulator it is 964 ms against 1165 ms. The time before `establish()` is the same single compile in both. M4's second compile ran after `establish()`, alongside the first lookups; v2 no longer has it.

## Recommended LP design

1. **LP-1: per-category cache in `FilterRepository`, shared by every collector** (the prototype's shape). It makes a list update recompile only its category. Because it is shared, it also removes the second compile in the service and the extra compiles from `PrivacyViewModel` and `RewardViewModel`, without `shareIn` and without a global scope. Cost: the sets stay cached while the tunnel is off (0.74 MB default; 8 MB for a 1M list). Mark this with a `ponytail:` note.
2. **LP-2: one collector in the service, as in v2**: GO. It also bounds the updates channel (`conflate`).
3. **Fix the test race in the same change.** With a shared cache, a restart reads its filter from the cache, as `shareIn` did. `STARTING` then lasts about 20 ms on the emulator, and `FirewallTest.kt:204` would fail again. Replace line 204 with the MTU-1500 wait shown above (proven 5/5 with v1t). Rerun `FirewallTest` 5 times on the emulator and 3 times on the S20 with the final LP code. These runs are with the spike builds, not with LP.
4. LP-3 (count without building a set in `stage`) is unchanged. The spike measured it only as part of "add": the 1M add compiled twice (stage count + compile), with the tunnel running.

If the test change is not wanted, the safe alternative stays: keep the cache per collection (inside the flow), so a restart still compiles once before `establish()`. That gives LP-1's per-category saving for updates, but no faster restart.

## Evidence and assumptions

- **Evidence:** device logs and `am instrument` output for every run listed here (kept in `/tmp/spikesf/` on the Mac, not committed). The emulator root cause, the latency and PSS numbers, and the compile counts are all measured.
- **Assumption:** the M3 S20 failures are S20 flakiness or the same poll race. The kept logs do not prove either.
- **Assumption:** a release-build emulator would show the same latency pattern. Only the emulator debug build was measured.
- **Not measured:** upstream-lookup latency during a compile; PSS with a stable pre-compile baseline on the S20; LP's final code.

## Device state after the spike

- S20: `app.adzero`, `app.adzero.test` and both probes uninstalled with `--user 0`. `tun0` count 0. `private_dns_mode` still `opportunistic`. No setting changed.
- Emulator: the spike build of `app.adzero` stayed installed with its tunnel up from 01:54, because a script error skipped its last uninstall step. Another agent held the emulator lock during that time. By the 02:24 cleanup another agent had replaced it with its own build (no `SpikeReceiver`), so the cleanup left `app.adzero` alone. The `tun0` then up belonged to that build. Whether the spike build overlapped that agent's measurements is not known.
