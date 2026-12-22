# Changelog

AdZero is distributed as a direct APK (and on F-Droid if the reproducibility check allows it; see `docs/m5/lane-lr.md`). Versions follow `0.MINOR.PATCH`; the version code is `MINOR * 1000 + PATCH` (`docs/m5/README.md`, D18).

## 0.5.0 (version code 5000), unreleased

The first public release. It contains everything built in milestones M1 to M4, plus the M5 work that is merged before the release is tagged.

### M5: release (planned in this release)

Built:
- Release signing from environment variables; the release key is held by the owner and never stored in the repository.
- Gradle distribution checksum pinned; licence GPL-3.0-or-later (`LICENSE`, `NOTICE`); store metadata in `fastlane/`.
- The APK now contains only `arm64-v8a` and `x86_64` native code, the two ABIs the firewall engine is built for. 32-bit ARM phones cannot install it.

Planned, not yet merged (integration fills this in; remove what does not ship):
- Scheduled blocklist updates, opt-in. A failed update keeps the old list.
- Time-based profile schedules with a manual override.
- Backup and restore of settings, rules, lists and profiles to a file. Restore rejects malformed files without changing anything.
- One filter compile per changed blocklist category, instead of recompiling every list.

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
