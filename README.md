# AdZero

Your Phone. Your Rules. On-device ad and tracker blocking for Android.

Status: M1 (DNS blocking), tested on an emulator only. AdZero blocks at the DNS level, so it cannot remove every ad; see the limits in the spec. See [PRODUCT_SPEC.md](PRODUCT_SPEC.md) and [ARCHITECTURE.md](ARCHITECTURE.md).

Needs JDK 17 and an Android SDK with platform 37.1 (set `sdk.dir` in `local.properties`).

```sh
./gradlew :app:assembleDebug :engine:test testDebugUnitTest   # build and unit tests
./gradlew :app:connectedDebugAndroidTest         # UI and live VPN, needs a device with Wi-Fi, mobile data and internet
./gradlew :app:assembleRelease                   # unsigned release APK
```

A signed release reads the key from environment variables only (`ADZERO_KEYSTORE`, `ADZERO_KEYSTORE_PASSWORD`, `ADZERO_KEY_ALIAS`, `ADZERO_KEY_PASSWORD`); see [docs/m5/release-guide.md](docs/m5/release-guide.md). Without them the release APK stays unsigned.

Permissions beyond a DNS blocker's, used only in firewall mode:

- `QUERY_ALL_PACKAGES`, to name every app that sends traffic, including apps without a launcher icon. It is approved for the sideloaded APK. A Google Play build would drop it and show such apps as "Unknown app".
- `CHANGE_NETWORK_STATE`, to follow the real network under the tunnel.

Native forwarding engine: [lwIP 2.2.1](https://savannah.nongnu.org/projects/lwip/), BSD-3-Clause (`firewall/src/main/cpp/third_party/lwip/COPYING`).

Default blocklist: [StevenBlack/hosts](https://github.com/StevenBlack/hosts), [MIT](docs/licenses/StevenBlack-hosts-MIT.txt).

Typeface: Hanken Grotesk, [SIL OFL 1.1](docs/licenses/HankenGrotesk-OFL.txt).

## Licence

AdZero is free software, licensed under the GNU General Public License, version 3 or (at your option) any later version: `GPL-3.0-or-later`. See [LICENSE](LICENSE), and [NOTICE](NOTICE) for bundled third-party content. Release notes: [CHANGELOG.md](CHANGELOG.md).
