# New-user information architecture

Date: 2026-12-23. Status: implemented on `design/new-user-ia`. Unmet checks read "Needs attention" rather than "Not set", because some checks are runtime results, not settings.

## Problem

The redesign fixed the look. Placement still fails a new user:
- It is hard to tell what AdZero is for.
- Home holds too much: a profile chip, and a "Controls" group that repeats the Protection tab.
- A whole tab (Apps) belongs to an experimental firewall that is off by default.
- Profiles, Automation and Schedules sit under Protection, but mostly switch firewall rules.
- Ads & rewards, Health and Diagnostics hide at the bottom of Insights lists.
- The privacy checklist shows red "Failed" rows that alarm a new user.

## Goal

In the first 5 seconds a new user should read AdZero as an **ad and tracker blocker for the whole phone**. Everything else stays, one level back, under **Advanced**.

## Constraints

- Placement and copy only. No new features, no removed features, and no visual-style changes: the Phase 3 design system stays.
- Data, settings and routes keep working. Deep links and notifications that open a route still land on the same screen.
- Targeted tests only. Never clear app data or reset either device.

## Navigation

The bottom bar has 4 tabs: `Home · Blocking · Activity · Advanced`.

| Tab | Was | Icon | Root |
|---|---|---|---|
| Home | Home | home | Home screen |
| Blocking | Protection | shield | Blocking hub |
| Activity | Insights | insights | Activity screen, segmented `Report · Log` |
| Advanced | Apps (firewall) | sliders | Advanced hub |

- Settings still opens from Home's gear.
- Back from a sub-screen still pops to its tab root.
- `tabOf(route)` maps:
  - firewall, profile, automation, schedule, network, health and reward routes to **Advanced**;
  - filter, threat and DNS routes to **Blocking**;
  - privacy and activity routes to **Activity**.

## Home

Top to bottom:
1. **Title row:** "AdZero" and the settings gear. The profile chip shows only when more than one profile exists or the firewall is on.
2. **Hero:** mark, state word and one line.
   - When protection is off, the line says what AdZero is for: "Blocks ads and trackers in every app. Everything stays on this phone."
   - Other states keep their current lines.
3. **Power row:** unchanged.
4. **When on:** the blocked / checked ledger, then a row "See what was blocked" that opens the Activity tab.
5. **Warning banners:** Private DNS and upstream failures, unchanged.
6. **The "Controls" group is removed.**

## Blocking tab

1. Title "Blocking" and a one-line lede.
2. Group **What's blocked:** Blocklists and rules; Threat protection.
3. Group **DNS:**
   - the Cloudflare / Quad9 preset radios, moved here from Settings;
   - an "Encrypted DNS" row that opens the custom-server screen.
4. Profiles, Automation and Schedules move to Advanced.

## Activity tab

- The segmented control becomes `Report · Log`. Network moves to Advanced.
- **Report** (was Privacy):
  - range chips, the hero, the category bar and the lists stay as they are;
  - the checklist moves to the bottom, titled "Make protection stronger";
  - unmet checks use the warn tone (amber) and the word "Not set" instead of red "Failed", and each keeps its fix button;
  - the "Ads & rewards" link moves to Advanced.
- **Log:** unchanged.

## Advanced tab

- Lede: "Extra control for people who want it. Everything here is optional."
- Groups:
  1. **Per-app control:** App firewall, with an "Experimental" badge and On / Off. It opens today's firewall screen unchanged.
  2. **Switch automatically:** Profiles (shows the active name), Automation, Schedules.
  3. **Network:** Network usage & connections (the former Network segment as its own screen); Network health.
  4. **Ads:** Ads & rewards.

## Settings

- Keeps: Appearance, Activity history, Quick Settings tiles, Backup, and the version footer.
- The DNS section is removed, because it now lives in Blocking.

## Testing

Update the tests that name the old tabs or segments, then run only these on the emulator:
- app: `AppFlowTest#openFirewallEditARuleAndSwitchTheMode`, `ProtectionTest`, `PrivacyTest`, `ProfilesTest`;
- modules: `:feature:settings` (the DNS radios move) and `:feature:privacy` (checklist wording and order). `:feature:home` has no instrumented tests; the app tests cover Home.

Then capture new screenshots of the 4 tabs and Settings.

## Order of work

1. Navigation, tab mapping and Home.
2. Blocking and Activity.
3. Advanced and Settings.
4. Tests, screenshots and a commit per step on `design/new-user-ia`.
