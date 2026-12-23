# Design system (Phase 2)

Status: built in `core/design`, not yet used by the screens. Screens move to it in Phase 3.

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
| `AzRow`, `AzSwitchRow`, `AzLeadIcon` | Every list row. A switch row is one accessible control. |
| `AzSwitch` | M3 switch in Mangrove; the thumb grows while pressed. |
| `AzPowerRow` | Master switches (protection, firewall). Accent tint while on; presses in. |
| `AzIconTile`, `AzBadge`, `Tone` | Icon tiles for settings, checks and headers; Blocked / Allowed / Failed pills. |
| `AzSheetHeader`, `AzPickCard` | Every bottom sheet's header, and picker cards (profiles, automation targets). |
| `AzDialog` | Confirmations: icon tile, ghost dismiss, filled confirm (red when destructive). Long labels stack. |
| `AzButton` (Primary, Ghost, Tonal, Danger), `AzPillButton` | All buttons. Replaces the all-TextButton pattern. |
| `AzCountUp`, `AzLedger`, `AzDayStrip` | Figures that roll up from 0, the two-figure ledger, and the 24-hour bars. |
| `AzEmpty`, `AzBanner` | Empty states with one action; inline degraded-state banners. |
| `AzSnackbar`, `azNavigationItemColors`, `azFilterChipColors` | Snackbar with an accent Undo, navigation bar colours, filter chip colours. |

## Brand

- The logo and launcher icon now use a Mint-to-Mangrove gradient (`#8BE6BD` to `#2FA477`) on `#06110C`.
- The launch window is black in dark mode and `#F6F8F7` in light mode.

## Kept for now

`ScreenHeader` and `SectionTitle` stay until their screens move in Phase 3.

## Known gaps for Phase 3

- The screens still use their old layouts. Only colours and type have changed.
- The 4-tab navigation, the large collapsing top bars and screen transitions arrive with the screens.
- The icon set is still the 4 existing drawables plus `ic_check`. Phase 3 needs the full set: shield, apps, insights, lock, list, and so on.
