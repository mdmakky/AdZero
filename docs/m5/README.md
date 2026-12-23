# M5: automation, backup and release

Status: **approved for implementation** by the owner on 23 December 2026. Implementation runs on `m5/main` (from `b5419f8`, with this research merged). The research branch `m5/research` is kept as written. M4 post-merge validation finished before implementation started.

## Approval (23 December 2026)

All decisions D1–D19 below are approved as recommended, with these choices and changes:

| Decision | Approved direction |
|---|---|
| D4 | Reject an update when the new domain count is below 50 % of the previous count. **Added:** a safe manual recovery path for a legitimate reduction (the user can accept a smaller list for that one list, explicitly). |
| D13 | Licence: **GPL-3.0-or-later**. |
| D14 | The owner creates and stores the offline release key and completes Google developer verification. Engineering never generates, requests, stores or commits the key or its passwords. A step-by-step guide is prepared once release signing is ready. |
| D19 | **Changed:** investigate F-Droid reproducible-build requirements first, then decide the distribution route. |

Conditions:
- Phase order: spikes S-M, S-F, S-A (S-W optional, emulator only) with published reports; Task 0 (additive v4 to v5 migration, tested from real M4 data); the compile fix (LP) before automatic updates are enabled; then lanes LU, LA, LB, LR in parallel worktrees.
- If S-F is a no-go for one compile in the service, LP follows the documented safe alternative. No tunnel-start regression to save a compile.
- Budgets are not relaxed. 45 MB: not met. 60 MB ceiling: must not be exceeded. Idle CPU ≤ 0.5 % and upstream DNS ±1 ms: not proven in M4. The 64 MiB firewall CPU comparison is pending.
- No automatic update without opt-in. No unbounded queues or state. No blocking network on the main thread.
- `ProfilesTest.defaultForOtherAppsAppRulesAndDomainRules` is a known pre-existing M3 failure, tracked separately.
- The M4 pending checklist stays open: Google test ads (R7), S20 ad notice test, Quick Settings tile test, DNS latency with an allowance active, 64 MiB firewall CPU and idle CPU on faster Wi-Fi.
- No push, no merge into `main` without approval, no branch or worktree deletion.

## Summary

The spec leaves three modules for M5 (`PRODUCT_SPEC.md:35-50`):
- **#5 scheduled list updates:** "A failed update keeps the old list".
- **#11 profile automation:** "Switching a profile takes effect without a restart".
- **#12 backup and restore:** "Restore rejects malformed files without changing settings".

The spec also expects the release work (`PRODUCT_SPEC.md:20`): direct APK, F-Droid, and Google developer verification.

Most of the machinery exists:
- A list update already downloads to a temp file and swaps it in, keeping the old one on failure.
- A profile switch is one DataStore write that the running tunnel follows.
- Rules are keyed by package name, so they move between devices.

What is missing: a scheduler, schedules, a file format, release plumbing, and a licence. The repository has **no `LICENSE` file**, which blocks F-Droid.

The main technical risk is memory, not features. Background PSS is 59.7 MB against a 60 MB ceiling, and every unattended list update today recompiles every list. **The 45 MB target is unmet** and stays recorded as unmet.

## Performance constraints (unchanged)

| Measure | Budget | M4 (S20) |
|---|---|---|
| DNS median | ±1 ms of M4 | blocked met; upstream **not demonstrated** |
| `Filter.decide` best of 21 | < 2,000 ns | 664 ns |
| Background idle CPU | ≤ 0.5 % mean | 0.64 %, **not demonstrated** |
| Background PSS | ≤ 60 MB ceiling, ≤ 53 MB plan | 59.7 MB |
| Background PSS target | 45 MB | **unmet** |

## Recommended scope

| Priority | Item | Why |
|---|---|---|
| **Must** | Spikes S-M (memory baseline), S-F (filter compile), S-A (alarm lateness) | Answer the feasibility questions before code |
| **Must** | Per-category compile cache (LP-1) | Without it, every scheduled update recompiles all lists |
| **Must** | Scheduled list updates, opt-in, with status in the UI | Spec #5 |
| **Must** | Time-based profile schedules, inexact, with manual override | Spec #11 |
| **Must** | Backup export and all-or-nothing restore | Spec #12 |
| **Must** | Licence, signing config, version, wrapper checksum, changelog, F-Droid metadata | Release; the owner's actions in D13–D14 |
| Should | One filter collector in the service (LP-2), if S-F is a go | Removes the known double compile |
| Should | Reproducibility check (LR-3) | Lets F-Droid ship the developer-signed APK |
| Should | Quick Settings tile and ad-notice device tests | Debts from M3 and M4 |
| Later | Wi-Fi network (SSID) triggers | Needs location, probably background location (D7) |
| Later | Encrypted backup | D10 |
| Later | PSS reduction work toward 45 MB, beyond measuring | Depends on what S-M finds (D17) |
| Later | Stabilising `AppFlowTest` / `ProtectionTest` on the S20 | Root cause unknown since M2 |
| Rejected | Location (geofence) triggers | Play Services or background location; battery; privacy (D8) |
| Rejected for M5 | In-app update check | Would contact a server on a timer (D15) |

Estimated effort: about 15 engineer-days, 8–9 elapsed with parallel lanes (`execution-plan.md`).

## Decisions for the owner

Each decision can be approved or rejected on its own. "Rec." is the recommendation.

| # | Question | Options | Rec. |
|---|---|---|---|
| **D1** | M5 scope | (a) The "Must" rows above; (b) also SSID triggers; (c) updates and backup only | **(a)** |
| **D2** | Scheduler for list updates | (a) JobScheduler, as `WatchdogJob` already does; (b) WorkManager (new dependency, own database, more memory) | **(a)** |
| **D3** | Automatic updates default and period | (a) Off until the user turns it on; weekly when on; (b) on by default, weekly; (c) daily | **(a)**: an unattended request to the list host is a network contact the user should choose. Offer it once on the Filters screen. |
| **D4** | Plausibility rule for downloaded lists | (a) Reject under 50 % of the old count; (b) no rule; (c) a stricter 80 % | **(a)**. A manual update can still override. |
| **D5** | Alarm precision | (a) Inexact `setWindow`, 10 min, plus screen-on recompute; (b) exact alarms with the user-granted "Alarms & reminders" permission | **(a)**. Profiles are not a security boundary. |
| **D6** | Manual switch while a schedule is active | (a) Holds until the next boundary; (b) holds until the user resumes the schedule; (c) the schedule always wins | **(a)** |
| **D7** | Wi-Fi network (SSID) triggers | (a) Build now with fine + background location; (b) spike S-W on the emulator only, decide after; (c) drop | **(b)**. No production code in M5. |
| **D8** | Location triggers | (a) Reject; (b) defer | **(a)**: needs Play Services (forbidden on F-Droid) or background location polling |
| **D9** | Backup contents | (a) Settings, rules, list descriptors, profiles, app and domain rules, reward choices, schedules; no logs, statistics, ad sessions, allowances or list files; (b) also file-imported list contents | **(a)** |
| **D10** | Backup encryption | (a) Plain JSON with a clear warning; (b) optional passphrase (AES-GCM, platform crypto) | **(a)** in M5, (b) as a later candidate |
| **D11** | Restore mode | (a) Replace everything in the file's scope, after a summary dialog; (b) merge | **(a)**: one meaning, easy to test as all-or-nothing |
| **D12** | Android system backup | (a) Keep `allowBackup="false"` and exclude everything from cloud and device transfer, as now; (b) allow device transfer of settings | **(a)** |
| **D13** | AdZero's licence (**owner action, blocks F-Droid**) | (a) GPL-3.0; (b) Apache-2.0; (c) MIT. All are compatible with lwIP (BSD-3), StevenBlack (MIT) and Hanken Grotesk (OFL) as bundled today. | Owner's choice. GPL-3.0 matches most F-Droid privacy tools and the HaGeZi presets; Apache-2.0 is more permissive. No legal advice is given here. |
| **D14** | Release key and developer verification (**owner action**) | (a) Owner creates an offline release key now and registers `app.adzero` for developer verification before the first public release; (b) wait | **(a)**. Personal or organisation account (organisations need a D-U-N-S number) is the owner's call. |
| **D15** | In-app update check | (a) None; an "About" link to the release page; (b) opt-in check; (c) on by default | **(a)** |
| **D16** | targetSdk | (a) Stay at 36; (b) move to 37 (local network permission) | **(a)** |
| **D17** | Memory work in M5 | (a) Measure only (S-M), plus the compile fixes; (b) also a reduction lane toward 45 MB, scope set after S-M | **(a)**, then decide (b) from the S-M report |
| **D18** | Versioning | (a) `0.5.0`, versionCode 5000, +1 per patch; (b) `1.0.0` for the first public release | **(a)** until the owner calls a 1.0 |
| **D19** | F-Droid signing | (a) Developer-signed via reproducible builds (one signature on both channels); (b) F-Droid signs its own build | **(a)** if LR-3 reproduces; else (b) |

## Pending owner actions (not engineering)

1. Choose the licence (D13).
2. Create and store the release key (D14).
3. Register for developer verification and register `app.adzero` (D14). Verification started in four countries on 2026-09-30 and goes global in 2027.
4. Open the fdroiddata merge request after LR-3.
5. Agree, per test run, to any S20 setting change (location for S-W, if wanted).

## Still pending from M4

R7 manual check; device tests for the ad notice and the Quick Settings tile; latency with an allowance active; firewall CPU and idle CPU on faster Wi-Fi with 64 MiB downloads. These run in M5 validation and are reported separately.

## Documents

- [owner-decisions.md](owner-decisions.md): decisions after the first S20 measurements (C-1, 32-bit, D19 route A, schedules, restore) and the merge condition.

- `research.md`: findings per research question, evidence and assumptions marked.
- `architecture.md`: components, data flow, database version 5, budgets.
- `execution-plan.md`: spikes, lanes with file ownership, estimates.
- `test-plan.md`: acceptance criteria and the test matrix.
- `risks.md`: risks, likelihood, impact, mitigation.
