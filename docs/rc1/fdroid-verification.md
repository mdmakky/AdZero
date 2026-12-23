# F-Droid and Linux reproducibility check (owner)

**Status: not verified.** Two clean checkouts on one macOS machine built identical unsigned APKs (M8). No Linux build and no F-Droid build has been run, so AdZero must not claim reproducible builds yet. The claim needs **both** checks to pass: the Linux comparison (part 1) and `fdroid build` (part 2).

RC1 check on macOS, commit `f19de43`: an incremental build in the main checkout and a clean `scripts/release.sh` build in a fresh git worktree differ only in `META-INF/version-control-info.textproto`. In a worktree (`.git` is a file) the Android Gradle plugin writes `generate_error_reason: NO_VALID_GIT_FOUND` instead of the commit. **Build release and comparison APKs from a normal `git clone`, never from a worktree.** The signed and unsigned APKs from the same worktree are identical apart from the signature.

Two checks, in order:
1. A plain Linux build of the tag, compared with your APK. You can run it now.
2. `fdroid build`. It needs the source repository to be public.

## What "identical" means

`scripts/apkcompare.py PUBLISHED.apk LOCAL.apk` strips the APK Signing Block and compares the rest byte for byte. This is the same check F-Droid makes with `apksigcopier compare`.
- minSdk is 29, so the APK has only the v2/v3 signing block and no v1 `META-INF/*.SF` files. The signature is therefore the only expected difference.
- Exit 0, `IDENTICAL apart from the signature`: reproducible.
- Exit 1: the script lists the ZIP entries that differ.

## 1. Linux build of the tag

Environment: x86_64 Linux (Debian 12 or Ubuntu 24.04, or a container), about 15 GB free.

```sh
sudo apt install -y openjdk-17-jdk-headless git unzip wget python3
export ANDROID_HOME=$HOME/android-sdk
mkdir -p $ANDROID_HOME/cmdline-tools && cd $ANDROID_HOME/cmdline-tools
wget https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip   # current version: developer.android.com/studio#command-line-tools-only
unzip commandlinetools-linux-*_latest.zip && mv cmdline-tools latest
yes | latest/bin/sdkmanager --licenses
latest/bin/sdkmanager "platforms;android-36" "build-tools;36.0.0" "ndk;28.2.13676358" "cmake;3.22.1"

# Source: before the repository is public, carry it over as a git bundle made on the Mac:
#   (Mac)   cd /Users/makky/Desktop/AdZero && git bundle create ~/adzero-0.8.0.bundle --all
#   (Linux) git clone ~/adzero-0.8.0.bundle AdZero
# After publishing: git clone https://<host>/<owner>/AdZero.git AdZero
cd AdZero
git checkout v0.8.0                 # the release tag, or the same full commit hash you signed
test -d .git && echo "normal clone" # a worktree would record no commit in the APK
scripts/release.sh                  # no ADZERO_* variables: unsigned build
python3 scripts/apkcompare.py /path/to/AdZero-0.8.0.apk release/0.8.0/AdZero-0.8.0-unsigned.apk
```

- The Gradle wrapper downloads Gradle 9.9.3 and checks its SHA-256.
- `gradle/verification-metadata.xml` checks every dependency.
- The NDK and CMake versions are pinned in `firewall/build.gradle.kts`. The build fails if they are missing; it does not fall back to other versions.

Compare the Linux APK with your **signed** APK. Copy `AdZero-0.8.0.apk` from the Mac clone's `release/0.8.0/` to the Linux machine first:

```sh
python3 scripts/apkcompare.py ~/AdZero-0.8.0.apk release/0.8.0/AdZero-0.8.0-unsigned.apk; echo "exit=$?"
```

**Expected:** `IDENTICAL apart from the signature`, exit 0. Compare with the signed APK you published, or with the macOS unsigned APK from the same commit.

**If it differs**, check these entries first:
- `lib/*/libadzero*.so`: native code. Build paths can end up in debug sections.
- `assets/dexopt/baseline.prof*`.
- `META-INF/version-control-info.textproto`: the commit. A mismatch means a different commit, or one side was built in a git worktree (see the status above).

Report the listed entries. Do not publish "reproducible" until the check passes.

## 2. F-Droid build

Prerequisites:
- The repository is public.
- The tag `v0.8.0` is pushed.
- The signed APK is published at the `Binaries:` URL (route A).

Steps:

1. Fill in the placeholders in `docs/m8/fdroid-app.adzero.yml`: host, owner, the full commit hash, and the certificate SHA-256 in lower case with no colons.
2. On Linux, in a clone of `https://gitlab.com/fdroid/fdroiddata` with `fdroidserver` installed. Use `pip install fdroidserver`, or the `registry.gitlab.com/fdroid/fdroidserver:buildserver` image that fdroiddata's CI uses.

```sh
cp /path/to/AdZero/docs/m8/fdroid-app.adzero.yml metadata/app.adzero.yml   # filled in
fdroid readmeta
fdroid lint app.adzero
fdroid rewritemeta app.adzero
fdroid build -v -l app.adzero
```

`fdroid build` does the following:
- clones the repository and checks out `commit:`;
- runs its scanner (no binaries, no non-free dependencies);
- builds with `gradle: yes` in `subdir: app` with NDK `28.2.13676358`;
- writes `unsigned/app.adzero_8000.apk`.

With `Binaries:` set, it downloads your APK and compares the two. If they match apart from the signature, it ships your signed APK.

Check by hand as well:

```sh
python3 /path/to/AdZero/scripts/apkcompare.py /path/to/AdZero-0.8.0.apk unsigned/app.adzero_8000.apk
```

**Expected:**
- the scanner passes;
- the build succeeds;
- the comparison is identical apart from the signature.

A mismatch skips the version. F-Droid publishes nothing under another key.

Then open the merge request on fdroiddata, as in `docs/m5/release-guide.md` step 4.

## Missing before an F-Droid submission

`docs/m8/fdroid-app.adzero.yml` is a draft. These are still open:

| Item | Status |
|---|---|
| `SourceCode`, `IssueTracker`, `Changelog`, `Repo`: `<host>/<owner>` | Placeholder. Needs the public repository. |
| `Binaries:` URL | Placeholder. The signed APK must be downloadable at exactly `…/v0.8.0/AdZero-0.8.0.apk` (`%v` = versionName). |
| `AllowedAPKSigningKeys:` | Placeholder. Your certificate SHA-256 (signing checklist step 6b), lower case, no colons. |
| `commit:` | Placeholder. The full hash of the commit you signed and tagged. |
| Tag `v0.8.0` pushed | Needed for `UpdateCheckMode: Tags`. |
| CMake `3.22.1` | AdZero's native code needs it. Not checked: whether F-Droid's buildserver provides it or AGP can fetch it there. Watch the `fdroid build` log. |
| Scanner | Not run. The only tracked binary jar is `gradle/wrapper/gradle-wrapper.jar`; F-Droid builds with its own Gradle. A font (`hanken_grotesk.ttf`) and PNG screenshots are in the tree. |
| License | `GPL-3.0-or-later` matches `LICENSE` and `NOTICE`. Done. |
| Description, summary, changelog | From `fastlane/metadata/android/en-US/` (`changelogs/8000.txt`, 276 characters, under the 500 limit). Done. |
| Icon, screenshots | F-Droid takes the icon from the APK; phone screenshots exist in fastlane. Done. |

## Known open points
- The scanner has not been run on AdZero.
- The pinned NDK must be one F-Droid's buildserver can install. This has not been checked against their image.
- The commandline-tools zip name above changes with each release; take the current one from the Android site.
