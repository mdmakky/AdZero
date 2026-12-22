# M5 architecture

Status: proposal. Nothing here is built. Waits for the owner's decisions in `README.md`. Base: `main` at `b5419f8`.

M5 adds no packet path and no policy engine. It adds:
- a background job that updates lists, and a cheaper way to recompile them;
- schedules that call the existing profile switch;
- an export file and an all-or-nothing import;
- release plumbing.

Evidence for every claim below is in `research.md`, with file and line.

## Budgets (unchanged; every runtime change is held to them)

| Measure | Budget | M4 result (S20) |
|---|---|---|
| DNS median, firewall off | ±1 ms of M4 | blocked 7–9 ms met; upstream ±1 ms **not demonstrated** |
| `Filter.decide`, best of 21 | < 2,000 ns | 664 ns |
| Background idle CPU, 6 × 60 s | ≤ 0.5 % mean | 0.64 %: **not demonstrated** |
| Background PSS | ≤ 60 MB ceiling, ≤ 53 MB plan | 59.7 MB |
| Background PSS target | 45 MB | **unmet, and stays recorded as unmet** |

M5 rules that follow from the budgets:
- No new work on the DNS path. `Filter.decide` and `DnsEngine.resolve` are not changed.
- No new periodic wake-up while idle, other than one update job (at most daily) and one alarm per schedule boundary.
- No new library dependency in the app's runtime classpath.
- Background PSS after an update must return to within 1 MB of the value before it, 6 minutes later.

## Components

```
                 ┌──────────────── :vpn ─────────────────┐
JobScheduler ──▶ │ ListUpdateJob ──▶ ListUpdater (:core:data) ──▶ FilterRepository.replaceContent
                 │                                        │            │
AlarmManager ──▶ │ ScheduleReceiver ─▶ ScheduleRepository ─┼─▶ ProfileRepository.setActive (existing)
BOOT / TIME ───▶ │ RestoreReceiver (existing, re-arms)     │
                 └────────────────────────────────────────┘
                                                                        ▼
            FilterRepository.filter (per-category cache) ──▶ AdZeroVpnService: one collector ──▶ DnsEngine.filter

SAF document ──▶ BackupCodec.parse (pure) ──▶ Backup (immutable) ──▶ BackupRepository.apply (one Room transaction, then DataStore)
BackupRepository.export ──▶ BackupCodec.write ──▶ SAF document
```

### Scheduled list updates

| Piece | Module | New or changed | Notes |
|---|---|---|---|
| `ListFetch` | `:engine` | new, pure JVM | Conditional GET with OkHttp (already an `:engine` dependency). Input: URL, old ETag, old Last-Modified. Output: `NotModified`, `Fetched(file, etag, lastModified, sha256)`, or an error. Tested with `MockWebServer`. Keeps the 32 MB cap. |
| `ListUpdater` | `:core:data` | new | Runs one pass over enabled lists that have a URL. Holds a `Mutex` shared with the manual "Update" button, so two compiles never overlap. Rejects a file with under 50 % of the old count (D4). Records `checkedAt`, `lastError`. |
| `FilterRepository` | `:core:data` | changed | `update(id)` delegates to `ListUpdater`. New internal `replaceContent(id, staged, count, etag, lastModified, sha256)`: rename, then one row update. `filter` caches one `DomainSet` per category, keyed by the sorted `(id, updatedAt)` of its lists, and recompiles only changed categories. |
| `ListUpdateJob` | `:vpn` | new | `JobService` like `WatchdogJob`. ID 2. Periodic (D3), persisted, `NETWORK_TYPE_UNMETERED` by default, `setRequiresBatteryNotLow(true)`. Returns `jobFinished(params, wantsReschedule = false)`; failures wait for the next period. |
| `AdZeroVpnService` | `:vpn` | changed | Collects `filters.filter` once. The first value builds the engine; later values replace `engine.filter`. Removes the second compile per tunnel start. Must pass spike S-F first. |
| Filters screen | `:feature:filters` | changed | "Update automatically" switch with interval and "Wi-Fi only". Per list: last check, last result, "Using the list from <date>" after a failure. |

Atomic swap and keep-old (unchanged principle, M1): stage in a temp file in the same directory, validate, rename over `<id>.txt`, then update the row. Any failure before the rename deletes the temp file and leaves the list as it was.

### Profile automation (time only in M5)

| Piece | Module | New or changed | Notes |
|---|---|---|---|
| `ScheduleWindow`, `Schedules.activeAt(schedules, manualUntil, now: ZonedDateTime, outside)` | `:engine` | new, pure JVM | A schedule is: profile, days of week, start minute, end minute (may cross midnight). Returns the profile to switch to (null: leave the current one) and the next boundary. Higher id wins an overlap; Default outside every window; DST and zone rules in `lane-la.md`. A manual choice holds until the next boundary (D6). |
| `profile_schedule` table, `ScheduleRepository` | `:core:data` | new | CRUD; a `Flow` for the editor; `anyLive`; `state()`; `apply()` switches (no hold) and returns the next boundary. Edits end a manual hold. |
| `ScheduleReceiver`, `ScheduleAlarm` | `:vpn` | new | Fires on the alarm. `sync()`: `ScheduleRepository.apply()`, then arms the next boundary with `setAndAllowWhileIdle(RTC_WAKEUP, t, pi)` (inexact, no exact-alarm permission, D5). Changed from `setWindow` after spike S-A: `setWindow` waited for an idle exit in deep Doze. Never starts the VPN. |
| `RestoreReceiver` | `:vpn` | changed | Calls `ScheduleAlarm.sync()` on boot, app update, `TIME_SET` and `TIMEZONE_CHANGED`; restores protection on boot and update only. |
| Service hook | `:vpn` | changed | `ScheduleAlarm.follow()` in the tunnel scope: `sync()` at tunnel start, then on every screen-on through a runtime receiver registered only while a live schedule exists. Cheap: one table read and one comparison. |
| Manual override | `:core:data` | changed | `ProfileRepository.setActive(id, manual = true)` records `manualProfileUntil` = next boundary in DataStore (0 without schedules). Tile and app both go through it ([code] `ProfileTileService.kt:42`). The scheduler writes the profile directly and sets no hold. |
| Schedule editor | `:feature:firewall` | new screen | Under Profiles. Copy: "Switches within a few minutes of the set time, later if the phone is idle." |

Wi-Fi network triggers: not built. Spike S-W only (D7). Location triggers: rejected (D8).

### Backup and restore

| Piece | Module | New or changed | Notes |
|---|---|---|---|
| `Backup` model | `:core:data` | new | Immutable data classes: settings subset, rules, list descriptors, profiles with app and domain rules, reward app choices, schedules. |
| `BackupCodec` | `:core:data` | new | `write(Backup): String`, `parse(String): Result<Backup, BackupError>`. Uses `org.json` (platform). All validation is here, before any write. JVM tests use `org.json:json` as a test-only dependency. |
| `BackupRepository` | `:core:data` | new | `snapshot(): Backup` reads all stores. `apply(Backup)`: one `withTransaction` that deletes and inserts user rows, then one DataStore `edit`. Then starts list downloads in the background. |
| DAO additions | `:core:data` | changed | Bulk deletes and inserts for `rule`, `blocklist` (keeps id 1), `firewall_profile` (keeps id 1), `app_rule`, `profile_rule`, `reward_app`, `profile_schedule`. |
| Backup screen | `:feature:settings` | changed | "Export settings" and "Restore from file", a summary dialog before applying, an error list on rejection. |

What the file holds and what it excludes is in `research.md` Q4. Logs, statistics, ad sessions and allowances are never exported.

### Release

| Piece | Where | Notes |
|---|---|---|
| Signing config | `app/build.gradle.kts` | Reads keystore path and passwords from environment variables. Absent: release stays unsigned, as today. |
| Version | `app/build.gradle.kts` | `versionName 0.5.0`, `versionCode 5000` (D18). |
| Wrapper checksum | `gradle/wrapper/gradle-wrapper.properties` | `distributionSha256Sum` for 9.9.3. |
| Licence and notices | `LICENSE`, `NOTICE` at the root | Licence per D13; `NOTICE` lists lwIP, StevenBlack data, Hanken Grotesk. |
| Store metadata | `fastlane/metadata/android/en-US/` | Descriptions, changelog per version code, screenshots from `docs/m3/screens` and `docs/m4/screens`. |
| `CHANGELOG.md` | root | One section per release. |

## Database: version 4 to 5

All additive, so `AutoMigration(from = 4, to = 5)` with no spec, like 2→3 and 3→4.

| Change | Definition | Notes |
|---|---|---|
| `blocklist.etag` | `TEXT NULL` | From the last 200 response |
| `blocklist.lastModified` | `TEXT NULL` | Raw header value |
| `blocklist.sha256` | `TEXT NULL` | Of the installed file; skips a recompile when a server has no validators |
| `blocklist.checkedAt` | `INTEGER NOT NULL DEFAULT 0` | Last attempt, success or not |
| `blocklist.lastError` | `TEXT NULL` | `ImportError` name; null after success |
| `profile_schedule` (new) | `id INTEGER PK`; `profileId INTEGER NOT NULL` FK to `firewall_profile.id` ON DELETE CASCADE; `days INTEGER NOT NULL` (bit per weekday); `startMinute INTEGER NOT NULL`; `endMinute INTEGER NOT NULL`; `enabled INTEGER NOT NULL DEFAULT 1`; index `(profileId)` | Deleting a profile deletes its schedules |

DataStore keys (no migration needed; absent means default): `auto_update` (Boolean, default per D3), `update_interval_hours` (Long), `update_unmetered_only` (Boolean, true), `manual_profile_until` (Long, 0).

Migration tests: `MigrationTest` 4→5 and 1→5 with `MigrationTestHelper`; an in-place upgrade of a real M4 install on the emulator. Rules, lists, profiles, allowances, activity and statistics are kept; filtering unchanged.

## How M5 stays inside the budgets

| Feature | DNS path | Idle CPU | PSS |
|---|---|---|---|
| Scheduled updates | Unchanged. The old filter answers during a compile; the swap is one volatile write. | One job per period. A `304` costs one HTTPS request and no compile. | Compile peak ≈ old sets + 3 × N × 8 bytes, briefly (`research.md` Q2). Per-category cache means a typical update recompiles one category. Must return within 1 MB after 6 min (spike S-F measures). |
| Double-compile fix | Unchanged | Less CPU at each tunnel start | One compile's garbage less at each start |
| Schedules | Unchanged | One alarm per boundary; a screen-on recompute only if schedules exist | One small table; no resident cache |
| Backup | Unchanged | Only on user action | File capped at 1 MB; parsed objects freed after apply |
| Release | — | — | R8 already on; no change expected |

M5 must not use the 0.3 MB of headroom under the 60 MB ceiling for new resident state. Spike S-M measures where the 59.7 MB goes before any feature lands.

## Android limits that shape M5

- Doze defers jobs and normal alarms; a while-idle alarm fires at most once per 9 minutes per app. Schedules converge on the right state at the next trigger or screen-on.
- Exact alarms need user-granted "Alarms & reminders" on Android 13+ fresh installs. Not used.
- SSID needs fine location, the location toggle and probably background location. Not used in M5.
- Android's DNS cache keeps answers for up to 60 s (allowed) or 10 s (blocked) after a profile switch or list update. The UI does not say "instant" for domain changes.
- Lockdown: list downloads go through AdZero's own tunnel, as manual updates do today. To be tested under lockdown.
- targetSdk stays 36. New screens follow edge-to-edge and predictive back.
