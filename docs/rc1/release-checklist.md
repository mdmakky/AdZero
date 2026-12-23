# RC1 release checklist

Done = checked in RC1. Owner = only the owner can do it.

## Code and build
- [x] Version 0.8.0 (versionCode 8000), derived from `versionName` in `app/build.gradle.kts`.
- [x] `CHANGELOG.md` and `fastlane/metadata/android/en-US/changelogs/8000.txt` exist.
- [x] RC1 fixes on `rc1/main`:
  - `a0494d4`: Home counts and profile chip.
  - `13a26bf`: backup password fields and keyboard.
  - `f19de43`: Automation status text.
- [x] Targeted tests for the fixes passed: `BackupSectionTest` and `AutomationScreenTest` on the emulator.
- [x] Debug build and unsigned release build from `rc1/main`.
- [x] Dependency verification on (`gradle/verification-metadata.xml`). No dependency changed in RC1.
- [ ] Owner: merge `rc1/main` into `main`.
- [ ] Owner: tag `v0.8.0` on the merge commit. If CHANGELOG notes are wanted for the RC1 fixes, add them before tagging.

## Release tooling (checked in RC1)
- [x] `scripts/release.sh` refuses a dirty tree. A tracked change gave exit 1 and "The checkout has uncommitted changes. Release only from a clean, tagged commit."
- [x] Signed path, using the public debug key as a stand-in. Run in a fresh worktree at `f19de43`:
  - apksigner printed "Verified using v2 scheme … true";
  - it printed the certificate SHA-256;
  - it wrote `AdZero-0.8.0.apk` and its `.sha256`.
- [x] Unsigned path: wrote `AdZero-0.8.0-unsigned.apk` and its `.sha256`.
- [x] Signed and unsigned from the same tree: `scripts/apkcompare.py` says IDENTICAL apart from the signature. A build in the main checkout against one in a worktree differs only in `META-INF/version-control-info.textproto` (a worktree has no usable `.git`). Release from a normal clone.
- [x] No credential in git:
  - `*.jks`, `*.keystore`, `*.p12`, `keystore.properties`, `local.properties` and `release/` are ignored;
  - no key file is tracked;
  - signing reads only `ADZERO_*` environment variables;
  - signed builds skip the configuration cache.

## Owner steps
- [ ] Create the release key, store it and record its fingerprint: [signing-checklist.md](signing-checklist.md) steps 1–3.
- [ ] Build the signed APK from a normal clone of the release commit, then check signature, fingerprint and checksum: steps 4–7.
- [ ] Linux reproducibility check: [fdroid-verification.md](fdroid-verification.md) part 1.
- [ ] Publish the repository, the tag, and the APK with its `.sha256` and certificate SHA-256.
- [ ] F-Droid metadata and `fdroid build`: [fdroid-verification.md](fdroid-verification.md) part 2, then the merge request.
- [ ] Optional on the S20:
  - grant Usage access and check data usage;
  - check onboarding on another phone or after a backup and reinstall;
  - enter a custom DoH resolver by hand.

## Known limits to state in the release notes
- Background memory is about 65 MB on the S20 with the default list, above the 60 MB goal. Large HaGeZi lists add about 4 MB.
- Battery use was not measured in RC1.
- The firewall is experimental and needs a 64-bit phone. A 32-bit phone gets DNS filtering only.
- Apps with their own encrypted DNS skip the blocklists.
- Live connections are visible only while the firewall is on.
- Reproducible builds are not yet claimed.
