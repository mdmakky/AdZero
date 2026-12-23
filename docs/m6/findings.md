# M6 Network Intelligence: findings and decisions

Base: `main` at b6f4c78 (M1–M5). Branch `m6/main`, worktree `.claude/worktrees/m6-main`.

## Findings from the code

| Question | Finding |
|---|---|
| Can the forwarder count bytes per UID and connection? | **Yes, in firewall mode only.** `struct flow` already keeps `bytes_in` and `bytes_out`. Native code reports them only once, in `flow_closed`. In DNS-only mode (the default) app traffic never enters the tunnel, so AdZero sees no app bytes at all. |
| How are TCP and UDP lifecycles represented? | Native code reports `new_flow` (id, tuple, fd), then Kotlin sends a verdict (`Decisions` → `adz_verdict`), then native code reports `flow_closed` (id, bytes). This is the same for TCP and UDP. A refused UDP flow closes after 30 s, and a dead flow is swept in the native loop. `FirewallSession` keeps open flows by id (`OpenFlows`). |
| How reliable is UID attribution? | `ConnectivityManager.getConnectionOwnerUid`, used since M2, returns -1 when Android cannot tell. Such flows are counted as unknown and never assigned to an app. In DNS-only mode, the asking app comes from `Askers`, which is best effort. |
| What does `NetworkStatsManager` give? | Per-UID receive and transmit bytes, separately for Wi-Fi and mobile, with foreground and background state, in buckets of about 2 hours that Android keeps for weeks. It works in both modes and needs no storage of ours. **Reading other apps' stats needs "Usage access" (`PACKAGE_USAGE_STATS`), which only the user can grant in Settings.** Without it, only AdZero's own UID is returned. Mobile queries pass `subscriberId = null`, meaning all SIMs. |
| How can live updates be published? | The engine thread owns every flow. Reading bytes from another thread needs a command. So M6 adds `CMD_SNAPSHOT`: Kotlin asks for one, and the engine answers with one batched `flow_bytes(id, in, out)…` callback. It is requested every 2 s, **only while someone watches the connections**. With no watcher there is no polling, and an idle engine is never woken. |
| How can a connection get a domain? | DNS replies already pass through `Dns.parseReply`. M6 also collects the A and AAAA addresses from the answer. A bounded, in-memory map (address → domain, asking UID, time; 4,096 entries, 15 min) gives a flow a domain **only when the same app looked that address up**. Otherwise the flow shows no domain; AdZero never guesses across apps. A shared CDN address can still belong to another name, so the UI words it as "looked up as …", not as the endpoint's identity. |
| Which aggregation strategy keeps writes and memory low? | Usage comes from `NetworkStatsManager`, so there are no new writes. Connection history stays in the existing bounded `flow_event` table (same `logActivity` switch, row cap and day cap as M3). It gains one nullable `domain` column; bytes per flow are **not** stored, keeping M2's "no byte count is ever stored" rule. Live connections live in memory: all open flows plus the last 200 closed or blocked. DNS statistics come from the existing `domain_stat` daily aggregate. |
| Which APIs support diagnostics? | `NetworkCapabilities` (VALIDATED, transports, metered), `LinkProperties` (IPv4 and IPv6 addresses, routes, Private DNS), a direct TCP connect to well-known anycast addresses for IPv4 and IPv6 reachability, the system resolver (which goes through AdZero when it is on), `DohUpstream` for the encrypted-DNS check, and `Protection` state. **Android does not say which app owns another VPN**: a takeover shows only as our `OFF_REVOKED` state. |

## Limitations (shown in the app where they apply)

- **Data usage without Usage access:** the app explains how to grant it and opens the Settings page. AdZero cannot read other apps' usage until the user grants it, and it never grants access itself.
- **Live connections need firewall mode.** In DNS-only mode only DNS lookups are visible; the Activity screen covers those.
- **Bytes per connection** are live only, kept for open flows and recently closed ones while the tunnel runs. History rows have no byte counts.
- **Domains are a hint,** limited to the same app's own lookups. Encrypted DNS inside an app, or its own DNS cache, leaves connections without a domain.
- **Another VPN** is reported only when it has taken over AdZero's VPN slot (Warning), or when a VPN network is visible while AdZero is off. Otherwise the check says "Unsupported": Android can hide other VPNs from apps.
- **Foreground/background split** is shown only when Android's summary carries it; otherwise the app says so instead of showing 0.
- **Connection statistics** come from `flow_event`, which keeps 7 days and 5,000 rows (`EventLog`), so 30-day reports show at most 7 days of connections. Lookup statistics keep 30 days (`domain_stat`).
- **Malware/phishing counts** are blocked lookups of names on those lists, worded in the app as such, never as malware found.
- **Usage figures come from Android** and can trail real time by up to about 2 hours (its bucket size).

## Architecture decisions

1. No new VPN or packet path. The bytes snapshot lives inside the existing engine loop.
2. Usage comes from `NetworkStatsManager`. There is no AdZero-side byte database.
3. One additive migration, v5 → v6: `flow_event.domain TEXT NULL`.
4. A new module, `feature/network`, holds the Network dashboard, Data usage and app detail, Live connections, Diagnostics and Reports screens. ViewModels stay in `:app`, as for every other feature.
5. Diagnostic results use a small `NetCheck` model with four states: Passed, Warning, Failed and Unsupported. Unsupported is never counted as a failure. Diagnostics never change a setting; a recommended action opens the relevant screen.

## Status (m6/main)

All five features are implemented: `44bd903` (data, diagnostics, queries) and `85791a3` (screens, routes), on top of `76096f8` and `9fee3e8`.
Checked: JVM tests (`UsageTest`, `NetChecksTest`, `NetworkLogicTest`, `ConnectionsTest`, `DomainHintsTest`), native host tests 35/35, `MigrationTest` 9/9 and `NetworkScreensTest` 4/4 on the emulator. A manual emulator run showed data usage (Usage access granted with `appops`), all ten diagnostics, and live connections in firewall mode with domain hints and byte counts.
Not re-measured: memory and CPU. The M5 figures still stand: highest PSS 52.3 MB against a 60 MB ceiling (the 45 MB target is not met), screen-on idle CPU 0.233%, screen-off not fully met, and upstream DNS ±1 ms not proven. The byte snapshot runs only while a screen shows connections.

## Implementation order

1. Native bytes snapshot, live connection tracking in `FirewallSession`, DNS answer addresses and domain hints, migration v6.
2. Data usage: repository, Usage access flow, screens.
3. Live connections screen.
4. Network diagnostics.
5. Reports and the privacy summary.
6. Network dashboard and navigation from Home.
