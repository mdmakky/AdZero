# M4 architecture and data model

Status: proposal, waiting for the owner's decisions (`README.md`). Builds on `main` at `4a5efe9` (M3 merged).

M4 adds no policy engine and no new packet path. It adds:
- a classifier that runs on lookups AdZero already records;
- one more step in the existing `Filter` decision;
- a reward screen.

## What exists and is reused

| Piece | Where | M4 use |
|---|---|---|
| `Filter.decide(name)`: profile rules, then global rules, then category lists | `engine/Filter.kt` | One new step between the rules and the lists: an active per-app ad allowance |
| `DnsEvent(name, outcome, category, asker)`, with the UID read late through `Asker` | `engine/DnsEngine.kt`, `vpn/Askers.kt` | The classifier's input. The allowance step awaits the asker's UID, and only in a narrow case (below). |
| Batched consumers fed from the service, each with its own bounded channel and a 2 s batch | `EventLog`, `PrivacyStats`, `FlowLog` | `AdActivity` is a fourth consumer with the same pattern |
| `logActivity` switch, "Clear", and the retention of 30 days / 50,000 rows | `Settings`, `PrivacyStats` | Ad activity follows the same switch and "Clear" |
| `ProfileRule`, firewall rules keyed by package name | `Firewall.kt` | Per-app settings are keyed by package name too, so they survive a reinstall |
| Room `AutoMigration` and the exported schema | `Database.kt`, `schemas/` | Version 3 to 4 adds tables only |
| Probe apps with their own UIDs, `hostservers.py` | `testing/` | The simulated ad SDK (`test-plan.md`) |

## Data flow

```
DNS query ─▶ DnsEngine.resolve ─▶ Filter.decide ──(blocked by an ADS/GENERAL list?)──┐
                │                                                                    │ only if an
                │                                                                    │ allowance is active
                ▼                                                                    ▼
          DnsEvent (asker slot)                              await asker UID (≤ 50 ms) → allowed for this UID?
                │                                                                    │ yes: forward upstream,
                │                                                                    │ answer with TTL 0
                ├──▶ EventLog / PrivacyStats (unchanged)
                └──▶ AdActivity queue ──2 s batch──▶ AdClassifier (pure) ──▶ ad_session, ad_session_domain
                                                                   └──▶ optional notification (opt-in)
```

The classifier never runs on the packet thread. It reads the UID at batch time, as `PrivacyStats` does.

## Components

### `:engine` (pure JVM)

- **`AdNetworks`:** a bundled, hand-written catalog of about 11 SDK families (`research.md` §1).
  - Each family has a name, its registrable domains and known host prefixes, a role where one is known (config, ad request, media, tracking) and a source URL.
  - It lists facts per vendor, written by us; it is not a copy of a GPL list. The APK still bundles only our own or MIT data (D1).
  - Ad networks publish no official host lists, so roles are best effort. Unknown roles count as "ad request".
  - The catalog is used to classify, never to block. Blocking stays with the lists.
- **`AdClassifier`:** a pure function from a batch of `(time, uid, name, outcome, category)` plus the open sessions to updated sessions.
  - A session is the ad-network lookups of one UID with no gap longer than 30 s. It closes after 30 s of quiet.
  - It matches a name against the catalog first. A name that only an ADS list matched counts as "unlisted ad host".
  - Output per session: start, last lookup, families, lookups blocked and allowed, and a `Finding` with a `Confidence` (rules below).
  - The open sessions are bounded at 256 UIDs. Beyond that, the oldest session is closed early.
- **`Allowances`:** an immutable `Map<uid, until>` held by the `Filter` (swapped atomically, like the compiled filter).
  - `Filter.decide` keeps its signature. A new `Verdict.liftable` flag marks blocks that an allowance may lift: from an ADS or GENERAL list, not from a rule, not from MALWARE or TRACKERS.
  - `DnsEngine.resolve` checks the allowance only when the verdict is liftable **and** the map is not empty. With the firewall off, it uses a single "all apps" entry (R2(b)).

### The allowance on the DNS path

Decided after spike S2 (`spike-s2.md`): **R2(b), and R9 holds.**

| Mode | UID known when the query arrives? | What M4 does |
|---|---|---|
| Firewall on | Yes: `DnsGate` fills the asker before `resolve` | Per-app: a liftable block is lifted only for a UID in the map. No added latency. |
| Firewall off (M1 DNS-only tunnel) | No: `Askers` finds it in parallel | **While any allowance is active, a liftable block is lifted for every app** (R2(b)). The UI says so: "With the firewall off, ads are allowed for all apps until the allowance ends." No wait, so no added latency. |

Why not wait for the UID (R2(a)): S2 passed for sequential lookups, but failed under bursts.
- The S20 wait p95 was up to 7.35 ms.
- On the emulator, the median was 9–10 ms, and 11 % of the allowed app's lookups were falsely blocked when `Askers` dropped tasks.

**Android's DNS cache is shared by all apps on the VPN network (measured in S2, both devices).**
- **Allowed answers get TTL 0 (R9).** At a normal TTL, another app's lookup of the same name reached AdZero 0 of 20 times. At TTL 0, it reached AdZero 20 of 20 times.
- **What remains:** libcore's per-process cache can still answer the same app's own repeat within about 1 s. It is never shared with another app.
- **Liftable blocks get TTL 0 while any allowance is active**, instead of `BLOCKED_TTL` (10 s). Without this, a block given to one app is reused by the allowed app for about 10 s (S2: median 9.7–10.5 s). With TTL 0 the allowed app got through on its first try (0.11–0.33 s).
- **Blocks cached before the allowance started** still delay the first retry by up to 10 s (S2 Q3: median about 10 s). The UI says "If the app tried in the last few seconds, wait 10 s and try again." AdZero does not flush or otherwise manipulate Android's cache.

### `:core:data`

- **`AdActivity`:**
  - the batch consumer;
  - writes sessions;
  - applies the retention: 30 days, at most 5,000 sessions;
  - honours `logActivity` and "Clear".
- **`AllowanceRepository`:**
  - `allow(packageName, minutes)` and `revoke(packageName)`;
  - a `Flow<Map<uid, until>>` for the service;
  - expired rows are deleted on read and at service start;
  - persisted, so an allowance survives a service restart, but never a reboot past its end time.
- **`RewardAppSettings`:** per package name: `monitor` (default on) and `notify` (default off).

### `:vpn` and `:firewall`

- `AdZeroVpnService` collects `AllowanceRepository.active` and pushes the map to `DnsEngine`. It expires entries on a timer: one `delay` until the next end time, not polling.
- `DnsGate` needs no change: it already passes a filled `Asker`.
- A second notification channel, "Ad blocked in an app", importance default, used only for apps with `notify` on. Android 13 and later need `POST_NOTIFICATIONS`, which the app already requests.

### `:feature:reward` (new module)

The UI lives in a new module, like `:feature:privacy`, because it has its own screens and strings. It depends on `:core:data` and `:core:design` only. View models live in `:app`, as in M3.

## Detection model: facts and inferences

| Kind | Examples | Shown as |
|---|---|---|
| Observed | name looked up, time, verdict, the list or rule that decided it, UID when attributed | plain statements |
| Grouped (heuristic) | lookups of one app within 30 s form one "ad activity" | "Ad activity", with start and last lookup, never "duration" |
| Inferred | "the ad probably did not load" | a sentence with a confidence label |

Confidence rules (unit-tested, listed in the app):

| Confidence | Rule |
|---|---|
| High | Attributed UID; at least 2 blocked lookups of one catalog family, at least one of them an ad-request or media host; no allowed lookup of that family in the session. (Android caches a block for 10 s, so an SDK's retry of the same name rarely reaches AdZero.) |
| Medium | Attributed UID, and some of the family's lookups blocked and some allowed, or only config or tracking hosts blocked |
| Low | A single blocked lookup, only "unlisted ad host" matches, or an unknown UID (shown under "App not recorded") |

M4 never infers:
- a reward, a reward ad, completion, a skip, or duration of playback;
- whether an ad was rewarded, interstitial or a banner (`research.md` §1).

## Database migration: version 3 to 4

Additions only, so a Room `AutoMigration(3, 4)` with no spec. M3's tables are untouched.

```kotlin
@Entity(tableName = "ad_session", indices = [Index("uid", "startedAt"), Index("startedAt")])
data class AdSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: Int,                 // DomainStat.NO_UID when not recorded
    val packageName: String?,     // resolved at write time, kept when the app is removed
    val startedAt: Long,
    val lastAt: Long,
    val families: String,         // comma-separated catalog family ids, sorted
    val blocked: Int,
    val allowed: Int,
    val finding: AdFinding,       // NOT_LOADED_PROBABLY, PARTLY_BLOCKED, ALLOWED
    val confidence: Confidence,   // HIGH, MEDIUM, LOW
)

@Entity(tableName = "ad_session_domain", primaryKeys = ["sessionId", "domain", "blocked"],
    foreignKeys = [ForeignKey(AdSession::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)])
data class AdSessionDomain(val sessionId: Long, val domain: String, val blocked: Boolean, val count: Int, val family: String?)

@Entity(tableName = "ad_allowance")
data class AdAllowance(@PrimaryKey val packageName: String, val until: Long, val createdAt: Long)

@Entity(tableName = "reward_app")
data class RewardApp(@PrimaryKey val packageName: String, val monitor: Boolean = true, val notify: Boolean = false)
```

Migration tests:
- `MigrationTest` gains 3 to 4 with Room's `MigrationTestHelper`.
- An emulator install of the M3 build is upgraded in place, as M3 did from M2. Rules, lists, profiles, activity and statistics must be kept, and filtering must not change.

## Memory and CPU budget

| Measure | M3 (S20) | M4 budget |
|---|---|---|
| DNS lookup median, firewall off, no allowance active | 32–33 ms upstream, 7–8 ms blocked | within ±1 ms of M3, same script (`testing/dns-latency.sh`) |
| Lookup of a liftable blocked name while an allowance is active, firewall off | — | ≤ 2 ms more than the same lookup with no allowance (median) |
| `Filter.decide` benchmark | best of 21 < 2,000 ns | unchanged |
| Firewall CPU per MiB | 9 ms | unchanged (M4 does not touch forwarding) |
| Background idle CPU, 6 × 60 s | 0.42 % mean | ≤ 0.5 % mean, no window above 0.6 % |
| Background PSS | 51 MB | ≤ 53 MB; 60 MB stays the no-regression ceiling. **The 45 MB target remains unmet.** |
| `ad_session` rows | — | ≤ 5,000, 30 days |

The catalog is about 100 suffixes, under 20 KB in memory. The open-session map is capped at 256 entries.

## Android-specific limits that shape M4

- **Only names and metadata are visible.** HTTPS and QUIC payloads are never decrypted. Nothing on the device tells AdZero that a reward was granted (`research.md` §2).
- **DNS can be bypassed:** by apps or SDKs with their own DNS-over-HTTPS, hard-coded addresses or long-lived connections. Those are invisible in DNS-only mode, and only visible as flows to an IP in firewall mode.
- **UID attribution:** `getConnectionOwnerUid` works only for the active VPN on Android 10 and later. S1 measured a small miss rate in DNS-only mode, shown as "App not recorded".
- **No foreground-app signal** unless the owner chooses R6 (usage access).
- **Background limits:** all M4 work runs inside the VPN service that already holds a foreground notification. No new jobs, alarms or wakeups.
