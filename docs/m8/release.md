# Releasing AdZero (M8)

For the owner. This builds on `docs/m5/release-guide.md`, which still covers creating the key (step 1), developer verification (step 3) and the F-Droid merge request (step 4). Engineering never creates, sees or stores the release key.

## Requirements (users)
- Android 10 (API 29) or later.
- Firewall and per-app features: a 64-bit phone (`arm64-v8a`), or `x86_64` for emulators. A 32-bit phone runs DNS filtering only; the app says so.
- The APK is about 5.5 MB (0.8.0 release, unsigned: 5,488,734 bytes). Each downloaded list adds roughly 1 to 11 MB.
- No Google Play services, no account and no network service of ours. Network use: the encrypted DNS resolver you pick (Cloudflare, Quad9 or your own) and the list publishers, when you add or update a list.

## Versioning
- `versionName` in `app/build.gradle.kts` is the only place to edit. `versionCode = major*10000 + minor*1000 + patch`, computed by the build: `0.5.0` = 5000, `0.8.0` = 8000, `1.0.0` = 10000. Minor is 0 to 9 and patch 0 to 999; the build refuses anything else.
- D18 stands: 0.x until the owner calls 1.0. This milestone sets `0.8.0`.
- Every release gets a tag `v<versionName>`, a `CHANGELOG.md` section and `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (500 characters at most, F-Droid shows it).

## Build a release
From a clean checkout of the tag:

```sh
git checkout v0.8.0
# Signed (owner only, variables as in docs/m5/release-guide.md step 2):
export ADZERO_KEYSTORE=/path/on/offline/media/adzero-release.jks ADZERO_KEY_ALIAS=<KEY_ALIAS>
read -rs ADZERO_KEYSTORE_PASSWORD && export ADZERO_KEYSTORE_PASSWORD && export ADZERO_KEY_PASSWORD="$ADZERO_KEYSTORE_PASSWORD"
scripts/release.sh
unset ADZERO_KEYSTORE_PASSWORD ADZERO_KEY_PASSWORD
```

`scripts/release.sh`:
1. Refuses a checkout with uncommitted changes.
2. Builds with `--no-configuration-cache --no-build-cache clean :app:assembleRelease`.
3. Signed: runs `apksigner verify --print-certs` and prints the certificate SHA-256. Check it against the fingerprint you recorded.
4. Writes `release/<version>/AdZero-<version>.apk` and `AdZero-<version>.apk.sha256`. `release/` is git-ignored.

Without the variables it builds `AdZero-<version>-unsigned.apk`, for checks only.

Publish the APK, its `.sha256` and the certificate SHA-256 together, for example on the release page. Uploading and publishing are the owner's step.

## Install and upgrade (for users)
- **Install:** download `AdZero-<version>.apk`, check it (`shasum -a 256 AdZero-<version>.apk` must match the published `.sha256`), open it, allow "install unknown apps" for your browser or file manager when asked.
- **First run:** AdZero asks for the VPN connection when you turn protection on. Usage access is optional (data usage). Quick Settings tiles are optional.
- **Upgrade:** install the new APK over the old one. Android accepts it only if both are signed with the same key, which keeps your settings. An APK signed with another key (for example a debug or test build, or F-Droid's own key under route B) cannot replace it: back up first (Settings, Backup, preferably with a password), uninstall, install, restore.
- **Downgrade:** Android refuses a lower `versionCode`. Restore a backup on the older version only if the backup was made by it or earlier; a backup from a newer version is refused, not partly applied.

## Dependency verification
`gradle/verification-metadata.xml` holds the SHA-256 of every plugin and library the build downloads; Gradle refuses an artifact that does not match.

After changing or adding a dependency, regenerate it and review the diff:

```sh
./gradlew --no-configuration-cache --write-verification-metadata sha256 \
  :app:assembleDebug :app:assembleRelease testDebugUnitTest :engine:test assembleDebugAndroidTest :app:lintDebug
git diff gradle/verification-metadata.xml
```

A failure naming "Dependency verification failed" for an artifact you did not change is a warning sign. Do not regenerate blindly; find out why the file changed.

## Verify an APK against the source (anyone)
```sh
git checkout v<version>            # the commit named in the release notes
scripts/release.sh                 # unsigned build
scripts/apkcompare.py AdZero-<version>.apk release/<version>/AdZero-<version>-unsigned.apk
```
`IDENTICAL apart from the signature` means the published APK was built from that source. Toolchain: JDK 17, Android SDK platform 36, NDK `28.2.13676358`, CMake `3.22.1` (both pinned in `firewall/build.gradle.kts`), Gradle from the wrapper (checksum pinned).

**Status:** identical across two checkouts on one macOS machine (see the M8 status in `README.md`). It is not yet verified on Linux or by F-Droid, so AdZero does not claim reproducible builds yet.

## F-Droid
- **Route A (recommended, D19):** F-Droid builds the tag, compares with your signed APK (`Binaries:`) and, when it matches apart from the signature, ships **your** APK, signed with the fingerprint listed in `AllowedAPKSigningKeys:`. One key on both channels: users can switch without uninstalling. A mismatch skips that version; nothing is published with another key.
- **Route B:** F-Droid signs with its own key. Their builds and yours cannot update each other.
- Draft metadata: [fdroid-app.adzero.yml](fdroid-app.adzero.yml). Fill in the placeholders, then follow `docs/m5/release-guide.md` step 4.
- Before the merge request, run `fdroid build -v -l app.adzero` on Linux and compare with `scripts/apkcompare.py`. That run is what turns "not verified" into "verified".
