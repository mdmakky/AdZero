# Changelog

AdZero is distributed as a direct APK (and on F-Droid if the reproducibility check allows it; see `docs/m5/lane-lr.md`). The version code is `MAJOR * 10000 + MINOR * 1000 + PATCH`, computed from the version name (`docs/m8/release.md`; D18 keeps 0.x until the owner calls 1.0).

## 0.8.1 (version code 8001), 2026-12-24

Fixes for screens that showed old information or dropped work when you left them.

- The privacy checklist, and anything that depends on Android's VPN settings, is read again when you come back to AdZero. Turning on Always-on VPN now shows.
- Adding or updating a list goes on when you leave the screen.
- The app list is read again when you come back, also while protection is off.
- Backup export and restore, saving a custom DNS resolver, and network checks finish even if you leave the screen.

## 0.8.0 (version code 8000), 2026-12-24

The first public release, replacing the untagged 0.5.0 (version code 5000). It contains everything built in milestones M1 to M8.

### Known limitations
- Memory: in the background AdZero uses about 65 MB on a Samsung S20 (Android 13) with the default list, measured as PSS. That is above the 60 MB goal. Larger lists add a little:

  | Lists | Names | PSS |
  |---|---|---|
  | StevenBlack (default) | 92k | 64.7 MB |
  | StevenBlack + HaGeZi Multi Pro | 332k | 67.1 MB |
  | StevenBlack + Multi Pro + HaGeZi TIF medium | 616k | 69.0 MB |

  This is accepted for 0.8.0. It is not optimized in this release.
- Battery use has not been measured.
- The app firewall is experimental and needs a 64-bit phone. A 32-bit phone gets DNS filtering only.
- Apps that use their own encrypted DNS skip the blocklists.
- Live connections are listed only while the firewall is on.

### Kill switch and Banking mode
- Kill switch, off by default, under Advanced. If protection breaks while AdZero is running, it blocks the internet for every app and keeps trying to reconnect. Home and the notification offer "Try now" and a way to turn protection off, and one alert sounds after ten seconds.
- Kill switch limits: it works only while AdZero is running. If Android closes AdZero, or the phone restarts, apps can connect until protection is back; only Android's "Block connections without VPN" covers that. Some of Android's own traffic, such as its connection checks, is not blocked.
- Turning the app firewall on or off no longer leaves a moment without protection, with or without the kill switch. Connections that are open at that moment reconnect.
- Banking mode, off by default, under Advanced. It turns the VPN off while a banking app you picked is open, and back on seconds after you leave. It needs Usage access. Nothing is filtered in any app during a pause, which lasts 30 minutes at most.

### Live speed
- Shows the current download and upload speed in the notification, under Advanced and on the Network screen. The status bar shows the download speed in place of the AdZero icon; the notification shows both. Off by default, and only while protection is on. It reads Android's own byte counters: no speed test, no extra data and no new permission, and nothing is counted while the screen is off.

### Fixes from release-candidate testing (RC1)
- Home keeps the counts and the profile chip on screen on phones with less height.
- The backup password fields stay above the keyboard and use Next and Done.
- The Automation screen no longer says protection is off when no condition is set.

### M8: privacy ecosystem and release
- Encrypted backups: export can protect the file with a password (PBKDF2-HMAC-SHA256, 600,000 rounds, then AES-256-GCM). Restore asks for the password, then shows the usual preview, including automation rules. It says the file has not been changed since it was saved. A wrong password or a changed file is refused, and nothing is restored. Unencrypted backups from earlier versions still restore. AdZero never stores the password and never uploads a backup.
- Community filters:
  - Three more vetted HaGeZi lists (Multi Normal, Multi Pro, Pop-Up Ads), with licence and size shown.
  - Basic adblock lines (`||name^`) are read.
  - A list already added, by address or by identical content, is refused.
  - Your own rules get notes: already blocked by a list, allowing a name a threat list blocks, or overriding a rule for a parent name.
  - "Check overlap" shows how much of each list your other lists already cover.
  - A coverage note explains false positives and what DNS filtering cannot block.
- Release:
  - Gradle dependency verification (SHA-256 of every downloaded artifact).
  - The version code is computed from the version name.
  - `scripts/release.sh` builds, checks and checksums the release.
  - `scripts/apkcompare.py` compares a published APK with a local build apart from its signature.
  - Install and upgrade guide, F-Droid metadata draft (`docs/m8/release.md`).
- Polish: an onboarding page on what AdZero asks for (VPN connection, optional Usage access and tiles). Settings can add the Quick Settings tiles through Android's own prompt on Android 13 and later, and explains how below that. The store description now covers M6 to M8.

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
