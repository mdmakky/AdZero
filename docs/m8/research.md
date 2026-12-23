# M8 research

Read on 2026-12-23. "Verified" means checked against the primary source on that day.

## Existing code (what M8 builds on)
- **Backup (M5 lane LB):**
  - `BackupCodec` writes and reads one plain UTF-8 JSON object (format `adzero-backup`, version 1), with strict validation and size caps. Unknown keys are refused; M7 added optional keys.
  - `BackupRepository.restore` replaces every table in one Room transaction (`BackupDao.replace`), then writes the settings in one DataStore edit.
  - A preview dialog (`BackupPrompt.Confirm`) already shows counts, creation date and what is kept.
  - Missing: encryption, a password, and the automation count in the preview.
- **Filters:**
  - `FilterRepository.PRESETS` is the catalog: licence and source, nothing bundled except the StevenBlack default.
  - Lists can be added by URL or from a file, enabled or disabled, and updated with ETag and Last-Modified validators plus a SHA-256 of the content.
  - User rules live in their own `rule` table, separate from lists.
  - Missing: duplicate detection (the same URL could only be avoided through the hidden preset row), adblock syntax, rule and list conflict hints, overlap.
- **Release (M5 lane LR):**
  - Env-only signing (`ADZERO_*`) and `dependenciesInfo` off.
  - Wrapper SHA-256, pinned NDK and CMake, native path maps.
  - Two-checkout byte-identical release on macOS (`docs/m5/lane-lr.md`), plus a release guide.
  - Missing: dependency verification, a scripted release with checksums, a comparison tool, versioning rules, install and upgrade docs.

## Cryptography (Android-supported, no new dependency)
- **Key derivation:**
  - `SecretKeyFactory "PBKDF2WithHmacSHA256"`, available from API 26; minSdk is 29.
  - 600,000 iterations (OWASP Password Storage Cheat Sheet value for PBKDF2-HMAC-SHA256), 16-byte random salt.
  - The iteration count is stored in the file, so it can be raised later. Reading accepts 100,000 to 5,000,000, so a crafted file cannot stall the phone.
- **Cipher:**
  - `Cipher "AES/GCM/NoPadding"` with a 256-bit key, a 12-byte random IV and a 128-bit tag. Authenticated encryption, so the tag is the integrity check.
  - The header fields (format, version, KDF, iterations, salt, IV) are passed as associated data, so changing any of them fails the tag check.
- **Scrypt and Argon2** are not in the platform; they would need a native or third-party library. PBKDF2 is the supported choice.
- **Wrong password versus damaged file:** GCM cannot tell them apart. The message says "wrong password, or the file was changed".

## Filter sources (licences verified from each project's LICENSE file)
| Source | Licence | Format | Size | Decision |
|---|---|---|---|---|
| HaGeZi Multi Normal / Pro / Pop-Up Ads | GPL-3.0 (`hagezi/dns-blocklists/LICENSE`) | domains | 197k / 240k / 72k | **Added** as presets (URL only, never redistributed) |
| AdGuard DNS filter | GPL-3.0 (`AdguardTeam/AdGuardSDNSFilter/LICENSE`) | adblock, 216 `@@` exceptions | 209k | **Not in catalog.** Exceptions cannot be expressed in a domain set, so it would block more than AdGuard intends. Still addable as a custom URL. |
| 1Hosts | listed as MPL-2.0 by one index and as "All rights reserved" by another | domains | | **Not added:** licence not confirmed |
| OISD | no clear licence found | | | Not added |
| URLhaus, Phishing Army, OpenPhish, PhishTank | see `docs/m7/research.md` | | | Rejected in M7 |

Presets are addresses only. The phone downloads each list from its publisher, so AdZero does not redistribute it.

## F-Droid and reproducible builds
- **Reproducible builds:** F-Droid publishes the developer's signed APK when its own build of the same commit matches it apart from the signature. Configured with `Binaries:` and `AllowedAPKSigningKeys:` in fdroiddata; a mismatch fails that version, nothing else is published (f-droid.org blog, 2023-09-03, "Reproducible builds, signing keys, and binary repos"). The full steps are in `docs/m5/release-guide.md` section 4.
- **Signature copying:** this needs the APK signed by Gradle (or `apksigner` 34). `apksigner` 35 and later rewrite the ZIP (measured in M5 LR-3).
- **Dependency verification:** `gradle/verification-metadata.xml` is standard Gradle and does not conflict with F-Droid's build; F-Droid downloads from the same Maven repositories, so the checksums match.
- **Native code:** `-ffile-prefix-map` and `-fdebug-compilation-dir` (M5) remove checkout paths. The compiler binary is the Linux NDK on F-Droid, macOS here: not verified.
- **Not verified:** an F-Droid build server run, a Linux host, another JDK vendor.

## Android platform notes for polish
- `StatusBarManager.requestAddTileService` (API 33) shows the system "add tile" dialog. Below 33 the user adds the tile by editing Quick Settings, so we explain how.
- Usage access can only be granted by the user in Settings (`ACTION_USAGE_ACCESS_SETTINGS`). M6 already links there.
