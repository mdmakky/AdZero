# M3 execution plan

Base: `main` at `2576911`. Work happens on `m3/main`, branched from `main`. Lanes run in their own worktrees (`m3/<lane>`) and merge into `m3/main`. `main` changes only when the owner approves.

Rules carried over from M2:
- Commit per task.
- M1 and M2 behaviour stays unchanged unless a task says otherwise.
- No push, no deploy.
- Agents never edit files another lane owns. Shared files change only in Task 0 or in the integration lane.

## Dependency graph

```
Task 0 (skeleton, interfaces, migration v3, decisions applied) ─┬─► E3 engine ──────┐
                                                                ├─► D3 data ────────┼─► V3 vpn wiring ─► I3 integration ─► I3-V validation
S1 spike: DNS UID in M1 mode, self-test name ──────────────────┼───────────────────┘        ▲
                                                                ├─► UP privacy UI (on fakes) ──┤
                                                                └─► UF profiles UI (on fakes) ─┘
```

**Critical path:** Task 0 → E3 → V3 → I3 → I3-V. S1 runs in parallel with Task 0 and must finish before V3-1.

## Task 0: foundation (single owner, before the lanes)

- Create `m3/main` from `main`.
- Record the owner's answers to decisions D1–D8 in `docs/m3/README.md`.
- Add the `:feature:privacy` module skeleton. Register it in `settings.gradle.kts`, the only edit to that file.
- Land the shared interfaces as compiling stubs that later tasks fill in:
  - `Category`, `Verdict` and `DnsEvent(…, category, uid)` in `:engine`;
  - the read models of `PrivacyStats` and `ProfileRepository` in `:core:data`;
  - `CheckResult` and `ScoreResult`.
- Land the v3 entities, `3.json` and `MigrationTest` cases. The migration is one piece of work, so no lane edits `Database.kt` afterwards except D3.
- Acceptance: everything compiles; existing tests are green (89 unit tests); the migration tests pass on the emulator.

## S1: spike, time-boxed to half a day

Questions:
1. In M1's DNS-only mode, does `getConnectionOwnerUid` on the DNS packet's 5-tuple return the app's UID?
2. How often does a lookup run in parallel with resolution miss because the socket closed first, for both cache hits and upstream answers?
3. Does the parallel lookup add measurable DNS latency?
4. Does Android's resolver forward a `.invalid` self-test name to the tunnel, or answer it itself?

Method:
- Probe lookups on the emulator and the S20: 200 names, half of them cached.
- Throwaway code on `spike/m3-dns-uid`. Nothing is merged.

Output: a short report in `docs/m3/spike-s1.md` and the D7 decision. If attribution in M1 mode is unreliable, per-app DNS insights ship for firewall mode only, and the UI says so.

## Lanes and file ownership

| Lane | Owns (may edit) | Must not edit |
|---|---|---|
| **E3** engine | `engine/src/**` | everything else |
| **D3** data | `core/data/src/**`, `core/data/schemas/**` | `Database.kt` entities beyond Task 0 without coordination |
| **V3** service | `vpn/src/**`, `firewall/src/main/kotlin/**/DnsGate.kt`, `firewall/src/main/kotlin/**/FirewallSession.kt` (UID pass-through only) | `firewall/src/main/cpp/**` (no native changes in M3) |
| **UP** privacy UI | `feature/privacy/**`, `feature/filters/**` (category picker and presets) | `app/**` |
| **UF** profiles UI | `feature/firewall/**` (profile screens and chip), `feature/home/**` (chip and Privacy row) | `app/**` |
| **I3** integration | `app/**`, `app/src/androidTest/**`, `testing/**`, `docs/m3/**` | lane-owned files, except reviewed fixes |

UI lanes build against the Task 0 read models with in-memory fakes in their own tests and previews. They never use fake data in production code.

## Tasks

### E3: engine (about 6 h)

- **E3-1: categories in the filter.**
  - `Filter(profileRules, globalRules, Map<Category, DomainSet>)` returns a `Verdict`, checking categories in the fixed order.
  - Tests: every order case; a profile rule beats a global rule, which beats a list; the most specific rule wins; no category for user rules or unlisted names.
  - A micro-benchmark: ≤ 2 µs median per name with 300,000 domains in 4 sets.
- **E3-2: DNS events carry UID and category.**
  - `DnsEngine.handle(query, uid)` reports `DnsEvent(…, category, uid)`, with the CNAME-cloak path labelled with the target's category.
  - Tests: cached answers keep the original category; FAILED and SERVFAIL events have no category.
- **E3-3: privacy score.**
  - `PrivacyScore.score(checks)`, with the weights in one table.
  - Tests: no number when any check is `CouldNotCheck`; `NotApplicable` checks are excluded from the total; and a weight-table snapshot test, so changes are deliberate.
- **E3-4: self-test zone.**
  - The engine answers the S1-chosen self-test name locally and reports it to a callback. It never forwards it upstream.
  - Test: no upstream call is made.

### D3: data (about 8 h)

- **D3-1: profiles repository.**
  - `ProfileRepository`: create from template, rename, duplicate in one transaction (app rules, domain rules, default), delete (switches to Default if the profile is active), set active, and the profile's domain rules.
  - Tests:
    - duplicate copies every row;
    - deleting cascades and switches away first;
    - Default can't be deleted;
    - a missing active ID falls back to Default (the existing M2 behaviour);
    - switching emits one new `FirewallPolicy`.
- **D3-2: categories.**
  - `Blocklist.category`. `FilterRepository` compiles per-category sets plus the active profile's rules, and recompiles on a profile switch.
  - Downloadable presets, as data only (name, URL, category, licence), per D1.
  - Tests: an existing list reads `GENERAL`; a switch recompiles; a preset add with a failed download leaves no enabled list (M1 rule).
- **D3-3: `PrivacyStats`.**
  - The writer is a bounded channel (`DROP_OLDEST`) with a 2-s batch, an upsert, a 30-day and 50,000-row trim, and the `logActivity` gate. It has an API 29 fallback without `ON CONFLICT`.
  - Read flows: totals by day and category, top domains, per-app data, and domain history.
  - Tests:
    - counts add up across batches;
    - day boundaries use local time;
    - the trim removes the oldest days first;
    - activity off writes nothing;
    - "Clear" empties every table;
    - a 10,000-event burst stays within the row budget and never blocks the caller.

### V3: service wiring (about 5 h; needs E3-2, D3-3 and S1)

- **V3-1: UID pass-through.**
  - Firewall mode: from `DnsGate` into `TunnelProcessor`.
  - M1 mode: the parallel lookup per S1 and D7.
  - Each `DnsEvent` goes to both `EventLog` and `PrivacyStats`.
  - Device test: probe A's and probe B's lookups are logged with their own UIDs in both modes. In M1 mode, the median latency of 100 cached lookups is unchanged within noise, compared with `main`.
- **V3-2: `DiagnosticsRunner`** with the checks in `architecture.md`, run on request. Tests: unit tests per check with fake inputs, plus one device run that expects these results:
  - the self-test passes while protection runs;
  - Private DNS hostname mode is detected;
  - lockdown off is reported.
- **V3-3: status.** `ProtectionStatus.activeProfile`, and the notification text. The firewall status is already exposed.

### UP: privacy UI (about 10 h)

- **UP-1:** the dashboard (hero, category split, top trackers, apps, live firewall section, empty and off states).
- **UP-2:** domain detail and app privacy detail; the category picker and presets in `:feature:filters`.
- **UP-3:** the diagnostics screen and the checklist on the dashboard.
- Compose tests:
  - every empty, off and could-not-check state renders without numbers;
  - a checklist with a `CouldNotCheck` item shows no score;
  - the ranges switch;
  - light and dark screenshots for review.

### UF: profiles UI (about 8 h)

- **UF-1:** the profile list, the new-profile templates and the editor (name, default, domain rules). App rules are edited through the existing firewall list, scoped to a profile ID.
- **UF-2:** the profile chip and switch sheet (Home, firewall header), and the switching snackbar.
- **UF-3:** duplicate and delete flows, including deleting the active profile.
- **UF-4 (stretch, D6):** the Quick Settings tile.
- Compose tests: create, rename, duplicate, delete, switch, and "Default can't be deleted".

### I3: integration (about 8 h, then validation)

- **I3-1:** wire the view models and routes in `:app`. Add the Home rows.
- **I3-2:** device tests, `PrivacyTest` and `ProfilesTest`, using the probes from `testing/probe`:
  - per-app DNS attribution in both modes;
  - a tracker-list lookup counted under `TRACKERS`;
  - switching profiles blocks probe A at once (no tunnel rebuild: the tunnel interface is unchanged) and survives a service restart;
  - per-profile domain rules apply within the 60-s TTL cap;
  - the dashboard numbers equal the database rows for a scripted burst;
  - activity off writes nothing.
- **I3-3:** regression: every M1 and M2 device test unchanged (14 on the emulator, `FirewallTest` on the S20).
- **I3-V: validation, written to `docs/m3/validation.md`:**
  - 3 green runs in a row on the emulator and the S20;
  - `testing/bench.sh` for PSS (≤ 60 MB in the background) and idle CPU (≤ 0.5 %);
  - DNS latency in M1 mode, compared with `main`;
  - a time-boxed (2 h) look at the app-icon cache's share of PSS.

## Acceptance criteria for M3

1. With a tracker list enabled, the dashboard shows the lookups that list matched, counted per category, and the numbers equal the `domain_stat` rows.
2. Per-app DNS insights show the right app for probe lookups, as proven by device test. Where attribution is not possible, the UI says "not recorded" and never guesses.
3. Every diagnostic check returns a measured result, "could not check" with a reason, or "not applicable" (spec module 9). The score is hidden while any check could not run.
4. Category lists can be switched independently (spec module 4).
5. Switching a profile takes effect without a tunnel restart (spec module 11). It survives a reboot and a VPN restart, and newly blocked apps lose their open connections at once.
6. Profiles can be created from a template, edited, duplicated and deleted; Default can't be deleted.
7. Statistics stay within 30 days and 50,000 rows; activity off stores nothing; "Clear" empties everything.
8. With protection on and no profile or category changes, M1 and M2 tests pass unchanged, DNS latency in M1 mode doesn't regress, and S20 background PSS stays ≤ 60 MB with idle CPU ≤ 0.5 %.
9. No payloads, URLs or new identifiers are stored. Everything stays on the device.

## Effort and critical path

| Work | Estimate |
|---|---|
| Task 0 | 3 h |
| S1 spike (parallel) | 4 h |
| E3 | 6 h |
| D3 | 8 h (parallel with E3) |
| V3 | 5 h |
| UP | 10 h (parallel, from the end of Task 0) |
| UF | 8 h (parallel, from the end of Task 0) |
| I3 + I3-V | 8 h + 4 h validation |
| **Total effort** | **about 56 h** |
| **Critical path** (Task 0 → E3 → V3 → I3 → I3-V) | **about 26 h**, if UP, UF and D3 finish inside it |

These are agent working hours, as in M2. Device runs on the S20 need the owner's phone and, for lockdown checks, their PIN.

## Risks

| Risk | Effect | Mitigation |
|---|---|---|
| DNS UID unreliable in M1 mode (S1) | Per-app insights only with the firewall on | S1 first; the UI states it; D7 |
| OEM `enforce_dns_uid` devices report every lookup as UID 1051 | Per-app insights empty on those phones | Detected (share of 1051 above a threshold) and explained on the dashboard |
| Tracker list licence (D1) | Can't bundle; legal exposure | Downloadable presets; licence shown; verify before shipping |
| Statistics write load | Battery and disk | 2-s batches, bounded channel, upsert, row cap; covered by a test |
| PSS grows with new screens and sets | Moves further from 45 MB | Budget ≤ 60 MB, bench gate in I3-V, icon-cache look |
| Score read as a security rating | Misleading users | Checklist framing, copy rules, no score with gaps |
| Profile switch while flows open | Surprise disconnects | M2 re-evaluation already proven; snackbar explains it |
| SQLite upsert missing on API 29 | Crash on Android 10 | Two-statement fallback; API 29 emulator test |
| Self-test name answered by Android | False "filter not in path" | S1 decides the name |
