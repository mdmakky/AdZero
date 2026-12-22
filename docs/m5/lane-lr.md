# Lane LR: release engineering findings

Branch `m5/lr`, based on `m5/main` at `317604a`, 23 December 2026. Host: macOS (Apple silicon), JDK 17, NDK 28.2.13676358, build-tools 36.0.0, Gradle 9.9.3, AGP 9.5.3. No device was used.

## What changed

| Item | Where | Result |
|---|---|---|
| Version | `app/build.gradle.kts` | `0.5.0`, version code `5000` (D18); `aapt2 dump badging` confirms |
| Signing | `app/build.gradle.kts` | Reads `ADZERO_KEYSTORE`, `ADZERO_KEYSTORE_PASSWORD`, `ADZERO_KEY_ALIAS`, `ADZERO_KEY_PASSWORD`. Without `ADZERO_KEYSTORE`: unsigned `app-release-unsigned.apk`, as before. With it, a missing variable fails the build and names only the variable. |
| Dependency-info blob | `app/build.gradle.kts` | `dependenciesInfo { includeInApk = false; includeInBundle = false }`. Signed APK's signing block holds only the v2 signature (`0x7109871a`) and verity padding, no dependency block (`0x504b4453`). |
| ABIs | `app/build.gradle.kts` | `abiFilters` `arm64-v8a`, `x86_64`. Before, `libandroidx.graphics.path.so` and `libdatastore_shared_counter.so` added `armeabi-v7a` and `x86` folders, so a 32-bit phone could install an APK whose firewall engine (`libadzfwd.so`, 64-bit only) cannot load. |
| Wrapper checksum | `gradle/wrapper/gradle-wrapper.properties` | `distributionSha256Sum` |
| Native paths | `firewall/src/main/cpp/CMakeLists.txt` (Android target only) | `-ffile-prefix-map` for source and build dirs, `-fdebug-compilation-dir=build` |
| Ignore | `.gitignore` | added `keystore.properties`, `*.p12` (`*.jks`, `*.keystore` were there) |
| Licence | `LICENSE`, `NOTICE`, `README.md` | GPL-3.0-or-later (D13) |
| Metadata | `CHANGELOG.md`, `fastlane/metadata/android/en-US/` | title, short and full description, `changelogs/5000.txt`, 6 phone screenshots (light theme, from `docs/m3/screens`, `docs/m4/screens`) |

Secrets: a release build with `--info`, signed with the debug keystore through the variables, printed neither the password nor the alias (AGP logs only `keyPasswordHash` as a task input name). With the configuration cache on, Gradle stores the configuration (encrypted) in `.gradle/configuration-cache/`; the guide therefore builds signed releases with `--no-configuration-cache`.

Release APK size (unsigned, R8 and resource shrinking on, as before):

| | Bytes |
|---|---|
| Before (`317604a`) | 4,953,462 |
| After | 4,887,578 (−65,884, the two dropped ABI folders) |

## Gradle wrapper (test-plan R2)

| Check | Published SHA-256 (services.gradle.org) | Local | Match |
|---|---|---|---|
| `gradle-wrapper.jar` | `621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8` (`gradle-9.9.3-wrapper.jar.sha256`) | `shasum -a 256 gradle/wrapper/gradle-wrapper.jar`: same | yes |
| `gradle-9.9.3-bin.zip` | `4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b` (`gradle-9.9.3-bin.zip.sha256`) | freshly downloaded zip: same | yes |

## Reproducibility (test-plan R1)

Method: two detached worktrees of the same commit at `/tmp/adzero-repro-a` and `/tmp/adzero-repro-b`, each a fresh checkout plus `local.properties`, built one after the other with `./gradlew --max-workers=2 --no-build-cache --no-configuration-cache :app:assembleRelease`. Compared with a Python `zipfile` script: entry order, then per entry content, timestamp, compression, attributes and extra field. `diffoscope` and `apksigcopier` are not installed; ELF sections were checked with the NDK's `llvm-readelf`. The worktrees were removed afterwards.

| Round | Commit | Result |
|---|---|---|
| 1 | `4192bf5` | 124 of 126 entries identical. Differ: `lib/arm64-v8a/libadzfwd.so`, `lib/x86_64/libadzfwd.so`. Cause: absolute source paths from lwIP's `LWIP_ASSERT` (`__FILE__`), and the GNU build ID, which is a hash over the unstripped library including its debug info. |
| 2 | `1229389` (`-ffile-prefix-map`) | Paths gone from the stripped library; only the 20-byte build ID still differs. Cause: `DW_AT_comp_dir` in the unstripped library is the resolved path `/private/tmp/...`, which the `/tmp/...` prefix map does not match. |
| 3 | `c274b06` (`-fdebug-compilation-dir=build`) | **Byte-identical**: both APKs `dee02f333b65c34e965700434f038d216edd8b944c8c6ba4111a67ef801b5bf4` |

The build ID is kept (it is now deterministic), so `ndk-stack` symbolication still works.

Signature copying: the release built with Gradle signing (debug keystore through the `ADZERO_*` variables) equals the unsigned APK byte for byte once the APK Signing Block is cut out and the central-directory offset fixed. That is the check `apksigcopier` makes. Re-signing the unsigned APK with `apksigner` 36.0.0 instead rewrote the ZIP (4,902,021 bytes, first difference at byte 280), consistent with F-Droid's warning about `apksigner` 35+. So developer signing must go through Gradle (or `apksigner` 34).

Other F-Droid reproducibility items:

| Item | Status |
|---|---|
| `assets/dexopt/baseline.prof`, `baseline.profm` | Identical in all three rounds (2 workers both times). F-Droid notes CPU-count dependence; not tested with other worker counts. |
| `classes*.dex` (R8) | Identical |
| `META-INF/version-control-info.textproto` | Holds the commit hash. Identical for the same commit; a build from a dirty tree differs. Release from a clean tag. |
| Timestamps | All ZIP entries carry AGP's fixed 1981-01-01 date; no timestamp in `BuildConfig` |
| PNG crunching, vector PNGs | No PNG differences seen |
| NDK | Pinned (`ndkVersion = "28.2.13676358"`), CMake 3.22.1 pinned |
| Not tested | A Linux host, another JDK build, F-Droid's build server path (`/home/vagrant/build/app.adzero`), the Linux NDK prebuilt. The path fixes make the output independent of the checkout path; the compiler binary and the JDK are the remaining unknowns. |

## Dependency audit (F-Droid inclusion)

`./gradlew :app:dependencies --configuration releaseRuntimeClasspath` and every `build.gradle.kts` and `gradle/libs.versions.toml`:

- Runtime groups: `androidx.*` (Compose, Activity, Lifecycle, Navigation, Room, SQLite, DataStore, Hilt integration, profileinstaller, startup, window and their dependencies), `com.google.dagger` (Dagger, Hilt), `com.google.guava:listenablefuture`, `com.google.code.findbugs:jsr305`, `com.squareup.okhttp3`, `com.squareup.okio`, `javax.inject`, `jakarta.inject`, `org.jetbrains.kotlin`, `org.jetbrains.kotlinx`, `org.jspecify`. All free software (Apache-2.0; jsr305 BSD-3-Clause).
- **No** Google Play Services, Firebase, Crashlytics, analytics or ad SDKs, and no `google-services` plugin. Repositories: Google Maven, Maven Central, Gradle Plugin Portal (plugins only).
- Binaries in git: only `gradle/wrapper/gradle-wrapper.jar` (verified above). Plus the font (OFL) and PNG screenshots, which are not code.
- Bundled third-party content and licences: lwIP 2.2.1 BSD-3-Clause (`firewall/src/main/cpp/third_party/lwip/COPYING`), StevenBlack hosts MIT (`docs/licenses/`), Hanken Grotesk OFL 1.1 (`docs/licenses/`). All compatible with GPL-3.0-or-later. HaGeZi lists (GPL-3.0) are only preset URLs (`FilterRepository.kt`, `HAGEZI`), confirmed not bundled. `AdNetworks.kt` lists ad hosts written by hand with linked sources (among them AdGuard Filters, GPL-3.0); listed in `NOTICE`.
- Anti-features to expect: none for ads or tracking. F-Droid may ask about the DoH upstream (Cloudflare, Quad9) and list downloads; the description states them.

## D19: recommendation (the owner decides)

**Route A: developer-signed reproducible builds** (`Binaries:` + `AllowedAPKSigningKeys` in fdroiddata), with the signed APK built by Gradle from the `ADZERO_*` variables. Reasons:
- Two clean checkouts in different directories give byte-identical APKs, and a Gradle-signed APK differs from the unsigned one only by the signing block.
- One signature on both channels: users can move between the direct APK and F-Droid, and only one key needs developer verification.
- The failure mode is safe: if F-Droid's build does not match, F-Droid skips that version and shows the differences; nothing is published with another key.

Fallback, route B (F-Droid signs): only if F-Droid's Linux build does not match and the difference cannot be fixed. Then two keys must be registered for developer verification, and users cannot switch channels without uninstalling.

Before the first merge request (owner or engineering): run `fdroid build` locally on Linux, or in F-Droid's build container, and compare with `apksigcopier compare`. That closes the "not tested" row above.

## Needs the owner

- Create the release key (D14) and record its SHA-256 fingerprint: `docs/m5/release-guide.md` step 1.
- Developer verification and registering `app.adzero`: step 3.
- D19 decision, then the fdroiddata merge request: step 4.
- A public source repository URL (fdroiddata needs `Repo:`, `SourceCode:` and, for route A, a release download URL).
- The copyright line in `NOTICE` says "The AdZero authors"; replace it with the owner's name or organisation if preferred.
