# M4 validation: reward intelligence

Results for branch `m4/main` (`22e573a` and the commit that adds this file), 22 December 2026.

Devices:
- Android 15 emulator (`adzero_api35`).
- Galaxy S20 on Android 13: Wi-Fi only, IPv4 only, no mobile data, Private DNS "automatic" (`opportunistic`, unchanged).

Host servers: `testing/hostservers.py` on the development Mac (192.168.1.4).

Comparison baseline: M3 as merged into `main` (`4a5efe9`). Its code is identical to `m3/main` (`5d22116`), which was used for the M3 builds below.

## Device test matrix

| Check | Emulator | S20 |
|---|---|---|
| Unit tests (all modules) | 151/151 | — |
| `:core:data` device tests (migration 3 to 4, reward DAO, stats, profiles, filters) | 30/30 | — |
| `:feature:reward` UI tests | 33/33 | — |
| `:feature:privacy` / `:feature:filters` / `:feature:firewall` UI tests | 29/29 · 4/4 · 39/40 | — |
| `RewardTest` (4 tests, new) | 4/4 | 4/4 |
| `FirewallTest` (10 tests) | in the suite | run 1: 7 passed, 2 failed, 1 skipped; run 2: 9 passed, 1 skipped |
| `PrivacyTest` + `ProfilesTest` (7 tests) | in the suite | 7/7 (run 2; run 1 was cut off by a USB drop) |
| Whole app device suite (25 tests) | 24/25 | — |

The skipped `FirewallTest.keepsThePolicyAcrossNetworkSwitches` needs mobile data, as in M3.

### Failures that are not M4 regressions

Both failures were rerun on M3 (`5d22116`) on the same emulator. They failed there in the same way:
- `ProfilesTest.defaultForOtherAppsAppRulesAndDomainRules` (`:feature:firewall`): "Enter a domain like example.com" not found after tapping Block. M4 does not change `feature/firewall`.
- `ProtectionTest.survivesNetworkSwitchThenStopsWhenRevoked` (app): "condition not met within 20 s" after the Wi-Fi switch on the emulator. On the S20 it skips itself without mobile data.

### Flaky on the S20

`FirewallTest.attributesEveryFlowAndEnforcesThePolicy` and `blocksOpenConnectionsWhenTheScreenTurnsOff` failed in the first S20 run and passed in the second. The phone was short of memory at the time: Android's low-memory killer was reclaiming the probe apps. A few minutes later the USB connection dropped. The cause is not proven.

## What the tests prove

- **Migration from 3 to 4:** a real M3 install on the emulator was upgraded in place to M4. The database reported `user_version` 4. Every M3 row was kept, the rule and the list still blocked, and normal names still resolved. `MigrationTest.version3RowsSurviveVersion4` covers the same path automatically.
- **Firewall off (R2(b)):** a blocked load of the lab ad SDK (`*.sdk-a.adzero-lab.test`, test catalog only) is explained as a high-confidence "probably did not load" for probe A. An allowance for A then lifts the block for every app, as the UI says.
- **Firewall on:** an allowance for A lifts the block for A only; probe B stays blocked.
- **Rules win:** a user block rule beats an active allowance.
- **Privacy:** with logging off, no ad session is stored. "Clear" empties the ad tables and keeps allowances and per-app choices.
- **Engine:** trackers, malware, user rules and profile rules are never lifted (R3). An expired allowance stays blocked. Lifted answers and liftable blocks under an allowance get TTL 0 (R9). `Filter.decide` best of 21 runs: 664 ns (budget 2,000 ns).
- **Classifier corpus:** 17 of 21 positive traces found; no high-confidence finding on any negative trace (E4).

## Performance (S20, release builds signed with the debug key)

### DNS lookup latency, firewall off (`testing/dns-latency.sh`, now with p99)

Probe B resolves unique names, so Android's DNS cache never answers. Each run used 120 names upstream and 120 blocked names. Builds were installed fresh and run alternately; round 3 ran M4 first. Times include the broadcast to the probe. No allowance was active.

| Run | Upstream median / p95 / p99 (ms) | Blocked median / p95 / p99 (ms) |
|---|---|---|
| M3, round 1 | 35 / 228 / 427 | 8 / 11 / 14 |
| M4, round 1 | 34 / 154 / 331 | 7 / 11 / 15 |
| M3, round 2 | 38 / 190 / 255 | 8 / 13 / 15 |
| M4, round 2 | 40 / 205 / 327 | 9 / 12 / 13 |
| M4, round 3 | 36 / 176 / 353 | 8 / 12 / 15 |
| M3, round 3 | 29 / 169 / 329 | 7 / 12 / 17 |

- **Blocked lookups** (answered by AdZero): M3 medians 8, 8, 7; M4 medians 7, 9, 8. Within the ±1 ms budget.
- **Upstream lookups:** the ±1 ms budget is **not demonstrated**. The mean of the medians is 34.0 ms for M3 and 36.7 ms for M4. But two consecutive M3 runs differed by 9 ms (38, then 29), so the Wi-Fi and the upstream resolver dominate. The same evening the S20's Wi-Fi link varied between 6 and 144 Mbit/s.
- **Code path:** for an allowed lookup, M4 adds one non-blocking `trySend` to the ad activity queue. The allowance check runs only for liftable blocks. Classification runs in a separate 2 s batch, off the DNS path.
- **Not measured:** latency with an allowance active on a release build. The release UI is the only way to create one, and the scripts cannot drive it reliably. Under R2(b) nothing waits: the check is a map read. Spike S2 measured only the rejected R2(a) wait.

### Firewall on (`testing/bench.sh`)

The S20's Wi-Fi was slow that evening, so a 64 MiB download outlasted the broadcast timeout: Android killed probe B (`bg anr`). The same 1 MiB download took 2 to 9 s with AdZero stopped as well, so AdZero was not the cause. Both builds were therefore measured with `MIB=1` (8 downloads of the 1 MiB `creative.bin`), one after the other, then 6 background windows of 60 s with the launcher in front. Earlier runs that evening were discarded: in one, an unrelated app came to the front during the idle windows; in another, `bench.sh` stopped on a covered button.

| Measure | M4 | M3 (same session) | M3 validation (64 MiB) | Budget |
|---|---|---|---|---|
| Firewall CPU per MiB (1 MiB files) | 90 ms | 131 ms | 9 ms | no regression |
| Foreground PSS | 145 MB | 133 MB | 123 MB | — |
| Background PSS (`bench.sh`, then after 6 min) | 59.7 / 59.7 MB | 55.6 / 59.0 MB | 51 MB | ≤ 53 MB plan, ≤ 60 MB ceiling |
| Background idle CPU, 6 × 60 s | 0.32 / 0.87 / 0.65 / 0.63 / 0.85 / 0.50 %, mean 0.64 % | 1.15 / 0.58 / 0.43 / 0.32 / 0.57 / 0.73 %, mean 0.63 % | 0.42 % mean | ≤ 0.5 % mean |

- **Firewall CPU:** with 1 MiB files the per-connection cost dominates, so these numbers cannot be compared with the 9 ms measured on 64 MiB files. M4 was not more expensive than M3 in the same session. A 64 MiB comparison is still owed for a faster network.
- **Idle CPU:** M4 and M3 are equal in the same session, so M4 adds no measurable idle work. However, **the 0.5 % budget was not met by either build** that evening. It is recorded as not demonstrated for M4, not as passed.
- **Background PSS:** M4 is 0.7 to 4 MB above M3 in the same session (59.7 MB against 55.6 to 59.0 MB). That is inside the 60 MB ceiling, but **above the 53 MB plan budget** and close to the ceiling.

**The 45 MB background PSS target is still unmet.** 60 MB is only the no-regression budget, not a replacement target.

## Fixes made during validation

- **"Clear" brought old ad sessions back.** It deleted the ad tables but the classifier kept its open sessions in memory. The next batch wrote them back with their old counts. Lookups still queued from before "Clear" also went into the new sessions. Now `AdActivity.clear()` starts a fresh classifier and drops queued lookups up to the clear. With logging off, the open sessions are dropped from memory too (`49d1488`).
- **M3 tests did not compile:** the new optional `onOpenAdActivity` parameter came before `onBack` in `AppPrivacyScreen`. A trailing lambda then bound to the wrong parameter (`22e573a`).
- **High confidence was unreachable on phones:** Android caches a block for 10 s, and an IPv4-only phone sends no AAAA query, so "2 blocked requests" rarely happened. The rule is now 2 blocked lookups of one family, with at least one ad request or media lookup (`9f39cc4`, `architecture.md`).
- **Scripts:** `dns-latency.sh` reports p99. `bench.sh` retries a tap 3 times (a dialog can cover the button), and `MIB=1` uses the 1 MiB file on slow Wi-Fi.

## Known limits

- **45 MB background PSS target:** unmet. M4 is also above the 53 MB plan budget (59.7 MB), inside the 60 MB ceiling.
- **Double filter compile:** each tunnel start still compiles the filter twice, as in M3.
- **`AppFlowTest`, `ProtectionTest` on the S20:** unstable since M2; not run on the S20 for M4.
- **No IPv6, no mobile data, no API 29 device:** the tests that need them skip themselves. IPv6 is covered on the emulator only.
- **Not covered by device tests:** the Quick Settings tile, the notification text, and the opt-in ad notice with its "Allow 15 min" action. `NoticeGate` and `engineAllowances` have unit tests only.
- **R7 manual check (Google test ads in a never-shipped app):** not done.
- **Reward intelligence is best effort.** AdZero cannot guarantee reward delivery or detect every rewarded ad. Catalog roles are best effort; two hosts are exact names, not suffixes. Recall on the trace corpus is 17 of 21.
- **Firewall off, allowances lift for every app (R2(b)):** Android does not name the asking app before the answer. The UI says so.
- **Same-app cache:** libcore's per-process DNS cache can answer an app's own repeat within about 1 s, even with TTL 0 (S2).
- **Apps sharing a UID** are shown under one package name.
- **"Blocked by your rules"** on the ads screens covers global rules only, not profile rules.
- **Allowance end times** use the monotonic clock in the engine; a wall-clock change moves the shown end time.
