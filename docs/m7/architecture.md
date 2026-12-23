# M7 architecture

No second VPN, DNS engine or background service. Every feature hangs off what M1–M6 built.

## 1. Encrypted DNS

- `engine/Resolver.kt`: `Resolver(protocol DOH|DOT, host, url, port, addresses, preset)`. Cloudflare and Quad9 stay as presets, each for both DoH and DoT. A custom resolver is encoded as one settings string, so no Room change.
- `DohUpstream` (existing) and the new `DotUpstream` (RFC 7858: TLS to port 853, 2-byte length framing, small connection pool, host name verified) both implement `EncryptedUpstream`.
- `FallbackUpstream(primary, fallback?)`: on a primary failure it retries the query on the fallback and stays on it for 60 s before trying the primary again. **Both are encrypted. There is no plaintext path in the code at all**, so "strict" holds by construction: when both fail, the lookup fails (SERVFAIL, as before).
- Health is published to `Protection.resolvers` only when it changes (ok ↔ failing, fallback in use), never per query.
- Settings: `primaryResolver` and `fallbackResolver` strings; empty primary means the M1–M6 `dnsProvider` over DoH, so existing installs and backups keep working.
- Validation (`ResolverCheck`, app side) parses the endpoint, resolves the host once if no addresses were given (pinning the result: the tunnel cannot use DNS to find its own resolver), then sends a real query and maps every failure to a plain message.

## 2. Firewall automation

- Rules switch the **profile** (M5's profiles already carry app rules and domain rules), never the firewall mode: a mode change restarts the tunnel, which must not happen at every screen-off.
- Room v7 (additive): `automation_rule(id, condition UNIQUE, profileId FK→firewall_profile CASCADE, enabled)`. Conditions: SCREEN_OFF, WIFI, MOBILE, METERED, UNMETERED. One rule per condition. Fixed precedence: screen off, then network type, then metered, shown in the UI, so two rules never fight.
- Signals (screen, network type, metered) are collected by the running VPN service only while a live rule exists. A change triggers the same `ScheduleAlarm.sync()` used by schedules. No new service, job or polling.
- Resolution (`ScheduleRepository.apply`): manual hold, then automation, then schedule, then the profile from before automation. A manual choice holds until the next schedule boundary or until the matching automation rule changes, whichever comes first (M5 D6, extended).

## 3. Threat intelligence

- More downloadable MALWARE presets, from sources whose licences were checked (research.md). They are not bundled in the APK.
- The existing M3/M5 pipeline downloads, validates, updates (ETag, Last-Modified, SHA-256) and compiles them. Nothing new on the DNS hot path.
- A Threat protection screen lists the threat lists with source, licence, version (validator or hash), domain count, last update and last error.
- The domain detail screen names the enabled list(s) that contain a blocked domain (read on demand from the list files). Wording: "listed as a threat", never "is malware".

## 4. Quick Settings

- New `ProtectionTileService` (on/off) and `FirewallTileService` (firewall mode) beside the existing profile tile.
- State comes from `Protection.status` (what the service reports), not from the last request. `Protection` asks Android to refresh the tiles on every state change (`TileService.requestListeningState`).
- When VPN consent is missing or another VPN holds the slot, the tile opens the app instead of starting anything.

## 5. Protection health

- `ProtectionHealth.assess(...)`: a pure function in `:vpn` over protection state, filters, resolver health, firewall, threat lists and automation. Returns items (OK, Warning, Off, Unsupported) and an overall result.
- The overall result is "Protected" only when protection is on, filtering is active, DNS is encrypted and answering, and a current threat list is on. Otherwise it is "Protected, with gaps" or "Not protected". "Fully protected" is never shown.
