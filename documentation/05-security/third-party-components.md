# Third-party components

| Component | Use | Licence |
|---|---|---|
| AndroidX, Jetpack Compose, Material 3, Room, DataStore, Navigation, Lifecycle | Interface and persistence | Apache-2.0 |
| Kotlin and kotlinx.coroutines | Language and concurrency | Apache-2.0 |
| Dagger Hilt | Dependency injection | Apache-2.0 |
| OkHttp | DNS over HTTPS and downloads | Apache-2.0 |
| lwIP 2.2.1 | TCP/IP stack in the native engine | BSD-3-Clause |
| Hanken Grotesk | Typeface | SIL OFL 1.1 |
| StevenBlack/hosts | Default blocklist, bundled in the APK | MIT |

Exact versions are pinned in `gradle/libs.versions.toml`. Licence texts and attributions: `NOTICE` and `docs/licenses/`. The default list is bundled. Every other blocklist is downloaded by the user's device from its publisher, under its own licence.
