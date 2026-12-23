# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users
Android phone owners who want ads, trackers and malicious domains blocked without root, an account or a cloud service.
- **Everyday users** turn protection on, glance at whether it works, and fix a broken site or app with one allow.
- **Privacy power users** inspect counts, domains, per-app connections, rules, encrypted DNS, profiles, automation and diagnostics.

The interface is layered (owner decision, 2026-12-23): a calm surface for everyday use, with full detail one step deeper.

## Product Purpose
AdZero filters DNS on the phone through a local VPN. It also offers an experimental per-app firewall (64-bit phones) on the same tunnel.

Success means:
- protection is on;
- the user can see that it is on and trusts what they see;
- when something breaks, it gets fixed in seconds.

## Positioning
Everything runs on the phone. There is no account, no backend and no analytics. Lookups leave the phone only encrypted (DoH or DoT), or fail rather than go out plain. AdZero is distributed as a direct APK and on F-Droid, not on Google Play, whose policies forbid ad blocking.

## Operating Context
- Used in short glances: checking state, switching protection, reacting to a broken app. Occasionally in longer sessions: lists, rules, firewall, profiles, diagnostics.
- Entry points: the app, the Quick Settings tiles (protection, firewall, profile) and the persistent VPN notification.
- Reference device: Samsung S20 (Android 13, 1080×2400, font scale 1.1). minSdk 29, targetSdk 36.

## Capabilities and Constraints
Features:
- DNS blocking with category lists (StevenBlack, HaGeZi, threat feeds) and custom allow/block rules.
- Encrypted DNS: Cloudflare and Quad9 over DoH or DoT, a custom resolver, and an optional fallback.
- App firewall (experimental): per network, roaming, screen off, defaults.
- Profiles, schedules and automation (screen, Wi-Fi/mobile, metered).
- Privacy intelligence: per app and per domain.
- Reward intelligence: ad sessions, temporary allowances, ad network lab.
- Network intelligence: live connections, data usage via Usage access, reports, health, diagnostics.
- Encrypted backup and restore; onboarding.

Constraints:
- Jetpack Compose with Material 3, in feature modules.
- Logic, database schemas and backup formats must not change in UI work.
- No bundled network fonts. Fonts are bundled because fetching them would contact a third party.
- English only for now (owner, 2026-12-23).
- A light scheme exists alongside dark.

## Brand Commitments
- Name: AdZero.
- Tagline: "Your Phone. Your Rules."
- Brand accent Mangrove green: fill `#1B7F5C`, text `#5FD39F`, mark `#3FC48D`, on an OLED-black ground (owner decision 2026-12-23; replaced violet `#7658F6`). The logo and launcher icon use it too.
- Dark-first.
- Premium, calm, minimal, highly usable. Inspired by the restraint of Apple's design philosophy and the polish of the best native iOS apps, but an original AdZero identity, not a copy of Apple's UI (owner brief, 2026-12-23).
- Existing mark: `ZeroMark`.

## Evidence on Hand
- Real data comes only from the running service and the local database. The product spec forbids sample numbers on production screens.
- Screenshots of earlier milestones are in `docs/m3/screens`, `docs/m4/screens` and `docs/redesign/before/`.
- There are no testimonials, user counts or benchmarks, and none may be invented.

## Product Principles
1. **Never show a state the engine cannot confirm.** Truth outranks reassurance.
2. **One glance answers "am I protected?"** Everything else is one step deeper.
3. **Fixing a false positive is never more than a tap or two away** from where the user notices it.
4. **Honest limits.** Say plainly what DNS filtering and the experimental firewall cannot do.
5. **Local and quiet.** No account prompts, no upsell, no noise.

## Accessibility & Inclusion
- Touch targets of at least 48 dp.
- Type in sp; layouts survive font scale 1.1–1.3 on a 1080×2400 phone.
- TalkBack labels exist on current screens (`AccessibilityTest` covers them) and must be kept.
