# AdZero

Your Phone. Your Rules. On-device ad and tracker blocking for Android.

Status: M0 (foundation). The blocking engine is not included yet. See [PRODUCT_SPEC.md](PRODUCT_SPEC.md) and [ARCHITECTURE.md](ARCHITECTURE.md).

Needs JDK 17 and an Android SDK with platform 37.1 (set `sdk.dir` in `local.properties`).

```sh
./gradlew :app:assembleDebug testDebugUnitTest   # build and unit tests
./gradlew :app:connectedDebugAndroidTest         # UI flow, needs a device
```

Typeface: Hanken Grotesk, [SIL OFL 1.1](docs/licenses/HankenGrotesk-OFL.txt).
