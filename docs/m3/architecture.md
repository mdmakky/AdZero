# M3 architecture and data model

M3 adds no new forwarding path and no new policy engine. It extends three things M2 already has:
- the DNS event pipeline (`DnsEngine` → `DnsEvent` → `EventLog`);
- the blocklist compiler (`FilterRepository` → `Filter`);
- the profile tables and policy snapshot (`FirewallRepository` → `FirewallPolicy`).

## What exists and is reused

| Piece | Today | M3 use |
|---|---|---|
| `DnsEvent(domain, type, outcome)` (`:engine`) | One per answered query, sent to `EventLog` | Gains `uid` and `category` |
| `Event` row (`:core:data`) | `uid` column added in M2, always null | Filled |
| `DomainSet` (`:engine`) | 64-bit hashes; one set for all enabled lists | One set per category |
| `Filter.decide(domain): Outcome` | Rules, then the single list set | Profile rules, then global rules, then category sets. Returns the outcome and the category. |
| `DnsGate` (`:firewall`) | Looks up the owner UID of every DNS packet in firewall mode | Passes the UID on, instead of dropping it |
| `firewall_profile`, `app_rule`, `activeProfileId` | Schema and policy compilation for profiles; one profile in use | Profiles UI; domain rules per profile |
| `FirewallStatus` (`:firewall`) | Exposed on `ProtectionStatus.firewall`, never shown | Shown |
| `EventLog` / `FlowLog` writers | Bounded channel; batch insert and trim | The statistics writer follows the same pattern |

## Data flow

```
tun packet ─► [firewall mode] DnsGate: ownerUid (Binder, own thread) ─┐
           └► [M1 mode] TunnelProcessor ──── uid lookup in parallel ──┤   (spike S1 decides the M1 path)
                                                                      ▼
                     DnsEngine.handle(query, uid) ─► Filter.decide ─► Verdict(outcome, category)
                                                                      │
                     reply to app ◄───────────────────────────────────┤
                                                                      ▼
                     DnsEvent(domain, type, outcome, category, uid) ──► EventLog (rows, 5,000 / 7 days)
                                                                    └─► PrivacyStats (aggregates, 30 days / 50,000 rows)
```

The answer is never delayed for the UID. In firewall mode the lookup already happens before processing, as M2 does today. In M1 mode the lookup runs beside resolution, and the event waits for whichever finishes last. If the lookup misses (the socket closed first), `uid = null` and the UI says "app not recorded".

## Components

### `:engine` (pure JVM)

- `enum class Category { GENERAL, ADS, TRACKERS, MALWARE }`.
- `class Verdict(val outcome: Outcome, val category: Category?)`. `category` is null for unlisted names and for user rules.
- `Filter(profileRules, globalRules, lists: Map<Category, DomainSet>)`. `decide` returns `Verdict`. The order is: profile rules, then global rules, then category sets in a fixed order (`MALWARE`, `TRACKERS`, `ADS`, `GENERAL`), so the most specific label wins. Cost: at most 4 binary searches per name, instead of 1. Measured in E3-1.
- `DnsEvent(domain, type, outcome, category, uid: Int?)`. `DnsEngine.handle` takes an optional `uid` and passes it through untouched.
- `PrivacyScore` (pure function): `score(checks: List<CheckResult>): ScoreResult`. The weights live in one table in code, are shown in the UI, and have unit tests. No input comes from the network.

### `:core:data`

- `Blocklist.category` (new column). `FilterRepository` compiles one `DomainSet` per category from the enabled lists. The bundled StevenBlack list is `GENERAL`.
- `ProfileRepository` (new, beside `FirewallRepository`): list, create from template, rename, duplicate (in one transaction), delete (switches to Default first when the profile is active), set active, and the active profile's domain rules. `FirewallRepository.activeProfile` stays the single source of the active profile.
- `PrivacyStats` (new): a bounded channel writer, like `EventLog`. It batches every 2 s into an upsert of `domain_stat`, then trims. Read APIs (all `Flow`): totals per day and category, top blocked and allowed domains, per-app summaries, and one domain's history.
- The `logActivity` switch covers `PrivacyStats` too (decision D2). "Clear activity" clears `event`, `flow_event` and `domain_stat`.

### `:vpn` and `:firewall`

- `DnsGate` forwards `uid` into `TunnelProcessor.onPacket(packet, uid)`.
- M1 mode: `TunnelProcessor` gets an optional `ownerUid` function. It runs on a small bounded executor (2 threads, drop when full) beside the query. Spike S1 measures the miss rate and the latency effect first.
- `DiagnosticsRunner` (in `:vpn`, because it needs the running service):
  - **Self-test:** it resolves a random name under a test zone, `<random>.adzero-selftest.invalid`, through the system resolver. The engine recognises the zone, answers it locally and never sends it upstream. The check passes if the engine saw it, which shows lookups go through AdZero. **[verify S1]** RFC 6761 allows resolvers to answer `.invalid` themselves, without querying. If Android's resolver does that, the zone moves under a name AdZero answers locally and never forwards, and S1 picks the name.
  - Upstream: a timed DoH query.
  - Private DNS mode and hostname, through `LinkProperties`.
  - `isAlwaysOn` and `isLockdownEnabled`.
  - IPv6 on the underlying network.
  - Blocklist age, from `updatedAt`.
  - In firewall mode, own-DoT/DoH apps, from the last 24 h of `flow_event`: flows to port 853, or to a short built-in table of public DoH resolver addresses on 443. The table is labelled "known resolver addresses", not "all".
  - Each check returns `Passed(detail)`, `Failed(detail, fix)`, `CouldNotCheck(reason)` or `NotApplicable`.
- `ProtectionStatus` gains `activeProfile: String?`, for the notification and Home.

### UI modules

- **New `:feature:privacy`:** the dashboard, domain detail, app privacy detail and diagnostics. Stateless screens, as in every feature module. `:app` wires the view models.
- **`:feature:firewall`:** profile list, profile editor and profile chip. App rows are unchanged.
- **`:feature:home`:** the profile chip and the dashboard entry point.
- **`:feature:filters`:** a category picker when adding a list, the category shown on list rows, and the downloadable presets (decision D1).

## Database migration: version 2 to 3

Every change is additive, so `AutoMigration(from = 2, to = 3)` applies, as for 1 to 2. Schemas are exported, and `3.json` is committed with the change. There is no destructive fallback.

| Change | Definition | Notes |
|---|---|---|
| `blocklist.category` | `TEXT NOT NULL DEFAULT 'GENERAL'` (`@ColumnInfo(defaultValue = "GENERAL")`) | Existing lists become `GENERAL`, so behaviour is unchanged |
| `event.category` | `TEXT NULL` | Null for old rows, user rules and unlisted names |
| `event` index | `(time)` | The trim query and the dashboard's "today" read use it |
| `profile_rule` (new) | `profileId INTEGER NOT NULL` FK to `firewall_profile.id` ON DELETE CASCADE; `domain TEXT NOT NULL`; `allow INTEGER NOT NULL`; PK `(profileId, domain)` | A domain rule per profile. The global `rule` table is unchanged. |
| `firewall_profile.template` | `TEXT NOT NULL DEFAULT 'CUSTOM'` | `HOME`, `WORK` or `CUSTOM`. Used for the icon and the copy only; it never changes behaviour. |
| `firewall_profile.createdAt` | `INTEGER NOT NULL DEFAULT 0` | Sort order |
| `domain_stat` (new) | `day INTEGER NOT NULL` (days since epoch, local time); `domain TEXT NOT NULL`; `uid INTEGER NOT NULL` (`-1` = not recorded); `category TEXT NULL`; `blocked INTEGER NOT NULL`; `count INTEGER NOT NULL`; PK `(day, domain, uid, blocked)` (its prefix serves reads by day); index `(uid, day)` | Upsert: `INSERT … ON CONFLICT DO UPDATE SET count = count + excluded.count` (SQLite 3.24+, available from API 30; API 29 needs the two-statement fallback, tested on an API 29 emulator) |

Migration tests (`MigrationTest`, extended):
- v2 to v3 keeps every row in `event`, `rule`, `blocklist`, `firewall_profile` and `app_rule`.
- Existing lists read `GENERAL`, and profile 1 is still present.
- v1 to v3 in one run works.

Retention:
- `domain_stat` rows older than 30 days are deleted on every batch.
- If the table holds more than 50,000 rows, the oldest days go first.
- Size estimate: about 40 bytes of data per row plus index overhead, so 50,000 rows is about 5–6 MB on disk. Nothing is kept in memory beyond the 2-s batch.

## Memory and CPU budget

| Item | Budget | Check |
|---|---|---|
| Per-category domain sets | Same total as today, plus duplicates across lists (8 bytes per domain) | `DomainSet` sizes are logged when compiled |
| `Filter.decide` | ≤ 2 µs median on the S20 for a 300,000-domain setup | Micro-benchmark in E3-1 (JVM, plus one device run) |
| DNS latency in M1 mode | No added latency from attribution | S1 and the V3-1 device test, measured from probe lookups |
| Background PSS on the S20 | ≤ 60 MB (today 55 MB). The 45 MB target stays the target and is reported as not met. | `testing/bench.sh` |
| Background idle CPU | ≤ 0.5 % of a core, as in M2 | `testing/bench.sh` |

## Android-specific limits that shape M3

- **Android's DNS cache.** netd answers repeat lookups per network without asking AdZero. Per-app and per-domain counts are therefore lower bounds. AdZero's 60-s TTL cap keeps them close to reality, but the UI still says "at least".
- **UID 1051.** Private DNS (DoT) probes and OEM `enforce_dns_uid` devices attribute lookups to the resolver. Those show as "Android DNS resolver". On such devices per-app insights are empty, and the UI says why rather than showing nothing.
- **Apps with their own DNS** (DoH inside the app) never reach the filter. In firewall mode the diagnostics can see the flows to known resolvers. In M1 mode they cannot, and the check says "could not check (firewall off)".
- **Work profile and secondary users.** These are out of scope, as in M2. Their apps' lookups do not pass through this user's VPN.
- **`getConnectionOwnerUid`** is a Binder call (up to 16 ms on the S20). It is never on the packet thread.
