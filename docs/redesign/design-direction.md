# Design direction

Status: **direction A approved in the prototype; palette changed by the owner (2026-12-23).** No Android UI has changed.

## Owner decision: OLED black + Mangrove (2026-12-23)

The owner reviewed palette and accent options live in `design-preview/` and chose **OLED black with a Mangrove green accent**. This replaces violet `#7658F6` as the accent. Preview: `design-preview/index.html?palette=oled&accent=mangrove&glow=1`.

| Token | Value | Use |
|---|---|---|
| Ground | `#000000` | Screen background |
| Surface 1 / 2 / 3 | `#0A100D` / `#101814` / `#17211C` | Lists and cards / sheets and dialogs / tracks and fields (a trace of green) |
| Hairline / strong | `rgba(200,255,230,.075)` / `.13` | Dividers, card borders |
| Text / secondary / tertiary | `#F3F2F6` / `#A9B5AE` / `#7F8B84` | |
| Accent fill | `#1B7F5C` | Switches, primary buttons, bars. White text on it is 4.9:1 |
| Accent text | `#5FD39F` | Figures, links, badges on dark |
| Mark | `#3FC48D` | ZeroMark and its glow |
| Accent soft | `#3FC48D` at 15% | Selected and tinted backgrounds |
| OK / Warning / Error | `#7FD6B0` / `#EBA552` / `#FF7A72` | Status only |

Also approved in the same review:
- A faint glow behind the mark.
- The Home hero: a watermark mark, the tinted power row, and a 24-hour bar strip.
- The connect sequence: off shows a plain "0", starting shows an orbiting arc, and on connect the slash strikes through and the figures count up.
- System motion: staggered screen entry, press feedback, a pressed switch thumb, and the navigation indicator.
- Profile-picker cards as the pattern for all sheets.
- Icon-headed dialogs with filled primary buttons.
- The Settings theme tiles.

Open: brand assets (logo, launcher icon, ZeroMark colour) are still violet. Whether they move to Mangrove is the owner's decision.

The palette table and the "violet" wording below record the original proposal.

The owner's brief (2026-12-23) pins the world: dark first, charcoal and black, violet `#7658F6`, Apple-level restraint, an original AdZero identity, layered for everyday and power users.

The recommended direction, **A · Quiet Instrument**, is built as a clickable prototype in [`design-preview/`](../../design-preview/). Two alternatives are recorded below so the choice is explicit.

Visual references:
- [prototype/screens.png](prototype/screens.png): all 9 requested screens plus the Protection hub, app detail and the log.
- [prototype/states.png](prototype/states.png): sheets, dialogs, undo snackbar, validation errors, the off and starting states, light theme.
- [prototype/phone-width.png](prototype/phone-width.png): the phone-width layout.
- Before: [before/](before/).

## Platform stance

AdZero is an Android app. "Apple-quality" here means Apple's design *philosophy*, not iOS controls:
- one clear answer per screen;
- content before chrome;
- typography doing the hierarchy;
- generous space;
- grouped lists;
- motion only to explain change.

Structure, navigation and controls stay Material 3: navigation bar, large top app bar, M3 switch geometry, segmented buttons, filter chips, modal bottom sheets, dialogs, snackbars and predictive back. This keeps the app trustworthy to Android users, and every prototype element has a direct Compose equivalent.

---

## A · Quiet Instrument (recommended, prototyped)

**Thesis.** The filter at work, in plain sight. Home answers "am I protected?" in one glance, then shows the decisions being made. No dashboard of cards, no menu of links.

**Visual identity**
- Near-black charcoal ground with three slate surface steps. Hairlines instead of borders.
- Violet appears only where AdZero acts: protection on, a name blocked, the primary action, the selected tab. Everything else is neutral.
- The `ZeroMark` is the state glyph: violet when on, grey when off, breathing while starting.

**Palette** (dark; the light scheme mirrors it)

| Role | Value | Use |
|---|---|---|
| Ground | `#0B0B0D` | Screen background |
| Surface 1 | `#131316` | Grouped lists, power row |
| Surface 2 | `#1A1A1E` | Sheets, dialogs |
| Surface 3 | `#232328` | Tracks, fields, selected segment |
| Hairline | white 7% | Row dividers, bar edges |
| Text / secondary / tertiary | `#F3F2F6` / `#AEACB7` / `#85838E` | ≥ 4.5:1 on ground |
| Violet | `#7658F6` | AdZero acting, primary action |
| Violet text | `#A594FF` | Violet as text on dark |
| OK / Warning / Error | `#52C48F` / `#E8B350` / `#FF7A72` | Status only, never decoration |

"Blocked" is violet, because AdZero did it. "Allowed" is neutral. "Failed" is red. This fixes the current overlap where the accent stood for both "OK" and "blocked".

**Typography**
- Hanken Grotesk (already bundled, so no network font), tabular numerals everywhere.

| Role | Size / line | Weight | Tracking |
|---|---|---|---|
| State | 52/54 | 600 | −0.035em |
| Large title | 34/40 | 600 | −0.025em |
| Figure sentence | 30/36 | 600 | |
| Sheet title | 22/28 | 600 | |
| Row title | 16/22 | 500 | |
| Body | 15/22 | 400 | |
| Detail | 13.5/19 | 400 | |
| Group label | 13 | 600 | |
| Footnote | 13/19 | 400 | |

- Headings carry weight through size. No eyebrows, no all-caps labels.

**Navigation concept**
Four destinations in a Material navigation bar, Settings in Home's top bar:

| Tab | Holds |
|---|---|
| **Home** | State, power, today's ledger, live tape, quick controls |
| **Protection** | DNS protection; Blocklists & rules; Profiles, Automation, Schedules; Threat protection |
| **Apps** | App firewall: master switch, search, filters, every app. App detail unifies rule, usage and connections |
| **Insights** | Segmented Privacy · Network · Log, with Ads & rewards, Reports and Diagnostics as sections inside |

- Each tab keeps its own back stack. The maximum depth is 3.
- Everything from today's 30 routes maps into these four.
- DNS is chosen in one place, and firewall rules in one place per profile.

**Home dashboard concept**
- First viewport, top to bottom:
  - wordmark, profile button, settings;
  - state glyph;
  - "Protected" at 52sp with one context line (provider, lists, firewall);
  - a wide power switch row;
  - a two-figure ledger (blocked today in violet, lookups checked).
- Below that, **Live**: the last five decisions, refreshed as they happen. Tapping one opens a sheet that allows or blocks the name in one tap, with Undo.
- Then three quick controls with live values (Firewall, Encrypted DNS, Blocklists).
- Off state: grey glyph, "Not protected", and an empty tape that says what turning on does.
- Degraded states, such as Private DNS being set, appear as an inline banner with a fix button, never a modal.

**Component and interaction style**
- Grouped inset lists. One row component: leading icon, avatar or radio; title; detail; value; trailing switch, chevron or action.
- Power rows for master switches.
- Segmented buttons for 2–3 short options.
- Filter chips for filters.
- Bottom sheets for detail and pickers; dialogs only to confirm a restart or a deletion.
- Every destructive action gives a snackbar with Undo.
- Fields validate on submit with the error under the field.
- "Advanced" disclosures keep power-user detail one tap away on DNS, app detail and Automation.
- Loading is skeleton rows or an inline spinner. Empty states say what to do, with one action.
- Motion:
  - push/pop is a 280 ms shared-axis slide;
  - sheets rise in 420 ms on a decelerate curve;
  - new tape rows settle in;
  - the live dot breathes.
- Reduced motion turns all of it into instant cuts.
- Touch targets are at least 48 dp.

**Strengths**
- Answers the main question instantly and proves the mechanism (the live tape) without fake metrics.
- Fixing a false positive takes two taps from where it is noticed (Principle 3).
- Calm. One accent with one meaning.
- Maps 1:1 onto Material 3 components, so it is low-risk to build.
- Layered for both audiences through disclosures and the Insights tab.
- Keeps the existing font, mark and violet.

**Weaknesses and risks**
- The live tape needs real per-lookup data on Home. That data exists (the activity log), but Home must stay quiet when logging is off. The design shows the counts without the tape in that case.
- Restraint can read as plain if spacing and type are not executed precisely. It relies on craft more than on decoration.
- A 4-tab bar moves features users already know. Onboarding needs one line on where things went.

---

## B · Signal Ledger (alternative)

**Thesis.** AdZero as a precise instrument for power users: a typographic ledger of what happened, like a well-set financial statement.

- **Identity:**
  - pure black ground;
  - hairline-ruled tables;
  - numbers set large in tabular figures;
  - violet used as a thin left-edge marker on blocked rows, with no fills.
- **Palette:** `#000000` ground, `#0E0E10` rows, white 10% rules, violet only as a marker and as a link colour, red for failures.
- **Type:** Hanken Grotesk for text plus a monospaced face for domains and figures (it would need bundling, about 200 KB more).
- **Navigation:** a bottom bar with 5 tabs (Home, Log, Apps, Lists, Settings), plus a search field on Log and Apps.
- **Home:** a large live counter and a full-height streaming log with inline Allow/Block.
- **Components:** tables over lists, dense rows of 44–48 dp, keyboard-like filter bars.
- **Strengths:** maximum information density; it rewards power users; it is distinctive.
- **Weaknesses:**
  - too dense for everyday users, which fails the layered brief;
  - the monospace verges on "technical costume";
  - 5 tabs is the Material maximum and crowds small phones.

## C · Violet Field (alternative)

**Thesis.** The state is the colour. When protection is on, the top of Home becomes a deep violet field. When it is off, it drains to charcoal.

- **Identity:**
  - a full-bleed violet top region on Home only;
  - everything else charcoal;
  - large rounded sheets slide over the field;
  - the `ZeroMark` sits big and centred.
- **Palette:** a violet field `#2A1F66`→`#7658F6`, a charcoal sheet `#141416`, white text on the field.
- **Type:** Hanken Grotesk at display sizes (60sp state word), body as in A.
- **Navigation:** Home plus a single "More" sheet that holds all destinations, with the 4 tabs only in landscape. This is closer to a widget-first app.
- **Home:** the field with the state and power, and a pull-up sheet holding today's figures and the tape.
- **Components:** as in A, but sheets are the main container.
- **Strengths:** the most emotional and memorable; the state is readable from across a room; strong brand moment.
- **Weaknesses:**
  - a large violet surface conflicts with "restrained accents" and calm;
  - a "More" sheet re-creates today's hub-and-spoke problem;
  - large gradients are explicitly unwanted in the brief.

---

## Recommendation

**A · Quiet Instrument.**
- It is the only one of the three that meets every line of the brief: calm, minimal, restrained violet, no card dashboards, Apple-level hierarchy, and layering for both audiences.
- It fixes the audit's top three problems directly: Home as a menu, hub navigation, and no hierarchy.
- B is a good *Insights → Log* treatment, and some of it can live there.
- C's state colour can survive as a small touch: a subtle violet glow behind the state glyph is a possible polish item, not a direction.

## Mapping today's routes to A

| Today | In A |
|---|---|
| Home, Settings | Home tab; Settings pushed from Home |
| Encrypted DNS + DNS choice in Settings | Protection › DNS protection (one place) |
| Blocklists and rules, Threats | Protection › Blocklists & rules (Lists / Your rules) |
| Profiles, Profile editor, Schedules, Automation | Protection › Profiles / Schedules / Automation |
| App firewall, App detail, Firewall settings, Profile apps | Apps tab; Firewall settings becomes the Apps tab's options sheet |
| Privacy, Checks, App privacy, Domain | Insights › Privacy; app privacy merges into App detail; Domain becomes a sheet |
| Network, Connections, Usage, Reports, Diagnostics, Health | Insights › Network; Health merges into Diagnostics |
| Activity | Insights › Log |
| Ads & rewards, How, Lab, Reward app/session | Insights › Privacy section "Ads & rewards" (not drawn in the prototype) |
| Onboarding | 3 shorter pages in A's type and mark, with a page indicator (not drawn) |

## Not in the prototype yet

These are designed only by system; they get drawn in Phase 3:
- Onboarding;
- Ads & rewards;
- Reports;
- Schedules;
- the backup flows beyond export and restore;
- tablet layouts (rail instead of bar).
