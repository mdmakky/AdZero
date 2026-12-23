# M8: Privacy ecosystem and official release

Branch `m8/main`, from `main` at `9c556d6` (M7 merge). Database stays at version 7: M8 needs no schema change.

| # | Feature | Summary |
|---|---|---|
| 1 | Encrypted backup | Optional password-protected backup (PBKDF2-HMAC-SHA256 to AES-256-GCM) around the existing M5 JSON. Restore asks for the password, then shows the same preview, then replaces in one transaction. Plain M5 to M7 backups still restore. |
| 2 | Community filters | More vetted catalog sources with licence, size and false-positive notes. Adblock-style `\|\|name^` lines are read. A list already added (same address or same content) is refused. Your own rules are checked against the lists. The overlap between lists is shown on request. |
| 3 | Reproducible builds | Gradle dependency verification (SHA-256 of every artifact), a pinned toolchain, and a script that compares a published APK with a local build apart from its signature. |
| 4 | Release system | `versionCode` derived from `versionName`, a release script (signed or unsigned, apksigner check, SHA-256), release notes, installation and upgrade guide, an F-Droid metadata draft. |
| 5 | Polish | Onboarding page on permissions (VPN, Usage access, tiles), a Quick Settings tile prompt on Android 13 and later, clearer backup and filter messages. |

Documents: [research](research.md), [architecture](architecture.md), [execution plan](execution-plan.md), [test plan](test-plan.md), [risks](risks.md). Owner-facing release steps: [release.md](release.md).

## Owner decisions carried forward
- **D18 versioning:** stay on 0.x until the owner calls 1.0. M8 is `0.8.0` (code 8000). Moving to `1.0.0` is a one-line change in `app/build.gradle.kts`.
- **D19 F-Droid signing:** route A (developer-signed, reproducible) is still recommended. It is not verified on F-Droid's Linux build server.
- **D14 release key:** only the owner creates and holds it. Engineering never sees it.

## Status (m8/main)

All five features are implemented, one commit each after the docs:
- `aee4ae0` docs
- `06a26c8` encrypted backup
- `60794e5` community filters
- `47975ac` dependency verification, versioning, release script and tooling
- `271c859` polish
- `91f7653` CHANGELOG

The status section itself is in a later docs-only commit. Database: still version 7.

**Checked, targeted only:**
- JVM tests:
  - `BackupCryptoTest` (round trip, wrong password, changed data and header, limits)
  - `BackupCodecTest`
  - `RuleCheckTest` (notes, adblock lines)
  - the rest of `:engine`, `:core:data`, `:vpn`, `:app`, `:feature:filters` and `:feature:settings`
- Emulator (Android 15):
  - `BackupRepositoryTest`, including the new encrypted round trip. Unlock with 600,000 rounds took 1,061 ms.
  - `FilterRepositoryTest`, including duplicate refusal, overlap and rule notes.
  - `FiltersScreenTest`, `BackupSectionTest`, `TilesSectionTest`, `OnboardingScreenTest` and the rest of `:feature:settings`.
- Manual run on the emulator: 0.8.0 installed over the M7 debug build with data kept. The Settings tile prompt showed "That tile is already in Quick Settings."
- Builds: debug, and release unsigned (`scripts/release.sh`, 5,488,734 bytes). Dependency verification enforced.
- `scripts/apkcompare.py`: a release signed with the public debug key matches the unsigned build apart from the signature. A changed file is reported as different.

**Not run:** `:app` device tests. `AppFlowTest` clears the app's DataStore and `connectedAndroidTest` uninstalls the app, and the existing emulator install must be kept. Its onboarding step changes are in the source but not run. No full regression and no benchmarks (owner rule); the M5 figures stand.

**Reproducibility:**
- Commit `91f7653`, two clean clones on this macOS host, `--max-workers=2 --no-build-cache --no-configuration-cache :app:assembleRelease`.
- Result: **byte-identical**, SHA-256 `7128ec44360b9eefd19caeede4c37a7c39bf0614c95f5091ca0cc9efb64f2fab`.
- This is the same-host check from M5. **Not independently verified:** not on Linux, not by F-Droid, not with another JDK. AdZero does not claim reproducible builds yet.

**Pre-existing fix:** the `:firewall` device test listener lacked `onFlowBytes` (added in M6), so `assembleDebugAndroidTest` failed. Fixed in `47975ac`.

**Disk:** the host ran out of space during M8 (387 MiB free). Regenerable Gradle `build/` and `.cxx/` outputs were removed from clean worktrees of earlier milestones. No worktree or branch was removed, and `m5-main` and `m5-verify` were left alone.

**Owner tasks:**
1. Decide 0.8.0 or 1.0.0 (D18).
2. Create the release key (`docs/m5/release-guide.md` step 1).
3. Run a signed `scripts/release.sh`.
4. Publish the source repository and tag.
5. Decide D19, then run `fdroid build` on Linux and `scripts/apkcompare.py`.
6. Do developer verification.

**Device checks still open:**
- On the S20: encrypted backup, the key-derivation time, and the onboarding flow.
- The tile prompt on Android 13.
- Memory with the larger HaGeZi presets.
