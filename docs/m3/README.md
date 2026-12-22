# M3: privacy intelligence and profiles

Status: plan for review, 22 December 2026. Nothing here is built yet. Base: `main` at `2576911` (M2 merged).

| Document | Contents |
|---|---|
| This file | Scope, what M3 does not do, the M2 limitations and which ones M3 addresses, approved decisions |
| [`architecture.md`](architecture.md) | Components, data flow, database migration v2 to v3, retention |
| [`ui-plan.md`](ui-plan.md) | Screens, navigation and copy |
| [`execution-plan.md`](execution-plan.md) | Tasks, parallel lanes with file ownership, tests, acceptance criteria, effort, critical path, risks |

## Product scope

The spec rows M3 must close (`PRODUCT_SPEC.md`):

| # | Module | Done when |
|---|---|---|
| 4 | Tracker and malware protection, categories | Category lists can be switched independently |
| 8 | Network activity monitor | Per-app DNS activity, which the M2 data model planned but did not fill |
| 9 | Privacy diagnostics | Each check reports a measured result or "could not check" |
| 11 | Profiles (automation stays in M5) | Switching a profile takes effect without a restart |

### A. Privacy intelligence

1. **Tracker detection.** Each blocklist gets a category: `ADS`, `TRACKERS`, `MALWARE` or `GENERAL` (combined lists such as StevenBlack). The DNS engine reports which category matched. A lookup counts as a "tracker" only when a `TRACKERS` list (or a user rule labelled as one) matches it. Nothing is guessed from the domain name.
2. **Blocked and allowed statistics.** Counts per day, per category and per app, kept as aggregates. They are not derived from the 5,000-row activity log, which fills up within hours on a busy phone.
3. **Domain activity history.** A domain detail screen: lookups per day over the retention window, which apps asked, the verdict and why (rule, list, category), and allow or block actions.
4. **Per-app privacy insights.** These exist only where the asking app's UID is known. DNS events get the UID from the resolver's socket tagging, as the M2 spike showed. The UI states the limits: Android's own DNS cache answers repeat lookups without asking AdZero, so counts are a lower bound; and UID 1051 is the resolver itself, never an app.
5. **Privacy score.** This is an explainable checklist, not a security rating. Each item is a measured fact with its weight and a fix, for example "Lockdown is off (−10): blocked apps get through if AdZero stops". The score shows only when every input could be measured; otherwise it says which check could not run. Copy never uses "secure", "safe" or "protected from" for it.
6. **DNS diagnostics and recommendations.** Measured checks: the filter is in the path (a self-test lookup must reach AdZero's engine); the encrypted upstream's reachability and latency; the Private DNS mode; always-on and lockdown; IPv6 availability; blocklist age; and, in firewall mode, apps that use their own encrypted DNS (flows to port 853, or to known DoH resolver addresses on 443). Each check returns a result, "could not check" with the reason, or "not applicable".
7. **Privacy dashboard.** A new top-level screen fed only by the running service and the local database (spec rule 1: no sample numbers).
8. **Storage and retention.** Aggregates only: day, domain, app, category, verdict and count, kept for 30 days with a row cap. The activity log stays as in M1 (5,000 rows, 7 days). Nothing new is stored beyond DNS metadata. There are no URLs, no payloads, no IP-to-name joins and no export.

### B. Profiles

1. **Home, Work and Custom.** Profile 1 ("Default") already exists from M2. New profiles start from a template (Home, Work or Custom), and all are editable. No profile is created behind the user's back.
2. **Profile-specific firewall rules.** These already work: the `app_rule` rows are keyed by profile.
3. **Profile-specific allow and block domain rules.** These are a new layer: profile domain rules beat global rules, which beat lists. Global rules (M1) keep working unchanged for every profile.
4. **One-tap switching.** A profile chip on Home and on the firewall screen. A Quick Settings tile is a stretch task (decision D6).
5. **Active profile indicator.** Shown on Home, the firewall screen and the notification.
6. **Create, edit, duplicate and delete.** Duplicate copies the app rules, the domain rules and the default. "Default" cannot be deleted. Deleting the active profile switches to "Default" first, after confirmation.
7. **Safe switching.** Switching rebuilds the firewall snapshot and the DNS filter without restarting the tunnel. Open flows are re-evaluated (M2 behaviour), so an app that becomes blocked is cut off at once. An app that becomes allowed only connects on its next attempt.
8. **Persistence.** `activeProfileId` lives in DataStore, as in M2, and is read when the service starts, so it survives reboot and VPN restart. If the stored profile no longer exists, the service uses "Default".
9. **Existing connections.** The UI says what happens when you switch. Newly blocked apps lose open connections at once; DNS answers already cached by Android can take up to 60 s to follow (M1's TTL cap).

### Not in M3

- Automation: switching by time, Wi-Fi network or location (M5).
- Backup and restore (M5); reward intelligence (M4).
- Showing remote IPs mapped to domain names (data-model open question L1 from M2). This would need an IP-to-name cache, and it is not needed for any M3 screen.
- Any cloud or crowd-sourced data, reputation lookups or telemetry.

## M2 limitations: what M3 does with each

| Limitation (from `docs/m2/validation.md`) | In M3? | How |
|---|---|---|
| DNS events have no app UID | **Yes, required** | The UID is carried from the tunnel to `DnsEvent`. In firewall mode `DnsGate` already looks it up. In M1 mode it depends on spike S1 (cost and accuracy). |
| Live firewall statistics are not shown | **Yes** | `FirewallStatus` (allowed, refused, unknown, open flows) is shown on the firewall screen and the dashboard |
| PSS 55 MB against a 45 MB target | **Guarded, time-boxed** | M3 adds screens and per-list domain sets, so it carries a no-regression budget (background PSS ≤ 60 MB) and a time-boxed look at the app-icon cache. The 45 MB target is not changed. |
| Unattributed traffic allowed by default | Kept; shown | The dashboard shows the unknown-flow count, and the score explains it. The default stays a user setting. |
| System UIDs cannot be blocked | Kept; shown | Per-app insights show system traffic as "Android system". Unchanged policy. |
| IPv6 extension headers not fully supported | No | Engine work, unrelated to M3. Stays documented. |
| Fragmented packets tested on the host only | No | Stays documented. A device test needs a host that sends fragments on purpose. |
| S20 network-switch and IPv6 not tested | No (needs hardware) | Needs a phone with mobile data and an IPv6 network |

## Decisions

All eight recommendations were **approved by the owner on 2026-12-22**, with these additions:
- D1: verify HaGeZi's actual LICENSE file before implementing presets, and never bundle HaGeZi lists in the APK.
- **D1 licence check, done 2026-12-22.** `hagezi/dns-blocklists/LICENSE` is the full GNU GPL v3 text (GitHub reports SPDX `GPL-3.0`), and every list header links to it. Presets point to `https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/<name>-onlydomains.txt` (one domain per line, which the M1 parser already reads): `native.<vendor>` for TRACKERS, `tif.mini` for MALWARE, `light` for ADS. The app downloads them only when the user adds one, and shows the licence and source beside the list.
- DNS lookup performance must not regress.
- The 45 MB PSS target stays documented as unmet. 60 MB is a no-regression budget, not a replacement target.

| # | Question | Approved decision | Blocks |
|---|---|---|---|
| D1 | **Tracker category source.** StevenBlack (MIT, bundled) has no tracker category. HaGeZi publishes per-category lists in hosts format, including native trackers per vendor, and is listed with GPL-3.0 licence metadata. The licence file itself was not checked. | Do not bundle GPL data in the APK. Offer HaGeZi category lists as **downloadable presets** with their licence shown, and let the user choose. Verify the licence file before shipping. Bundle only MIT or public-domain data. | D3-2, UP-2 |
| D2 | **Switch for privacy statistics.** Reuse the `logActivity` switch, or add a separate one? | Reuse it. One switch: "Keep activity on this phone". Off stops the log and the statistics; "Clear" clears both. | D3-3 |
| D3 | **What a profile contains.** The M2 plan: app rules and the unruled default. The M3 brief adds domain allow and block. | App rules, the unruled default and domain rules. Global settings (firewall on, unknown traffic, DNS provider, lists, logging) stay global. | D3-1, UF |
| D4 | **Seed Home and Work profiles?** | No. Offer them as templates in "New profile". Existing users keep exactly one profile. | UF-1 |
| D5 | **Privacy score as a number?** | Yes, but only beside its checklist, labelled "Privacy checklist", with no colours that imply safety. If any check could not run, show no number. | UP-3 |
| D6 | **Quick Settings tile for profiles in M3?** | Yes, as a stretch task (UF-4). It is the real "one tap". Cut it if the critical path slips. | UF-4 |
| D7 | **Per-app DNS in M1 mode** if spike S1 shows a latency cost | Attribute in parallel with resolution and accept a small miss rate, shown as "app not recorded". Never add latency to M1 lookups. | V3-1 |
| D8 | **Retention for statistics** | 30 days, and at most 50,000 rows (day × domain × app × verdict) | D3-3 |
