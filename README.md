# AdZero

Your Phone. Your Rules. On-device ad and tracker blocking for Android.

Status: M1 (DNS blocking), tested on an emulator only. AdZero blocks at the DNS level, so it cannot remove every ad; see the limits in the spec. See [PRODUCT_SPEC.md](PRODUCT_SPEC.md) and [ARCHITECTURE.md](ARCHITECTURE.md).

Needs JDK 17 and an Android SDK with platform 37.1 (set `sdk.dir` in `local.properties`).

```sh
./gradlew :app:assembleDebug :engine:test testDebugUnitTest   # build and unit tests
./gradlew :app:connectedDebugAndroidTest         # UI and live VPN, needs a device with Wi-Fi, mobile data and internet
```

Permissions beyond a DNS blocker's, used only in firewall mode:

- `QUERY_ALL_PACKAGES`, to name every app that sends traffic, including apps without a launcher icon. It is approved for the sideloaded APK. A Google Play build would drop it and show such apps as "Unknown app".
- `CHANGE_NETWORK_STATE`, to follow the real network under the tunnel.

Native forwarding engine: [lwIP 2.2.1](https://savannah.nongnu.org/projects/lwip/), BSD-3-Clause (`firewall/src/main/cpp/third_party/lwip/COPYING`).

Default blocklist: [StevenBlack/hosts](https://github.com/StevenBlack/hosts), [MIT](docs/licenses/StevenBlack-hosts-MIT.txt).

Typeface: Hanken Grotesk, [SIL OFL 1.1](docs/licenses/HankenGrotesk-OFL.txt).
