# Build and release guide

## 1. Requirements

- JDK as required by the Android Gradle Plugin in use
- Android SDK with platform 37.1, NDK and CMake for the native engine

## 2. Common commands

```bash
./gradlew testDebugUnitTest :engine:test        # unit tests
./gradlew :app:assembleDebug                    # debug APK
./gradlew connectedDebugAndroidTest             # instrumented tests, device attached
python3 testing/hostservers.py                  # test servers for traffic tests
scripts/release.sh                              # build, check and checksum a release
```

Instrumented `:app` tests change application data. Do not run them on a phone in daily use.

## 3. Branching

```mermaid
gitGraph
    commit
    branch feature
    commit
    commit
    checkout main
    merge feature tag: "reviewed and tested"
```

Work happens on `feature/`, `fix/`, `design/` or `docs/` branches. `main` changes only by an approved merge.

## 4. Release process

```mermaid
flowchart LR
    A[Tests pass] --> B[Version and changelog] --> C[Build signed APK] --> D[Verify on a device] --> E[Publish APK, checksum, certificate fingerprint] --> F[F-Droid submission]
```

Version code = `MAJOR * 10000 + MINOR * 1000 + PATCH`. Signing and F-Droid details: `docs/m8/release.md` and `docs/rc1/`.

## 5. Before the first public release

- [ ] Owner creates and safeguards the signing key
- [ ] Privacy policy reviewed, contact address added
- [ ] Download link, checksum and fingerprint added to the website
- [ ] Battery measurement recorded
- [ ] Everyday-use device check completed
