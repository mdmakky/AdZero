# M4 execution plan

Status: proposal, waiting for the owner's approval of R1–R10 (`README.md`).

Same working model as M3:
- `main` is the integration target;
- `m4/main` is the integration branch, in a worktree;
- each lane works on its own branch and worktree, and commits each task;
- no push or deployment without approval.

## Dependency graph

```
Task 0 (foundation) ──┬──▶ E4 engine ──┬──▶ V4 service ──┐
                      │                │                 ├──▶ I4 integration + validation
S2 spike ─────────────┼──▶ (E4-3)      │                 │
                      ├──▶ D4 data ────┘                 │
                      ├──▶ UR UI (on fakes, then real) ──┤
                      └──▶ T4 test lab (probe C) ────────┘
```

**Critical path:** Task 0, then E4, V4 and I4. S2 must finish before E4-3 (the allowance step). UR and T4 run in parallel from the start of the lanes.

## Task 0: foundation (single owner, about 4 h)

| Item | Detail |
|---|---|
| Database version 4 | Entities `AdSession`, `AdSessionDomain`, `AdAllowance`, `RewardApp`, plus `AutoMigration(3, 4)` and the exported `schemas/4.json`. DAO interfaces only, with the queries the screens need. |
| Engine types | `AdFamily`, `AdRole`, `AdFinding`, `Confidence`. `Verdict.liftable`. The `Allowances` holder with `DnsEngine.setAllowances(map)`, which does nothing yet. |
| Module | `:feature:reward` with an empty screen, a `MainActivity` route stub and a Home row behind the reward routes |
| Migration test | `MigrationTest` 3 to 4 (helper), and an emulator upgrade of a real M3 install |

Exit: build green, all M1–M3 tests green, v3 data kept after the upgrade.

## S2: spike, half a day, in parallel with Task 0

Questions and the go/no-go rule are in `README.md`. Code lives on `spike/m4-allowance` and is thrown away. Only the report `docs/m4/spike-s2.md` is kept.

## Lanes and file ownership

| Lane | Owns (writes) | Reads |
|---|---|---|
| E4 engine | `engine/src/**/Ad*.kt`, `engine/src/**/Filter.kt`, `engine/src/**/DnsEngine.kt`, engine tests | — |
| D4 data | `core/data/src/**/AdActivity.kt`, `AllowanceRepository.kt`, `RewardAppSettings.kt`, `RewardModels.kt`, their tests | Task 0 entities |
| V4 service | `vpn/src/**/AdZeroVpnService.kt`, `vpn/src/**/Allowances*.kt`, `vpn` strings, `firewall/**/DnsGate.kt` (only if needed) | E4, D4 APIs |
| UR UI | `feature/reward/**`, `docs/m4/screens/` | D4 read models (fakes until D4 lands) |
| T4 test lab | `testing/probe/**` (new `adsdk` op), `testing/hostservers.py` (ad-creative path), `app/src/androidTest/**/RewardTest.kt` | — |
| I4 integration | `app/src/main/**` (routes, `RewardViewModel`, wiring), `docs/m4/validation.md` | all |

Conflict notes:
- `Database.kt` and `schemas/` are owned by Task 0 only. A later schema change goes through I4.
- `MainActivity.kt` is touched by Task 0 (stub) and I4 only.
- `DnsEngine.kt` is touched by E4 only. V4 calls its API.

## Tasks

### E4: engine (about 8 h)

- **E4-1: catalog.** `AdNetworks` with the 11 families from `research.md` §1, each with a source URL. Tests: suffix matching (`a.b.applovin.com` matches, `notapplovin.com` does not) and roles.
- **E4-2: classifier.**
  - `AdClassifier`: sessions with a 30 s gap, the 256-UID cap, and the confidence rules in `architecture.md`.
  - Table-driven tests, one per rule, plus unknown UID, mixed families and a lookup at exactly 30 s.
- **E4-3: allowance in the filter path (after S2).**
  - `Verdict.liftable`; precedence: rules, then allowance, then lists.
  - After S2, option R2(b): `resolve` never waits for the asker. With the firewall off, any allowance lifts for every app (key `DnsEngine.ALL_APPS`). With the firewall on, allowances are per UID, because the asker is known before the lookup. (The original plan had a 50 ms wait for the asker; S2 rejected it, see `spike-s2.md`.)
  - TTL 0 on answers given under an allowance, and on liftable blocks while any allowance exists (R9).
  - Tests: user block beats the allowance, MALWARE is never lifted, another UID stays blocked with the firewall on, an expired entry stays blocked.
  - The `FilterTest` benchmark stays below 2,000 ns.

### D4: data (about 8 h)

- **D4-1: `AdActivity` consumer.**
  - Its own channel, a 2 s batch and the UID read at batch time, as `PrivacyStats` does.
  - It writes sessions and domains in one transaction and honours `logActivity`.
  - `EventLog.clear()` also clears the ad tables.
- **D4-2: `AllowanceRepository`.**
  - `allow`, `revoke`, and an `active` flow keyed by UID. The package name is resolved to a UID through the existing app lookup.
  - Expired rows are deleted.
  - Tests use a fake clock.
- **D4-3: `RewardAppSettings`.**
  - `monitor` and `notify` per package.
  - An app with `monitor` off is classified but never stored.
- **D4-4: retention.** 30 days and at most 5,000 sessions, trimmed in the write transaction. Tests cover both limits.

### V4: service wiring (about 5 h; needs E4-3 and D4-2)

- **V4-1:** collect `AllowanceRepository.active`, then call `engine.setAllowances`. One `delay` until the next expiry, then recompute.
- **V4-2:** feed `AdActivity.record(event)` beside the existing `stats.record`. Launch `AdActivity.writeQueued()` with the other writers.
- **V4-3:** the notification channel "Ad blocked in an app", the rate limit and the "Allow 15 min" action (a `BroadcastReceiver` in `:vpn` that calls `AllowanceRepository.allow`). Skipped while AdZero is in the foreground.

### UR: reward UI (about 10 h)

- **UR-1:** Overview: allowances with a countdown, activity by app, the "App not recorded" row, and the "How this works" page.
- **UR-2:** App screen: allow with a duration choice, the session list, and the per-app toggles.
- **UR-3:** Session screen: facts, then the domain table with the list or rule, then the inference and its confidence.
- **UR-4:** Ad network lab: an app picker, and a verdict table from a `(host, uid) -> verdict` lambda.
- **Tests and screenshots:** Compose tests for each screen on fakes; copy rules checked by a test that no string contains "reward detected", "earned" or "verified". Screenshots, dark and light.

### T4: test lab (about 6 h)

- **T4-1: probe `adsdk` op.** It looks up a configured set of names, records which ones resolved, and if the "ad request" name resolved, downloads a test creative from `hostservers.py` by IP. It prints `loaded=true|false`. Details in `test-plan.md`.
- **T4-2: test data.** Names under a test-only zone, made blocked by a test list. A trace corpus for false-positive and false-negative checks of the classifier.

### I4: integration and validation (about 8 h, then device time)

- **I4-1:** `RewardViewModel` and routes, plus links from Home and from Privacy app detail.
- **I4-2:** `RewardTest` device suite (`test-plan.md`), run on the emulator and the S20.
- **I4-3:** the performance runs (`architecture.md` budgets) and the R7 manual check, if approved.
- **I4-4:** `docs/m4/validation.md`, merge `m4/main` into `main` after the owner approves.

## Acceptance criteria for M4

1. **Migration:** a real M3 install upgrades to version 4 with its data kept, and filtering unchanged.
2. **A blocked ad load is explained:** a probe app's simulated ad SDK is blocked, and within 5 s the app's screen shows an ad activity with "probably did not load", High confidence, the right family and the blocking list.
3. **Allowance:**
   - after "Allow ads for 15 min", the same probe loads its test creative in both modes (firewall on and off);
   - the other probe stays blocked;
   - after expiry, the first probe is blocked again.
4. **Precedence:** a user block rule on the same domain stays blocked during an allowance. A MALWARE-listed name is never lifted.
5. **Privacy:**
   - with "Keep activity" off, nothing is stored;
   - "Clear" empties the ad tables;
   - no payload or URL is ever stored.
6. **M1–M3:** every existing unit and device test passes. DNS latency, firewall CPU, idle CPU and PSS stay within the budgets in `architecture.md`. The 45 MB PSS target stays documented as unmet.
7. **Copy:** no string claims a reward was detected, verified, earned or guaranteed.

## Effort and critical path

| Part | Hours |
|---|---|
| Task 0 | 4 |
| S2 | 4 |
| E4 | 8 |
| D4 | 8 |
| V4 | 5 |
| UR | 10 |
| T4 | 6 |
| I4 | 8, plus about 4 of device validation |
| **Total** | **about 57 h** of work |

The critical path is Task 0, E4, V4 and I4, about 29 h including device validation, because the other lanes run in parallel. Lane count: 5 worktrees (E4, D4, UR, T4, and V4 after E4 and D4), plus the S2 spike branch.

## Risks

| Risk | Effect | Response |
|---|---|---|
| S2 shows Android caches TTL 0, or the wait exceeds 2 ms | A per-app allowance leaks to other apps, or slows lookups | Fall back to R2(b) (all apps while the firewall is off), and say so in the UI |
| SDKs reach ads without new lookups (cache, hard-coded addresses) | Missed sessions, and an allowance seems to do nothing for a minute | "How this works" explains it. Count misses in validation; never claim completeness. |
| Catalog goes stale | Lower confidence; unlisted hosts show as "Unlisted ad host" | Update the catalog each release; ADS-list matches still count, at Low confidence |
| Notification spam | User turns notifications off | Off by default; rate limit |
| Users read "Allow ads" as "AdZero gets the reward" | Trust | Copy rules; the allow sheet says "The app's own ad will play. AdZero does not grant rewards." |
