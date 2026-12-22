# M5 execution plan

Status: proposal, waiting for the owner's decisions D1–D18 (`README.md`). **M4 post-merge validation must finish before any M5 implementation starts.** Spikes may start earlier only if they do not use the emulator or the S20 while M4 validation runs on them.

Working model, as in M3 and M4:
- `main` is the integration target; `m5/main` is the integration branch, in its own worktree.
- Each lane has its own branch and worktree and commits per task.
- No push, deployment or merge into `main` without the owner's approval.

## Dependency graph

```
S-M memory baseline ─┐
S-F filter compile ──┼─▶ Task 0 (foundation) ─┬─▶ LU updates ─────┐
S-A alarms ──────────┘                         ├─▶ LA automation ──┤
                                               ├─▶ LB backup ──────┼─▶ I5 integration + validation
S-W SSID (optional, report only) ──▶ D7        ├─▶ LP compile fix ─┤
                                               └─▶ LR release ─────┘   (LR's owner actions run in parallel)
```

Critical path: S-F, Task 0, LP, LU, I5. LP must land before LU's background job is enabled, because an unattended update without LP recompiles every category.

## Spikes (throwaway code on `spike/m5-*`; only the reports are kept, in `docs/m5/spike-*.md`)

| Spike | Question | Device | Go / no-go | Effort |
|---|---|---|---|---|
| **S-M** memory baseline | Where do the 59.7 MB go? `dumpsys meminfo` categories and a heap dump of a release build in the background, firewall on and off | S20, read-only | Report only. Feeds D17. | 1 day |
| **S-F** filter compile | (1) One-collector service change: does `FirewallTest.turningTheFirewallOffBringsBackM1` pass 5 of 5? (2) Time and PSS for a background recompile of the default list and of one ~1M-domain list, with DNS latency measured during it. (3) Does a per-category cache keep only one compile per changed category? | Emulator, then S20 | Go if 5/5 passes, blocked-lookup median during a compile ≤ M4 + 1 ms, and PSS back within 1 MB 6 min later. Otherwise LP keeps the double compile and LU ships with "Wi-Fi + charging" constraints only. | 1.5 days |
| **S-A** alarms | How late is `setWindow(RTC_WAKEUP, t, 10 min)` with the screen off, and in forced idle on the emulator (`dumpsys deviceidle force-idle`, then `unforce`)? On the S20, a natural screen-off run only. | Emulator; S20 without changing settings | Go if median lateness ≤ 10 min screen-off and a screen-on recompute fixes the state within 2 s. | 0.5 day |
| **S-W** SSID (optional) | From a `systemExempted` VPN service in the background, is the SSID readable with `ACCESS_FINE_LOCATION` only, or is `ACCESS_BACKGROUND_LOCATION` needed? What does Android show the user? | Emulator only, unless the owner agrees to an S20 run | Report only. Feeds D7. No production code. | 0.5 day |

## Task 0: foundation (single owner, about 4 h)

| Item | Detail |
|---|---|
| Database version 5 | Columns and `profile_schedule` from `architecture.md`; `AutoMigration(4, 5)`; exported `schemas/5.json` |
| DataStore keys | `auto_update`, `update_interval_hours`, `update_unmetered_only`, `manual_profile_until` in `Settings` |
| Shared API stubs | `FilterRepository.replaceContent(...)` (internal), `ScheduleRepository` with CRUD, `Backup` model classes |
| Migration test | 4→5 and 1→5 with `MigrationTestHelper`; emulator in-place upgrade from a real M4 build |

Exit: build green; every M1–M4 unit and `:core:data` device test green; M4 data kept.

## Lanes and file ownership

| Lane | Owns (writes) | Reads |
|---|---|---|
| **LP** compile fix | `core/data/.../FilterRepository.kt` (the `filter` flow and compile cache only), `vpn/.../AdZeroVpnService.kt` (filter collection only), `FilterRepositoryTest.kt` | S-F report |
| **LU** updates | `engine/.../ListFetch.kt` + test, `core/data/.../ListUpdater.kt` + test, `vpn/.../ListUpdateJob.kt`, `vpn` manifest entry for the job, `feature/filters/**` | `FilterRepository.replaceContent` from Task 0 |
| **LA** automation | `engine/.../Schedule.kt` + test, `core/data/.../ScheduleRepository.kt` + test, `vpn/.../ScheduleReceiver.kt`, `vpn/.../RestoreReceiver.kt`, `feature/firewall/**/Schedule*.kt` | `ProfileRepository` |
| **LB** backup | `core/data/.../Backup*.kt` + tests and `src/test/resources/backup/**` (the malformed corpus), DAO bulk methods in a new `BackupDao.kt`, `feature/settings/**` | all entities (read) |
| **LR** release | `app/build.gradle.kts` (signing, version), `gradle/wrapper/gradle-wrapper.properties`, `LICENSE`, `NOTICE`, `CHANGELOG.md`, `fastlane/**`, `README.md` | — |
| **I5** integration | `app/src/main/**` (routes, view models, manifest), `ProfileRepository.kt` (manual override), the service's screen-on hook, `docs/m5/validation.md` | all |

Conflict rules:
- `Database.kt` and `schemas/` belong to Task 0. A later schema change goes through I5.
- `FilterRepository.kt` belongs to LP. LU uses only `replaceContent`, added in Task 0.
- `AdZeroVpnService.kt` is touched by LP (filter collection) and I5 (screen-on hook), in that order.
- `RestoreReceiver.kt` belongs to LA.
- `vpn/src/main/AndroidManifest.xml`: LU adds the job, LA adds the receiver; I5 merges if both land together.

## Tasks

### LP: compile fix (about 1 day, after S-F)

- **LP-1** Per-category cache in `FilterRepository.filter`. Test: updating one ADS list compiles ADS only (count compiles through a test hook).
- **LP-2** One collector in the service, only if S-F was a go. Rerun `FirewallTest` 5 times on the emulator and 3 times on the S20.
- **LP-3** `stage` stops building a full `DomainSet` just to count; it counts unique hashes in the same pass that later builds the set, or counts lines and lets the compile reject empty sets. Smallest correct change chosen in the PR.

### LU: scheduled updates (about 2 days)

- **LU-1** `ListFetch`: conditional GET, 304, 200 with and without validators, 4xx/5xx, timeout, oversize, truncated body. `MockWebServer` with `okhttp-tls` for HTTPS.
- **LU-2** `ListUpdater`: the mutex, the 50 % plausibility rule, `checkedAt`/`lastError`, SHA-256 skip.
- **LU-3** `ListUpdateJob`: schedule and cancel with the switch; constraints from settings.
- **LU-4** Filters UI: switch, interval, Wi-Fi-only, per-list status. Copy follows rule 1: no "up to date" unless the last check succeeded.

### LA: time schedules (about 2.5 days, after S-A)

- **LA-1** `Schedule.activeAt`: table tests for overlapping schedules (the later-created one wins **[proposal]**), ranges across midnight, DST forward and back, a time-zone change, manual override until the next boundary.
- **LA-2** `ScheduleRepository` and the receiver; re-arm on boot, update, time and zone changes.
- **LA-3** Editor screen under Profiles; empty state; the lateness copy.

### LB: backup and restore (about 2.5 days)

- **LB-1** `Backup` model and `BackupCodec.write`.
- **LB-2** `BackupCodec.parse` with every check from `research.md` Q4; the malformed corpus (see `test-plan.md`).
- **LB-3** `BackupRepository.apply`: one transaction; DataStore after; list downloads after commit.
- **LB-4** Settings UI: export, restore, summary dialog, error list.

### LR: release (about 1.5 days of engineering, plus owner actions)

- **LR-1** Signing config from environment variables; version 0.5.0 / 5000.
- **LR-2** Wrapper checksum; verify the committed wrapper JAR against Gradle's published SHA-256.
- **LR-3** Reproducibility check: build the release twice from clean checkouts in two directories; compare with `diffoscope` or `apksigcopier compare` **[tool choice is an assumption]**. Fix path or timestamp leaks, starting with the native library.
- **LR-4** `LICENSE` (per D13), `NOTICE`, `CHANGELOG.md`, `fastlane` metadata.
- **Owner actions (not engineering):** create and store the release key; choose the licence; register for developer verification and register `app.adzero`; open the fdroiddata merge request.

### I5: integration and validation (about 2 days)

- Routes and view models; the manual-override wiring; the screen-on hook.
- Full unit and device suites on the emulator; the M5 subset on the S20.
- Performance reruns with the M4 method; `docs/m5/validation.md` with every number, including the ones that miss.

## Estimates

| Block | Effort |
|---|---|
| Spikes S-M, S-F, S-A (S-W optional +0.5) | 3 days |
| Task 0 | 0.5 day |
| LP | 1 day |
| LU | 2 days |
| LA | 2.5 days |
| LB | 2.5 days |
| LR (engineering) | 1.5 days |
| I5 | 2 days |
| **Total, one engineer** | **about 15 days**; about 8–9 elapsed days with LU, LA, LB and LR in parallel after Task 0 |

Estimates assume the S20 and the emulator are free. The M4 sessions lost time to Wi-Fi noise and USB drops; add a day of slack for device work.
