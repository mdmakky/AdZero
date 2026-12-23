# Changelog

AdZero is distributed as a direct APK (and on F-Droid if the reproducibility check allows it; see `docs/m5/lane-lr.md`). Versions follow `0.MINOR.PATCH`; the version code is `MINOR * 1000 + PATCH` (`docs/m5/README.md`, D18).

## 0.5.0 (version code 5000), unreleased

The first public release. It contains everything built in milestones M1 to M4, plus the M5 work that is merged before the release is tagged.

### M7: advanced protection
- Encrypted DNS: DNS over TLS alongside DNS over HTTPS, for Cloudflare and Quad9 or a custom resolver. A custom resolver is checked with a real lookup before it is saved, and every failure has a plain explanation. An optional encrypted fallback takes over when the main resolver stops answering. The live health of both resolvers is shown. Lookups are never sent unencrypted.
- Automation: switch profiles when the screen turns off, on Wi-Fi or mobile data, or on a metered or unmetered network. There is one rule per condition, with a fixed order, so rules never conflict. A profile chosen by hand holds until the condition or the next schedule changes. Rules apply only while protection is on.
- Threat protection: added HaGeZi Threat Intelligence Feeds (medium) and Phishing.Database, each with its licence. A new screen shows every threat list's source, licence, version, size and update state. The domain page names the lists that contain a blocked site and says a listing is not proof.
- Quick Settings: new protection and firewall tiles that show what the service is actually doing. When the VPN permission is missing or another VPN is active, they open the app.
- Protection health: one overview of protection, filtering, encrypted DNS, fallback, threat lists, firewall and automation. It says "Protected" only when nothing essential is missing.

### M6: network intelligence
- Network screen, linked from Home: today's data use, live connections, blocked connections and lookups, network health, and recent connections.
- Per-app data usage from Android's own statistics, after you grant Usage access: upload and download, Wi-Fi and mobile, today, 7 or 30 days, and a daily chart per app. Traffic that belongs to no installed app is named for what it is.
- Live connections in firewall mode: app, address, port, TCP/UDP, open or closed, allowed or blocked, and bytes. They update while the screen is open and are never saved. A domain is shown only as the name the same app looked up.
- Network diagnostics: ten read-only checks, each Passed, Warning, Failed or Unsupported, with details and a suggested screen to open.
- Reports: data usage, ad, tracker and malware-list blocks, top domains, connections and a local summary.

### M5: automation, backup and release
- Scheduled blocklist updates, off by default; weekly when turned on, Wi-Fi only by default. An update is checked with ETag/Last-Modified and SHA-256, so an unchanged list is not downloaded or compiled again. A failed update keeps the old list. An update that shrinks a list below half of its previous size is held back until you accept it.
- Time-based profile schedules: days and a time window per profile. Choosing a profile by hand holds until the next schedule boundary. Outside every window the Default profile applies, but only while at least one schedule exists.
- Backup and restore of settings, rules, list descriptors, profiles, app and domain rules, reward choices and schedules, to a JSON file the app warns is not encrypted. Logs, statistics, ad sessions and allowances are not included. A restore replaces everything in one step, after a summary; a malformed file changes nothing. Lists whose download fails after a restore stay off and are named on the blocklists screen.
- Lower memory use: one filter compile per changed blocklist category, domain checks without regular expressions, and freed native memory returned to the system after a compile.
- 32-bit-only phones install and block ads and trackers through DNS; the app firewall needs a 64-bit phone and is shown as unavailable there.
- Release signing from environment variables; the release key is held by the owner and never stored in the repository. Gradle distribution checksum pinned; licence GPL-3.0-or-later (`LICENSE`, `NOTICE`); store metadata in `fastlane/`.

### M4: reward intelligence
- Ad activity per app: when an app contacts a known ad network, AdZero records what it blocked or allowed, grouped into sessions with a confidence label.
- Explanations for blocked ad loads: which network, which domains, and which list or rule blocked them.
- Temporary per-app allowance for 5, 15 or 60 minutes. It lifts ad-list and general-list blocks for that app only and ends on its own.
- Ads & rewards screen, session detail and an ad network lab that shows the current verdict for each known ad host, computed on the phone.
- Per-app controls, and an opt-in notice with an "Allow 15 min" action.
- Limits: AdZero cannot guarantee that an app grants a reward and does not detect every rewarded ad. It never skips ads or fakes rewards.

### M3: privacy intelligence and profiles
- Blocklist categories (ads, trackers, malware, general), switched independently.
- Blocked and allowed statistics per day, category and app; domain history and per-app insights where the asking app is known.
- An explainable privacy checklist and DNS diagnostics; each check reports a measured result or "could not check".
- Profiles with their own rules, switched without a restart, from the app or a Quick Settings tile.

### M2: app firewall
- Per-app firewall with UID enforcement, separately for Wi-Fi and mobile data, through a native forwarding engine built on lwIP 2.2.1.
- Always-on VPN and lockdown support in firewall mode.
- A bounded flow log of app, destination and verdict.

### M1: DNS blocking
- A DNS-only local VPN: only two virtual resolver addresses are routed into it, so other traffic does not enter the app.
- UDP and TCP lookups over IPv4 and IPv6; encrypted upstream over DNS over HTTPS (Cloudflare or Quad9); TTL-aware cache.
- Hosts-format blocklists (StevenBlack included), user rules, CNAME cloaking detection.
- A bounded activity log on the phone and live status on the home screen.
- Limits: DNS blocking cannot remove every ad; see "What DNS blocking cannot do" in `PRODUCT_SPEC.md`.
