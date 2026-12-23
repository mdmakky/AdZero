# M5 validation (in progress)

Code under test: `m5/main` at a86c572 (all lanes merged plus app wiring). Phones: emulator `adzero_api35`
(Android 15) and Samsung S20 `SM-G981W` (Android 13, Wi-Fi only, IPv4). Nothing here is marked passed without a run.

## Device tests

### Emulator, every module (`connectedDebugAndroidTest`)

| Module | Tests | Failed |
|---|---|---|
| :app | 27 | 0 |
| :core:data | 50 | 0 |
| :feature:firewall | 49 | 1, the known pre-existing failure below |
| :feature:privacy | 29 | 0 |
| :feature:reward | 33 | 0 |
| :feature:filters | 9 | 0 |
| :feature:settings | 4 | 0 |
| :firewall | 4 | 0 |
| :vpn | none | The module has no device tests, so its empty test APK has no runner. This is unchanged since M4 and is not a test result. |

- **Known pre-existing failure:** `ProfilesTest.defaultForOtherAppsAppRulesAndDomainRules` also failed on M3 and M4. It is tracked separately, not as an M5 regression.
- **`FirewallTest` on the emulator:** 1 of 1 green in this run, after 7 of 8 class runs green during LP. The one earlier failure is still unidentified.

### S20, `:app`

| Run | Tests | Result | Notes |
|---|---|---|---|
| Full suite | 27 | **Inconclusive**: 3 failed, 1 skipped | The screen was off and locked for most of the run (screen on 05:47:11, off 05:47:22; run 05:44:45–05:48). Two `ProtectionTest` tests: "No compose hierarchies found". `AppFlowTest.openFirewallEditARuleAndSwitchTheMode`: compose timeout. |
| Rerun of `AppFlowTest` and `ProtectionTest`, screen on | 4 | 0 failed, 1 skipped | The skip is `survivesNetworkSwitchThenStopsWhenRevoked`, by design: the S20 has no mobile data to switch to. |
| `FirewallTest` × 2 | 10 each | 0 failed, 1 skipped each | The skips are `host6=none` tests; the S20 is IPv4 only. |

- **Not yet run:**
  - On the S20: the other modules' device tests and the M5-only tests (backup round-trip, schedule alarm, list update job).
  - The lifecycle checks: reboot, network transition with mobile data, and the forced `ListUpdateJob` run.

## Performance, S20 (release build signed with the debug key)

### DNS latency (`testing/dns-latency.sh`, N=100, DNS-only mode)

| Build | Upstream median / p95 / p99 | Blocked median / p95 / p99 |
|---|---|---|
| M4, 5bb2455 | 59 / 143 / 263 ms | 8 / 13 / 18 ms |
| M5, a86c572 | 44 / 91 / 155 ms | 7 / 11 / 15 ms |

- **Blocked lookups:** M5 is not slower than M4; M4 behaviour is preserved.
- **Upstream ±1 ms budget: NOT PROVEN.** The gap between the builds is Wi-Fi noise of tens of milliseconds, far larger than the budget.

### PSS (`testing/memspike/run.sh`, firewall off, 3 samples at 3-minute intervals)

| Path | Sample 1 | Sample 2 | Sample 3 |
|---|---|---|---|
| App opened, then HOME | 63.2 MB | 61.3 MB | 59.6 MB |
| Reinstall restarts protection, app not opened | 62.0 MB | 62.1 MB | 62.0 MB |

- **Maximum: 63.2 MB.**
- **60 MB ceiling: EXCEEDED.** 53 MB plan: not met. 45 MB target: NOT MET.
- **Comparison with M4:** spike S-M measured M4 on this phone at 70.1–91.1 MB in the background. That was a different session, so the drop cannot be credited to M5's compile-once change with certainty.
- **Next step:** candidate C-1 (replace the regex in `Domains.normalize`) measured 48–51 MB in spike S-M. It waits for the owner's decision on D17.

### Idle CPU (6 × 60 s, app process utime+stime, protection on, app in the background)

| Sample | CPU |
|---|---|
| 1 | 0.033% |
| 2 | 0.233% |
| 3 | 0.367% |
| 4 | 0.083% |
| 5 | 0.150% |
| 6 | 0.183% |

- **Mean: 0.175%.** All 6 samples are under the 0.5% budget.
- **Caveat:** the screen was on (awake, at the home screen) during the samples, not off. The M3/M4 measurements that exceeded 0.5% need the same conditions before this counts as an improvement.

## Still pending from M4 (not performed in M5)

- Google Test Ads, manual run.
- S20 ad notification.
- Quick Settings tile test.
- DNS latency with an active allowance.
- Faster-Wi-Fi 64 MiB firewall CPU comparison.
- Idle CPU with the screen off.
