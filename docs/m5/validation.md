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

## After C-1 and owner decisions 2 and 5 (code at 085021f)

### Emulator, every module except `:vpn`

- **Result:** 207 tests, 1 failure, the known pre-existing `ProfilesTest.defaultForOtherAppsAppRulesAndDomainRules`.
- **Counts:** :app 27, :core:data 50, :feature:firewall 50, :feature:reward 33, :feature:privacy 29, :feature:filters 10, :feature:settings 4, :firewall 4.

### S20 device tests

- **The first full run is not used.** The Mac's and the S20's addresses had changed (Mac 192.168.0.144, S20 192.168.0.150), so tests that reach the host server timed out on the old 192.168.1.4.
- **Rerun** one module at a time, with `host4=192.168.0.144`:

| Module | Tests | Failed | Notes |
|---|---|---|---|
| :app | 27 | 0 | 2 skipped by design: the network-switch tests need mobile data. Covers M1–M5 DNS, firewall, profiles, privacy and reward end to end. |
| :core:data | 50 | 0 | Includes migration v1→v5 and v4→v5, backup, updates and schedules. |
| :feature:privacy | 29 | 0 | |
| :feature:filters | 10 | 0 | |
| :firewall | 4 | 0 | |
| :feature:firewall | 50 | 6 | See below. |
| :feature:reward | 33 | 2 | See below. |
| :feature:settings | 4 | 1 | See below. |

How the 9 failures were classified:

- **Pre-existing on this S20 (6).** These fail the same way on M4 code (5bb2455), run on the same phone the same day:
  - `ProfilesTest` ×4 and `AppDetailScreenTest.sharedUidNoticeAndConflict`: "performScrollTo() failed".
  - `RewardSessionScreenTest.inferenceIsOneSentenceWithAConfidenceChipThatOpensTheRules`: "not displayed".
  - The phone's font scale is 1.1 and its display size is 1080×2400. This is not investigated further in M5.
- **Flaky (3).** These failed inside the module runs with "No compose hierarchies found", and each passed 3/3 when run alone:
  - `AccessibilityTest.rowMergesNameStateAndActionsIntoOneNode`
  - `RewardAppScreenTest.userRuleIsNamedAsNeverLifted`
  - `BackupSectionTest.rejectedFileListsEveryProblem`
  - They are not counted as passed.

### Reboot test, S20

- **Setup:** protection on (DNS-only, MTU 1500), then `adb reboot`.
- **Before unlock:** Android delivers `BOOT_COMPLETED` only after the first unlock, so the phone waited at the PIN screen with no tunnel.
- **After the owner unlocked it:** `RestoreReceiver` ran at 12:33:25, and tun0 was established at 12:33:26, about 1 s later. The app was not opened.
- **Lookups:** a blocked name resolved to 0.0.0.0; an unblocked name was answered by the upstream resolver.
- **Other checks:** 0 crashes; Private DNS still `opportunistic`.
- **Result: PASS.**

### PSS, S20 (C-1 release, two runs)

| Path | Run 1 | Run 2 |
|---|---|---|
| App opened, then HOME (samples at about 45 s, 3 min, 6 min) | 63.6 / 59.6 / 59.6 MB | 63.1 MB (1 sample) |
| Reinstall restarts protection, app not opened | 50.6 / 50.2 / 50.3 MB | 49.5 MB |

- **Maximum: 63.6 MB. The 60 MB ceiling is still EXCEEDED,** on the app-opened path, in its first sample after HOME.
- **Service-only path:** fell from about 62 MB to about 50 MB with C-1. That is under the ceiling and under the 53 MB plan.
- **Where the rest is (`dumpsys meminfo`):**

| | App opened (sample 1) | Service only |
|---|---|---|
| Native Heap PSS | 39.5 MB | 37.4 MB |
| Native Heap allocated | 14.3 MB | 7.1 MB |
| Native Heap free | 62.4 MB | 61.9 MB |

- **Reading:** about 25–30 MB of freed native heap stays resident on both paths. The heap grows to about 80 MB while lists compile, and the allocator does not return the freed pages.
- **Trim signal:** `am send-trim-memory RUNNING_CRITICAL` changed PSS from 49.9 to 49.5 MB. `COMPLETE` is refused for a foreground-service process. So Android's own trim does not return these pages.
- **Next step (not done):** candidate C-3, an explicit `mallopt(M_PURGE)` after a compile. It needs owner approval.

### Idle CPU, S20 (C-1 release, service path, 6 × 60 s)

- **Screen on (awake through every sample):** 0.233, 0.233, 0.2, 0.3, 0.233, 0.2%. Mean 0.233%. All under 0.5%.
- **Screen off (power key; state recorded at each sample's start and end):** 0.55, 0.183, 0.317, 0.333, 0.217, 0.417%.
  - Samples 4 and 5 include a wake-up, probably a notification.
  - The fully asleep samples (1, 2, 3, 6) average 0.367%.
  - **Sample 1 is over the 0.5% budget. Screen-off idle CPU is therefore NOT MET.**

### Upstream DNS ±1 ms

NOT PROVEN, unchanged; see the earlier table.

### Merge condition (owner, 23 December)

| Condition | Status |
|---|---|
| S20 maximum PSS under 60 MB | **NOT MET**: 63.6 MB |
| Regression tests pass | Met, except the pre-existing failures and the 3 flaky tests listed above |
| Reboot test passes | Met |

**M5 is not ready to merge.**

## After C-3 (code at fc0b2a6), one focused S20 check

`mallopt(M_PURGE)` now runs after each list compile, once the tunnel is up (DNS-only, firewall off). The S20 check: app opened, then HOME, then samples at 2-minute intervals.

| Sample | PSS |
|---|---|
| 1 | 52.3 MB |
| 2 | 50.5 MB |
| 3 | 49.9 MB |

- **PSS maximum: 52.3 MB** (was 63.6 MB after C-1).
  - 60 MB ceiling: **met**.
  - 53 MB plan: met.
  - **45 MB target: NOT MET.**
- **Native Heap PSS:** 19.6 MB, down from 39.5 MB. About 13.9 MB is allocated.
- **Blocked lookup:** 0.0.0.0, in 75 ms through the probe broadcast.
- **Normal lookup:** `www.wikipedia.org` resolved, in 46 ms.
- **Stability:** the tunnel stayed up (tun0, MTU 1500); 0 crashes.
- **Not repeated after C-3:** DNS latency percentiles and idle CPU. C-3 runs once per compile, outside the lookup path.

**Update job (emulator):** `cmd jobscheduler run -f app.adzero 2` ran the job. It is weekly, persisted, unmetered-only and not on low battery. The check advanced `checkedAt` and left `updatedAt` unchanged, since the list had not changed, with no error.

### Merge condition (owner, 23 December)

| Condition | Status |
|---|---|
| S20 maximum PSS under 60 MB | Met: 52.3 MB |
| Regression tests pass | Met, except the documented pre-existing and flaky failures |
| Reboot test passes | Met |
