# M4: reward intelligence

Status: **R1–R10 approved by the owner on 2026-12-22**, as recommended. Base: `main` at `4a5efe9` (M1–M3 merged).

## Vision

Ad blocking breaks reward ads. A player taps "Watch an ad for 50 coins", nothing loads, and they blame the game or AdZero.

M4 makes AdZero explain what happened, in that app, at that moment:
- "AdZero blocked AppLovin for this app 20 seconds ago."
- It offers one honest fix: allow ads for that app for 15 minutes. The real ad then loads, the user watches it, and the app grants its own reward.

AdZero never skips an ad, fakes a reward or claims to know that a reward was granted (`PRODUCT_SPEC.md` rule 2).

## Goals

1. **Ad activity per app.** Record when an app contacts known ad networks, what AdZero blocked or allowed, and when. Lookups are grouped into "ad activity" sessions, each with a confidence label.
2. **Explain blocked ad loads.** Say which network, which domains, and which list or rule blocked them, with "probably did not load" only when the evidence supports it.
3. **Temporary per-app allowance.** For 5, 15 or 60 minutes. It lifts only ad-list and general-list blocks, for that app only. It ends on its own.
4. **Ads & rewards screen.** It shows:
   - active allowances;
   - recent activity by app;
   - session detail with facts kept separate from inferences;
   - an "App not recorded" bucket;
   - a plain explanation of the limits.
5. **Ad network lab.** Shows the verdict the current filter gives each known ad host, for any app. It is computed locally, with no network request.
6. **Per-app controls.**
   - Explain ad activity: on by default.
   - Notify: off by default.
   - Retention: shared with "Keep activity on this phone" (30 days).
7. **Controlled test environment.** A simulated ad SDK in the probe apps (`test-plan.md`). No third-party reward is ever automated.

## Not in M4

- **Formats.** Detecting that an ad was rewarded, interstitial or a banner. Not possible from names or flows (`research.md` §1).
- **Playback.** Detecting playback duration, completion, skip or a reward grant (`research.md` §2–3).
- **Accessibility service.** Rejected. Usage access is optional at most (R6).
- **Payloads.** TLS interception or payload inspection of any kind.
- **Flow byte counts in firewall mode.** A native engine change; deferred (R10).
- **Automatic allowances.** Allowing ads without a user action.
- **Remote catalog.** Downloading the ad network catalog from a server: it ships with the app.

## What M4 can and cannot claim

| Claim | Allowed? |
|---|---|
| "AdZero blocked 6 lookups to AppLovin from this app at 14:02" | Yes: observed |
| "The ad probably did not load (high confidence)" | Yes: inference, labelled |
| "Ads are allowed for this app for 12 more minutes" | Yes: AdZero's own state |
| "A reward ad was shown" / "Reward detected" / "Reward earned" | **Never** |
| "AdZero detects every reward ad" / "guarantees your reward" | **Never** |

## Decisions for the owner

| # | Question | Recommendation | Blocks |
|---|---|---|---|
| R1 | **Naming and scope.** Call it "Ads & rewards". It explains blocked ad loads and offers allowances; it never claims to detect reward ads. | Approve this scope. | all |
| R2 | **Per-app allowance with the firewall off.** The app's UID is usually known only after the answer (S1), and D7 says "Never add latency to M1 lookups". (a) Narrow exception to D7: only for a lookup that is blocked by an ad or general list while an allowance is active, wait up to 50 ms for the UID (median +0.4–0.9 ms in S1). Every other lookup is unchanged. (b) With the firewall off, an allowance applies to all apps, with no latency. | (a), conditional on spike S2 meeting the 2 ms budget | E4-3, V4 |
| R3 | **What an allowance lifts** | ADS and GENERAL list blocks only. Never user rules, profile rules, TRACKERS or MALWARE lists. | E4-3 |
| R4 | **Durations and a permanent allowance** | 5 / 15 / 60 minutes, default 15. No permanent per-app "allow ads" in M4: a user can already add allow rules. | D4, UR |
| R5 | **Notifications** | Off by default, opt-in per app, at most one per app per 10 minutes, with an "Allow 15 min" action. | V4-3, UR |
| R6 | **Usage access** (`PACKAGE_USAGE_STATS`) to see which app and ad activity is on screen | Not in M4. Revisit only if device data shows that DNS evidence is too weak. | none |
| R7 | **Real-SDK manual check.** A never-shipped test app with the Google Mobile Ads SDK and Google's published test ad units, run by hand to confirm that an allowance lets a real test ad load. | Yes, manual only, never automated. It never ships, and AdZero itself gets no ad SDK (rule 5). | I4 |
| R8 | **Catalog source** | Bundled and hand-written from vendor docs and public catalogues (`research.md` §1), updated with releases. Not derived from GPL lists. | E4-1 |
| R9 | **TTL 0 for answers given under an allowance**, so that Android's shared cache does not pass them to other apps | Yes, if S2 confirms that Android does not cache TTL 0 | E4-3 |
| R10 | **Per-flow byte counts in firewall mode** (a native engine change) to see video downloads | Defer to after M4. Precaching makes them weak evidence anyway. | none |

## Conditions of the approval (2026-12-22)

- Task 0 stays independent of S2. The allowance DNS wait is not built until S2 confirms it is safe and fast enough.
- S2 measures median, p95 and p99, not only the median, and checks Android's DNS cache and whether it isolates apps from each other (R9).
- If R2(a) exceeds the 2 ms budget or causes unacceptable delays, use R2(b).
- If R9 cannot be achieved reliably, no risky cache manipulation is added.
- M1–M3 behaviour is preserved. Migration is tested from a real M3 install. The 45 MB target stays recorded as unmet.
- Commit incrementally; no push, deployment or merge into `main`.

## Spike S2 result (2026-12-22, `spike-s2.md`)

- **R2(a): NO-GO, so R2(b) applies.** Sequential lookups passed on both devices. Bursts failed the 5 ms p95 limit on both, and on the emulator the burst also falsely blocked 11 % of the allowed app's lookups. With the firewall off, an allowance therefore applies to all apps. With the firewall on, it stays per app.
- **R9: GO.** Android's DNS cache is shared by all apps. TTL-0 answers were never served to another app: 0 of 160 cross-app lookups and 0 of 20 concurrent pairs, on each device. Liftable blocks also get TTL 0 while an allowance is active, so the allowed app is not stuck behind another app's cached block.

## Spike S2 (before E4-3)

Half a day on the S20 and the emulator, throwaway code. It answers:
1. Does Android's resolver cache serve an answer given to app A to app B (expected: yes, until TTL)? Does TTL 0 stop that (R9)?
2. Waiting for the asker UID in DNS-only mode: added latency per affected lookup, median and p95, and the timeout rate at 50 ms (R2).
3. After an allowance starts, how long does a cached block delay the app's next attempt (expected: up to 10 s)?

S2 also defines the go/no-go for R2(a): median ≤ 2 ms added, and timeouts ≤ 2 %. Otherwise fall back to R2(b).

## Documents

- `research.md`: what is possible, with evidence.
- `architecture.md`: components, data flow, detection model, database version 4, budgets.
- `ui-plan.md`: screens and copy rules.
- `execution-plan.md`: lanes, ownership, effort, acceptance.
- `test-plan.md`: unit, device and performance tests, and the simulated ad SDK.
