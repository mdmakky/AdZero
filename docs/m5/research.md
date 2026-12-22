# M5 research

Base: `m5/research` at `b5419f8` (`main` with M1–M4 merged), 23 December 2026.

How to read this file:
- **[code]** cites a file and line in this worktree. Line numbers are for `b5419f8`.
- **[doc]** cites a page on developer.android.com or another primary source, read on 2026-12-23.
- **[assumption]** is reasoning that nobody has measured. Each one names the spike or test that would settle it.

Nothing in this file was run on a device. No Gradle build, emulator or phone was used for M5 research.

## Performance constraints (unchanged from M4)

| Measure | Budget | Last result (M4, S20) | Status |
|---|---|---|---|
| DNS median, firewall off | within ±1 ms of the previous milestone | upstream 34–40 ms, blocked 7–9 ms | blocked: met. Upstream: **not demonstrated** (Wi-Fi noise) |
| `Filter.decide`, best of 21 | < 2,000 ns | 664 ns | met |
| Background idle CPU | ≤ 0.5 % mean | 0.64 % (M3 same session 0.63 %) | **not demonstrated** |
| Background PSS | ≤ 60 MB ceiling; 53 MB plan | 59.7 MB | inside the ceiling, **above the plan budget** |
| Background PSS target | 45 MB | 59.7 MB | **unmet** |

Known debts: the filter is compiled twice per tunnel start (about 3 s each on the S20). `AppFlowTest` and `ProtectionTest` are flaky on the S20.

M4 items still pending: R7 manual check; device tests for the ad notice and the Quick Settings tile; latency with an allowance active; firewall CPU and idle CPU on faster Wi-Fi with 64 MiB downloads.

---

## Q1. What M1–M4 already gives each M5 feature

| M5 feature | Reusable piece | Where | What is missing |
|---|---|---|---|
| Scheduled list updates | `FilterRepository.update(id)`: download to a temp file, validate, rename over the old file. A failure throws before the rename, so the old file stays. | [code] `core/data/.../FilterRepository.kt:100-106`, `:132-163` | A scheduler. HTTP validators (ETag, Last-Modified). A record of the last check and the last error. A per-category compile cache. |
| | 32 MB download cap, `NO_DOMAINS` check | [code] `FilterRepository.kt:143`, `:149`, `:196` | A plausibility check against the old count (see Q2) |
| | Periodic job with JobScheduler, persisted across reboot | [code] `vpn/.../WatchdogJob.kt:38-43` | A second job ID for updates |
| | `BlocklistDao.setContent(id, count, at)` | [code] `core/data/.../Database.kt:105-106` | Columns for validators and check results |
| Profile automation | `ProfileRepository.setActive(id)`: one DataStore write; every consumer reacts | [code] `core/data/.../ProfileRepository.kt:47`, `SettingsRepository.kt:76-78` | Schedules (table), a pure "which profile now" function, alarms, a receiver |
| | Switching takes effect without a new tunnel | [code] `FirewallRepository.kt:49-58`; verified on the S20 in M3 (`docs/m3/validation.md`, "Profiles") | — |
| | Profile switch reuses compiled list sets (lists flow is `distinctUntilChanged`) | [code] `FilterRepository.kt:65-66` | — |
| | Quick Settings tile switching profiles | [code] `app/.../ProfileTileService.kt:37-44` | Device test (still pending from M3/M4) |
| | Boot and update receiver | [code] `vpn/.../RestoreReceiver.kt`, `vpn/src/main/AndroidManifest.xml:41-48` | Re-arm alarms there too |
| | Screen-on/off broadcasts as a Flow | [code] `vpn/.../DeviceSignals.kt:14` | — |
| Backup and restore | Rules and per-app settings are keyed by package name, not UID | [code] `Firewall.kt:47-61` (`app_rule`), `Reward.kt:53-58`; design note `docs/m2/data-model.md:27` | A file format, a codec, a validator, one transaction that replaces everything |
| | SAF import already used for list files, with a `SecurityException` path | [code] `FilterRepository.kt:93-95`, `:151-154` | `CreateDocument` for export |
| | Orphan rules (package not installed) are kept and shown under "Not installed" | [code] `FirewallRepository.kt:69-70` | — : restored rules for missing apps behave the same way |
| | Shared UIDs merge by "strictest wins" and the UI flags "Rules differ inside this group" | [code] `FirewallRepository.kt:22-34`; `docs/m2/data-model.md` | — |
| | System backup already off | [code] `app/src/main/AndroidManifest.xml:6-7`, `app/src/main/res/xml/data_extraction_rules.xml:1-17` | — |
| Release | R8 and resource shrinking already on for release | [code] `app/build.gradle.kts:24-30` | A signing config, a version scheme, a changelog, a licence, F-Droid metadata |
| | Keystores are git-ignored | [code] `.gitignore:8-9` | Key custody plan |
| | NDK and CMake versions pinned | [code] `firewall/build.gradle.kts:8`, `:19` | Reproducibility check of the native library |
| | Licence texts for bundled third-party data | `docs/licenses/`, `README.md` | **A licence for AdZero itself: the repository has no `LICENSE` file** (`git ls-files`) |

Not available and not added: WorkManager, kotlinx.serialization, Google Play Services. [code] `gradle/libs.versions.toml` lists none of them.

---

## Q2. Scheduled blocklist updates

### Scheduler: JobScheduler, not WorkManager

- **Evidence:** WorkManager is not a dependency ([code] `gradle/libs.versions.toml`). The app already uses `JobScheduler` directly for the watchdog ([code] `WatchdogJob.kt:38-43`).
- **Evidence:** WorkManager runs on JobScheduler. Its minimum periodic interval is 15 minutes, "same as the JobScheduler API". Default backoff is exponential, 30 s. [doc] https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work
- **Evidence:** In Doze, "WorkManager uses JobScheduler internally, so WorkManager tasks don't run" until a maintenance window. [doc] https://developer.android.com/training/monitoring-device-state/doze-standby
- **Assumption:** WorkManager adds its own Room database, a startup initializer and more classes in the one app process. That costs PSS we cannot spare (59.7 MB against a 60 MB ceiling). Not measured.

`JobInfo.Builder` covers every constraint we need, with no new dependency: `setRequiredNetworkType(NETWORK_TYPE_UNMETERED)`, `setRequiresCharging`, `setRequiresBatteryNotLow`, `setPeriodic`, `setPersisted`. [doc] https://developer.android.com/reference/android/app/job/JobInfo.Builder

**Recommendation:** a second `JobService` (`ListUpdateJob`), modelled on `WatchdogJob`. Default constraints: unmetered network, battery not low. Charging is optional; a phone that is rarely charged overnight would otherwise never update.

### Keep the old list on failure

Today's path is already correct for one list:
1. `download` streams into a temp file in `filesDir/blocklists` and throws on HTTP errors ([code] `FilterRepository.kt:118-129`).
2. `stage` enforces 32 MB and "at least one domain" ([code] `:132-156`).
3. `install` renames the temp file over `<id>.txt` ([code] `:158-163`). On the same file system `File.renameTo` replaces the file in one step **[assumption: atomic on ext4/f2fs; standard POSIX rename semantics]**.
4. Only then is the row updated ([code] `:105`).

Gaps for unattended updates:
- **A "successful" but wrong download.** A captive portal page or a truncated file can still contain a few domains. **Proposal:** reject a new file whose domain count is below 50 % of the old count, and keep the old one. The user can still force a manual update.
- **No record of failure.** The job must record `lastCheckedAt` and `lastError` per list, so the Filters screen can say "Last check failed: download failed, using the list from 3 days ago". `PRODUCT_SPEC.md:43` requires the old list to stay; the interface must also say so (rule 1).
- **Crash between rename and row update.** The file is new, the row is old. Harmless: the next compile reads the new file. The count shown is stale until the next update.

### HTTP caching

- **Evidence:** the OkHttp client has no cache and sends no validators ([code] `FilterRepository.kt:51`, `:120`).
- **Proposal:** store `etag` and `lastModified` per list. Send `If-None-Match` and `If-Modified-Since`. On `304`, set only `checkedAt`; no download, no recompile.
- **Assumption:** `raw.githubusercontent.com` (StevenBlack and HaGeZi presets, [code] `Database.kt:143`, `FilterRepository.kt:198`) returns an `ETag` and honours `If-None-Match`. To check in the spike with one `curl -I` per URL; not checked here, because research rules allowed no network calls with project details. The design works without validators: it then downloads and compares a SHA-256 of the file with the last one, and skips the recompile when equal.

### Cost of recompiling while the tunnel runs

What happens today when any enabled list changes ([code] `FilterRepository.kt:62-73`):
- `blocklists` emits a new `(id, updatedAt, category)` list. `mapLatest` then **recompiles every category**, not only the changed one. Every list file is read and normalised again.
- The engine keeps answering with the old `Filter` until the new one is assigned (`@Volatile var filter`, [code] `engine/.../DnsEngine.kt:30`). No lookup goes unfiltered.
- **Every collector compiles separately.** `filters.filter` is a cold flow. The service collects it twice: `first()` at `AdZeroVpnService.kt:190` and `collect` at `:210`. That is the known double compile. `RewardViewModel.kt:66` and `PrivacyViewModel.kt:88` compile it again while their screens are open.
- So one list update while the tunnel runs costs at least one full compile of all lists (≈ 3 s on the S20 for the 92k-domain default, M3 validation). With a privacy screen open it costs two or more.

Validation also costs a compile: `stage` calls `DomainSet.of` on the new list only to count it ([code] `FilterRepository.kt:148`).

**Proposal (two changes, both in `FilterRepository`):**
1. Cache the compiled `DomainSet` per category, keyed by the sorted `(id, updatedAt)` of its lists. Recompile only the categories whose key changed. A HaGeZi tracker list update then does not recompile the StevenBlack list.
2. Have the service collect the filter once. Take the first value from the same collection instead of a separate `first()`. This is local to the service and does not reintroduce the global `shareIn` that M3 reverted (`bfc19f4`: a hang before `establish()` in `FirewallTest.turningTheFirewallOffBringsBackM1`, 4 of 5 runs, cause not found). **Feasibility is uncertain until the spike reruns that test 5 times.**

### Memory peak during compile

From `DomainSet.of` ([code] `engine/.../Filter.kt:34-45`):
- The hash buffer starts at 1,024 longs and doubles. During a copy the old and the new buffer coexist. For N domains the peak is about 3 × N × 8 bytes, briefly, plus the final copy of N × 8 bytes.
- 92k domains: final set 0.74 MB; buffer peak about 2–3 MB.
- 1M domains (HaGeZi lists can be this size; the 32 MB file cap allows about 1–1.5M lines **[assumption]**): final 8 MB; buffer peak about 24–32 MB.
- The old filter stays live during the compile. So peak ≈ old sets + new buffers.
- Line parsing creates short-lived strings: `lineSequence`, `split`, a `Regex` match per label ([code] `Filter.kt:121-155`). This is garbage, not live data, but it grows the Java heap. **[assumption]** ART may not return the pages at once, so background PSS could stay higher after an update. Not measured.

**Conclusion:** with the default list, an update is small against the 60 MB ceiling. With large user lists it is not. The spike must measure PSS before, during and 6 minutes after a background update on the S20, with the default list and with a large list. Updates must never run two compiles at once: the job takes a mutex shared with the manual "Update" button.

### Doze and the VPN process

- **Evidence:** Doze suspends network access and defers jobs to maintenance windows. Foreground services and VPN apps are not listed as exempt. [doc] https://developer.android.com/training/monitoring-device-state/doze-standby
- **Assumption:** the update job may run only in maintenance windows when the phone is idle. That is fine for a daily or weekly job.

---

## Q3. Profile automation

### Time schedules

Facts:
- **Inexact alarms.** `set()` and `setAndAllowWhileIdle()` never fire early. On Android 12+ they fire "within one hour of the supplied trigger time", unless battery saver or Doze is in effect. `setWindow()` fires inside the window; windows under 10 minutes are "typically clipped to 600000" ms. [doc] https://developer.android.com/develop/background-work/services/alarms/schedule
- **Doze.** Normal alarms are deferred to the next maintenance window. `setAndAllowWhileIdle()` and `setExactAndAllowWhileIdle()` fire in Doze, but "not more than once per nine minutes, per app". [doc] https://developer.android.com/training/monitoring-device-state/doze-standby
- **Exact alarms.** `SCHEDULE_EXACT_ALARM` is "not pre-granted to fresh installs of apps targeting Android 13 (API level 33) and higher". The user grants it under "Alarms & reminders" and can revoke it; revoking stops the app and cancels its exact alarms. `USE_EXACT_ALARM` is granted automatically but is for "limited use cases" such as alarm clocks and calendars, and is subject to a Play policy. [doc] same page.
- **Reboot.** "By default, all alarms are canceled when a device shuts down." [doc] same page. AdZero already has a `BOOT_COMPLETED` receiver ([code] `vpn/src/main/AndroidManifest.xml:41-48`).
- **Timers inside the app.** `Handler.postDelayed` "rely on system uptime and not real time" [doc] same page. So a coroutine `delay()` in the service can run late by the time the phone spent in deep sleep. **[assumption]** `delay` on `Dispatchers.Main` uses `Handler`; not verified for `Dispatchers.Default`.
  - Side note on M4: `AllowanceRepository.active` uses `delay` for expiry ([code] `AllowanceRepository.kt:40-49`). The engine itself checks the end time on each lookup with `elapsedRealtime` ([code] `DnsEngine.kt:72-73`), so filtering is correct. Only the list of active allowances in the UI can be late. Not an M5 task; recorded here.

**Proposal:**
- Profiles are a convenience, not a security boundary. Inexact is enough: `setWindow(RTC_WAKEUP, boundary, 10 min)`. No exact-alarm permission.
- At every trigger, compute "which profile should be active now" with a pure function. Never "apply the next step". Late, duplicate or missed alarms then all converge on the right state.
- Recompute also on: boot, app update, `ACTION_TIME_CHANGED`, `ACTION_TIMEZONE_CHANGED`, tunnel start, and screen on. Screen on is the moment the user notices, and the service already listens for it in firewall mode ([code] `DeviceSignals.kt:14`, `AdZeroVpnService.kt:298`).
- **Manual override:** a manual switch (app, tile) holds until the next schedule boundary. Then the schedule takes over again. The UI says "Work until 18:00, then Home (schedule)".
- Show the honest limit in the UI: "Switches within about 10 minutes of the set time. Later if the phone is idle."

### Wi-Fi network (SSID) triggers

Facts:
- Without location access, `WifiInfo.getSSID()` returns `WifiManager.UNKNOWN_SSID` and `getBSSID()` returns `02:00:00:00:00:00`. Location-sensitive fields need "the same permissions as `WifiManager.getScanResults`". [doc] https://developer.android.com/reference/android/net/wifi/WifiInfo
- Several Wi-Fi APIs need `ACCESS_FINE_LOCATION` even on Android 13+. [doc] https://developer.android.com/develop/connectivity/wifi/wifi-permissions
- On Android 12+, `NetworkCapabilities` from a callback contain no location information "even if the app holds the necessary permissions", unless the callback is built with `FLAG_INCLUDE_LOCATION_INFO`. With the flag, "the system will check location permission and the location toggle state, and take note of location usage". [doc] https://developer.android.com/reference/android/net/ConnectivityManager.NetworkCallback
- An app reading location while not visible needs `ACCESS_BACKGROUND_LOCATION` on Android 10+. [doc] https://developer.android.com/develop/sensors-and-location/location/background
- **Assumption, to settle in spike S-W:** AdZero's service runs as `systemExempted` ([code] `vpn/src/main/AndroidManifest.xml:27`), not as a `location` service. So it probably needs `ACCESS_BACKGROUND_LOCATION` to read the SSID while the app is in the background. On Android 11+ that permission is granted on a settings page, not in a dialog **[assumption; the background page fetched did not say]**.

What that means for AdZero:
- A privacy app would need precise location, background location, and the location toggle on. The system would record location use by AdZero. The user would see "AdZero uses your location all the time".
- That conflicts with the product's privacy promise and is a likely F-Droid anti-feature discussion **[assumption]**.
- A permission-free alternative exists: triggers on network **type** (Wi-Fi, mobile, none) and **metered** state. But the firewall already blocks per network type ([code] `Firewall.kt:53-60`). A network-type trigger adds little.

**Recommendation:** no SSID triggers in M5 production code. A half-day spike S-W on the emulator answers whether the SSID is readable in the background with `ACCESS_FINE_LOCATION` only, or needs `ACCESS_BACKGROUND_LOCATION`. The owner then decides (D7). The S20 is not used for S-W unless the owner agrees to grant location to a debug build there, because the S20's location toggle is a phone setting that must not be changed silently.

### Location (geofence) triggers: reject for M5

- Android's geofencing API is part of Google Play Services (`GeofencingClient`) **[assumption from general knowledge; page not fetched in this session: https://developer.android.com/develop/sensors-and-location/location/geofencing]**. F-Droid forbids proprietary libraries "such as Google Play Services" ([doc] https://f-droid.org/docs/Inclusion_Policy/).
- Doing it ourselves with `LocationManager` means background location and periodic fixes. Both cost battery against an idle CPU budget (0.5 %) that is already not demonstrated.
- The privacy cost is the same as for SSID, or worse.

### Interaction with the running VpnService

- Switching the profile is a DataStore write ([code] `ProfileRepository.kt:47`). The service observes `activeProfile` and the policy flow. The firewall policy and the profile's domain rules apply without a new tunnel ([code] `FirewallRepository.kt:49-58`, `FilterRepository.kt:62-64`; M3 device test "Profiles").
- A profile switch does not recompile lists ([code] `FilterRepository.kt:65-66`).
- **Android's DNS cache** can still answer a name for up to the cap of 60 s (allowed) or 10 s (blocked) after a switch ([code/doc] `ARCHITECTURE.md:124`, M4 spike S2). The UI should not claim "instant" for domain rules.
- Profiles do nothing while protection is off. The alarm still writes the active profile, so the right profile is in place when protection starts.
- **Alarm receivers run in the same process** as the VPN service. If the process is dead, the alarm starts it; the receiver writes DataStore and ends. It must not start the VPN (that remains `Protection.restore`'s job, [code] `Protection.kt:86-91`).

---

## Q4. Backup and restore

### Current state

- `android:allowBackup="false"` and `dataExtractionRules` exclude every domain for cloud backup and device transfer ([code] `app/src/main/AndroidManifest.xml:6-7`; `data_extraction_rules.xml:1-17`). The file comment already says "AdZero gets its own export in M5".
- **Evidence:** on Android 12+, `allowBackup="false"` "disables cloud-based backup and restore … but doesn't disable device-to-device transfers". The `<device-transfer>` section of `dataExtractionRules` controls those. [doc] https://developer.android.com/identity/data/autobackup
- AdZero's rules already exclude every domain from device transfer as well. **Recommendation:** keep it. System backup would carry logs and statistics, which the user did not choose to move.

### Format

- One UTF-8 JSON file, `adzero-backup-YYYY-MM-DD.json`, MIME `application/json`.
- Top level: `{"format": "adzero-backup", "version": 1, "createdAt": <ms>, "app": "<versionName>", ...sections}`.
- Unknown top-level keys: rejected in version 1 (strict). A newer `version` than the app knows: rejected with "made by a newer AdZero".
- **Parser: `org.json`, part of the Android platform.** No new dependency. JVM unit tests need the `org.json:json` artifact as a test-only dependency, because `android.jar` stubs throw in local tests **[assumption, standard behaviour of Android unit tests]**. kotlinx.serialization would add a compiler plugin and R8 rules for one file.

### Contents

| Section | Source | Include? | Why |
|---|---|---|---|
| `settings` | `Settings` ([code] `SettingsRepository.kt:17-30`) | Yes: `themeMode`, `dnsProvider`, `logActivity`, `firewallEnabled`, `blockUnknownTraffic`, `activeProfileId` (as a profile reference). No: `onboardingComplete`, `protectionWanted` | Restoring must never turn protection on by itself. VPN consent is per device anyway. |
| `rules` | `rule` table | Yes | User data |
| `blocklists` | `blocklist` rows ([code] `Database.kt:37-48`) | Yes: name, URL, category, enabled. No: file contents, `domains`, `updatedAt` | Lists with a URL are downloaded again after restore. File-imported lists (`url == null`) are listed and marked "import the file again". The bundled list (id 1) maps to the bundled list. |
| `profiles` | `firewall_profile`, `profile_rule`, `app_rule` | Yes, all, with `app_rule` keyed by package name | Package names survive a move to another device; UIDs do not ([code] `Firewall.kt:47-61`; `docs/m2/data-model.md:27`) |
| `rewardApps` | `reward_app` ([code] `Reward.kt:57-58`) | Yes | Per-app choices are settings |
| `schedules` | new in M5 | Yes | Settings |
| `event`, `flow_event`, `domain_stat`, `ad_session`, `ad_session_domain` | logs and statistics | **No** | Privacy (`PRODUCT_SPEC.md` rule 3); they are bounded history, not settings |
| `ad_allowance` | temporary | **No** | An allowance is for 5–60 minutes; restoring one later is meaningless |

Profile IDs are local. The file uses its own indices, and restore maps them to new row IDs. Profile 1 ("Default") always maps to profile 1.

### Validation and atomic apply

"Restore rejects malformed files without changing settings" (`PRODUCT_SPEC.md:50`). The design:

1. **Read** with a size cap (1 MB **[assumption: ample, a backup is rules and names]**). Larger: reject.
2. **Parse and validate everything** into immutable Kotlin objects, with no write:
   - every domain passes `Domains.normalize` ([code] `Filter.kt:124-135`);
   - every URL is HTTPS (same rule as `addFromUrl`, [code] `FilterRepository.kt:88`);
   - package names match the Android package-name syntax;
   - enum values are known; masks are within the known bits;
   - profile references resolve; there is exactly one profile 1;
   - counts are capped (for example 10,000 rules, 64 profiles **[assumption]**).
3. **Show a summary** and ask: "Replace your rules, lists and profiles with this backup? 12 rules, 3 lists, 2 profiles. Activity history is kept."
4. **Apply in one Room transaction** (`withTransaction`): delete user rows, insert backup rows. Then write the DataStore settings.
   - Room and DataStore are two stores. They cannot share one transaction. **Order:** Room first. If the DataStore write fails afterwards, the settings stay as they were and the UI says so. **[assumption]** A DataStore `edit` with all keys in one call is atomic for those keys (DataStore writes the whole file).
5. **After commit:** download URL lists in the background (the old file for list id 1 stays). Lists that fail to download are kept disabled with "Download failed", never silently dropped.

Restore while the tunnel runs: the filter and policy flows re-emit after the transaction. One recompile of the lists. No new tunnel unless `firewallEnabled` changes, which already rebuilds the tunnel ([code] `AdZeroVpnService.kt:251-254`).

### Storage Access Framework

- Export: `ActivityResultContracts.CreateDocument("application/json")`. Import: `OpenDocument`. No storage permission. The user chooses the location, including cloud providers; that is their choice, and the UI says the file is not encrypted.
- Import reuses the `SecurityException` handling of list import ([code] `FilterRepository.kt:151-154`).

### Sensitivity of the file

The file contains the package names the user wrote rules for, and their domain rules. That reveals installed apps and habits. Options: plain JSON with a warning, or a passphrase (AES-GCM with a PBKDF2 key, all in `javax.crypto`, no dependency). Decision D10.

---

## Q5. Release

### Signing and key custody

- **Evidence:** no `signingConfig` in the app build ([code] `app/build.gradle.kts:24-30`). `testing/bench.sh` signs release builds with the debug key ([code] `testing/bench.sh` header). Keystores are git-ignored ([code] `.gitignore:8-9`).
- **Proposal:**
  - The owner creates one release key (RSA 4096 or EC P-256), on an offline machine.
  - Two encrypted copies on separate offline media; the password is kept apart from the key.
  - The build reads the key path and passwords from environment variables, never from the repository.
  - Losing the key ends updates for every installed copy. Developer verification also binds to it: with a lost key "you won't be able to register your packages" ([doc] https://developer.android.com/developer-verification/guides/faq).

### Google developer verification (owner action, pending)

[doc] https://developer.android.com/developer-verification and its FAQ and limited-distribution guides:
- From 30 September 2026, certified devices in Brazil, Indonesia, Singapore and Thailand need apps from verified developers. Global rollout follows in 2027.
- Apps outside Play are registered in the Android Developer Console: identity verification, package name, proof of the signing key. Organisations need a D-U-N-S number.
- Fee: a $25 full distribution account; free for limited distribution (up to 50 devices).
- ADB installs are not affected. Unregistered apps can still be installed through an "advanced flow" with a one-time 24-hour wait.

**Owner actions:** decide personal or organisation account; register `app.adzero` with the release key's certificate before the first public release. This blocks public release, not development.

### F-Droid

- F-Droid requires FLOSS and forbids proprietary libraries "such as Google Play Services and Firebase and Crashlytics" ([doc] https://f-droid.org/docs/Inclusion_Policy/). AdZero has none ([code] `gradle/libs.versions.toml`).
- **Blocking gap: AdZero has no licence.** The repository has no `LICENSE` file. F-Droid cannot include it. lwIP is BSD-3-Clause, StevenBlack MIT, Hanken Grotesk OFL ([code] `README.md`). HaGeZi presets are GPL-3.0 but downloaded, not bundled ([code] `FilterRepository.kt:197-205`). So the owner can choose GPL-3.0, Apache-2.0 or MIT for AdZero. Decision D13.
- Reproducible builds: F-Droid "verifies reproducible builds using APK signature copying", and "the APKs must be completely identical before and after signing (apart from the signature)". With `Binaries:` and `AllowedAPKSigningKeys` in fdroiddata, F-Droid publishes the **developer-signed** APK when its own build matches. [doc] https://f-droid.org/docs/Reproducible_Builds/
  - Publishing developer-signed APKs on both channels lets users move between the direct APK and F-Droid without uninstalling. With F-Droid's own key they cannot (different signatures). **[assumption, standard Android signature rule]**
  - Risks to reproducibility **[assumption, all to check in task R-3]**: native code (pinned NDK `28.2.13676358`, CMake `3.22.1`, [code] `firewall/build.gradle.kts:8,19`) can embed build paths; `buildConfig = true` ([code] `app/build.gradle.kts:36`) is fine unless a timestamp is added; AGP baseline-profile output ordering.
- Metadata in the repository: `fastlane/metadata/android/en-US/` (title, short and full description, changelogs per version code, screenshots). F-Droid reads it from the source repository **[assumption; standard fdroiddata practice]**.
- **Anti-features to expect [assumption]:** none for tracking or ads. The DoH upstream (Cloudflare or Quad9) and list downloads contact third-party servers; F-Droid may ask about that. Declare it plainly in the description.
- **ABI:** only `arm64-v8a` and `x86_64` are built ([code] `firewall/build.gradle.kts:12-14`). 32-bit ARM phones cannot install it. Say so in the release notes.

### Gradle wrapper verification

- **Evidence:** `gradle-wrapper.properties` sets `distributionUrl` and `validateDistributionUrl`, but no `distributionSha256Sum` ([code] `gradle/wrapper/gradle-wrapper.properties:1-9`).
- Gradle supports `distributionSha256Sum`, and publishes a SHA-256 for each wrapper JAR so it can be checked ([doc] https://docs.gradle.org/current/userguide/gradle_wrapper.html).
- **Proposal:** add the checksum for 9.9.3; check the committed `gradle-wrapper.jar` against Gradle's published checksum once, and record the result.

### Versioning and changelog

- Today: `versionCode = 2`, `versionName = "0.2.0"` ([code] `app/build.gradle.kts:20-21`), unchanged since M2 **[assumption from the values; history not traced]**.
- **Proposal:** `versionName` = `0.<milestone>.<patch>`, so M5 ships as `0.5.0`. `versionCode` = an integer that only grows (5000 for 0.5.0, +1 per patch). `CHANGELOG.md` at the root, one section per release, copied into `fastlane/.../changelogs/<versionCode>.txt`.

### In-app update check

- A check means a request to a release server on a timer. That tells the server the user's IP address and that they run AdZero.
- F-Droid users get updates from the F-Droid client. Direct APK users have the release page.
- **Recommendation: none in M5.** At most, an "About" link to the release page, opened in the browser by the user. An opt-in check can be revisited later (D15).

### R8 and size

- R8 and resource shrinking are already on ([code] `app/build.gradle.kts:26-28`); M3 and M4 numbers are from release builds.
- **Assumption:** R8 reduces dex size and class loading, which lowers PSS a little. The M4 release PSS is 59.7 MB, so R8 is already counted. No further gain is expected from R8 alone.

---

## Q6. Other candidates (listed, not in scope until approved)

| # | Candidate | Value | Cost | Risk |
|---|---|---|---|---|
| C1 | **Compile only changed categories, compile once in the service** (Q2) | Halves tunnel-start CPU; makes scheduled updates cheap; removes a 3 s stall | 1–2 days incl. spike | M3's `shareIn` attempt hung the service. The proposed change is local, but the hang cause is unknown. |
| C2 | **PSS profiling pass toward 45 MB** | The target has been unmet since M1; 59.7 MB is 0.3 MB under the ceiling, so any M5 feature can break the ceiling | Spike 1 day; fixes unknown | Fixes may be large (see below) |
| C3 | Quick Settings tile and ad-notice device tests | Closes M3/M4 test debts | 0.5–1 day | Tile tests need `uiautomator` on the shade; flaky on OEM shades |
| C4 | Stabilise `AppFlowTest` / `ProtectionTest` on the S20 | Trustworthy device runs for M5 validation | 1–2 days, open-ended | Root cause unknown since M2 |
| C5 | Local-network-names option (`printer.lan`, `PRODUCT_SPEC.md:31`) | Real user pain | 2–3 days | Sends some names to the router in plain DNS; needs a design |
| C6 | Encrypted backup (D10) | Protects the app list in the file | 0.5–1 day | Lost passphrase = lost backup |

What drives background PSS today (from code; not measured per component):
- **One process for UI and service.** The VPN service, Compose, Navigation, Hilt and every feature module live in one process ([code] no `android:process` in either manifest). After the UI was shown, its classes and heap stay until the process dies. **[assumption]** This is probably the largest controllable share. A separate `:vpn` process would isolate the service, but every repository is a Hilt `@Singleton` shared in memory today (DataStore must not be opened by two processes **[assumption, documented DataStore limitation]**), so this is a large change.
- **Compiled lists:** 0.74 MB for the default list ([code] `Filter.kt:8-11`); small.
- **Room:** one database, a connection pool and query flows held by the service (filter, policy, allowances, profiles). **[assumption]** a few MB.
- **OkHttp:** two clients (DoH and list downloads, [code] `FilterRepository.kt:51`), each with its own pool.
- **Native forwarder** (lwIP pools) in firewall mode ([code] `firewall/src/main/cpp/port/lwipopts.h`).
- **Garbage after compiles** (Q2).

C2's first step is to measure, not guess: `dumpsys meminfo` category breakdown and a heap dump of a release build in the background on the S20. That is read-only on the device.

**Ranking:** C1 > C2 (measure only) > C3 > C4 > C6 > C5. C1 is a precondition for scheduled updates; C2's measurement tells whether any M5 feature fits under 60 MB.

---

## Q7. Android limits

| Topic | Fact | Effect on M5 |
|---|---|---|
| Always-on VPN and lockdown | Lockdown blocks what the tunnel does not carry; AdZero runs the full tunnel under lockdown ([code] `AdZeroVpnService.kt:176-185`; `ARCHITECTURE.md:111`, verified M2) | List downloads by the job run in AdZero's process. **[assumption]** They work under lockdown because AdZero's own traffic is allowed through its own tunnel as today's manual update. Must be tested under lockdown (`testing/lockdown-s20.sh` exists). |
| Foreground service type | AdZero uses `systemExempted` for the VPN ([code] `vpn/src/main/AndroidManifest.xml:18,27`; [doc] https://developer.android.com/develop/background-work/services/fgs/service-types) | No change. Do **not** add a `location` FGS type for SSID triggers. |
| Notification permission (API 33) | Requested before turning protection on ([code] `MainActivity.kt:193-205`) | "Update failed" notices, if any, reuse it. Recommendation: no notification for update failures; show it in the app only. |
| Doze | Jobs and normal alarms wait for maintenance windows; while-idle alarms at most once per 9 min per app ([doc] doze page) | Updates and schedule switches can be late while idle; screen-on recompute covers the visible case. |
| OEM battery killers (Samsung) | Not in Android docs. **[assumption]** Samsung "Sleeping apps" can stop jobs and alarms for unused apps. The existing watchdog has the same exposure. | Show "last update" and "last switch" times, so a stopped job is visible, not silent. |
| targetSdk 36 (Android 16) | Edge-to-edge cannot be turned off; predictive back is on by default and `onBackPressed` is not called; Safer Intents is opt-in. [doc] https://developer.android.com/about/versions/16/behavior-changes-16 | New screens (schedule editor, backup) must use `BackHandler`/navigation back and safe-drawing padding, as existing screens do ([code] `SettingsScreen.kt:46`). |
| targetSdk 37 | Local network access needs a runtime permission ([code] `AndroidVersions.kt:7-9`; same Android 16 page for the opt-in phase) | Stay on 36 in M5 (D16). |

---

## Q8. Testing requirements (summary; details in `test-plan.md`)

- **Unit (JVM):** schedule resolution with a fake clock and time zones (DST changes, midnight-crossing ranges); backup codec round trip and a malformed-file corpus; conditional GET with `MockWebServer` (already a test dependency of `:engine`, [code] `engine/build.gradle.kts:20-21`); per-category compile cache.
- **Room migration 4 to 5:** `MigrationTestHelper` from `4.json`, plus an in-place upgrade of a real M4 install on the emulator, as M4 did from M3.
- **Device, emulator:** job runs under constraints (`adb shell cmd jobscheduler run -f app.adzero <id>`); alarm triggers through a time change on the emulator only.
- **Device, S20:** Wi-Fi only, IPv4, no mobile data, Private DNS opportunistic. **Never change** Private DNS, location, Wi-Fi network, battery optimisation or the clock on the S20 without the owner's agreement. Time-travel tests run on the emulator only; on the S20 a schedule test uses a boundary 2–3 minutes in the future.
- **SSID:** emulator only, in spike S-W. On the S20 only with the owner's explicit agreement to grant location to a debug build and to turn location on, then off.
- **Performance:** rerun `testing/dns-latency.sh` and `testing/bench.sh` with the same method as M4; add one run while a background update compiles.

## What could not be determined

- Whether `raw.githubusercontent.com` honours `If-None-Match` for these lists (no network calls allowed with project context).
- Whether the SSID is readable from a `systemExempted` service with `ACCESS_FINE_LOCATION` only (spike S-W).
- The cause of the M3 `shareIn` hang (spike S-F).
- How much of the 59.7 MB is UI residue, Room, OkHttp or the forwarder (spike S-M).
- Whether F-Droid's build of the native library reproduces byte for byte (task R-3).
