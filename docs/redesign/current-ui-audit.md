# Current UI audit (before the redesign)

Base `3ee9ed7`. This audit reviewed:
- about 8,500 lines of Compose across 14 UI modules (`app`, `core/design`, `feature/*`);
- the 30 navigation routes;
- 41 "before" screenshots in [before/](before/), taken on the emulator in the dark theme.

The screen map is in [screen-inventory.md](screen-inventory.md).

## Verdict

AdZero's UI is **correct and honest, but it reads as a document, not an app**.
- Nearly every screen is one flat column of text rows on a single surface.
- Explanation comes before the control.
- Every action is a text link.
- The engine's precision (truthful states, measured checks, careful copy) is real, but the visual layer gives it no hierarchy. A user cannot tell at a glance what is a status, a setting, a link or a decision.

## What works (keep)

- **Truthful states.** Home names 7 protection states. Diagnostics say "could not check" rather than guessing. Counts say "at least". Product principle 1 holds and the redesign keeps it.
- **Plain, specific copy.** Errors name the problem and the recovery, for example "The server answered HTTP 405; this is not a DNS-over-HTTPS address."
- **Accessibility basics.** Touch targets are mostly 48 dp or more. Headings carry semantics. `AccessibilityTest` exists. Type is in sp from one theme scale.
- **A bundled face (Hanken Grotesk), with no network font fetch.**
- **Brand violet with violet-tinted neutrals.** It is a good base palette.
- **`ZeroMark`.** A recognizable mark worth keeping.

## Problems, ranked by impact

### 1. Home is a menu, not an answer
- Below the state there are up to **7 unadorned link rows** (`01-home`).
- The state, counts and power button compete with the menu for height. On the S20 the mark disappears entirely (RC1 fix `a0494d4` made the mark give way).
- Nothing on Home shows AdZero *working*: two numbers, then navigation.
- Counts vanish when protection is off.

### 2. Navigation is hub-and-spoke, 30 routes deep
- No navigation bar. Every feature returns to Home first.
- Related things are far apart:
  - choosing DNS happens in Settings **and** Encrypted DNS;
  - firewall rules live under App firewall, Profiles → Profile → App rules, **and** Firewall settings;
  - the Health, Diagnostics and Privacy checklist screens overlap.
- Some features are buried:
  - Schedules and Automation are text links under the Profiles list;
  - the Ad network lab is the only item in an overflow menu.

### 3. No visual hierarchy or surfaces
- No `Scaffold`, `TopAppBar`, `Card` or `ListItem` is used anywhere.
- The `surfaceContainer*` roles are defined but unused.
- Sections are separated only by a small violet `SectionTitle`. Long screens such as Filters (`07`–`07d`), Firewall settings (`13`) and Reports (`17`) are a single undifferentiated scroll.
- The 38sp `displaySmall` title on every screen scrolls away and wraps for long app names (`14`).

### 4. Every action looks the same
- `TextButton` is used for primary, secondary, destructive and navigation actions alike:
  - "Remove" a list, "Delete" a rule and "Clear" history have **no confirmation and no undo**;
  - Allow and Block on a domain are identical links (`21`), with Block placed in the dialog's dismiss slot.
- Status words reuse the accent: "Blocked" and "OK" are both violet. `tertiary` is undefined but used, so it falls back to Material's default pink.

### 5. Walls of explanatory text
- Paragraphs of 200–434 characters precede controls:
  - onboarding pages;
  - the Filters coverage note;
  - Automation;
  - Firewall settings, which has about 9 paragraphs;
  - the backup restore summary, which is 8 numbers in a sentence.
- The text is accurate, but it is placed where the user wants to act.

### 6. Missing states
- **Loading** renders nothing on 6 screens (Privacy, App privacy, Domain, Reward ×3) and plain text on Filters ("working…") and Home (Starting, Stopping).
- **Empty** states are one grey sentence with no action, for example Activity with logging off.
- **Errors** appear as inline red text, often far from the control that caused them. Error states on Home use the same grey as normal body text.

### 7. Duplicated components, drifting styles
These patterns are implemented separately in many modules:

| Pattern | Copies |
|---|---|
| Muted paragraph | 9+ |
| List row | ~8, with min heights 56/60/64/none |
| `AppIcon` | 4 |
| Switch row | 5 |
| Radio row | 4 |
| Loading block | 5 |
| Chip row | 4 |
| Search field | 2 different styles |

The result is small but visible drift in padding, height and type role from screen to screen.

### 8. Overlays that should be screens, and the reverse
- A complex schedule editor sits inside an `AlertDialog`, with a **nested time-picker dialog**.
- A 10-field connection detail is a dialog.
- "About the firewall" is a bottom sheet holding 8 paragraphs.
- A 1-item overflow menu hides the Lab.

### 9. Icons
- There is no icon system: 4 shared drawables, a few per module.
- Unicode ✓ ✕ ! – stand in for status icons on the checklist (`16`).

## Theme review

| Token | Today | Issue |
|---|---|---|
| Color | Dark and light schemes; violet `#7658F6`, lavender `#C3B5FF`; violet-tinted neutrals | No success/warning roles; `tertiary` undefined; accent doubles as the "blocked" status colour |
| Type | Hanken Grotesk 400/500/600; display 38 … label 12 | Untouched roles fall back to Material defaults; no numeric style; every title uses `displaySmall` |
| Spacing | `Space` 4/8/16/24/40 | Fine, but local components add their own paddings (2, 6, 72 dp) |
| Shape | 12/18/28 | `large` unused; text fields use mixed shapes |
| Elevation | none | Surface roles unused; dialogs are the only raised layer |
| Motion | `ZeroMark` 700 ms; Navigation default fades | No transition language between screens or states |

## Components: redesign, replace or keep

| Today | Decision |
|---|---|
| `ScreenHeader` (38sp title, not pinned) | **Replace** with a Material 3 large top app bar that collapses into a pinned bar |
| `SectionTitle` + flat rows | **Replace** with grouped inset lists (`AzGroup`) on `surfaceContainerLow`, with hairline dividers |
| 8 row variants | **Replace** with one `AzRow` (leading icon/avatar/radio, title, detail, value, trailing switch/chevron/action) |
| 9 paragraph helpers | **Replace** with `AzNote` (footnote under a group) and a disclosure for long explanations |
| `PowerButton`, Onboarding CTA | **Replace** with one primary button and a large power switch row |
| `Chip` (reward, 32 dp) | **Replace** with M3 `FilterChip` at 36 dp min plus 48 dp touch |
| Radio lists for 2–3 options | **Replace** with `SegmentedButton` where the options are short (theme, DoH/DoT, range) |
| Info dialogs, 1-item overflow | **Replace** with bottom sheets and visible entries |
| Schedule dialog + nested picker | **Replace** with a full-screen editor or a sheet with the M3 time picker |
| 4 × `AppIcon` | **Consolidate** into one `AzAppIcon` (real icon, or a generated initial tile) |
| Loading blank/text | **Replace** with skeleton rows and inline spinners |
| `ZeroMark` | **Keep**, redrawn as the state glyph on Home and Onboarding |
| Text glyph icons | **Replace** with one drawn icon set (1.75 px stroke, rounded) |
| Snackbar host | **Keep**, and use it for undo after every destructive action |
