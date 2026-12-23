# Release guide for the owner (AdZero 0.5.0)

> M8: versioning, the release script, install and upgrade notes and dependency verification are in `docs/m8/release.md`. The steps below for the key, developer verification and F-Droid still apply.

This guide covers the steps that only the owner can do (decision D14): creating the release key, signing, Google developer verification and the F-Droid submission. Engineering never sees the key or its passwords.

Findings behind these steps: `docs/m5/lane-lr.md`. Where a step could not be verified, it is marked **[not verified]**.

## 1. Create the release key (once, offline)

Losing this key ends updates for every installed copy, and developer verification is bound to it. Leaking it lets someone else publish "updates" as AdZero.

1. Use an offline machine (or at least one with no sync tools running) and JDK 17 or newer.
2. Run, replacing the placeholders:

   ```sh
   keytool -genkeypair -v \
     -keystore /path/on/offline/media/adzero-release.jks \
     -storetype PKCS12 \
     -alias <KEY_ALIAS> \
     -keyalg RSA -keysize 4096 \
     -validity 10000 \
     -dname "CN=<Your name or organisation>, O=<Organisation>, C=<Two-letter country code>"
   ```

   `keytool` asks for the store password; with PKCS12 the key password is the same. Use a long random password (for example 6 or more random words from a password manager's generator).
3. Back up the `.jks` file to two separate offline media, encrypted. Keep the password apart from the key (for example in a password manager, not on the same USB stick).
4. Never put the keystore or the password in the repository, in a chat, in a ticket or in CI logs. The repository ignores `*.jks`, `*.keystore`, `*.p12` and `keystore.properties`, but do not keep the key inside the checkout at all.
5. Record the certificate fingerprint (it is public, and you need it for steps 3 and 4):

   ```sh
   keytool -list -v -keystore /path/on/offline/media/adzero-release.jks -alias <KEY_ALIAS> | grep SHA256
   ```

## 2. Build and verify the signed APK

From a clean checkout of the release tag (no local changes: the APK records the commit and whether the tree was dirty in `META-INF/version-control-info.textproto`).

```sh
git status --short          # must print nothing
export ADZERO_KEYSTORE=/path/on/offline/media/adzero-release.jks
export ADZERO_KEY_ALIAS=<KEY_ALIAS>
read -rs ADZERO_KEYSTORE_PASSWORD && export ADZERO_KEYSTORE_PASSWORD   # typed, not in shell history
export ADZERO_KEY_PASSWORD="$ADZERO_KEYSTORE_PASSWORD"                 # same for PKCS12
./gradlew --no-configuration-cache --no-build-cache clean :app:assembleRelease
unset ADZERO_KEYSTORE_PASSWORD ADZERO_KEY_PASSWORD
```

- `--no-configuration-cache`: the configuration cache would store the signing values (encrypted) under `.gradle/configuration-cache/`. Not using it for signed builds avoids that.
- If `ADZERO_KEYSTORE` is set but another variable is missing, the build fails and names the missing variable. If `ADZERO_KEYSTORE` is not set, the release stays unsigned (`app-release-unsigned.apk`), which the test scripts expect.
- Output: `app/build/outputs/apk/release/app-release.apk`.

Verify:

```sh
APKSIGNER=$(ls -d $ANDROID_HOME/build-tools/*/ | sort -V | tail -1)apksigner
$APKSIGNER verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
```

Check: "Verified using v2 scheme" is true, and `Signer #1 certificate SHA-256 digest` equals the fingerprint from step 1.5 (without colons, lower case). Write it down in the release notes: users can compare it.

Publish the APK with its SHA-256 (`shasum -a 256 app-release.apk`) next to it.

Sign with Gradle as above, not by re-signing the unsigned APK with `apksigner`. Measured in LR-3: the Gradle-signed APK equals the unsigned APK byte for byte once the signing block is removed, which is what F-Droid's signature copying needs (step 4, route A). `apksigner` from build-tools 36.0.0 instead rewrote the ZIP (14 KB larger, different from byte 280), so its output would not match F-Droid's build. F-Droid's documentation says the same of `apksigner` 35.0.0-rc1 and later, and recommends version 34 if you use it.

## 3. Google developer verification and registering `app.adzero`

Official pages: https://developer.android.com/developer-verification, the Android Developer Console guide https://developer.android.com/developer-verification/guides/android-developer-console and the open-source guide https://developer.android.com/developer-verification/guides/open-source-app-registration.

As read on 2026-12-23:
1. Create an account in the Android Developer Console (https://android.google.com/developerconsole). Choose a full distribution account (identity verification, a one-time $25 fee; organisations need a D-U-N-S number) or a limited distribution account (no fee, up to 50 devices). This is the owner's choice.
2. Complete identity verification for that account type.
3. On the **Packages** page, choose **Register package name**, enter `app.adzero`, and **Add key** with the SHA-256 certificate fingerprint from step 1.5.
4. For a package with no known installs this is enough. For an existing package, the console asks for proof: it gives a snippet to put in `app/src/main/assets/adi-registration.properties`, and you upload an APK signed with the key that contains it. If that happens, ask engineering to add the file (it is public), then build and upload as in step 2.
5. If F-Droid signs AdZero with its own key (route B in step 4), register that key too, after F-Droid has published the app: download F-Droid's APK, read its fingerprint with `apksigner verify --print-certs`, and **Add key** on the same package.

**[not verified]**: the fee, the exact screens and the treatment of a package that already has some sideloaded installs. Check the pages above on the day.

## 4. F-Droid

The reproducibility result decides the route (see `docs/m5/lane-lr.md`, D19 is the owner's decision):
- **Route A, developer-signed (reproducible):** F-Droid builds the same commit, checks that its unsigned APK equals the published one apart from the signature, and then ships **your** signed APK. Users can move between the direct APK and F-Droid without uninstalling.
- **Route B, F-Droid-signed:** F-Droid signs with its own key. The F-Droid build cannot update a direct-APK install (and vice versa) without uninstalling.

Steps (both routes), from https://f-droid.org/docs/Inclusion_How-To/ and https://f-droid.org/docs/Build_Metadata_Reference/:

1. Publish the source in a public git repository (`https://`, no login), with the release tagged, for example `v0.5.0`. The `fastlane/metadata/android/en-US/` folder in this repository is read by F-Droid.
2. Route A only: attach the signed `app-release.apk` (step 2) to the release, at a URL that contains the version, for example `https://<host>/<owner>/AdZero/releases/download/v0.5.0/AdZero-0.5.0.apk`.
3. Fork https://gitlab.com/fdroid/fdroiddata, create a branch `app.adzero`, and add `metadata/app.adzero.yml`:

   ```yaml
   Categories:
     - Security
     - Connectivity
   License: GPL-3.0-or-later
   SourceCode: https://<host>/<owner>/AdZero
   IssueTracker: https://<host>/<owner>/AdZero/issues
   Changelog: https://<host>/<owner>/AdZero/blob/HEAD/CHANGELOG.md

   AutoName: AdZero

   RepoType: git
   Repo: https://<host>/<owner>/AdZero.git
   # Route A only (remove both lines for route B):
   Binaries: https://<host>/<owner>/AdZero/releases/download/v%v/AdZero-%v.apk
   AllowedAPKSigningKeys: <sha-256 fingerprint from step 1.5, lower case, no colons>

   Builds:
     - versionName: 0.5.0
       versionCode: 5000
       commit: <full 40-character commit hash of v0.5.0>
       subdir: app
       gradle:
         - yes
       ndk: 28.2.13676358

   AutoUpdateMode: Version
   UpdateCheckMode: Tags
   CurrentVersion: 0.5.0
   CurrentVersionCode: 5000
   ```

4. Optional check before the merge request: install `fdroidserver` and run `fdroid lint app.adzero` and `fdroid build -v -l app.adzero` in your fdroiddata clone. For route A, then compare the result with your signed APK: `apksigcopier compare app-release.apk --unsigned <fdroid-built-unsigned.apk>`.
5. Open a merge request to fdroiddata from the `app.adzero` branch. Expect questions about the network use (DoH to Cloudflare or Quad9, list downloads); the store description states them.
6. Developer verification for route B: step 3.5.

Known risk for route A (`docs/m5/lane-lr.md`): the two-checkout test ran on macOS and gave identical APKs. F-Droid builds on Linux, with its own JDK and the Linux NDK. If F-Droid's build differs from yours, the version is skipped (not published) rather than published with a different signature, and the log shows the differing entries.
