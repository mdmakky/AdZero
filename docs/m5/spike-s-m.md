# Spike S-M: where the background PSS goes

Read-only investigation for D17. No production code was changed. Base: `m5/main` at `ac7736c` (M4 code plus M5 documents).

Budgets, unchanged:

| Budget | Value | Status after this spike |
|---|---|---|
| Target | 45 MB | **NOT MET** |
| Plan budget | 53 MB | **not met** |
| Ceiling | 60 MB, must not be exceeded | **exceeded in every valid S20 sample of this spike (70.1 to 91.1 MB)** |
| M4 measurement | 59.7 MB (`bench.sh`, `docs/m4/validation.md`) | not reproducible as an upper bound, see "Finding 1" |

## Summary

1. **The largest share is freed native memory that the allocator keeps.** In the background, the native heap holds 7.5 to 16 MB of live allocations, but its PSS is 42 to 73 MB. The rest is memory that was freed but stays resident and dirty. **Evidence:** `dumpsys meminfo` shows Heap Alloc 15.9 MB against native PSS 42.7 MB (S20, UI path) and 7.5 MB against 73.3 MB (S20, service only), with 99 to 215 MB "Heap Free".
2. **The cause is the blocklist compile: one `java.util.regex.Matcher` per domain label.** `Domains.normalize` calls `labels.all(LABEL::matches)` (`engine/src/main/kotlin/app/adzero/engine/Filter.kt:133`). On Android, each `Matcher` holds a native ICU matcher that is freed only when the GC runs its `Cleaner`. The default list has 91,978 domains and 259,166 labels. The tunnel compiles the filter twice at start, so about 518,000 native matchers are allocated and freed per tunnel start. **Evidence:** experiment E1 replaces only that call with an equivalent character loop. Background PSS on the S20 (firewall on) falls from 70.1–70.8 MB to 48.0–48.8 MB (UI path) and from 91.0–91.1 MB to 49.6–50.9 MB (service only).
3. **The background PSS is not deterministic.** It depends on when the GC runs during the compile. The same build gave 55 to 91 MB between runs and paths. The M4 value of 59.7 MB was one sample. It is not an upper bound.
4. **UI residue is the second largest share: about 15 to 20 MB on the S20** (estimate from category differences, see the breakdown). After the UI was shown, `Activities: 1` stays, and HWUI, GPU driver mappings and their libraries stay loaded. `onTrimMemory` levels sent with `am send-trim-memory` changed nothing (emulator, measured).
5. **The Java heap is small.** Live app-heap objects are 3.3 MB (service only) and 4.3 MB (UI path). Two compiled `DomainSet`s are live at the same time (1.47 MB instead of 0.74 MB): the `Filter` from `filters.filter.first()` stays referenced by the `runTunnel` coroutine. Room, OkHttp, Hilt and coroutines are each below 0.5 MB.
6. **Firewall on and off cost about the same when idle** on the emulator (51.9–53.7 MB on, 50.3–54.7 MB off, baseline build). The S20 firewall-off runs could not be done (see "Not done").

## Setup

| Item | Value |
|---|---|
| Device | Galaxy S20 `RFCN2001MLV`, Android 13, Wi-Fi, user 0 |
| Method device | emulator `emulator-5554`, `sdk_gphone64_arm64`, API 35, userdebug |
| Builds | `:app:assembleRelease` (R8 on, shrink on), signed with the debug key as in `bench.sh` |
| `rel` | release as shipped |
| `prof` | release plus `<profileable android:shell="true"/>` (`testing/memspike/profileable.patch`). **Spike build, not production.** Needed for `am dumpheap` on a release build. Profileable does not change code or the heap layout; it only allows profiling by the shell. |
| `e1` | `prof` plus experiment E1 (`testing/memspike/e1-no-regex.patch`). **Spike build, not production.** `:engine:test` passed with it. |
| Scenario "UI path" | fresh install (uninstall first), onboarding, firewall on (or not), protection on, HOME. First sample 15 s after HOME, then every 180 s (S20) or 30 s (emulator). |
| Scenario "service only" | after the UI path, `adb install -r` of the same APK. `MY_PACKAGE_REPLACED` makes `RestoreReceiver` restart protection in a new process that never shows an Activity. Samples from 30 s after the reinstall. |
| Tools | `testing/memspike/run.sh` (scenarios), `sum.sh` (meminfo summary), `trim.sh` (`am send-trim-memory`), `hprof.py` (own parser: per-class shallow size, dominator tree, retained size, R8 de-obfuscation with `mapping.txt`, GC-root paths). No external tools were used. |

`bench.sh` measures differently: `install -r` over existing data, 8 downloads, then one sample about 75 s after HOME. The scenarios here avoid the downloads so that compile garbage is not mixed with transfer buffers.

## Breakdown (S20, release, firewall on, background)

MB, PSS from the `dumpsys meminfo` App Summary. Native "alloc / free" are the Heap Alloc and Heap Free columns.

| Category | `rel` UI path (bg3, 6 min after HOME) | `rel` service only (svc2) | `e1` UI path (bg3) | `e1` service only (svc1) |
|---|---|---|---|---|
| **TOTAL PSS** | **70.8** | **91.0** | **48.1** | **50.5** |
| Native heap PSS | 42.7 | 73.3 | 24.2 | 37.1 |
| — live (Heap Alloc) | 15.9 | 7.5 | 15.9 | 7.6 |
| — freed but resident (PSS minus Alloc) | 26.8 | 65.8 | 8.3 | 29.5 |
| Java heap | 7.6 | 5.4 | 7.2 | 4.5 |
| Code (.so, .jar, .apk, .dex, .oat mmap) | 8.4 | 7.2 | 4.2 | 3.6 |
| Stack | 1.0 | 1.0 | 1.1 | 1.3 |
| Graphics (GL mtrack) | 0.4 | 0.0 | 0.4 | 0.0 |
| Private other (includes "Other dev" 3.4 MB in the UI path, 0.14 MB without UI) | 6.1 | 2.1 | 5.6 | 2.4 |
| System | 4.6 | 2.0 | 5.5 | 1.7 |
| Activities | 1 | 0 | 1 | 0 |
| MemAvailable (device) | 3,549 MB | 3,743 MB | 4,095 MB | 4,154 MB |

"Freed but resident" is an estimate: PSS minus allocated bytes also contains allocator metadata and partial pages. It is the best available split without a native heap profile.

The code share differs between runs by the dexopt state after install (`.dex mmap` was 3.7 MB in the `rel` runs and 0.1 MB in the `e1` runs). This is install timing, not E1.

### Raw samples, S20

| Run | Sample | Time | TOTAL PSS | Native PSS (alloc / free) | Java | Act. | MemAvailable |
|---|---|---|---|---|---|---|---|
| `rel` fw, UI path | fg | 01:16 | 136.6 | 63.4 (26.1 / 88.4) | 12.6 | 1 | — |
| | bg1 (+15 s) | 01:16:32 | 83.8 | 55.6 (15.9 / 98.8) | 7.4 | 1 | 3,507 MB |
| | bg2 (+3 min) | 01:19:33 | 70.1 | 42.8 (15.8 / 98.9) | 7.1 | 1 | 3,607 MB |
| | bg3 (+6 min) | 01:22:33 | 70.8 | 42.7 (15.9 / 98.9) | 7.6 | 1 | 3,549 MB |
| `rel` fw, service only | svc1 | 01:23:07 | 91.1 | 73.2 (7.6 / 214.9) | 5.2 | 0 | 3,713 MB |
| | svc2 (+3 min) | 01:26:07 | 91.0 | 73.3 (7.5 / 215.0) | 5.4 | 0 | 3,743 MB |
| | svc3 (+6 min) | 01:29 | 77.0 | 50.7 (14.0 / 210.7) | 8.6 | **1** | 3,506 MB |
| `e1` fw, UI path | fg | 01:31 | 98.0 | 24.5 (16.9 / 59.6) | 15.0 | 1 | — |
| | bg1 (+15 s) | 01:32:06 | 48.8 | 24.3 (16.0 / 60.4) | 6.9 | 1 | 4,061 MB |
| | bg2 (+3 min) | 01:35:07 | 48.0 | 24.2 (15.9 / 60.6) | 7.1 | 1 | 4,140 MB |
| | bg3 (+6 min) | 01:38:07 | 48.1 | 24.2 (15.9 / 60.6) | 7.2 | 1 | 4,095 MB |
| `e1` fw, service only | svc1 | 01:38:39 | 50.5 | 37.1 (7.6 / 60.5) | 4.5 | 0 | 4,154 MB |
| | svc2 (+3 min) | 01:41 | 50.9 | 37.2 (7.6 / 60.5) | 4.9 | 0 | 4,155 MB |
| | svc3 (+6 min) | 01:44 | 49.6 | 36.1 (7.6 / 60.5) | 5.1 | 0 | 4,095 MB |

- `rel` svc3 is **not valid**: an Activity appeared (count 1) without a tap from this spike, and the native allocation rose to 14 MB. Cause unknown; possibly another agent's action on the shared device. It is excluded from the conclusions.
- The device was not under memory pressure in these runs (MemAvailable 3.5 to 4.2 GB of 10.4 GB). No lmkd kill was seen.
- The 6-minute samples in the UI path did not fall further than the 3-minute samples.

### Emulator (method device; graphics are emulated, so UI numbers are not comparable to the S20)

| Build, mode | UI path, last sample | Service only, last sample | Native free (UI / service) |
|---|---|---|---|
| `prof`, firewall off | 54.7 MB | 50.8 MB | 74.1 / 341.4 MB |
| `prof`, firewall off (repeat) | 53.1 MB | — | 137.9 MB |
| `prof`, firewall on | 51.9 MB | 45.1 MB | 120.0 / 337.6 MB |
| `e1`, firewall off | 42.5 MB | 30.0 MB | 11.8 / 12.1 MB |
| `e1`, firewall on | 43.5 MB | 32.8 MB | 12.3 / 11.8 MB |

On the emulator one service-only sample right after the restart showed **314.8 MB** PSS (native 293.8 MB, alloc 6.2 MB). This is the peak the matcher garbage can reach during a compile. **Evidence:** `emulator-5554-prof-nofw2/svc1`. That run was not sampled again; in the other service-only runs the first sample was 49–58 MB. The S20 was not sampled during a compile.

## Java heap (heap dumps, `prof`, emulator, firewall off)

From `hprof.py` on `am dumpheap` output. "App heap" excludes the zygote and boot image heaps, which are shared.

| | UI path | Service only |
|---|---|---|
| App-heap objects | 45,438 | 26,908 |
| Shallow total | 4.33 MB | 3.29 MB |
| Reachable (retained from roots) | 4.19 MB | 3.15 MB |
| Unreachable garbage at dump time | 0.14 MB | — |

Top retained items (UI path):

| Item | Retained | Notes |
|---|---|---|
| `DomainSet` × 2 (default list) | 1,472 KB | 736 KB each. One is held by `DnsEngine.filter`, the other by the `runTunnel` coroutine (`AdZeroVpnService$runTunnel$1` → `Filter` → `DomainSet`): the result of `filters.filter.first()` at `AdZeroVpnService.kt:190` stays referenced after the collector replaced it. **Evidence:** GC-root paths from `hprof.py`. |
| Compose (LayoutNode, SlotTable, text caches, snapshot state) | about 0.5 MB in total; 63 `LayoutNode` | remains while the Activity exists |
| `DirectByteBuffer` | 166 KB | tunnel buffers |
| OkHttp (`Huffman`, okio `SegmentPool`) | 64 KB | |
| Conscrypt engine and socket streams | about 70 KB | DoH connection |
| `InstalledPackage` | 22 KB (242 apps) | |
| Room, Hilt graph, coroutines scheduler | each below 0.1 MB as separate items | Room's SQLite native memory: `MEMORY_USED` 360–411 KB on the S20 |

The Java heap PSS (5 to 7.6 MB) is therefore mostly the shared zygote and image heaps plus GC overhead, not app objects. The S20 heap dump with `prof` could not be taken (see "Not done").

## Answer to the S-F lead (434 MB native heap, 438.7 MB PSS)

Spike S-F (`docs/m5/spike-s-f.md`, `bda68a5`) saw on the S20 a broadcast-started release process with a native heap size of 434 MB, 6.8 MB allocated, and 438.7 MB PSS. **This spike reproduces the pattern.** Native Heap columns from `dumpsys meminfo` (KB):

| Run | PSS | Size | Alloc | Free |
|---|---|---|---|---|
| S20 `rel` fw, UI path, bg3 | 43,776 | 121,748 | 16,237 | 101,291 |
| S20 `rel` fw, service only, svc2 | 75,097 | 232,204 | 7,646 | 220,121 |
| S20 `e1` fw, UI path, bg3 | 24,781 | 82,580 | 16,235 | 62,035 |
| S20 `e1` fw, service only, svc2 | 38,108 | 73,740 | 7,747 | 61,962 |
| Emulator `prof` nofw, service only, 30 s after start | 300,884 | 365,928 | 6,351 | 355,763 |
| Emulator `prof` nofw, service only, 2 min | 30,726 | 358,760 | 6,185 | 349,603 |
| Emulator `e1` nofw, service only, 2 min | 9,470 | 22,376 | 6,178 | 12,437 |

- **Source: the compile, through the regex, not the `LongArray`.** `DomainSet.of` is Java, but the sequence it consumes calls `Domains.normalize`, and `LABEL::matches` creates one `java.util.regex.Matcher` per label. On Android each `Matcher` owns native ICU memory, freed only when the GC runs its `Cleaner`. With E1 (only that call replaced) the emulator's native heap size fell from 359–366 MB to 22 MB, and the S20's from 232 MB to 74 MB. **Measured.**
- **Not lwIP and not the tun read loop:** the peak appears with the firewall off (emulator `nofw`), and E1 removes it with the firewall unchanged. **Measured** on the emulator; on the S20 only firewall-on runs exist.
- **The allocator (scudo) keeps the freed pages:** Size stays at its peak while Alloc is 6–8 MB. PSS falls later only as the kernel reclaims or swaps those pages, as S-F says. **Measured** (Size constant over time, Alloc constant).
- **Why the service-only start is worse:** without the UI's allocations in between, the GC runs less often during the compile, so more matchers are alive at once. **Assumption.**
- **M4 bench setup:** the 434 MB size was not seen here on the S20 (largest: 232 MB), and the M4 bench setup (`bench.sh`, 59.7 MB) was not rerun. The mechanism is the same in every start path that compiles the default list; the amount depends on GC timing.
- The residual 62 MB "free" on the S20 with E1 is not explained (candidate C-4).

## Ranked contributors (S20, release, firewall on)

| # | Contributor | Size in the background | Evidence |
|---|---|---|---|
| 1 | Native memory freed after the compile but still resident (regex matchers) | 22 MB (UI path) to 40 MB (service only), varies by GC timing | **measured** (E1) |
| 2 | UI residue in the one process (HWUI and GPU driver memory, UI libraries, Compose objects, system share) | about 15–20 MB | **estimate** from category differences between UI path and service only with `e1`: native alloc +8.3, Other dev +2.6, `.so` +2.5, System +3.8, Java +2.7, graphics +0.4 MB (sum 20.3; the System and Java shares are partly shared pages) |
| 3 | Native memory still resident after E1 in the service-only path | about 29 MB (S20), about 5 MB (emulator) | **measured** size; **cause unknown**. It is not the firewall on the emulator. Not tested on the S20 with the firewall off. |
| 4 | Code mappings | 3.6–8.4 MB | measured; depends on the dexopt state |
| 5 | Java heap, of which app objects 3.3–4.3 MB | 4.5–7.6 MB | measured |
| 6 | Second live `DomainSet` | 0.74 MB (default list); 8 MB with a 1M-domain list **[assumption from size]** | measured (heap dump) |
| 7 | Room/SQLite | about 0.4 MB | measured (`SQL MEMORY_USED`) |
| 8 | lwIP and the native forwarder when idle | not separable; emulator firewall on and off differ by less than the run-to-run noise | measured on the emulator only |

## Reduction candidates (not implemented)

| Candidate | Expected saving | Risk | Basis |
|---|---|---|---|
| **C-1. Replace `LABEL::matches` with a character check** (exactly the E1 change: length 1–63, `[a-z0-9_-]`, no `-` at either end) | **22 MB (UI path) and 40 MB (service only) on the S20**; also removes the compile peak (up to about 290 MB native seen on the emulator) | Low. Same rule as the regex; one function; `:engine:test` passed. Needs a unit test that compares both rules on the default list and edge cases. | measured |
| **C-2. Compile once at tunnel start; drop the reference to the first `Filter`** | 0.74 MB live (default list); halves the matcher garbage while C-1 is not done; halves compile CPU | Medium: this is spike S-F (M3 hang before `establish()`). Dropping only the stale reference (for example, not keeping the `first()` result in a local that lives across the suspension) is low risk. | measured (heap) |
| **C-3. Release freed native memory after a compile**, `mallopt(M_PURGE, 0)` through the existing JNI library or a small helper, called once after each compile | Up to the "freed but resident" share left after C-1: about 8 MB (UI path) to 29 MB (service only) on the S20 | Low to medium: Android-specific `mallopt` option; must run off the DNS path; the firewall library is loaded only in firewall mode today | **assumption**, not tested |
| **C-4. Investigate the remaining native memory in the service-only path on the S20** (29 MB after E1) | unknown | none (investigation) | needs a native heap profile (heapprofd) or the S20 firewall-off runs below |
| C-5. Release the UI after it goes to the background (finish the Activity on `onStop` after a delay, or `onTrimMemory(UI_HIDDEN)` handling) | small; **assumption:** 1–3 MB. The framework already trims HWUI on UI_HIDDEN; sending trim levels changed nothing (emulator, measured). The driver mappings and libraries stay until the process ends. | Low, but likely little gain | partly measured |
| C-6. Separate `:vpn` process (research.md C2) | the whole UI residue, about 15–20 MB **[estimate]** | High: every repository is a Hilt `@Singleton`; DataStore cannot be shared by two processes | estimate |
| C-7. R8 settings | no gain expected; R8 is already on (research.md) | — | assumption |
| C-8. Smaller `DomainSet` layout | below 0.74 MB for the default list | not worth it before C-1 and C-2 | measured size |

Estimates combine poorly: C-1 removes most of the garbage that C-3 would release. With C-1 alone, the S20 measured 48.0–48.8 MB (UI path) and 49.6–50.9 MB (service only). That is under the 53 MB plan budget and the 60 MB ceiling, and still above the **45 MB target, which stays NOT MET**.

## Recommendation for D17

D17 (a), "measure only", is no longer enough: in this spike the M4 code exceeded the 60 MB ceiling in every valid S20 sample (70.1–91.1 MB), and the ceiling must not be exceeded. The 59.7 MB in M4 was a favourable sample of a non-deterministic value.

Recommended: **D17 (b) with a narrow, fixed scope**, as the first M5 code change, before LU and the compile cache (LP):

1. C-1 (character check instead of the regex) with a unit test that compares it with the old regex.
2. In LP / S-F: compile once and do not keep the first `Filter` (C-2).
3. Change the PSS measurement: three samples over 6 minutes, both the UI path and the service-only path, report the maximum. One sample hides the variance found here.
4. Only if the S20 is still above 53 MB after 1–2: C-3, then C-4.

Not recommended for M5: a separate process (C-6). The 45 MB target stays recorded as NOT MET.

This changes the scope of D17 and needs the user's decision.

## Not done

- **S20 firewall-off runs, the S20 heap dump and the S20 trim test.** From 01:47 the S20 showed its PIN bouncer (`isKeyguardShowing=true`, `deviceLocked=1`). The spike did not try to unlock it. Earlier runs (01:16–01:44) ran while the device was unlocked. The tooling is ready: `testing/memspike/run.sh` with `nofw` and `dumpheap`.
- A native heap profile (heapprofd). Running the Perfetto trace processor needed an external binary download, which was not allowed in this session. The native attribution therefore rests on experiment E1, not on call stacks.
- Measurement during a background list update (that is part of S-F).
- Idle CPU was not measured.

## Reproduce

```
# in a worktree with local.properties; builds are not committed
git apply testing/memspike/profileable.patch            # prof
git apply testing/memspike/e1-no-regex.patch            # e1 (contains the profileable line too; apply alone)
./gradlew :app:assembleRelease ; apksigner sign --ks ~/.android/debug.keystore --ks-pass pass:android ...
RESTART=1 testing/memspike/run.sh SERIAL APK LABEL fw|nofw SAMPLES INTERVAL_S [dumpheap]
testing/memspike/sum.sh /tmp/sm/data/SERIAL-LABEL/*.txt
python3 -I testing/memspike/hprof.py az.hprof app/build/outputs/mapping/release/mapping.txt 40
PATH_CLASS=app.adzero.engine.DomainSet python3 -I testing/memspike/hprof.py ...   # GC-root paths
```

`run.sh` uninstalls `app.adzero` for user 0 first, stops if the keyguard is showing, and writes to `/tmp/sm/data`.
