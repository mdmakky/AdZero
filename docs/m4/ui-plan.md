# M4 UI plan

Status: proposal. It follows the M3 design rules:
- dark first, deep charcoal, violet `#7658F6` accent;
- no generic dashboard cards;
- real data only, no sample numbers (`PRODUCT_SPEC.md` rule 1).

The screen is called **"Ads & rewards"**. Its job: explain why an ad in an app did not load, and let the user allow it for a while, so that the app grants its own reward. It never says AdZero detected, verified or earned a reward.

## Navigation

New routes in `MainActivity`, the same hub pattern as M3:

| Route | Screen | Entry points |
|---|---|---|
| `reward` | Ads & rewards overview | Home hub row "Ads & rewards"; the notification |
| `reward/app/{uid}` | One app | Overview list; Privacy app detail ("Ad activity" row) |
| `reward/session/{id}` | One ad activity | App screen list; the notification |
| `reward/lab` | Ad network lab | Overview overflow menu ("Ad network lab") |

## Overview (`reward`)

From top to bottom:

1. **Active allowances.** Only shown while there are any. One row per app: icon, name, "Ads allowed · 12 min left", and an "End now" button. The time counts down every minute.
2. **Recent ad activity, last 24 hours.** It is grouped by app, newest first.
   - Row: app icon and name, then "AppLovin, Unity Ads · 6 blocked", then a relative time.
   - High-confidence "probably did not load" rows show the "Allow ads for 15 min" action inline.
3. **"App not recorded".** One row that counts the activity Android did not attribute. It opens an explanation. It never offers an allowance, because no app can be named.
4. **How this works.** A link to a short page:
   - what AdZero can see (ad network names, the app, the time);
   - what it cannot see (what was inside the ad, whether it played, whether a reward was granted);
   - why "Allow ads" only helps while AdZero is the reason;
   - DNS-over-HTTPS apps.

Empty states:
- **Logging off:** "Keep activity on this phone is off, so AdZero has nothing to explain." Plus a link to Settings.
- **No activity yet:** "No ad network lookups yet."

## App (`reward/app/{uid}`)

- **Header:** the app, plus the current state: "Ads blocked by your lists" or "Ads allowed for 9 more minutes".
- **Main action:** "Allow ads for 15 min". With the firewall off, the allow sheet says first: "With the app firewall off, AdZero cannot tell apps apart quickly enough, so ads are allowed for all apps until this ends." (R2(b), spike S2) Duration choice: 5, 15 or 60 minutes (R4). Allowing shows a one-line notice: "If the app retried in the last few seconds, wait 10 s and try again."
- **Ad activity list:** sessions for this app, last 30 days, with the finding and the confidence chip ("High", "Medium", "Low").
- **Per-app settings:**
  - "Explain ad activity for this app" (`monitor`, default on);
  - "Notify me when ads are blocked in this app" (`notify`, default off).
- **Explanation of which blocks an allowance lifts:**
  - Lifted: ad lists and the general list.
  - Never lifted: user rules, tracker lists or malware lists (R3).
  - A user block rule on the same domain wins, and the screen names that rule.

## Ad activity (`reward/session/{id}`)

- **Facts first:** start time, last lookup, the app, the networks involved.
- **Then a domain table:** domain, network (from the catalog) or "Unlisted ad host", count, and verdict. A blocked row names its source: the list or rule.
- **Then the inference, as one sentence with its confidence.** Example: "The ad probably did not load: AdZero blocked every ad request to AppLovin. (High confidence)". The confidence chip opens the rules table from `architecture.md`.
- **Never shown:** duration of playback, "reward", "completed" or "skipped".

## Ad network lab (`reward/lab`)

The developer lab from `PRODUCT_SPEC.md`.

**Inputs:**
- an app picker (default: "Any app");
- the active profile, read-only, with a link to switch.

**Table:** each catalog host (family, role, host), with the verdict the current filter gives for that app. Possible verdicts:
- "Blocked by HaGeZi Light (ads)";
- "Allowed: your rule";
- "Allowed for this app: 11 min left";
- "Not listed".

The verdicts come from `Filter.decide` in the app process. No network request is made.

**Limitations line:** "This shows what AdZero would answer. Apps that use their own encrypted DNS or fixed addresses skip AdZero."

## Notification (opt-in per app)

- **Channel:** "Ad blocked in an app".
- **Title:** "Ads blocked in <App>".
- **Text:** "If a reward ad did not load, you can allow ads for 15 minutes."
- **Actions:** "Allow 15 min" (works directly) and "Details" (opens the session).
- **Rate limit:** at most one per app per 10 minutes.
- **Never shown for:** an app that is not recorded, or while the user is inside AdZero.

## Copy rules

- "Ad activity", never "reward event". "Probably", with a confidence label, for every inference.
- Never "reward detected", "reward verified", "guaranteed" or "skip".
- "Allow ads" always says for which app and for how long.
- "AdZero blocked" only for a block this filter made. A failure AdZero did not cause is "the ad network did not answer" or nothing at all.

## Accessibility and testing hooks

- **Text:** every chip has a text label, so colour is never the only signal.
- **Test tags:** `reward_allow_<pkg>`, `reward_session_<id>`, `reward_lab_row_<host>`.
- **Screenshots:** dark and light, saved to `docs/m4/screens/`, as in M3.
- **Large fonts:** the countdown row must not truncate the app name at 200 % font scale.
