# AdZero product spec

**Your Phone. Your Rules.** AdZero is a native Android app that blocks ads, trackers and malicious domains on the device, without root, an account or a backend.

## Rules that override features

1. The interface never shows a state the engine cannot confirm. No sample numbers.
2. Reward approvals are never fabricated, replayed or simulated for third-party apps.
3. Packet payloads and browsing content are never stored. Activity logs hold domain, app, verdict and time, and are bounded.
4. Excluding an app from the VPN is never described as blocking its internet. It does the opposite.
5. No advertising or analytics SDKs.

## Distribution: Google Play is not viable for this product

Checked 2026-12-21.

- Google Play's [Device and Network Abuse policy](https://support.google.com/googleplay/android-developer/answer/9888379) lists "Apps that block or interfere with another app displaying ads" as a violation.
- Its [VpnService policy](https://support.google.com/googleplay/android-developer/answer/12564964) says "Any manipulation of ads that can impact monetization will result in rejection."

The plan is therefore direct APK releases and F-Droid. Google is also introducing [developer verification](https://developer.android.com/blog/posts/android-developer-verification-rolling-out-to-all-developers-on-play-console-and-android-developer-console) for apps installed outside Play: it began in selected regions on 2026-09-30 and expands globally in 2027. Unregistered apps go through a slower install flow, so the release owner should register before M5.

A Play edition would have to be a different product without ad blocking (for example a firewall). It is not planned.

## What DNS blocking cannot do

Users see these limits in onboarding, before they turn protection on.

- Ads served from the same host as content (YouTube, many social feeds) cannot be separated.
- Apps with built-in encrypted DNS or hard-coded server addresses can skip the filter.
- Android runs one VPN at a time.
- Names that exist only on a home or work network (such as `printer.lan`) do not resolve while AdZero is on, because all allowed lookups go to the encrypted provider.
- If Android kills AdZero, lookups go unfiltered until it restarts: up to about 15 minutes if the app is not opened.
- If the user sets a Private DNS hostname in Android settings, lookups fail while AdZero is on, because Android sends them to that host through a tunnel that carries only AdZero's own DNS. The app detects this and says so.

## Modules and milestones

| # | Module | Milestone | Done when |
|---|---|---|---|
| 1 | Onboarding and permissions | M0 screens, M1 consent | VPN disclosure is accepted before Android's own dialog appears |
| 2 | Dashboard | M0 shell, M1 live | State and counts come from the running service |
| 3 | DNS engine | M1 | A listed domain fails and an unlisted one loads, over UDP and TCP, IPv4 and IPv6 |
| 4 | Tracker and malware protection | M1 combined list, M3 categories | Category lists can be switched independently |
| 5 | Blocklist management | M1 manual, M5 scheduled | A failed update keeps the old list |
| 6 | Custom rules and allowlist | M1 | A user rule beats every list |
| 7 | App firewall | M2 | See the gate below |
| 8 | Network activity monitor | M1 domains, M2 per app | Log is bounded and can be cleared or disabled |
| 9 | Privacy diagnostics | M3 | Each check reports a measured result or "could not check" |
| 10 | Reward intelligence and test lab | M4 | See below |
| 11 | Profiles and automation | M3 profiles, M5 automation | Switching a profile takes effect without a restart |
| 12 | Backup and restore | M5 | Restore rejects malformed files without changing settings |

### Firewall gate (M2)

The interface may say "blocked" for an app only after device tests prove both that packets are attributed to the right UID and that they are dropped, on Wi-Fi and mobile data. Until then the feature is labelled experimental.

### Reward intelligence (M4)

When a reward ad fails because AdZero blocked its network, AdZero explains which domain was blocked and offers a temporary allowance for that app or domain. The real ad then loads and the app grants its own reward. The developer lab probes ad-network domains and shows verdicts. AdZero does not skip an ad and claim a reward.
