# M5 test plan

Status: proposal. Nothing here has run.

## Device rules

- **Emulator:** Android 15 (`adzero_api35`). Time travel, forced idle and SSID tests run here only.
- **Galaxy S20, Android 13:** Wi-Fi only, IPv4 only, no mobile data, Private DNS "automatic" (opportunistic). **Do not change** Private DNS, the Wi-Fi network, location, battery optimisation, the clock or the time zone on the S20. Any test that needs one of those runs on the emulator, or on the S20 only after the owner agrees for that run, and the setting is put back and recorded in `validation.md`.
- **Host:** `testing/hostservers.py` on the development Mac, as in M4.
- An emulator pass is reported as an emulator pass. A skipped test is reported as skipped, with the reason.

## Acceptance criteria

### Scheduled blocklist updates (`PRODUCT_SPEC.md` #5: "A failed update keeps the old list")

| # | Criterion | Test |
|---|---|---|
| U1 | A failed download (HTTP 4xx/5xx, timeout, TLS error, connection reset) leaves the list file, its row and the active filter unchanged | `ListFetchTest` (JVM, MockWebServer); `ListUpdaterTest`; one device run with the host server returning 500 |
| U2 | A file that is too large, empty, or has under 50 % of the old count is rejected; the old list stays | `ListUpdaterTest` |
| U3 | `304 Not Modified` changes only `checkedAt`; no compile happens | `ListUpdaterTest` with a compile counter |
| U4 | Same SHA-256 without validators: no compile | `ListUpdaterTest` |
| U5 | After a failure the Filters screen says the check failed and shows the date of the list in use | `FiltersScreenTest` |
| U6 | The job runs only under its constraints and is cancelled when the switch is off | Emulator: `adb shell cmd jobscheduler run -f app.adzero 2`; `dumpsys jobscheduler` shows the constraints |
| U7 | An update while the tunnel runs never leaves a lookup unfiltered; a listed name stays blocked during the compile | Device test: loop lookups from probe B during a forced update |
| U8 | Manual "Update" and the job never compile at the same time | `ListUpdaterTest` (mutex) |
| U9 | Updating one category recompiles only that category | `FilterRepositoryTest` with a compile counter |
| U10 | Works under always-on + lockdown | `testing/lockdown-s20.sh` extended with one forced update; emulator first |

### Profile automation (`PRODUCT_SPEC.md` #11: "Switching a profile takes effect without a restart")

| # | Criterion | Test |
|---|---|---|
| A1 | `activeAt` returns the right profile for: inside, outside, across midnight, overlapping schedules, DST forward and back, a zone change | `ScheduleTest` (JVM, fixed `Clock` and `ZoneId`), table-driven |
| A2 | A manual switch holds until the next boundary, then the schedule wins | `ScheduleTest` |
| A3 | A scheduled switch blocks an app at once, without a new tunnel (same check as M3 "Profiles") | Device test: tunnel ID unchanged, probe A blocked within 2 s of the trigger |
| A4 | After reboot, app update, time change and zone change, the right profile is active and the next alarm is armed | Emulator: `adb reboot`; `date` set on the emulator only; `dumpsys alarm` |
| A5 | Late or duplicate alarms converge: firing the receiver twice, or 30 min late, gives the same state | `ScheduleReceiverTest` (Robolectric-free: call the pure function) plus one emulator run |
| A6 | Screen on recomputes the profile within 2 s | Device test on the emulator with `input keyevent` power; S20 run with a boundary 3 min ahead |
| A7 | With no schedules, no alarm is armed and the screen-on hook does nothing | `dumpsys alarm` shows no AdZero alarm |
| A8 | Lateness in forced idle is recorded, not hidden | S-A report; `validation.md` |

### Backup and restore (`PRODUCT_SPEC.md` #12: "Restore rejects malformed files without changing settings")

| # | Criterion | Test |
|---|---|---|
| B1 | Export then restore on a fresh install gives the same rules, lists (as descriptors), profiles, app rules, domain rules, reward choices, schedules and settings | `BackupRoundTripTest` (device, `:core:data`) |
| B2 | Every file in the malformed corpus is rejected, and a database and DataStore snapshot taken before is byte-identical after | `BackupCodecTest` (JVM) for rejection; `BackupApplyTest` (device) for "nothing changed" |
| B3 | Restore never turns protection on and never changes `onboardingComplete` | `BackupApplyTest` |
| B4 | App rules restored for packages that are not installed show under "Not installed"; installed ones apply by package name, with the new device's UIDs | Device test: export on emulator image A, restore after reinstalling probe B (new UID) |
| B5 | Logs, statistics, ad sessions and allowances are never in the file | `BackupCodecTest` asserts the key set; manual review of one exported file |
| B6 | A failure inside the transaction rolls back everything | `BackupApplyTest` with an injected failure after half the inserts |
| B7 | Lists with a URL download after restore; a failed download keeps the list disabled with "Download failed" | `BackupApplyTest` with MockWebServer or host server |
| B8 | A file from a newer format version is rejected with its own message | `BackupCodecTest` |

Malformed corpus (`core/data/src/test/resources/backup/`, one file per case):
empty file; not JSON; JSON array at top level; wrong `format`; missing `version`; `version` 0 and 99; unknown top-level key; truncated in the middle; 1 MB + 1 byte; invalid UTF-8; BOM; duplicate keys; a rule with an invalid domain; a URL with `http:`; an unknown category; a mask with unknown bits; an `app_rule` for a profile index that does not exist; two profiles claiming id 1; no profile 1; a package name with a space; 10,001 rules; deeply nested objects (stack depth); numbers as strings; `null` where a value is required.

### Release

| # | Criterion | Test |
|---|---|---|
| R1 | Two clean builds from the same commit in different directories give identical unsigned APKs | `LR-3` script; result in `validation.md` |
| R2 | The wrapper checksum is set, and the committed wrapper JAR matches Gradle's published SHA-256 | Recorded command and hash |
| R3 | A release build signed with the release key installs over a build signed with the same key; versionCode grows | Emulator |
| R4 | `LICENSE` and `NOTICE` exist; every bundled third-party item has its licence text | Manual check against `README.md` |
| R5 | No network request leaves the app at start, other than DoH and lists the user enabled | Emulator: `hostservers.py` DNS log, or the app's own activity log, after a fresh start with protection off |

## Migration

- `MigrationTest`: 4→5 and 1→5 with `MigrationTestHelper` and the exported schemas.
- In-place upgrade: install the M4 build (`b5419f8`) on the emulator, add rules, lists, two profiles, an allowance, activity; install the M5 build over it. Check `user_version` 5, every row kept, filtering unchanged, the allowance still active until its end.

## Performance (same method as M4, `docs/m4/validation.md`)

| Measure | Budget | Script |
|---|---|---|
| DNS median, firewall off, 120 + 120 names, alternating builds, 3 rounds | ±1 ms of M4 (blocked); upstream reported with the same caveat if Wi-Fi noise dominates | `testing/dns-latency.sh` |
| DNS median during a background list compile | blocked ≤ M4 + 1 ms | `dns-latency.sh` while `jobscheduler run -f` |
| `Filter.decide` best of 21 | < 2,000 ns | `FilterTest` benchmark |
| Background idle CPU, 6 × 60 s | ≤ 0.5 % mean; report "not demonstrated" if M4 in the same session also misses | `testing/bench.sh` |
| Background PSS after `bench.sh` and after 6 min | ≤ 60 MB ceiling; ≤ 53 MB plan; **45 MB target reported as unmet** unless measured below | `testing/bench.sh` |
| Background PSS 6 min after a background update | within 1 MB of before | `dumpsys meminfo` |
| Tunnel start time (log line to `ON`) | lower than M4 if LP-2 lands | logcat timestamps |

If the S20's Wi-Fi is slow, use `MIB=1` and say so, as in M4. The 64 MiB firewall-CPU comparison owed by M4 is run first if the network allows.

## Carried over from M4 (run in M5 validation, reported separately)

- R7 manual check with Google test ads in a never-shipped app.
- Device tests for the opt-in ad notice and its "Allow 15 min" action, and for the Quick Settings tile.
- DNS latency with an allowance active on a release build.
- Firewall CPU per MiB and idle CPU on faster Wi-Fi, 64 MiB downloads.
- `AppFlowTest` and `ProtectionTest` on the S20: run, and report pass, fail or flaky.
