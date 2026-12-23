# New-user IA Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rearrange AdZero's tabs and screens so a new user reads it as an ad and tracker blocker, with power features under Advanced.

**Architecture:**
- Route strings stay as they are, so notifications, tiles and deep links keep working.
- Only the tab model (`Tab`, `tabOf`), the hub composables in `app/Shell.kt` and a few screen sections move.
- The DNS section moves from `SettingsScreen` into a public `DnsSection` composable in `:feature:settings`. The Blocking hub reuses it.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3, Navigation Compose, the `core/design` components.

**Spec:** `docs/superpowers/specs/2026-12-23-new-user-ia-design.md`

## Global Constraints

- Placement and copy only. No new features, no removed features, no visual-style changes.
- Route strings (`MainActivity.PROTECTION`, `INSIGHTS`, `FIREWALL`, …) keep their values.
- Targeted tests only. Never clear app data or reset either device.
- Run app instrumentation with `am instrument`, never Gradle's `:app:connected*`, because that uninstalls the app.
- Use the emulator lock `/tmp/adzero-emu.lock`.
- In zsh, write Gradle task paths as `":feature:${m}:connectedDebugAndroidTest"`. A bare `$m:c…` triggers a zsh modifier.
- Commit on `design/new-user-ia` with the `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` line. Never push.

## Spec deviation (to confirm with the owner)

Unmet checks read **"Needs attention"**, not "Not set". Some checks are runtime results (the self-test, the upstream DNS) rather than settings, and "Not set" would be wrong for them.

---

### Task 1: Tabs, routes and Home

**Files:**
- Modify: `app/src/main/kotlin/app/adzero/Shell.kt` (`Tab`, `tabOf`)
- Modify: `app/src/main/kotlin/app/adzero/MainActivity.kt` (add the `ADVANCED` route; the tile and intent `select(...)` calls; the `Home(...)` wrapper)
- Modify: `app/src/main/res/values/strings.xml`
- Create: `core/design/src/main/res/drawable/ic_sliders.xml`
- Modify: `feature/home/src/main/kotlin/app/adzero/feature/home/HomeScreen.kt`
- Modify: `feature/home/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/kotlin/app/adzero/AppFlowTest.kt`, `ProtectionTest.kt`

- [ ] **Step 1: Tab model.** In `Shell.kt`:

```kotlin
enum class Tab(val root: String, @param:DrawableRes val icon: Int, @param:StringRes val label: Int) {
    Home(MainActivity.HOME, D.drawable.ic_home, R.string.tab_home),
    Blocking(MainActivity.PROTECTION, D.drawable.ic_shield, R.string.tab_blocking),
    Activity(MainActivity.INSIGHTS, D.drawable.ic_insights, R.string.tab_activity),
    Advanced(MainActivity.ADVANCED, D.drawable.ic_sliders, R.string.tab_advanced),
}

fun tabOf(route: String?): Tab {
    val r = route ?: return Tab.Home
    return when {
        r == MainActivity.PROTECTION || r.startsWith(MainActivity.FILTERS) || r == MainActivity.ENCRYPTED_DNS -> Tab.Blocking
        r == MainActivity.INSIGHTS || r.startsWith(MainActivity.PRIVACY) || r == MainActivity.ACTIVITY -> Tab.Activity
        r == MainActivity.ADVANCED || r.startsWith(MainActivity.FIREWALL) || r.startsWith(MainActivity.PROFILES) ||
            r == MainActivity.SCHEDULES || r == MainActivity.AUTOMATION || r.startsWith(MainActivity.NETWORK) ||
            r.startsWith(MainActivity.REWARD) || r == MainActivity.HEALTH -> Tab.Advanced
        else -> Tab.Home
    }
}
```

Check that `PROFILE`, `PROFILE_APPS` and `PROFILE_APP` start with the `PROFILES` string. The old code relied on that. If they don't, add `r.startsWith("profile")`.

- [ ] **Step 2: Strings and icon.**
  - In `app/.../strings.xml`, add:
    - `tab_blocking` = "Blocking"
    - `tab_activity` = "Activity"
    - `tab_advanced` = "Advanced"
  - Delete `tab_protection`, `tab_apps` and `tab_insights` once nothing references them.
  - `ic_sliders.xml`: a 24-dp stroke vector in the same style as `ic_layers.xml`:

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:pathData="M4,7H14M18,7H20M4,17H6M10,17H20M16,5V9M8,15V19" android:strokeColor="#FF000000" android:strokeWidth="2" android:strokeLineCap="round" android:strokeLineJoin="round"/>
</vector>
```

- [ ] **Step 3: Routes in `MainActivity`.**
  - Add `const val ADVANCED = "advanced"` next to `HOME`.
  - Add `composable(ADVANCED) { AdvancedHub(...) }`. Task 3 writes `AdvancedHub`; until then, a temporary `Text("Advanced")` keeps the build green.
  - In the tile `LaunchedEffect`:
    - `FirewallTileService` → `select(Tab.Advanced); open(FIREWALL)`;
    - the profile tile → `select(Tab.Advanced); open(PROFILES)`.
  - Replace every other `Tab.Protection`, `Tab.Apps` and `Tab.Insights` reference: grep for `Tab\.` in `app/src/main`.

- [ ] **Step 4: Home.** In `HomeScreen.kt`:
  - Delete the `AzGroup(label = home_controls)` block.
  - Delete the parameters `onOpenFilters`, `onOpenFirewall`, `onOpenDns` and `firewallOn`.
  - Add `onOpenActivity: (() -> Unit)? = null`.
  - After the ledger, while `on`, add:

```kotlin
onOpenActivity?.let { open ->
    AzGroup(Modifier.padding(top = Space.m)) {
        row { AzRow(stringResource(R.string.home_see_blocked), lead = { AzLeadIcon(painterResource(DesignR.drawable.ic_insights)) }, chevron = true, onClick = open) }
    }
}
```

  - Strings: `home_see_blocked` = "See what was blocked". Set `home_off_body` to "Blocks ads and trackers in every app. Everything stays on this phone."
  - Delete the strings `home_controls`, `home_firewall*`, `home_dns` and `home_filters` once they are unused.

- [ ] **Step 5: Home wrapper in `MainActivity.Home(...)`.**
  - Pass `onOpenActivity = { select(Tab.Activity) }`. `Home` needs `select`; pass it as a parameter `onSelect: (Tab) -> Unit`.
  - Pass `profileChip` only when `all.orEmpty().size > 1 || settings.firewallEnabled`, otherwise `null`.

- [ ] **Step 6: Tests.**
  - In `AppFlowTest.kt:77`, replace `tap("App firewall · Experimental")` with `tap("Advanced"); tap("App firewall")`.
  - In `ProtectionTest.kt`:
    - line 111: `tap("Blocking")` before `tap("Blocklists and rules")`, if the test starts on Home;
    - line 127: `tap("Insights")` → `tap("Activity")`;
    - update the comment on line 133.

- [ ] **Step 7: Build and test.**
  - Build: `./gradlew -q :app:assembleDebug :app:assembleDebugAndroidTest`.
  - Install both APKs with `install -r` (the test APK with `-r -t`).
  - Run: `am instrument -w -e class 'app.adzero.ProtectionTest,app.adzero.AppFlowTest#openFirewallEditARuleAndSwitchTheMode' app.adzero.test/androidx.test.runner.AndroidJUnitRunner`.
  - Expected: `OK`.

- [ ] **Step 8: Commit** `feat(ia): Home, Blocking, Activity, Advanced tabs; lean Home`.

### Task 2: Blocking hub, Settings DNS move, Activity segments and the checklist

**Files:**
- Modify: `feature/settings/src/main/kotlin/app/adzero/feature/settings/SettingsScreen.kt`
- Modify: `app/src/main/kotlin/app/adzero/Shell.kt` (`ProtectionHub` → `BlockingHub`; `InsightsHeader`)
- Modify: `app/src/main/kotlin/app/adzero/MainActivity.kt` (the `PROTECTION` and `INSIGHTS` composables; the `Settings` wrapper)
- Modify: `feature/privacy/src/main/kotlin/app/adzero/feature/privacy/PrivacyScreen.kt`, `Checklist.kt` and `res/values/strings.xml`
- Test: `feature/privacy/src/androidTest/.../PrivacyScreenTest.kt:186`, `ChecksScreenTest.kt`

- [ ] **Step 1: Extract `DnsSection`.** Move the DNS block out of `SettingsScreen` (the `AzGroupLabel(settings_dns)` through the Encrypted DNS `AzGroup`) into a new public composable in the same file:

```kotlin
/** DNS provider presets and the custom-server row. Lives on the Blocking tab. */
@Composable
fun DnsSection(settings: Settings, onDnsProviderChange: (DnsProvider) -> Unit, onOpenEncryptedDns: () -> Unit) {
    // body moved verbatim from SettingsScreen
}
```

Remove `onDnsProviderChange` and `onOpenEncryptedDns` from `SettingsScreen` and from its caller in `MainActivity.Settings`.

- [ ] **Step 2: Blocking hub.** In `Shell.kt`, rename `ProtectionHub` to `BlockingHub` and change its body:

```kotlin
@Composable
fun BlockingHub(dns: @Composable () -> Unit, onOpen: (String) -> Unit) =
    TabRoot(R.string.tab_blocking, D.drawable.ic_shield, R.string.hub_protection_lede) {
        AzGroup(Modifier.padding(top = Space.m), label = stringResource(R.string.hub_blocked)) {
            row { HubRow(R.string.hub_filters, stringResource(R.string.hub_filters_detail), D.drawable.ic_list) { onOpen(MainActivity.FILTERS) } }
            row { HubRow(R.string.hub_threats, stringResource(R.string.hub_threats_detail), D.drawable.ic_alert) { onOpen(MainActivity.THREATS) } }
        }
        dns()
    }
```

  - In `MainActivity`: `composable(PROTECTION) { BlockingHub({ DnsSection(settings, viewModel::setDnsProvider) { open(ENCRYPTED_DNS) } }, ::open) }`.
  - Add the string `hub_blocked` = "What's blocked".
  - Delete `hub_dns` and `hub_dns_detail` once they are unused. Keep `hub_profiles*`, `hub_automation*` and `hub_schedules*` for Task 3.

- [ ] **Step 3: Activity segments.**
  - `InsightsHeader` takes the labels `hub_report` ("Report") and `insights_log`, and uses the title `R.string.tab_activity`.
  - In `MainActivity` `composable(INSIGHTS)`, use the when-branches `0 -> Privacy(..., top = top)` with no reward bottom slot, and `else -> Activity(settings, back, top)`.
  - Delete `InsightsRewardLink` and `InsightsHealthLink`; Task 3 links those screens from Advanced.

- [ ] **Step 4: Checklist to the bottom, softer tone.**
  - In `PrivacyScreen`, move `checklist?.let { item { ChecklistSummary(it, onOpenChecks, onFix) } }` to just before `bottom?.let`.
  - In `ChecklistSummary`, use the title `privacy_checklist_summary` = "Make protection stronger". `ChecksScreen` keeps `privacy_checklist`.
  - In `CheckRow`, `Failed` becomes `ic_alert to Tone.Warn`, and the state text colour becomes `AdZero.colors.warn` instead of `c.error`.
  - String `check_failed` = "Needs attention".

- [ ] **Step 5: Tests.**
  - In `PrivacyScreenTest.kt:186`, the expectation becomes `"Needs attention · Lockdown is off"`.
  - Grep `feature/privacy/src/androidTest` and `app/src/androidTest` for "Failed ·", "Privacy checklist" and "Network" (the segment); update each hit.

- [ ] **Step 6: Run the tests.** For `m` in `settings` and `privacy`, run `":feature:${m}:connectedDebugAndroidTest"`. Then build and install the app, and run `am instrument` with `ProtectionTest,PrivacyTest`. Expected: all pass, with result XML timestamps from this run.

- [ ] **Step 7: Commit** `feat(ia): Blocking hub with DNS, Activity as Report and Log, gentler checklist`.

### Task 3: Advanced hub

**Files:**
- Modify: `app/src/main/kotlin/app/adzero/Shell.kt`
- Modify: `app/src/main/kotlin/app/adzero/MainActivity.kt` (`composable(ADVANCED)`)
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/kotlin/app/adzero/ProfilesTest.kt` (only if it reaches Profiles through Protection)

- [ ] **Step 1: The hub.**

```kotlin
/** Advanced tab: optional power features, each one line on what it does. */
@Composable
fun AdvancedHub(firewallOn: Boolean, activeProfile: String?, onOpen: (String) -> Unit) =
    TabRoot(R.string.tab_advanced, D.drawable.ic_sliders, R.string.hub_advanced_lede) {
        AzGroup(Modifier.padding(top = Space.m), label = stringResource(R.string.hub_per_app)) {
            row {
                AzRow(
                    stringResource(R.string.hub_firewall),
                    detail = stringResource(if (firewallOn) R.string.hub_on else R.string.hub_off),
                    lead = { AzLeadIcon(painterResource(D.drawable.ic_layers), tint = AdZero.colors.accentText) },
                    trailing = { AzBadge(stringResource(R.string.hub_experimental), tone = Tone.Warn) },
                    chevron = true,
                    onClick = { onOpen(MainActivity.FIREWALL) },
                )
            }
        }
        AzGroup(label = stringResource(R.string.hub_switch)) {
            row { HubRow(R.string.hub_profiles, activeProfile?.let { stringResource(R.string.hub_profiles_detail, it) } ?: stringResource(R.string.hub_profiles_detail_none), D.drawable.ic_user) { onOpen(MainActivity.PROFILES) } }
            row { HubRow(R.string.hub_automation, stringResource(R.string.hub_automation_detail), D.drawable.ic_bolt) { onOpen(MainActivity.AUTOMATION) } }
            row { HubRow(R.string.hub_schedules, stringResource(R.string.hub_schedules_detail), D.drawable.ic_clock) { onOpen(MainActivity.SCHEDULES) } }
        }
        AzGroup(label = stringResource(R.string.hub_network)) {
            row { HubRow(R.string.hub_network_usage, stringResource(R.string.hub_network_usage_detail), D.drawable.ic_pulse) { onOpen(MainActivity.NETWORK) } }
            row { HubRow(R.string.hub_health, stringResource(R.string.hub_health_detail), D.drawable.ic_check) { onOpen(MainActivity.HEALTH) } }
        }
        AzGroup(label = stringResource(R.string.hub_ads)) {
            row { HubRow(R.string.hub_reward, stringResource(R.string.hub_reward_detail), D.drawable.ic_play) { onOpen(MainActivity.REWARD) } }
        }
    }
```

Check the real `AzRow` and `AzBadge` parameter names in `core/design/.../AzList.kt` and `AzControls.kt` before writing this. If `AzRow` has no trailing slot, put "Experimental" into `detail` ("On · Experimental").

- [ ] **Step 2: Strings.**

| Name | Value |
|---|---|
| `hub_advanced_lede` | "Extra control for people who want it. Everything here is optional." |
| `hub_per_app` | "Per-app control" |
| `hub_firewall` | "App firewall" |
| `hub_on` | "On" |
| `hub_off` | "Off" |
| `hub_experimental` | "Experimental" |
| `hub_switch` | "Switch automatically" (changed text) |
| `hub_network_usage` | "Network usage & connections" |
| `hub_network_usage_detail` | "Data per app, live connections, diagnostics" |
| `hub_ads` | "Ads" |

- [ ] **Step 3: Wire it.** `composable(ADVANCED)` gets the active profile from `ProfilesViewModel`, as the old `PROTECTION` composable did. It calls `AdvancedHub(settings.firewallEnabled, active, ::open)`. The `FIREWALL`, `NETWORK`, `HEALTH` and `REWARD` composables now pass `onBack = pop` instead of `back`, because they are sub-screens now.

- [ ] **Step 4: Tests.** Grep `app/src/androidTest` for `tap("Profiles")`, `"Ads & rewards"`, `"Protection health"` and `"Network"`, and make each test reach them through `tap("Advanced")`. Then run `am instrument` with `ProfilesTest,AppFlowTest#openFirewallEditARuleAndSwitchTheMode,ProtectionTest,PrivacyTest`. Expected: `OK`.

- [ ] **Step 5: Commit** `feat(ia): Advanced hub for firewall, profiles, network and rewards`.

### Task 4: Screenshots and docs

- [ ] **Step 1: Screenshots.**
  - Install the debug build on the emulator.
  - Capture Home (off), Blocking, Activity (Report), Advanced and Settings to `docs/redesign/ia-*.png`, resized with `sips -Z 900`.
  - Tap tabs by `text="…"` inside the bottom bar only. "Protection" is also the power row's label.
  - Leave protection, theme and every other setting as you found them.
- [ ] **Step 2: Docs.**
  - In `docs/redesign/design-system.md` "Navigation and motion", rename the tabs and list what each holds.
  - Set the spec's status to "implemented".
- [ ] **Step 3: Commit** `docs(ia): screenshots and navigation notes`.
