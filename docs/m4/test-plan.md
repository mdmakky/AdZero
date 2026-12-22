# M4 test plan

Status: proposal. All automated tests run in our own controlled environment: probe apps, `hostservers.py` on the development Mac, and test-only names. No test contacts a real ad network or claims a third-party reward. The only real-SDK check (R7) is manual, uses Google's published test ad units in a never-shipped app, and is optional.

## 1. Unit tests (JVM, `:engine` and `:core:data`)

| Area | Cases |
|---|---|
| `AdNetworks` | Suffix match on label boundaries; case and trailing dot; each family's source URL present; no duplicate suffix across families |
| `AdClassifier` | One table row per confidence rule. Also: gap of exactly 30 s; a lookup exactly at the cap of 256 open UIDs; unknown UID goes to "not recorded"; a lookup that matches only an ADS list (Low); mixed families in one session; allowed-after-blocked in the same session (Medium) |
| Filter precedence with allowances | User block beats the allowance; profile block beats it; MALWARE and TRACKERS never lifted; an ADS or GENERAL block is lifted only for the UID with an entry; an expired entry is ignored; an empty map takes the old path (no wait) |
| `DnsEngine` waiting | A filled asker means no wait. A late asker within 50 ms is allowed. No asker within 50 ms is blocked. TTL 0 on lifted answers. |
| `AdActivity` | Batch writes sessions and domains in one transaction; `logActivity` off writes nothing; `monitor` off writes nothing for that package; retention at 30 days and at 5,000 sessions |
| `AllowanceRepository` | allow, extend, revoke, expiry with a fake clock; the package-to-UID map after a reinstall |
| Benchmark | `FilterTest`: best of 21 runs stays below 2,000 ns, with and without a non-empty allowance map |

## 2. Room and migration (device, `:core:data`)

- `MigrationTest` 3 to 4 with `MigrationTestHelper`: tables created, M3 rows untouched.
- Upgrade of a real install: install the M3 build (`4a5efe9`) on the emulator, create rules, lists, profiles, activity and statistics, then install M4 over it.
  - Rows are kept.
  - Filtering is unchanged: the same names blocked and allowed.
  - The reward screen opens empty.
- DAO tests for the screens' queries: sessions by app and time, active allowances, the "not recorded" count.

## 3. The simulated ad SDK (T4)

A new probe op, `adsdk`, in `testing/probe`. Probe apps A and B each have their own UID.

- **Names:** a test-only set under a zone we control, for example `req.sdk-a.adzero-lab.test`, `cdn.sdk-a.adzero-lab.test` and `trk.sdk-a.adzero-lab.test`.
  - They are made blocked by a test list that the test installs as an ADS list.
  - The catalog has a test-only family for this zone, only in the debug build.
- **Steps:**
  1. Look up the ad-request name.
  2. Decide whether the request got past AdZero.
     - AdZero's blocked answer (`0.0.0.0` / `::`) means blocked.
     - Anything else means it got past AdZero. That includes NXDOMAIN, because the upstream does not know test-only names. Then fetch `http://<host>:8099/creative.bin` (1 MB) by IP.
     - This keeps the test free of any test-only resolver code in AdZero.
  3. Look up the tracking name 3 times over 15 s.
  4. Print `loaded=<bool> lookups=<n> ms=<t>`.
- **Server:** `hostservers.py` gets a `creative.bin` path. Nothing else changes.

This simulates the network shape of an SDK, not a reward. No reward logic exists anywhere in the probe.

## 4. Device tests (`RewardTest`, emulator and S20)

Each test runs with the firewall off and then with it on, unless noted.

| Test | Expected |
|---|---|
| `blockedAdLoadIsExplained` | Probe A `adsdk` prints `loaded=false`. Within 5 s, one session for probe A's UID shows: finding "probably did not load", High confidence, the test family, the blocking list's name. |
| `allowanceLetsOnlyThatAppLoad` | Allow probe A for 5 min. Probe A then prints `loaded=true`, and probe B prints `loaded=false`. |
| `allowanceExpires` | A short allowance (debug-only 20 s duration). After it ends, probe A prints `loaded=false` again. |
| `userRuleBeatsAllowance` | A user block rule on the request name keeps probe A at `loaded=false` during an allowance. |
| `notAttributedIsNotAllowed` | Inject a session with an unknown UID: no allowance action is offered. |
| `loggingOffStoresNothing` | With "Keep activity" off, `adsdk` runs, and the ad tables stay empty. |
| `clearEmptiesAdTables` | "Clear" removes sessions and domains. Allowances stay, because they are settings, not logs. |
| `notificationOptIn` (emulator) | `notify` on for probe A: one notification after a blocked load, none for a second load within 10 min; "Allow 15 min" from the notification works. |
| `survivesServiceRestart` | An allowance made before a service restart still applies, and still expires on time. |

Also run the existing M1–M3 suites, unchanged. The suites that need it (`FirewallTest` and others) use `host4`/`host6` on the S20, as before.

## 5. False positives and false negatives

- **Trace corpus (unit):** about 30 labelled synthetic traces, in `engine/src/test/resources/ad-traces/`.
  - Positive: blocked SDK bursts, mixed bursts, slow trickles, multiple apps at once.
  - Negative: CDN-only traffic, a news app that loads `googleads` once with a banner-like pattern, an app with Unity Remote Config but no ads.
  - Report precision and recall of "probably did not load (High)". **Target: no High-confidence finding on any negative trace.** Recall is reported, not gated.
- **Probe negatives (device):** run probe B's ordinary ops (`resolve`, `tcp`, `download`) during a test. No ad activity may be recorded for B.
- **Field observation (manual, S20, owner only):** with consent, open a few installed apps that show ads, without tapping any reward. Record what AdZero shows against what the screen shows. Report agreement in `validation.md`. Nothing is automated, and no reward is claimed.

## 6. Performance (S20, release build signed with the debug key)

All comparisons are with M3 (`4a5efe9`), with builds installed fresh and run alternately.

| Measure | Tool | Budget |
|---|---|---|
| DNS latency, firewall off, no allowance | `testing/dns-latency.sh`, 2 × 60 + 60 | medians within ±1 ms of M3 |
| DNS latency of lifted lookups, firewall off, allowance active | `dns-latency.sh` with an allowance for probe B on its test names | median ≤ 2 ms more than unlifted |
| Lookups for other apps while an allowance is active | same | within ±1 ms of M3 |
| Burst | 400 lookups from 2 probes, one allowed | no dropped `Askers` tasks beyond M3's rate; timeouts ≤ 2 % |
| Firewall CPU per MiB | `testing/bench.sh` | 9 ms ± 1 |
| Background idle CPU | 6 × 60 s windows | ≤ 0.5 % mean, no window above 0.6 % |
| Background PSS | `bench.sh` | ≤ 53 MB; 60 MB ceiling. **45 MB target still unmet.** |
| Classifier under load | JVM test: 50,000 lookups in batches of 1,024 | < 50 ms per batch on the Mac, as a regression guard |

## 7. What cannot be tested here

- IPv6 and mobile data on the S20; Android 10 (API 29) without a device.
- Real ad SDKs at scale: only the optional manual R7 check, with Google's test ad units.
- OEM resolver differences beyond Samsung (Android 13) and the emulator (Android 15).
