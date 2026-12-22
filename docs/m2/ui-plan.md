# M2 firewall UI plan (Jetpack Compose)

Status: plan for review. No code is integrated. It builds on the data model in [`data-model.md`](data-model.md) and the limits in [`spike/REPORT.md`](../../spike/REPORT.md).

## Ground rules from the spec that shape every screen

| Rule (source) | UI consequence |
|---|---|
| "Never show a state the engine cannot confirm" (spec rule 1) | "Blocked" counts and recent connections come only from the running forwarder or the bounded log. No sample data, not even in previews shipped to users. |
| Firewall gate (spec, module 7) | Until device tests prove attribution and dropping on **Wi-Fi and mobile data**, the feature is labelled **Experimental** on the firewall screen and in the home link. The S20 run had mobile data off, so the gate is not passed yet. |
| Exclusion is not blocking (spec rule 4) | No "exclude from VPN" control exists in M2 at all |
| OS blocking is not AdZero blocking (spike) | Android 15 cuts network for cached background apps. AdZero never counts or labels that as its own block. Only `FlowVerdict.blocked` counts. |
| Firewall fails open (spike) | Every "Blocked" statement is qualified by the protection state. When protection is not ON, the app list header says "Firewall is not running: these rules apply only while AdZero is on". |

## Design language

The tokens already exist; no new colours are needed.

- **Colour roles.** Background `#131216` (dark) or `#FAF9FC` (light). Violet `#7658F6` is `primaryContainer`. Lavender `#C3B5FF` is the dark `primary`. Screens use `ColorScheme` roles only, as `Color.kt` requires.
- **Gradient.** Used only where state is expressed, not as decoration: the `ZeroMark` gradient (lavender to violet). The firewall reuses it in one place, the per-app header's status ring (see "New components"). Nothing else gets a gradient. This keeps it meaningful.
- **Surfaces.** The existing screens are flat: rows on `surface`, separated by spacing, with no card grid. The firewall keeps that. Rows sit on `surface`. The only raised surfaces are:
  - the search field (`surfaceContainerHigh`, `shapes.medium`, 18 dp);
  - the per-app network panel (`surfaceContainer`, `shapes.large`, 28 dp);
  - bottom sheets.
- **Type.** Hanken Grotesk scale from `Theme.kt`: `displaySmall` via `ScreenHeader`, `titleMedium` for row titles, `bodySmall` and `onSurfaceVariant` for secondary lines, and `tnum` digits for counts (as in `HomeScreen.Count`).
- **Motion.**
  - The status ring animates with `tween(700)`, matching `ZeroMark`.
  - Row state changes use `animateContentSize` and the Material 3 Switch's own animation.
  - Only list items that move get `animateItem()` (Compose `LazyColumn`).
  - No motion when the system "Remove animations" setting is on. Compose's animation APIs already honour the animator duration scale. Verify this on a device (open question A1).

## Navigation

The existing `NavHost` in `MainActivity.Destinations` uses string routes and `launchSingleTop`. Back is `popBackStack(HOME)`. New routes:

| Route | Screen | Back goes to |
|---|---|---|
| `firewall` | `FirewallScreen` (app list) | home |
| `firewall/app/{uid}` | `AppDetailScreen` | `firewall` (`nav.popBackStack()`, not to HOME) |
| `firewall/defaults` | `FirewallDefaultsScreen` | `firewall` |
| `firewall/profiles` | `ProfilesScreen` (M3, see profiles) | `firewall` |

- `HomeScreen` gains one `LinkRow`: "App firewall", with an "Experimental" suffix until the gate passes. A stateless new callback, `onOpenFirewall`, is added. This is a one-line change to an existing screen at integration, not now.
- New module `:feature:firewall`, a stateless screen module like the others. It depends on `:core:design` and `:core:data` (for `AppGroup`, `AppRule` and `FlowEvent`, as `:feature:filters` uses `Rule`), and on `:vpn` for `ProtectionStatus`, as `:feature:home` does.
- `FirewallViewModel` lives in `:app`, as `FiltersViewModel` does. It exposes `stateIn(WhileSubscribed(5_000))` flows from `FirewallRepository` and `FlowLog`.
- App icons are loaded in the ViewModel layer off the main thread. Use `PackageManager.getApplicationIcon`, then `toBitmap()` from core-ktx (already in the catalogue), held in a bounded `LruCache` keyed by package and `lastUpdateTime`. The screen receives `ImageBitmap?`, so screens stay free of `PackageManager`.

## Screen 1: app list (`firewall`)

```
←                                              ⋮ (Defaults · Profiles)
App firewall                                   ← displaySmall (ScreenHeader)
Experimental · Profile: Default ▾              ← labelMedium; profile chip M3 only
┌──────────────────────────────────────────┐
│ ⌕  Search apps                            │  ← search field
└──────────────────────────────────────────┘
[All] [Blocked] [Recently active] [System]     ← FilterChip row, scrolls horizontally
Sort: Name ▾                                   ← TextButton → menu: Name, Recently active, Blocked first

 ◉  Chrome                           Allowed   ← 60 dp min row; trailing state text, not just colour
 ◉  Example Game              Wi-Fi only       ← partial rule summarised in words
 ◉  News Reader                       Blocked  ← primary colour + text
 ◉  Google Play services (+3)  Allowed         ← shared-UID group, count of packages
 ◌  UID 10234 · Unknown app          Allowed   ← no visible package (package visibility)
 ── Not installed ──────────────────────────
    com.old.app                   Blocked  ✕   ← orphan rules, remove action
```

| Element | Behaviour |
|---|---|
| Row | Tap opens detail. Long press, or the TalkBack custom action "Block on all networks" / "Allow", toggles complete blocking in place. There is no switch per row: a single switch cannot express "Wi-Fi only", and the spec warns against excessive controls. |
| State text | Shows the resolved effect, not the raw flags: "Allowed", "Blocked", "Wi-Fi only", "Mobile only", "Blocked when roaming", "Blocked when screen off", "Blocked (default)" (no own rule, profile default blocks). |
| Filters | **All** (user apps). **Blocked**: any block bit set, own rule or default. **Recently active**: has a `flow_event` in the last 24 h, from `FlowLog.lastActive()`. **System**: shows system groups. These are hidden by default because blocking them can break the phone (open question S1). |
| Search | Matches label and package name, case-insensitive. Filtering happens in the ViewModel. |
| Sort | Name (default, locale collation), Recently active, Blocked first. Saved in `rememberSaveable` only, so it is not persisted. |
| Header status | "Firewall is not running: rules apply only while AdZero is on" when protection is not ON. "Firewall is off" when `firewallEnabled` is false, with a "Turn on" action. |

## Screen 2: per-app detail (`firewall/app/{uid}`)

```
←
 [icon with status ring]
News Reader                                    ← headlineMedium
com.example.news                               ← bodySmall, selectable text
┌── Network access ─────────────────────────┐  ← surfaceContainer, shapes.large
│ Wi-Fi and other networks          [ ● ]   │  ← toggleable row, Switch(onCheckedChange = null)
│ Mobile data                       [ ● ]   │
│   While roaming                   [ ● ]   │  ← indented, disabled when mobile is blocked
│ When the screen is off            [   ]   │
└───────────────────────────────────────────┘
Blocking takes effect for new and open connections.   ← bodySmall (true per the enforcement contract)

Use profile default                             ← TextButton, clears the rule; shown only if a rule exists

Recent connections                              ← SectionTitle
 TCP 142.250.1.1:443    Wi-Fi   Blocked   12:03
 UDP 8.8.8.8:53         Wi-Fi   Allowed   12:01
 (empty) No connections recorded yet. / Logging is off in Settings.

ⓘ Shares network access with 3 other packages:  ← shown for shared UIDs only
  com.google.android.gms, com.google.android.gsf, …
  Android gives them one identity, so AdZero can only allow or block them together.
```

- Switches show **"allowed"** (on) for each network. Users think "Wi-Fi: on". The model stores block bits, and the ViewModel inverts them. One meaning per control.
- Roaming is disabled with the supporting text "Mobile data is already blocked" when `blockMobile` is set.
- Recent connections come from `FlowLog.recentFor(uid)`, up to 200 rows. Remote addresses are shown as numeric IPs (open question L1). DNS lookups for this UID come from `event.uid` and appear as a second section, "Recent lookups", with the domain, using the M1 `EventRow` look.
- UID `1051`, system UIDs and unknown flows have no detail screen in M2. See S1.

## Screen 3: global defaults (`firewall/defaults`)

| Control | Values | Copy |
|---|---|---|
| Firewall | on / off (`firewallEnabled`) | "When off, AdZero still filters lookups but lets every app connect." |
| Apps without their own rule | Allowed / Blocked on mobile data / Blocked everywhere (radio, the `Choices` pattern from Settings) | "Includes apps you install later." This one setting covers "new apps". There is no separate "first seen" tracking (open question D1). |
| Traffic Android can't match to an app | Allow (default) / Block | "Android couldn't say which app made about 1 in 140 connections on our test phone. Blocking them may break things without saying which app is affected." Always backed by a live count: "N this session". |
| Activity log | Links to the existing Settings toggle | Single source: the Settings `logActivity` switch, which covers both logs. |

## Profiles (`firewall/profiles`), planned for M3

The spec schedules profiles for M3. The M2 schema already supports them (see `data-model.md`). Planned UI:

- A list of profiles with a radio for the active one. Actions: rename, duplicate, delete. "Default" cannot be deleted.
- **A profile contains:** the rule for each app, and the "apps without their own rule" default. **It does not contain:** firewall on or off, unknown-traffic policy, DNS provider, blocklists or logging. The profile screen lists these in one line, so users are not surprised.
- Switching takes effect at once: the snapshot is rebuilt and open flows are re-evaluated. Nothing restarts, which meets the spec's "takes effect without a restart".
- Automation (time, Wi-Fi network) is M5, not designed here.

## Lockdown and always-on guidance

Placed on the defaults screen under "Keep the firewall on". Also linked from the "Firewall is not running" header.

```
Keep the firewall on
If AdZero stops, another VPN starts, or Android ends it, blocked apps get their connection back.
To prevent that, turn on both settings in Android's VPN settings:
  • Always-on VPN
  • Block connections without VPN
Status: Always-on ✓ · Block connections ✗        ← from ProtectionStatus.alwaysOn / lockdown
[Open VPN settings]                               ← Settings.ACTION_VPN_SETTINGS
With both on, nothing connects while AdZero is off, including AdZero's own updates.
```

- The status comes from `VpnService.isAlwaysOn()` and `isLockdownEnabled()` (API 29), which only the running service can read ([VpnService](https://developer.android.com/reference/android/net/VpnService#isLockdownEnabled())). When protection is off, the status line is hidden rather than guessed.
- The deep link is [`Settings.ACTION_VPN_SETTINGS`](https://developer.android.com/reference/android/provider/Settings#ACTION_VPN_SETTINGS). Apps cannot turn either setting on themselves.
- Prerequisite: M2 must remove `SUPPORTS_ALWAYS_ON=false` from the `:vpn` manifest. The spike showed that a full tunnel works under lockdown. That is an integration task, and the `ARCHITECTURE.md` note says to revisit it in M2.

## Honest limitation copy (shown in an "About the firewall" sheet, and inline where relevant)

| Limit | Copy |
|---|---|
| One VPN | "Android runs one VPN at a time. Starting another VPN turns AdZero, and the firewall, off." |
| Fail open | "If AdZero isn't running, blocked apps can connect. Use 'Block connections without VPN' to prevent this." |
| Shared UID | "Some apps share one network identity with others. AdZero can only allow or block them together." |
| ICMP | "Ping and other non-TCP/UDP traffic is refused for every app while the firewall is on. It can't be matched to an app." |
| Private DNS | "With Private DNS set to a provider hostname, Android encrypts every app's lookups to that provider. AdZero can't filter them or block them per app. Connections are still blocked per app." (Wording depends on PD1.) |
| OS background limits | "Android may also cut background apps off by itself. AdZero only shows blocks it made." |
| Unknown | "Some connections can't be matched to an app. You choose whether they're allowed." |
| Experimental | "Per-app blocking is still being tested on real phones. Check that an app you block is really offline." |

## States

| State | Treatment |
|---|---|
| Loading (app catalogue not read yet) | `ScreenHeader` plus a centred `CircularProgressIndicator`. The list does not flash empty. `null` means "not loaded", as `AppViewModel.settings` already does. |
| Empty search | "No apps match '…'" plus a "Clear search" TextButton |
| Empty filter | "No blocked apps" / "No connections in the last day" |
| Package catalogue failed | Error text with a liveRegion (as `FiltersScreen` does) and "Try again" |
| Firewall off or not running | Header banner (see Screen 1). Rules stay editable. |
| Rule write failed | Unlikely with Room. Failures surface in the same error line, nothing is hidden. |

## Accessibility

- **TalkBack.**
  - Each app row merges into one node: "News Reader, blocked on mobile data". Custom actions "Block on all networks" and "Allow on all networks" use `semantics { customActions }`.
  - Network rows use `toggleable(role = Role.Switch)` with `Switch(onCheckedChange = null)`, exactly as `FiltersScreen.BlocklistRow` does.
  - The status ring is decorative (`contentDescription = null`). Its state is always in adjacent text, as the `ZeroMark` doc requires.
  - Headings use `semantics { heading() }` (`ScreenHeader` and `SectionTitle` already do).
  - The "Firewall is not running" banner is `liveRegion = Polite`.
- **200 % font.**
  - Rows use `heightIn(min = 60.dp)`, never a fixed height.
  - Trailing state text wraps under the title when the row is narrower than title plus state. Use `FlowRow`, or a `Column` fallback when `LocalDensity.fontScale > 1.5`.
  - The filter chips row scrolls horizontally.
  - Test at 200 % in `AppFlowTest`-style UI tests (see `test-plan.md`).
- **Not colour alone.** Every state has words. Colours come from the existing `ContrastTest`-checked roles.
- **Touch targets** are at least 48 dp (Material defaults, `IconButton`).

## Components: reuse and new

| Reuse as-is (`:core:design`) | Use |
|---|---|
| `AdZeroTheme`, `Space`, shapes, typography | Everything |
| `ScreenHeader(title, onBack, actions)` | All firewall screens. The overflow menu goes in `actions`. |
| `SectionTitle` | "Network access", "Recent connections", "Keep the firewall on" |
| `ZeroMark` | Not on firewall screens; it means protection on or off. Home keeps it. |
| `ic_back`, `ic_close`, `ic_next`, `ic_settings` | Back, remove orphan, row chevrons, overflow |
| Material 3 `FilterChip`, `Switch`, `RadioButton`, `AlertDialog`, `TextButton` | As in Activity, Filters and Settings |

| New, in `:feature:firewall` unless reused twice | Why |
|---|---|
| `AppRow(icon, label, summary, onClick, actions)` | List row with icon. Lives in the firewall module. |
| `StatusRing(state, icon)` | The ZeroMark gradient as a ring around the app icon: full for allowed, slashed for blocked, partial arc for conditional. Decorative. |
| `NetworkPanel` | The rounded panel of toggle rows |
| `SearchField` | `OutlinedTextField` styled like `FiltersScreen`'s domain field, with a leading search icon |
| Icons `ic_search`, `ic_wifi`, `ic_mobile`, `ic_roaming`, `ic_screen_off` | Vector drawables in `:core:design` res, next to the existing ones |
| `SwitchRow` | Settings, Filters and Firewall would each hold a private copy of the toggleable row. Promote it to `:core:design` when the firewall becomes the third user. Do not refactor M1 screens in M2. |

## Open questions

- **N1.** Should Ethernet, USB and Bluetooth tethering follow the Wi-Fi rule (proposed), or get their own toggle?
- **S1.** Should system UIDs (< 10000, e.g. 1000, 1051) and system app groups be blockable at all? Proposed for M2: shown read-only under the "System" filter, never blockable.
- **D1.** Is "apps without their own rule" enough, or do users need "block newly installed apps only"? The second option needs install-time tracking: a `firstSeen` column and a receiver.
- **L1.** Remote IP addresses in the log (see `data-model.md`).
- **A1.** Confirm on a device that the animations respect "Remove animations".
- **P1.** Ship the profiles UI in M2 or M3 (see `data-model.md`)?
- **PD1.** In M1, a Private DNS hostname broke lookups, because the tunnel carried only AdZero's DNS. In a full tunnel, the resolver's DoT (UID 1051, port 853) would be forwarded like any other flow. Lookups would then work but **bypass AdZero's DNS filtering**. The spike did not test this. Choose one: (a) refuse UID 1051 traffic to port 853, which keeps M1's behaviour (lookups fail, and Home already explains why); or (b) forward it and tell the user that filtering is off. (a) is consistent with M1 and the spec. Decide before writing the copy.
