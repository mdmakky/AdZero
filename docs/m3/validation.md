# M3 validation: privacy intelligence and profiles

Results for branch `m3/main`, 22 December 2026.

Devices:
- Android 15 emulator (`adzero_api35`).
- Galaxy S20 on Android 13: Wi-Fi only, IPv4 only, no mobile data, Private DNS "automatic".

Host servers: `testing/hostservers.py` on the development Mac.

## Device test matrix

| Check | Emulator | S20 |
|---|---|---|
| Unit tests (all modules) | 113/113 | — |
| `:core:data` device tests (migration, stats, profiles, filters) | 23/23 | — |
| `:feature:privacy` / `:feature:filters` / `:feature:firewall` UI tests | 29/29 · 4/4 · 40/40 | — |
| Whole app device suite (21 tests) | 3 consecutive green runs | see below |
| `PrivacyTest` + `ProfilesTest` (7 tests) | in the suite | 3/3 runs green |
| `FirewallTest` (10 tests) | in the suite | 3/3 runs: 9 passed, 1 skipped (`keepsThePolicyAcrossNetworkSwitches` needs mobile data) |
| `AppFlowTest`, `ProtectionTest` | in the suite | unstable, on `main` (M2) as well: see "Known limits" |

`ProtectionTest.survivesNetworkSwitchThenStopsWhenRevoked` now skips itself without mobile data, like `FirewallTest` does. Before this change it failed on the S20 on `main` too.

## What the tests prove

- **Migration from 2 to 3:** a real M2 install on the emulator was upgraded in place to M3. Its rules, lists, firewall rules and activity rows were kept. Filtering was unchanged afterwards.
- **Per-app DNS attribution, firewall off (S1):** on the S20, 20 of 20 upstream lookups were attributed to the probe's UID. 4 of 5 blocked lookups were attributed; for the fifth, Android had not recorded an owner. The per-domain statistics (`domain_stat`) matched the activity log row for row. The UID often arrives after the answer, so a lookup is never delayed waiting for it (`spike-s1.md`).
- **Categories:** a tracker-list match is counted under Trackers, whether it was blocked or not.
- **Profiles:** switching profile blocks an app at once, without a new tunnel, and the choice survives a restart. A profile's domain rule applies after the switch.
- **Privacy checks:** the self-test lookup (`adzero-selftest.invalid`) is answered locally. When any check could not run, no score is shown.

## Performance (S20, release build signed with the debug key)

### DNS lookup latency, firewall off (`testing/dns-latency.sh`)

Probe B resolves unique names, so Android's DNS cache never answers. Each run uses 60 names upstream and 60 blocked names. Builds were installed fresh and run alternately. Times include the broadcast to the probe, which is the same for both builds.

| Run | Upstream median / p95 (ms) | Blocked median / p95 (ms) |
|---|---|---|
| M3, run 1 | 32 / 246 | 8 / 12 |
| `main`, run 1 | 32 / 45 | 8 / 12 |
| M3, run 2 | 33 / 74 | 7 / 12 |
| `main`, run 2 | 34 / 80 | 7 / 10 |

No regression in the medians. The upstream p95 depends on the Wi-Fi and the upstream resolver: M3's 246 ms in run 1 was not repeated in run 2.

### Firewall on (`testing/bench.sh`, 3 × 64 MiB downloads), against M2 (`c544886`)

| Measure | M3 | M2 | Budget |
|---|---|---|---|
| Firewall CPU per MiB | 9 ms | 9 ms | — |
| Foreground PSS | 123 MB | 141 MB | — |
| Foreground idle CPU | 0.2 % | — | — |
| Background PSS | 51 MB | 55 MB | ≤ 60 MB (no regression budget) |
| Background idle CPU (6 × 60 s each, see below) | 0.42 % mean, 0.48 % highest | 0.57 % mean (`main`) | ≤ 0.5 % |

**The 45 MB background PSS target is still unmet.** 60 MB is only the no-regression budget, not a replacement target.

### Background idle CPU

The first `bench.sh` run gave M3 0.40, 0.55 and 0.70 % in three 20 s windows. CPU time is counted in 10 ms ticks, so 0.5 % of 20 s is only 10 ticks. A few lookups from other apps move it, and the S20 always has some. The measurement was repeated with 60 s windows, firewall on, AdZero in the background. Each build was installed fresh, and the builds ran alternately:

| Run | 60 s windows |
|---|---|
| M3, run 1 | 0.35 / 0.48 / 0.35 % |
| `main`, run 1 | 0.35 / 0.92 / 0.82 % |
| M3, run 2 | 0.40 / 0.43 / 0.48 % |
| `main`, run 2 | 0.33 / 0.50 / 0.50 % |

Every M3 window is within the 0.5 % budget, and M3 uses no more CPU than `main`. The new per-domain statistics write in the same 2 s batches as the activity log, and only when there are lookups to write. With no lookups, both writers wait without waking.

## Fixes made during validation

- **Home screen:** on the S20, the profile chip was cut off under "Turn off". The mark now shrinks first on short screens (`HomeScreen.kt`).
- **Shared filter reverted:** each tunnel start compiles the filter twice (about 3 s each on the S20), as in M1 and M2. Sharing one compiled filter (`shareIn`) removed the second compile. However, it made `FirewallTest.turningTheFirewallOffBringsBackM1` fail in 4 of 5 runs: on restart, the service hung before `establish()`. The change was reverted and the test then passed 3 of 3 runs. The cause of the hang is not pinned down, so the double compile stays for now.

## Known limits

- **`AppFlowTest`, `ProtectionTest` on the S20:** these fail at random with "No compose hierarchies found" or 5 s timeouts. The `main` (M2) suite on the S20 also hung, on the Settings screen. M2 never validated these suites on the S20 (M1 did), so this is not an M3 regression. Nevertheless, it is unexplained.
- **No IPv6, no mobile data on the S20:** the tests that need them skip themselves there. IPv6 is covered on the emulator only.
- **No API 29 device or emulator:** the API 29 path in `PrivacyStats` (a plain insert, then an update, instead of an upsert) is tested on API 35 by forcing it (`StatDaoTest`, `PrivacyStatsTest`), not on a real API 29 device.
- **Not covered by device tests:** the Quick Settings profile tile, and the profile name in the notification.
