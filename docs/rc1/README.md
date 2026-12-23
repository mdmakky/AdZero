# AdZero RC1: device verification and release preparation

Branch `rc1/main`, from `main` at `9725e9e` (M8 merge). Version 0.8.0 (8000). No new features: RC1 has three bug fixes found on the S20, plus these documents. Nothing has been pushed, tagged, signed with a real key or published.

| File | What it holds |
|---|---|
| [device-verification.md](device-verification.md) | S20 results for tests A–G, memory, limits and pending checks |
| [signing-checklist.md](signing-checklist.md) | Owner steps: create and store the key, fingerprint, signed build |
| [fdroid-verification.md](fdroid-verification.md) | Linux reproducibility check and `fdroid build` |
| [release-checklist.md](release-checklist.md) | Everything for the release, done vs owner steps |

## Device
Samsung S20 5G (SM-G981W), Android 13 (API 33). It was upgraded in place from 0.5.0 to 0.8.0; data was kept. Emulator: API 35.

## Results
| Test | S20 result |
|---|---|
| A Encrypted backup | PASS (one bug fixed) |
| B Onboarding | Pending on the S20 (needs a fresh install). Passes on the emulator. |
| C Quick Settings | PASS for the protection and firewall tiles. The profile tile is pending. |
| D Encrypted DNS | PASS: DoT only, no port 53, Wi-Fi to mobile switch. Custom resolver entry is pending. |
| E Firewall and automation | PASS: per-app, Wi-Fi/mobile, metered, screen off, manual hold (one bug fixed) |
| F Threat intelligence | PASS for blocking, no false positives seen. Memory is above the 60 MB goal. |
| G Network intelligence | PASS for live connections and diagnostics. Data usage is pending (Usage access). |

## Bugs fixed in RC1
- `a0494d4`: on the S20 the Home counts and profile chip were pushed off screen. The mark now takes only the height left over.
- `13a26bf`: the backup password fields and the Save button were hidden behind the keyboard. The fields now sit under their option and use Next/Done.
- `f19de43`: the Automation screen said "Protection is off" while protection was on but no rule was set. It now says no condition is set. Test: `AutomationScreenTest`.

## Memory
Background PSS on the S20:

| Lists | PSS |
|---|---|
| Default list (92k names) | 64.7 MB |
| + HaGeZi Multi Pro (332k names) | 67.1 MB |
| 616k names (+ Multi Pro and TIF medium) | 69.0 MB |

The original 60 MB goal is missed even with the default list; it was already missed in M5. The large lists add about 4 MB. **This is accepted for 0.8.0 as a known limitation** (also listed in `CHANGELOG.md`). No memory optimization is part of this release. The 0.5.0 figure from before the upgrade (53.2 MB) is not comparable: 13.9 MB of it was swapped out after a long idle.

## Readiness
RC1 is ready for the owner's release steps, with known limits:
- the memory goal is not met (accepted, above);
- the device checks in [device-verification.md](device-verification.md#not-verified-on-the-s20) are not done on the S20;
- reproducibility is unverified on Linux and F-Droid.

Blockers that only the owner can clear:
1. Create the release key and build the signed APK ([signing-checklist.md](signing-checklist.md)).
2. Merge `rc1/main`, tag `v0.8.0`, and publish the repository and APK.
3. Run the Linux and F-Droid comparison ([fdroid-verification.md](fdroid-verification.md)).
