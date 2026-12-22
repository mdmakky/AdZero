# M3 UI plan

This follows the existing design system (`:core:design`):
- dark-first, deep charcoal `#131216`, violet accent `#7658F6`, lavender `#C3B5FF`;
- Hanken Grotesk; rounded surfaces; light theme supported.

No generic card grids: screens are lists and sections with one hero element at most. Every number comes from the service or the database. While data loads, a screen shows nothing or "Not enough activity yet", never a placeholder number.

## Navigation

| Route | Screen | Reached from |
|---|---|---|
| `privacy` | Privacy dashboard | Home ("Privacy" row, under the protection state); bottom of Activity |
| `privacy/domain/{name}` | Domain detail | Dashboard lists, Activity rows |
| `privacy/app/{uid}` | App privacy detail | Dashboard "Apps"; the firewall app detail ("Privacy activity") |
| `privacy/checks` | Diagnostics | Dashboard checklist; Home warnings |
| `profiles` | Profile list | The profile chip (Home, firewall screen); Firewall settings |
| `profiles/{id}` | Profile editor | Profile list |

## Privacy dashboard (`privacy`)

```
Privacy                                        [Today ▾ 7 days · 30 days]
┌ hero ──────────────────────────────────────────────────────┐
│  1,284 lookups · 312 blocked                                │
│  Trackers 188 · Ads 97 · Malware 2 · Other lists 25         │   ← category split, a single stacked bar
└────────────────────────────────────────────────────────────┘
Privacy checklist  72 / 100                          See why ›     ← hidden when any check could not run
  ✕ Lockdown is off                         −10   Fix ›
  ✓ Lookups go through AdZero
  ! Firefox uses its own encrypted DNS      −5    What this means ›
Most contacted trackers                                            ← TRACKERS category only
  graph.example-tracker.com    44   blocked      ›
  …
Apps contacting trackers                                           ← only rows with a known UID
  Weather Pro                  61 tracker lookups ›
  …
Firewall now                                                       ← live FirewallStatus; hidden when the firewall is off
  9 open connections · 1,203 allowed · 41 refused · 3 not attributed
"Counts are at least these numbers: Android answers repeated lookups from its own cache."
```

- The range chips switch between today, 7 days and 30 days, all from `domain_stat`.
- The empty state, before any data: "AdZero shows what apps look up once protection has run for a while." There is no fake chart.
- When `logActivity` is off: "Activity is off, so AdZero keeps no history. Live numbers still show." Below it, the firewall section and the checklist.

## Domain detail (`privacy/domain/{name}`)

- Name, category chip (Tracker, Ads, Malware, Other lists, Not listed) and the verdict now, with its reason ("Blocked by HaGeZi Pro", "Allowed by your rule").
- Lookups per day as a small bar row over the selected range.
- Apps that looked it up, with counts. "Android DNS resolver" and "App not recorded" are their own rows.
- Actions: "Allow" or "Block" for all profiles (a global rule), or only in the active profile (a profile rule). Each action says which.

## App privacy detail (`privacy/app/{uid}`)

- App name and icon (`InstalledApps`), and lookups split by category.
- Its top domains, each linking to the domain detail.
- In firewall mode: connections allowed and refused (`flow_event`), and whether it uses its own encrypted DNS.
- A link to the app's firewall rule.
- For a shared UID it says "Shared by N apps", as the firewall screen does.

## Diagnostics (`privacy/checks`)

A list with one row per check, each showing its state (passed, failed, could not check, not applicable), a measured detail ("Cloudflare answered in 38 ms"), and a fix when there is one: a deep link to Android's VPN or Private DNS settings, or to AdZero's own settings. "Run again" repeats the checks. Score weights are listed at the bottom under "How the checklist is scored".

## Profiles (`profiles`, `profiles/{id}`)

```
Profiles
  ● Default          active        12 app rules · 3 domain rules
  ○ Work                           40 app rules · 1 domain rule
  ○ Home                           0 app rules
  [ + New profile ]   Home · Work · Custom
What a profile holds: app rules, the default for other apps and domain rules.
Firewall on or off, lists, DNS provider and logging apply to every profile.
```

- **Switching:** tap a row. A single snackbar follows: "Work is on. Newly blocked apps lose their connections now. Cached lookups can take up to a minute." Switching never restarts the tunnel, so no confirmation dialog appears (unlike the firewall on/off switch).
- **Editor:**
  - Name and template icon.
  - "Apps without their own rule", reusing `DefaultsScreen`'s control.
  - The app rules: the firewall list filtered to this profile, editing a profile other than the active one.
  - Domain rules for this profile.
  - Duplicate and Delete. Default can't be deleted. Deleting the active profile asks first, then switches to Default.
- **Profile chip:** on Home under the protection state, and in the firewall screen header ("Profile: Work ▾"). Tapping it opens a bottom sheet with the profiles, for one-tap switching.
- **Notification:** the protection notification adds "· Work" when a profile other than Default is active.
- **Quick Settings tile (UF-4, stretch):** "AdZero profile". Tapping it cycles to the next profile, and a long press opens the list.

## Copy rules

- The checklist is never called a security score. It doesn't say "you are safe", and it uses no red or green "grade" colour. The violet accent marks state, and the error colour only marks a failed check.
- "Tracker" means "listed in a tracker list you enabled". The about sheet says so.
- "At least" appears on every count that Android's cache can hide.
- An unknown UID is shown as "Not attributed", and UID 1051 as "Android DNS resolver".

## Accessibility and testing hooks

- Every row has a `contentDescription` that includes its numbers. Range chips and the profile chip are toggleable semantics, as with the M2 firewall rows.
- Compose UI tests use stable test tags for: dashboard sections, checklist rows, profile rows and the chip.
