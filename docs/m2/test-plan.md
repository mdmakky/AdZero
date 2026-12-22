# M2 test plan: per-app firewall

Status: draft. It builds on the tests that already exist and reuses their patterns:

| Existing test | Pattern reused |
|---|---|
| `engine/src/test/.../DnsEngineTest.kt`, `TunnelProcessorTest.kt`, `Fixtures.kt` | JVM tests with hand-built packets |
| `core/data/src/test/.../SettingsRepositoryTest.kt` | DataStore on a temp file (`PreferenceDataStoreFactory`, `runTest`) |
| `spike/firewall/src/test/.../ForwarderTest.kt` | App-side TCP/UDP peer against real localhost sockets, IPv4 and IPv6 |
| `spike/firewall/src/androidTest/.../FirewallTest.kt` | Two probe apps with two UIDs (`spike/probe` flavors `a`, `b`) driven by `am broadcast`. Every flow is checked against its attribution record by local port. `appops ACTIVATE_VPN allow`, `cmd deviceidle whitelist`, `svc wifi`, and the `TakeOverReceiver` rival VPN for a real `onRevoke`. |
| `app/src/androidTest/.../ProtectionTest.kt` | Drives the real VPN from the UI (`createEmptyComposeRule`) and checks it from the network side. `eventually {}` with a 20 s deadline. |
| `spike/hostservers.py` | Host HTTP (64 MiB) and UDP echo servers on IPv4 and IPv6 |

The spec rule stands: an emulator pass is reported as an emulator pass. The firewall gate needs a physical phone on **Wi-Fi and mobile data**.

## 1. Unit tests (JVM)

### Policy evaluation: `:engine`, `FirewallPolicyTest`

Table-driven over `decide(uid, DeviceState)`:

| Case | Expected |
|---|---|
| uid with rule `WIFI|MOBILE`, any network | `BLOCKED_BY_RULE` |
| rule `MOBILE`: on Wi-Fi / on mobile | `ALLOWED` / `BLOCKED_BY_RULE` |
| rule `ROAMING`: mobile, not roaming / roaming / Wi-Fi while "roaming" flag set | `ALLOWED` / `BLOCKED_BY_RULE` / `ALLOWED` |
| rule `SCREEN_OFF`: interactive / not interactive | `ALLOWED` / `BLOCKED_SCREEN_OFF` |
| network-block and screen-off both apply | `BLOCKED_BY_RULE` (network reason wins, stable for the log) |
| no rule, unruled `0` / `MOBILE` on mobile | `ALLOWED` / `BLOCKED_BY_DEFAULT` |
| uid `-1`, blockUnknown false / true | `ALLOWED_UNKNOWN` / `BLOCKED_UNKNOWN` |
| uid `1000`, `1051`, `1073` with an all-block default | `ALLOWED` (S1) |
| uid in user 10 (`1_010_234`) | Same as app id `10234` with its own map entry. System-range check uses `uid % 100000`. |
| `NetworkKind.OTHER` / `NONE` | Follows the Wi-Fi bit / `ALLOWED` |
| `OPEN` | Always `ALLOWED` / `ALLOWED_UNKNOWN` |

A micro-benchmark sanity check: 1 million `decide` calls on a 500-entry map, with no allocation per call. The check uses `Runtime.totalMemory` before and after, and is loose. It is only a guard; the real budget is in section 5.

### Snapshot compilation: `:core:data`, `FirewallRepositoryTest`

Pure Kotlin. The input is a fake package list plus fake rule rows, through a function `compile(packages, rules, profile, settings)`. It is extracted so the test needs no Room.

- A package rule becomes the right UID mask.
- Shared UID, rules differ: the union of block bits is used and `conflicting = true`.
- Shared UID: `setRule(group)` writes every package in the group.
- An orphan rule (package not installed) is absent from the map and listed in `orphans`.
- A reinstall with a new UID: the rule follows the package to the new UID, and the old UID is gone.
- UID reuse: package X (uid 10200, blocked) is removed, then Y is added with uid 10200 and no rule. After the rebuild, Y gets the unruled default.
- An `active_profile_id` with no row falls back to profile 1.
- `firewallEnabled = false` emits `OPEN`.

### Settings: extend `SettingsRepositoryTest`

New keys have their defaults: `firewallEnabled = false`, `blockUnknownTraffic = false`, `activeProfileId = 1`. An unknown stored value falls back, the same as the existing theme test.

### Room migration and DAOs: instrumented, `:core:data` androidTest

Needs `room-testing` and the schemas as androidTest assets: a build change made at integration. Runs on the emulator.

- Create the database at **version 1** with M1 rows: events, rules, a blocklist with `id = 1`. Migrate to 2 with `MigrationTestHelper`. Then:
  - M1 rows are intact;
  - `event.uid` is null;
  - `firewall_profile` row 1 exists.
- A fresh install at version 2 has profile 1 and the default blocklist.
- `FlowEventDao.insertAndTrim`: 5,001 rows leave 5,000. Rows older than 7 days are removed. This mirrors the `EventLog` bounds.
- Deleting a profile cascades to its `app_rule` rows. Profile 1 cannot be deleted.
- `lastActive()` returns one row per UID with the maximum time.

## 2. JVM forwarder tests (extend the `ForwarderTest` pattern)

Whichever engine wins the performance investigation, Kotlin or native, it must pass the same suite through the same `ForwarderTest`-style harness.

| Test | Checks |
|---|---|
| Policy per flow | A blocked UID gets RST at the SYN, and the remote server sees no connection. An allowed UID gets a byte-exact splice of 1 MB both ways, over IPv4 and IPv6. This already exists; keep it. |
| **Re-evaluation on policy change** | Open a flow, then swap the snapshot so the UID is blocked. The app gets a RST, the remote socket is closed, and other UIDs' flows are untouched. |
| **Re-evaluation on `DeviceState` change** | A `SCREEN_OFF` rule: an open flow survives while interactive, and is reset when `interactive = false`. A `MOBILE` rule: an open flow on WIFI is reset when the state switches to MOBILE. |
| DNS per UID | `REFUSED` for a blocked UID, normal filtering for an allowed one. Never NXDOMAIN. This already exists. |
| Unknown UID | `ownerUid` returns -1. The flow is allowed or blocked according to `blockUnknown`, and is counted. |
| UDP connected and unconnected | Blocked gets ICMP admin-prohibited. Allowed is relayed. |
| **Large UDP / fragments** | A UDP datagram larger than the MTU, fragmented over IPv4 and over IPv6: reassembled and delivered, or answered with ICMP. Never counted and silently dropped (spike risk 5). |
| Non-TCP/UDP | ICMP echo and GRE are answered with ICMP admin-prohibited. Multicast is ignored (RFC 4443). This already exists. |
| Flow log | One `FlowEvent` per new flow, none per packet. A full log queue drops the oldest rows and never blocks the forwarder thread. Uses a fake `FlowLog` that blocks forever: forwarding still progresses. |
| Bounds | At the flow cap, a new SYN is refused with RST, not dropped. Memory is allocated lazily (spike risk 4). Assert buffer count against open flows. |

## 3. Instrumented device tests (extend `FirewallTest`)

Two-UID probes as today. New probe flavors:

- `s1`, `s2`: two packages with the same `android:sharedUserId` and the same signing key, so they share a UID. `sharedUserId` is deprecated since API 29 but still honoured. Open question T2: confirm the build tooling still accepts it for a new test app at `targetSdk` 36.
- Optional `q`: a probe with an Activity, for the screen-off cases. The device must be on the power-save allowlist, as for `a` and `b`.

### Coverage matrix

Legend: **E** = runs on the emulator. **P** = needs a physical phone. **P+SIM** = needs a phone with mobile data.

| Area | Case | Blocked app A | Allowed app B | Where |
|---|---|---|---|---|
| TCP | connect to 1.1.1.1:443, HTTP to host server | refused under 1 s, attribution = uid A | ok, attribution = uid B | E, P |
| HTTPS | `https://example.com/` | fails | 200 | E, P |
| UDP connected | echo to host server, DNS to 8.8.8.8:53 | ICMP, fast failure | echo ok | E, P |
| UDP unconnected | echo | times out (documented) | ok | E, P |
| Large UDP | 4 KB and 16 KB datagrams (fragmented) | blocked | delivered | E, P |
| DNS | resolve through the system resolver | `UnknownHostException`, DNS flow attributed to A | resolves, `ad.doubleclick.net` gives `0.0.0.0` | E, P |
| IPv4 / IPv6 | every row above on both families | — | — | E (both). **P on an IPv6 Wi-Fi or mobile network**: not yet proven. |
| Network rules | `MOBILE` rule: on Wi-Fi ok, on mobile refused. `ROAMING` rule: cannot be produced on demand, so covered by unit tests only (open question T3). | | | P+SIM |
| Screen off | `SCREEN_OFF` rule. Turn the screen off with `input keyevent KEYCODE_SLEEP`. A new flow is refused and an open flow is reset. After wake, a flow is ok. | | | E, P |
| Rule change live | Block B while its download runs: the download is reset within 1 s, and later connects are refused | | | E, P |
| Shared UID | Block `s1`: `s2` is blocked too, both flows attributed to the shared UID. The UI shows the group notice. | | | E, P |
| Unknown UID | Not producible on demand. Assert that the counter and log row exist, using the policy unit tests plus the S20 perf run's natural rate (1/140). | | | P |
| Private DNS | Set it with `settings put global private_dns_mode hostname` and `private_dns_specifier <host>`. DNS flows show UID 1051 and are not blocked per app. A's TCP is still refused. Record the actual behaviour. M1 showed that hostname mode breaks lookups. In a full tunnel, DoT may instead be forwarded and bypass filtering (`ui-plan.md` PD1). Assert the chosen behaviour. | | | E, P |
| Install / uninstall | Install probe `a` after the firewall starts: it follows the default. Uninstall and reinstall a blocked `a`: still blocked under its new UID. | | | E, P |

### Network transitions

| Case | Expected | Where |
|---|---|---|
| Wi-Fi to mobile (`svc wifi disable`) and back | Policy kept. B recovers within 20 s (`eventually`). A is still refused. Open flows are reset, and the log shows the new `network`. | P+SIM |
| Airplane mode on and off (`cmd connectivity airplane-mode enable`/`disable`) | No crash. The tunnel is held or rebuilt, and the policy is enforced after reconnect. Note: `svc wifi`-style toggles are already used, and this command must be confirmed on each test device (T4). | E, P |
| IPv4-only network | No `::/0` route while the underlying network has no IPv6 (spike risk 6). IPv6 connects fail fast with no "Network is unreachable" stalls. | P (the S20's home Wi-Fi is IPv4-only) |
| Switch flake regression | Run the switch test 20 times in a row inside the full suite. It must pass 20/20. The spike failed 1 in 5 inside the suite. | E, P |

### VPN lifecycle

| Case | Expected | Where |
|---|---|---|
| Revoked by a rival VPN (`TakeOverReceiver`) mid-download | Every socket is closed, the state is `OFF_REVOKED`, and A is back online: fail-open, asserted on purpose. Turning it back on restores the block. | E, P |
| Restart: stop and start from the UI | The policy is in place before the first allowed flow, and no blocked flow slips through during start. Probe A loops connects across the start and none succeed after `ON`. | E, P |
| Process death (`am kill` / `kill` of the VPN process) | `WatchdogJob` or app open restores it (M1 path). Between death and restore, A is online, which is documented and asserted. | E, P |
| Reboot | `RestoreReceiver` restores protection and the firewall with the same rules. Manual: `adb reboot`, then a scripted check. | P |
| App update (`adb install -r`) | `MY_PACKAGE_REPLACED` restores it. Rules survive. The database migrates from M1's version 1 when installed over an M1 build. | E, P |
| Lockdown on (`Always-on` + `Block connections without VPN`) | Manual toggle in Settings. AdZero reports `lockdown = true`. A is refused. Kill AdZero: **nothing** connects (A and B) until it restarts. This needs `SUPPORTS_ALWAYS_ON` removed. | P (manual step, scripted checks) |
| Lockdown off | Same as revocation: fail-open | E, P |

### UI tests (the `ProtectionTest` / `AppFlowTest` pattern)

- Block probe A from the app list using its TalkBack custom action (`performSemanticsAction`). Probe A is refused, and B is fine.
- The detail screen shows A's blocked connection in "Recent connections". "Clear" empties it.
- At font scale 200 % (`settings put system font_scale 2.0`), the app list and the detail screen show every toggle reachable with `performScrollTo()`. Text is not truncated: assert with `assertIsDisplayed` on the state text.
- "Experimental" is visible until the gate passes.

## 4. UID attribution accuracy (report table, as in the spike)

For each device: count controlled flows with the correct UID, count unknown (-1) in a 10-minute real-app session, and record lookup latency (median, p90, max). Pass: 100 % correct on controlled flows. Any wrong UID is a stop-ship bug. Unknown is reported, not hidden.

## 5. Performance budget

CPU is measured **outside the VPN process**, unlike the spike, which used `/proc/self/stat` and included the test runner. The host samples `adb shell cat /proc/<pid>/stat` for the AdZero process before and after each transfer (`utime + stime`). The traffic comes from a probe app in a different process. Open question T5: confirm that `/proc/<pid>/stat` of another app is readable from `adb shell` on each test device. The fallback is `dumpsys cpuinfo`, which is coarser.

| Metric | Budget (only the 20 ms CPU target is agreed; the rest are proposals) | Spike (S20) | How |
|---|---|---|---|
| CPU per MiB forwarded | **≤ 20 ms** | 78 ms | 3 × 64 MiB from `hostservers.py`, and 8 × 8 MiB parallel |
| TCP connect overhead (median vs direct) | ≤ 3 ms on the S20 | +6.4 ms | 100 sequential connects (`--es op connects`) |
| Idle CPU, flows open, no traffic | ≤ 0.5 % of a core | 2.25 % | 60 s sample with 20 idle TCP flows held by a probe |
| Idle CPU, no flows | ~0 (no periodic tick) | — | 60 s sample |
| PSS, idle / after bulk | idle ≤ M1 + 10 MB, bulk growth ≤ 10 MB | +22 MB | `dumpsys meminfo app.adzero` from the host |
| Throughput | ≥ 95 % of direct on the same link | 61–98 % | Same downloads, VPN on vs off |
| Battery (manual) | Report only | — | 1 h of mixed use, `dumpsys batterystats` per-UID |

The budget is checked on the Galaxy S20 (physical). Emulator numbers are logged, but they do not count toward the budget.

## 6. Which tests need what

| Suite | Emulator | Physical phone | Phone with SIM | Manual step |
|---|---|---|---|---|
| Unit (engine, data, policy) | — (JVM) | — | — | — |
| Room migration | ✓ | | | |
| Forwarder JVM | — (JVM) | | | |
| Coverage matrix, IPv4 | ✓ | ✓ | | |
| Coverage matrix, IPv6 | ✓ (`fec0::2`) | ✓ on an IPv6 network | | |
| Network rules (mobile/Wi-Fi), Wi-Fi to mobile switch | | | ✓ | |
| IPv4-only network | | ✓ | | |
| Revocation, restart, process death, update | ✓ | ✓ | | |
| Reboot | | ✓ | | `adb reboot` |
| Lockdown | | ✓ | | Toggle in Android settings |
| Performance budget | (logged) | ✓ (S20) | | |
| Firewall gate (spec) | | ✓ | ✓ | |

## Open questions

- **T2.** Will a new test app with `sharedUserId` still install at `targetSdk` 36?
- **T3.** Roaming cannot be produced on demand. Is a unit-level guarantee enough, or is a manual roaming check needed before calling the feature non-experimental?
- **T4.** Does `cmd connectivity airplane-mode` work on the S20 (Android 13)?
- **T5.** Can `/proc/<pid>/stat` of another app be read from `adb shell` on the test devices?
- **U1.** Confirm that work-profile traffic never reaches the personal profile's tunnel (`data-model.md`).
