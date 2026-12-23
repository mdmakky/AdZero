# Screen inventory (before the redesign)

Base: `design/full-app-redesign` at `3ee9ed7`.

Paths are relative to each module's `src/main/kotlin/app/adzero/...`. "Before" screenshots are in [before/](before/), taken on the emulator (API 35, 1080×2400, 420 dpi, dark theme, real local data, no settings changed).

## Navigation model

- One `NavHost` in `app/MainActivity.kt:142` with **30 routes**.
- Home is the hub. Every feature is a push from Home, and nothing is reachable sideways.
- There is no bottom bar, rail or drawer.
- `back` pops to Home, `pop` pops one level.
- Transitions are the Navigation defaults.
- `MainActivity.kt:125` gates `OnboardingScreen` on `settings.onboardingComplete`. It is not a route.
- External entry points:
  - Quick Settings tiles: protection, firewall, profile (long press opens Profiles or Firewall, `MainActivity.kt:186`).
  - Deep links via `routeOf(intent)` (`:99`).
  - The VPN notification.
- Theme: `ThemeMode` SYSTEM / LIGHT / DARK from Settings (`MainActivity.kt:113`).

```
Onboarding (4 pages) ──► Home
Home ─┬─ Settings ─┬─ Encrypted DNS
      │            └─ (Backup dialogs inline)
      ├─ Protection health
      ├─ Privacy ─┬─ Privacy checks
      │           ├─ App privacy ─► Domain
      │           └─ Domain
      ├─ Network ─┬─ Data usage ─► App usage
      │           ├─ Live connections (detail dialog)
      │           ├─ Diagnostics
      │           └─ Reports ─► Domain
      ├─ Ads & rewards ─┬─ How it works
      │                 ├─ Lab (overflow menu)
      │                 └─ Reward app ─► Session
      ├─ Activity (log)
      ├─ Blocklists and rules ─► Threat lists
      ├─ App firewall ─┬─ App detail
      │                └─ Firewall settings (defaults)
      └─ Profile chip (sheet) ─► Profiles ─┬─ Profile editor ─► Profile apps ─► App detail
                                           ├─ Schedules
                                           └─ Automation
```

## Screens

| # | Route | Screen (file:line) | Purpose | Overlays | States today | Before |
|---|---|---|---|---|---|---|
| 1 | — | `OnboardingScreen` (onboarding/OnboardingScreen.kt:43) | 4 pages: rules, how it works, limits, what it asks for | — | none needed; no skip or page dots | not captured¹ |
| 2 | `HOME` | `HomeScreen` (home/HomeScreen.kt:56) | Protection state, counts, power, hub | Profile sheet (`ProfileChip`), snackbar | 7 protection states as text only | `01-home` |
| 3 | `SETTINGS` | `SettingsScreen` (settings/SettingsScreen.kt:41) | DNS provider, logging, theme, tiles, backup, about | Backup: export, unlock, working, confirm, rejected, restored, exported | — | `10`, `10b` |
| 4 | `ENCRYPTED_DNS` | `EncryptedDnsScreen` (settings/EncryptedDnsScreen.kt:67) | Resolver health, main and fallback, custom DoH/DoT | — | checking spinner, failed text | `11`, `11b`, `11c` |
| 5 | `HEALTH` | `ProtectionHealthScreen` (network/HealthScreen.kt:39) | Protection overview checks | — | status words | `02` |
| 6 | `PRIVACY` | `PrivacyScreen` (privacy/PrivacyScreen.kt:50) | Range, hero sentence, category bar, top trackers/apps, firewall stats | — | loading blank; notices | `03`, `03b` |
| 7 | `PRIVACY_CHECKS` | `ChecksScreen` (privacy/Checklist.kt:118) | Score and checklist | — | spinner, not-run blank | `16` |
| 8 | `PRIVACY_APP` | `AppPrivacyScreen` (privacy/AppPrivacyScreen.kt:52) | One app's domains | — | loading blank | — |
| 9 | `PRIVACY_DOMAIN` | `DomainScreen` (privacy/DomainScreen.kt:48) | One domain: verdict, lists, apps, days | — | loading blank; FAILED renders nothing | — |
| 10 | `NETWORK` | `NetworkScreen` (network/NetworkScreen.kt:42) | Today figures, traffic, health, recent | — | no-access, loading | `04`, `04b` |
| 11 | `NETWORK_CONNECTIONS` | `ConnectionsScreen` (network/ConnectionsScreen.kt:80) | Live connections, search, chips | Detail dialog (10 fields) | off, empty, no match | `04c` |
| 12 | `NETWORK_USAGE` | `DataUsageScreen` (network/UsageScreen.kt:42) | Per-app usage, day bars | — | no access, loading, empty | `18` |
| 13 | `NETWORK_USAGE_APP` | `AppUsageScreen` (network/UsageScreen.kt:83) | One app's usage | — | loading, none | — |
| 14 | `NETWORK_DIAGNOSTICS` | `NetworkDiagnosticsScreen` (network/DiagnosticsScreen.kt:56) | Run checks, expandable rows | — | running, not run, results | `04d` |
| 15 | `NETWORK_REPORTS` | `ReportsScreen` (network/ReportsScreen.kt:51) | Range report: usage, DNS, connections | — | loading, parts off | `17`, `17b` |
| 16 | `REWARD` | `RewardScreen` (reward/RewardScreen.kt:55) | Allowances, recent ad activity | Overflow menu (1 item), allow dialog, "not recorded" dialog | loading blank, off, empty | `05` |
| 17 | `REWARD_HOW` | `RewardHowScreen` (reward/RewardScreen.kt:187) | Explainer text | — | — | `19` |
| 18 | `REWARD_APP` | `RewardAppScreen` (reward/RewardAppScreen.kt:51) | One app: allowance, sessions, settings | Allow dialog | loading blank, empty | — |
| 19 | `REWARD_SESSION` | `RewardSessionScreen` (reward/RewardSessionScreen.kt:41) | Session facts, domains, inference | Confidence dialog | null blank | — |
| 20 | `REWARD_LAB` | `RewardLabScreen` (reward/RewardLabScreen.kt:40) | Host verdict simulator | App picker dropdown | no loading | `20` |
| 21 | `ACTIVITY` | `ActivityScreen` (activity/ActivityScreen.kt:38) | DNS log, All/Blocked | Row dialog (Allow/Block) | empty/off one line | `06`, `06b`, `21` (dialog) |
| 22 | `FILTERS` | `FiltersScreen` (filters/FiltersScreen.kt:85) | Lists, add URL/file, rules, auto update, presets | URL dialog, accept-smaller confirm | text "working…", inline errors | `07`–`07d` |
| 23 | `THREATS` | `ThreatScreen` (filters/ThreatScreen.kt:45) | Threat lists with provenance | — | none note, error, stale | `12` |
| 24 | `FIREWALL` | `FirewallScreen` (firewall/FirewallScreen.kt:65) | App list, search, chips, sort | Sort menu, About sheet, mode dialog, profile sheet, snackbar | loading, empty per filter | `08`, `08b` |
| 25 | `FIREWALL_APP`, `PROFILE_APP` | `AppDetailScreen` (firewall/AppDetailScreen.kt:57) | One app's rule and flows | — | loading, gone, no flows | `14`, `14b` |
| 26 | `FIREWALL_DEFAULTS` | `FirewallDefaultsScreen` (firewall/DefaultsScreen.kt:41) | Firewall switch, defaults, unknown traffic, keep-on | Mode dialog, About sheet | — | `13`, `13b`, `15` (About sheet) |
| 27 | `PROFILES` | `ProfilesScreen` (firewall/ProfilesScreen.kt:74) | List, switch, new, links | New profile dialog, snackbar | loading | `09b`, `22` (dialog) |
| 28 | `PROFILE` | `ProfileEditorScreen` (firewall/ProfileEditorScreen.kt:54) | Rename, default, app rules, domain rules | Rename dialog, delete confirm | null header only | `09e` |
| 29 | `PROFILE_APPS` | `FirewallScreen` in profile mode | Per-profile app rules | as 24 | as 24 | — |
| 30 | `SCHEDULES` | `SchedulesScreen` (firewall/ScheduleScreen.kt:87) | Time schedules | Schedule dialog with a nested time-picker dialog | loading, empty | `09d` |
| 31 | `AUTOMATION` | `AutomationScreen` (firewall/AutomationScreen.kt:51) | Condition to profile | Dropdown per row | no spinner | `09c` |
| — | sheet | `ProfileChip` sheet (firewall/ProfileChip.kt:56) | Quick profile switch | — | — | `09-profile-sheet` |

¹ Onboarding shows only on a fresh install or with cleared data. The project rules forbid that on both devices. It will be captured through an instrumented screenshot in Phase 5.

Screens marked "—" in the Before column need data or a deeper path. They are documented from code; the redesign phase captures them after-only, or by instrumented screenshot.

## Overlays

| Kind | Count | Where |
|---|---|---|
| `AlertDialog` (decisions) | 9 | Activity row, accept smaller, mode change, delete profile, restore confirm, remove (none!), schedule, time picker (nested), new/rename profile |
| `AlertDialog` (info only) | 4 | Reward "not recorded", confidence rules, connection detail, backup rejected/restored/exported |
| Progress dialog | 1 | Backup working |
| `ModalBottomSheet` | 2 | Profile switch, About firewall |
| `DropdownMenu` | 5 | Firewall sort, reward overflow, automation pickers ×5, lab app picker |
| Snackbar | 2 hosts | Home, Firewall (profile switch) |
| Toast | 1 | "Tile already added" (`MainActivity.requestTile`) |

## Shared components today

| Component | Where defined | Notes |
|---|---|---|
| `AdZeroTheme`, `Space`, `Brand` | core/design | 5-step spacing, Hanken Grotesk, violet-tinted neutrals; no tertiary, success or warning |
| `ScreenHeader`, `SectionTitle` | core/design/ScreenHeader.kt | Used by 27 screens; 38sp title, not pinned |
| `ZeroMark` | core/design/ZeroMark.kt | Brand mark, Home and Onboarding only |
| Icons | core/design (4), firewall (4), reward (1), app (1), vpn (1) | No icon set; text glyphs used as icons |

## Duplicated local components (consolidation targets)

| Pattern | Copies |
|---|---|
| Muted paragraph (`Body` / `Note` / `Small`) | 9+ |
| List row (`LinkRow`, `ValueRow`, `InfoRow`, ad-hoc rows) | ~8, with min heights 56/60/64/none |
| `AppIcon` | 4, plus 2 loader typealiases |
| Switch row (`SwitchRow`, `ToggleRow`, inline) | 5 |
| Radio row (`Choices`, `Choice`) | 4 |
| Loading spinner block | 5, plus 6 screens that render nothing |
| Status word + colour row | 2 (Health, Diagnostics) |
| Range chips / filter chip rows | 4 |
| Primary 56dp button | 2 (Home, Onboarding) |
| Search field | 2 different styles |
| Info dialog vs info sheet | both patterns |
