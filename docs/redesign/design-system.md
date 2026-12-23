# Design system

Status: built in `core/design` (Phase 2). Every screen uses it since Phase 3.

The system implements the approved direction: OLED black and Mangrove, from [design-direction.md](design-direction.md). The browser reference is `design-preview/`.

## See it on a device

The catalog is in debug builds only:

```sh
adb shell am start -n app.adzero/.DesignCatalogActivity
```

It shows every component with sample data. Tap the Protection row to run the connect sequence. "Theme: dark" switches to light.

Emulator captures:
- [phase2-catalog-1.png](phase2-catalog-1.png)
- [phase2-catalog-starting.png](phase2-catalog-starting.png)
- [phase2-catalog-2.png](phase2-catalog-2.png)
- [phase2-catalog-3.png](phase2-catalog-3.png)
- [phase2-sheet.png](phase2-sheet.png)
- [phase2-dialog.png](phase2-dialog.png)

## Tokens

| Token | Where | Notes |
|---|---|---|
| `DarkColors` / `LightColors` | `Color.kt` | M3 schemes. Dark has a true-black ground with green-traced surfaces. `primary` is Mint, for text and icons. `primaryContainer` is the Mangrove fill. |
| `AdZero.colors` | `Color.kt`, `Theme.kt` | Roles M3 lacks: `accentFill`, `onAccentFill`, `accentText`, `accentSoft`, `mark`, `ok`, `warn`, `warnSoft`, `badSoft`, `dangerFill`, `hairline`, `hairlineStrong`. |
| `Brand` | `Color.kt` | `Mangrove`, `Mint`, `Leaf`, `LeafLight`. Only the mark and the launcher icon paint these directly. |
| `Space` | `Theme.kt` | 4, 8, 12, 16, 20, 24, 40 dp. |
| `Radius` | `Theme.kt` | 10, 16, 22, 28 dp. Groups use 22; power rows, sheets and dialogs use 28. |
| `Motion` | `Theme.kt` | 160, 280 and 420 ms, and a 900 ms count-up. `Emphasized` and `Settle` easings. Compose follows the system animation scale. |
| Type | `Theme.kt` | `displayMedium` 52 (state word), `displaySmall` 34 (large titles), `headlineLarge` 30 with tabular figures, `titleLarge` 22 (sheets and dialogs). Hanken Grotesk is bundled. |

`ContrastTest` checks every text pair against WCAG AA (4.5:1), and graphics such as the mark and the switch track against 3:1. It covers both themes and the extra roles.

## Components

| Component | Replaces / used for |
|---|---|
| `ZeroMark(state, glow)` | The Home mark. `MarkState.Off` is a plain "0". `Starting` runs an orbiting arc. `On` strikes the slash through with a pop. `ZeroMark(active)` still works for existing callers. |
| `ZeroMarkWatermark` | The faint rotated mark behind the Home hero. |
| `AzGroup { row { } }`, `AzGroupLabel`, `AzNote` | Grouped inset lists with hairlines. Replaces `SectionTitle` and the ad-hoc row columns. |
| `AzRow`, `AzSwitchRow`, `AzRadioRow`, `AzLeadIcon` | Every list row. A switch or radio row is one accessible control. |
| `Modifier.azGroupItem(index, count, dividerInset)` | Group styling for `LazyColumn` items, so long lists stay lazy. |
| `AzSegmented` | The Insights switcher (Privacy · Network · Log). |
| `AzSwitch` | M3 switch in Mangrove; the thumb grows while pressed. |
| `AzPowerRow` | Master switches (protection, firewall). Accent tint while on; presses in. |
| `AzIconTile`, `AzBadge`, `Tone` | Icon tiles for settings, checks and headers; Blocked / Allowed / Failed pills. |
| `AzSheetHeader`, `AzPickCard` | Every bottom sheet's header, and picker cards (profiles, templates, automation targets). `inset = 0.dp` inside dialogs. |
| `AzDialog` | Every dialog: icon tile, ghost dismiss, filled confirm (red when destructive). Long labels stack. `confirmModifier` carries test tags. |
| `AzButton` (Primary, Ghost, Tonal, Danger), `AzPillButton` | All buttons. Replaces the all-TextButton pattern. |
| `AzCountUp`, `AzLedger`, `AzDayStrip` | Figures that roll up from 0, the two-figure ledger, and the 24-hour bars. |
| `AzEmpty`, `AzBanner` | Empty states with one action; inline degraded-state banners. |
| `AzLoading` | The one loading spinner. It appears after 300 ms, so quick local loads don't flash. |
| `AzSnackbar`, `azNavigationItemColors`, `azFilterChipColors` | Snackbar with an accent Undo, navigation bar colours, filter chip colours. |

## Brand

- The logo and launcher icon now use a Mint-to-Mangrove gradient (`#8BE6BD` to `#2FA477`) on `#06110C`.
- The launch window is black in dark mode and `#F6F8F7` in light mode.

## Navigation and motion

- Four tabs, arranged for a new user (spec: `docs/superpowers/specs/2026-12-23-new-user-ia-design.md`):
  - **Home:** the state, the switch, today's counts and "See what was blocked". The profile chip shows only with several profiles or the firewall on.
  - **Blocking:** blocklists, threat protection and the DNS section.
  - **Activity:** `Report · Log`. The checklist sits at the bottom as "Make protection stronger".
  - **Advanced:** app firewall (Experimental), profiles, automation, schedules, network usage, health, and ads & rewards.
- Settings opens from Home's gear. Route strings did not change, so tiles and notifications still land on the same screens.
- Push and pop use a 280 ms shared-axis slide with a fade. Switching tabs fades. The system animation scale applies, so reduced motion gives instant cuts.
- Titles are large and scroll away with the content. There is no collapsing top bar: the system back gesture is always available, and a pinned bar on ~30 screens would cost more than it gives.

## Screens

Phase 3 captures, dark theme on the emulator:
- Tabs: [home](phase3-home.png), [protection](phase3-protection.png), [apps](phase3-apps.png), [insights privacy](phase3-insights-privacy.png), [network](phase3-insights-network-seg.png), [log](phase3-insights-log.png).
- Protection: [filters](phase3-filters.png), [DNS](phase3-dns.png), [profiles](phase3-profiles.png), [new profile templates](phase3-profile-templates.png), [automation](phase3-automation.png).
- Apps: [app detail](phase3-app-detail.png), [firewall defaults](phase3-firewall-defaults.png).
- Insights: [health](phase3-insights-health.png), [activity](phase3-insights-activity.png), [reward](phase3-insights-reward.png).
- Settings: [top](phase3-settings.png), [bottom](phase3-settings-2.png).
- New-user IA: [home](ia-home.png), [blocking](ia-blocking.png), [activity](ia-activity.png), [advanced](ia-advanced.png), [onboarding first](ia-onboarding-1.png) and [last](ia-onboarding-4.png) page (rendered in a test, without clearing data).

The light theme was checked on every tab and on Settings. No fixes were needed.

## Known gaps

- Local copies of rows, notes, app icons and search fields remain in some feature modules. They look the same as the shared components but are not yet replaced.
- Tablet layout (a navigation rail instead of the bar) is not built.
