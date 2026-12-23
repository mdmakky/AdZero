# M7 research

## Code (M1–M6)

| Question | Finding | Consequence |
|---|---|---|
| Upstream | `DnsEngine.upstream` is a swappable `Upstream`; only `DohUpstream` exists, with pinned IPs and OkHttp over protected sockets. The provider is the `dnsProvider` setting (Cloudflare, Quad9). | DoT and fallback go behind the same interface. No engine change on the lookup path. |
| Plaintext | There is no plaintext upstream anywhere. A failed lookup is SERVFAIL. | "Strict" is the only mode; fallback is only to another encrypted resolver. |
| Settings | DataStore, not Room. | Resolver config needs no migration. |
| Profiles | M5 profiles carry app and domain rules; schedules switch them, with a manual hold until the next boundary (`ScheduleRepository.apply`). | Automation reuses profiles and `apply`. |
| Per-app conditions | `Mask.SCREEN_OFF/WIFI/MOBILE/ROAMING` already block single apps by condition. | Automation works at the profile level; it does not duplicate the masks. |
| Signals | `screenOn()` broadcasts and `UnderlyingNetwork` (`requestNetwork`, NOT_VPN) already run in the service. | Signals are read only while the service runs. |
| Tiles | Only `ProfileTileService` exists. | Add protection and firewall tiles. |
| Threat lists | `PRESETS` has HaGeZi TIF mini (MALWARE). Lists carry ETag, Last-Modified, SHA-256, checkedAt and lastError (M5). | The version and update data already exists; M7 adds sources and a screen. |

## Android

- **DoT:** Android's own Private DNS is system-wide and not available to an app's upstream, so AdZero speaks DoT itself through `SSLSocket` over a protected socket. The certificate host name is checked with the platform verifier. API 29+ has TLS 1.3. Port 853 is often blocked on public Wi-Fi.
- **Bootstrap:** the tunnel cannot use DNS to find its own resolver, so custom endpoints are resolved once at check time and pinned.
- **Screen and network:** `ACTION_SCREEN_ON/OFF` are runtime-only broadcasts, which is fine in the running foreground service. `NET_CAPABILITY_NOT_METERED` gives metered status. Nothing is delivered to a stopped app, so automation needs protection running.
- **Quick Settings:** `TileService.requestListeningState()` lets the app refresh a tile when state changes. `startActivityAndCollapse(PendingIntent)` is required on API 34+; the `Intent` form is used below that. Starting a foreground service from a tile tap can be refused, in which case the tile opens the app.

## Threat-list licences (checked 2026-12-23 against each project's licence file)

| List | Licence | Verdict |
|---|---|---|
| HaGeZi TIF mini / medium (`hagezi/dns-blocklists`, wildcard onlydomains) | GPL-3.0 | Use. Mini (~125k) stays the default threat preset; medium (~288k) is offered. Full (~878k) is too big for phone memory. |
| Phishing.Database ACTIVE (`phish.co.za/latest/phishing-domains-ACTIVE.txt`) | MIT | Use, opt-in. Phishing only, ~393k / 11 MB, overlaps with TIF. |
| URLhaus (abuse.ch) | Fair use; needs a per-user Auth-Key since 2026-10; old host files return 410 | Not used. |
| Phishing Army | Personal use only; cannot license its upstream data | Not used. |
| OpenPhish community | Personal, non-commercial; URLs, not domains | Not used. |
| PhishTank | Terms not verifiable (403); needs a key | Not used. |
| Block List Project | Unlicense/MIT, but stale since 2026-07 and the malware list is 2.66M entries | Not used. |
| DigitalSide | MIT, abandoned in 2024 | Not used. |

Attribution is shown with each list (source link and licence). HaGeZi's GPL-3.0 does not grant rights in the third-party data it aggregates. Users download the lists directly from the publisher; the APK bundles none.
