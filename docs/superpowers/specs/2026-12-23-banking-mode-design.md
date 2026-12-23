# Banking Mode — design spec

Date: 2026-12-23 · Status: **approved 2026-12-24, implemented** · Branch: `feature/banking-mode`

Banking Mode lets the user pick banking and payment apps (bKash, Nagad, Rocket, bank apps, anything that refuses
to run behind a VPN). While one of them is in the foreground, AdZero genuinely tears down its VPN tunnel. When none
is in the foreground any more, AdZero waits for a short grace period and rebuilds the tunnel. It does not hide
the VPN or get around VPN detection. It switches the VPN off for that time.

Off by default. No app is ever added automatically, and adding an app pauses nothing on its own.

---

## 1. Findings from the codebase (Stage 1)

| Area | What exists today | Consequence for Banking Mode |
|---|---|---|
| VPN lifecycle | `vpn/AdZeroVpnService.kt` is the only `VpnService`. `start()` launches a `session` coroutine running `runWithRecovery()`, which rebuilds the tunnel up to `MAX_FAILURES` times and then ends in `OFF_FAILED`. `stop()` cancels the session, **sets `protectionWanted = false`**, cancels the watchdog and calls `stopSelf`. `onRevoke()` → `OFF_REVOKED`. | Pausing must not go through `stop()`, or it would erase the user's intent. Pausing has to happen inside the session: tear the tunnel down, keep the service in the foreground. |
| Intent vs. reality | `SettingsRepository.protectionWanted` (DataStore) holds the user's intent. `Protection.status: StateFlow<ProtectionStatus>` holds what really runs (`OFF, OFF_REVOKED, OFF_FAILED, STARTING, ON, RECOVERING, STOPPING`). | This already separates "wanted" from "running". Banking Mode adds one running state, `PAUSED`, and leaves `protectionWanted` alone. |
| Restore paths | `Protection.restore()` starts the service when `protectionWanted && state == OFF`. Callers: `WatchdogJob` (every 15 min, persisted), `RestoreReceiver` (boot, app update). | `PAUSED` is not `OFF`, so restore will not start a second session while paused. After process death the service starts again through these paths. It checks the foreground app **before** it builds the tunnel (§5.4). |
| Foreground service | The VPN service is the only foreground service (`FOREGROUND_SERVICE_SYSTEM_EXEMPTED`, allowed because the app holds VPN consent). | If the service stopped while paused, nothing would be left to notice the banking app leaving. So the service stays alive and in the foreground while paused, with no tunnel. |
| Foreground app detection | None. `PACKAGE_USAGE_STATS` is **already declared** (`vpn/AndroidManifest.xml`, used for M6 data usage), and `NetworkUsage.hasAccess()` already checks the AppOps grant. | Usage Access needs no new manifest permission, only the user's grant, which some users have already given. |
| App picker | `InstalledApps` (core/data) lists packages with label, UID, system flag and category (`QUERY_ALL_PACKAGES`, sideload build). The firewall app list and the Ad check picker use it. | Reuse it for the picker. No new discovery code. |
| Device signals | `DeviceSignals.kt`: `screenOn()` (broadcast flow), `networkSignals()`. Used by automation. | Reuse `screenOn()` to stop polling while the screen is off. |
| Tiles / Home | `ProtectionTiles.kt` and `HomeScreen.kt` switch exhaustively on `ProtectionState`. The tile's `onClick` treats any state other than `ON/STARTING/RECOVERING/STOPPING` as "start". | A new `PAUSED` value makes the compiler point to every place that must handle it. The tile must treat `PAUSED` as running: a tap means "turn off". |
| Automation / profiles | `ScheduleReceiver` watches `automationSignals` and switches profiles. Profiles change firewall rules and domain rules, not whether the VPN runs. | Separate concern. Profile switches during a pause are stored as normal and take effect when the tunnel is rebuilt. |
| Persistence / backup | DataStore preferences in `SettingsRepository`. Backups write an explicit `BackupSettings` subset (`BackupCodec`). | The new keys go in DataStore. The backup format does **not** change: banking packages are left out of backups (§9, open question Q3). No Room schema change. |
| Always-on / lockdown | `ProtectionStatus.alwaysOn` / `lockdown` are read from the running tunnel. | Under lockdown ("Block connections without VPN"), tearing the tunnel down **cuts the banking app off from the internet entirely**. Banking Mode must refuse to pause under lockdown and say why (§6). |

## 2. Foreground detection — options

| Option | Works on API 29–36? | Permission | Privacy | Battery | Verdict |
|---|---|---|---|---|---|
| **UsageStatsManager.queryEvents** (`ACTIVITY_RESUMED` / `ACTIVITY_PAUSED`) | Yes. Events arrive with a small delay, typically well under a second, sometimes a few seconds on aggressive OEM builds. | Usage Access (special app access). Only the user can grant it, in Settings. Already declared. | Reads app open/close events, on the phone only. Same grant AdZero already uses for data usage. | Polling about once a second while the screen is on and the feature is in use. Each query covers only the last few seconds. | **Recommended** |
| AccessibilityService (`TYPE_WINDOW_STATE_CHANGED`) | Yes, instant | Accessibility, which can read the whole screen | Very invasive. Play policy restricts it, and users are rightly wary of it. | Low | Rejected (the brief says not to add it silently, and the cost is too high) |
| `ActivityManager.getRunningAppProcesses` / `getRunningTasks` | Since API 21, returns only AdZero's own process | None | — | — | Does not work |
| `NetworkStatsManager` / traffic heuristics | No foreground signal | Usage Access | — | — | Does not work |
| **Per-app exclusion** (`VpnService.Builder.addDisallowedApplication`) | Yes | None | Excluded apps never use the tunnel | None | Not what the brief asks for (no pause), but see Q1 in §9 |

**Recommendation:** UsageStats polling inside the existing VPN foreground service, only while all of these hold:
Banking Mode is on, at least one app is selected, Usage Access is granted, protection is wanted, and the screen is on.

The current foreground package is the package of the newest `ACTIVITY_RESUMED` event that has no later
`ACTIVITY_PAUSED`/`ACTIVITY_STOPPED` for the same package. Each poll queries `[now − 10 s, now]` and keeps the
last known answer between polls. If no event arrives for a long time, the last answer stays in place. This is how
the app recovers from an "unknown" poll without flapping.

## 3. User experience

### Where it lives
Advanced tab → "Per-app control" group → new row **Banking mode**. Detail line: "Off", or "On · 3 apps", or
"Protection paused for bKash".

### Banking mode screen
```
←  Banking mode                                   💡
   Pause protection while a banking app is open.

   ┌──────────────────────────────────────────────┐
   │ Banking mode                         [switch] │
   │ Paused now for bKash · resumes when you leave │   (status line, only when relevant)
   └──────────────────────────────────────────────┘

   ┌──────────────────────────────────────────────┐   (only when Usage Access is missing)
   │ ⚠ Usage access needed                       › │
   │ Lets AdZero see which app is open.            │
   └──────────────────────────────────────────────┘

   Apps
   ┌──────────────────────────────────────────────┐
   │ [icon] bKash                              ✕   │
   │ [icon] Nagad                              ✕   │
   └──────────────────────────────────────────────┘
   ( + Add app )

   ┌──────────────────────────────────────────────┐
   │ Resume after                      8 seconds › │
   └──────────────────────────────────────────────┘
```
- The 💡 tips explain: the VPN really turns off, so ads, trackers and the firewall go unfiltered while the app is open. Usage Access is used only to see which app is in front, and never leaves the phone. "Block connections without VPN" stops Banking Mode from working. Some apps check for a VPN before AdZero can pause, so reopen them once.
- **Add app** opens a searchable sheet of installed apps (from `InstalledApps`, user apps first, system apps under a "Show system apps" toggle). Already-selected apps show a tick.
- The switch can be turned on without Usage Access. In that case the status line says "Waiting for usage access" and nothing pauses.
- "Resume after": 5, 8 (default), 15 or 30 seconds. The brief asks for 5–10 s by default; 8 s covers a payment confirmation screen that briefly hands over to another app (OTP SMS, browser 3-D Secure) and returns.

### Status everywhere else
| Surface | While paused |
|---|---|
| Home | Mark in the neutral "starting" look. Title **"Paused for bKash"**. Body "Protection is off while bKash is open. It comes back on when you leave." Power row switch stays **on** (the user still wants protection); turning it off is a real Off. |
| Notification (existing VPN notification, updated) | "Protection paused · bKash is open". Action **Resume now**, which ignores this banking session until the app leaves the foreground. |
| Quick Settings tile | `STATE_ACTIVE`, subtitle "Paused (banking)". Tap = Off (as for ON). |
| Activity "Protection is off…" line, Firewall screen | Treated like off: "Paused for banking". |

"Protected" is never shown in `PAUSED`, because every surface switches on the real state.

## 4. State model

### Persisted (DataStore, `SettingsRepository`)
| Key | Type | Default |
|---|---|---|
| `banking_enabled` | Boolean | false |
| `banking_packages` | Set<String> | ∅ |
| `banking_grace_seconds` | Int | 8 |
| `protection_wanted` | (existing) | unchanged by Banking Mode |

Pause state is **not** persisted. It is recomputed from the foreground app whenever the service starts (§5.4).

### Runtime (`Protection.status`)
- New `ProtectionState.PAUSED`.
- New `ProtectionStatus.pausedFor: String?`, the package to name in the UI. Null outside `PAUSED`.

### Banking state machine (inside the service session)
`BankingPolicy` is a pure class: no Android, an injected clock, unit-tested. It turns inputs into a decision:
`Tunnel` (build or keep the tunnel) or `Pause(pkg)` (tear down or keep it down).

Inputs: `enabled`, `packages`, `usageAccess`, `screenOn`, `foreground: String?`, `lockdown`, `now`,
`graceMs`, `resumeNowFor: String?`.

```
                         selected app in front
          ┌──────────┐   (and enabled, access, screen on, !lockdown)   ┌───────────────┐
          │  TUNNEL  │ ───────────────────────────────────────────────▶ │ PAUSED(pkg)   │
          │ (ON/...) │ ◀───────────────────────────┐                    └───────────────┘
          └──────────┘                             │        │ other selected app in front:
                ▲                                  │        │ PAUSED(pkg2), no tunnel rebuild
                │ grace elapsed, or                │        │
                │ max pause reached, or            │        │ no selected app in front / screen off /
                │ access lost / disabled / lockdown│        │ app removed
                │                                  │        ▼
                │                           ┌──────────────────────┐
                └───────────────────────────│ GRACE(pkg, deadline) │ (tunnel still down, state PAUSED)
                                            └──────────────────────┘
                                              │ selected app in front again → PAUSED(that app)
```

Rules:
1. **Enter pause** only when every condition holds: enabled, the package is selected, Usage Access is granted, the screen is on, protection is wanted (the session exists), lockdown is not on, and the package is not the current `resumeNowFor`.
2. **Switching between selected apps** keeps the pause. Only `pausedFor` changes. The tunnel is not rebuilt.
3. **Leaving** (the foreground app is not selected, or the screen turns off) → `GRACE`. If a selected app comes back inside the grace period, the pause continues. If not, the tunnel is rebuilt.
4. **Immediate resume, no grace**: Banking Mode turned off, the app removed from the list while it is the reason for the pause, Usage Access revoked, lockdown detected.
5. **Max pause:** 30 minutes. Then the tunnel is rebuilt and a notification says "Protection is back on. Still in bKash? Open it again to pause." This protects against stale detection: a missed `PAUSED` event must not leave the phone unprotected for hours. The same package can pause again only after a fresh `ACTIVITY_RESUMED` event.
6. **Resume now** (notification action) sets `resumeNowFor = pkg`. It is cleared when that package leaves the foreground.
7. **Flap guard:** at most 6 tunnel teardown/rebuild transitions in any 60 s. Past that, the policy keeps the current state until the foreground has been stable for 5 s. This prevents a VPN restart loop when two apps alternate quickly or events arrive out of order.

### Manual control
- **User turns protection off** (Home, tile, notification, while ON or PAUSED): the normal `stop()` runs → `protectionWanted = false`, the session ends, monitoring ends. Banking Mode never starts protection.
- **Banking Mode never calls `start()`**. It acts only inside a session the user wanted. That makes user intent safe by construction.
- **User turns protection on while a banking app is in front:** not possible, because AdZero is the foreground app at that moment.

## 5. Architecture

### 5.1 New code
| File | Module | Purpose |
|---|---|---|
| `vpn/.../banking/BankingPolicy.kt` | vpn | Pure state machine (§4). Fake clock in tests. |
| `vpn/.../banking/ForegroundApp.kt` | vpn | Wraps `UsageStatsManager.queryEvents`. `foreground(now): String?`, plus a pure `latestForeground(events)` for unit tests. |
| `vpn/.../banking/BankingMonitor.kt` | vpn | Inside the session: a flow combining settings, `screenOn()`, lockdown, and a 1 s poll **only while needed**. Emits `BankingPolicy` decisions. |
| `core/data/.../BankingSettings` (in `SettingsRepository`) | core/data | The three keys and their setters. |
| `feature/settings/.../BankingScreen.kt` (+ picker sheet) | feature/settings | The screen in §3. |
| `app/.../BankingViewModel.kt`, route `banking` in `MainActivity` | app | Wiring: settings, `InstalledApps`, Usage Access check (reuse `NetworkUsage.hasAccess()`), status. |

### 5.2 Changed code
| File | Change |
|---|---|
| `vpn/Protection.kt` | `ProtectionState.PAUSED`, `ProtectionStatus.pausedFor`. `stop()` treats `PAUSED` as running. `RUNNING` includes `PAUSED`. |
| `vpn/AdZeroVpnService.kt` | `runWithRecovery()` gains an outer loop: collect `BankingMonitor` decisions. `Tunnel` → run the existing tunnel and recovery code (unchanged). `Pause(pkg)` → cancel the tunnel job (the tun fd closes), `protection.set(PAUSED)`, update the notification, keep the foreground service. The tunnel only starts once the first decision has arrived (§5.4). Notification "Resume now" action. |
| `app/ProtectionTiles.kt` | `PAUSED` look; tap → stop. |
| `feature/home/HomeScreen.kt` | `PAUSED` strings and mark. |
| `feature/firewall/FirewallScreen.kt`, `app/NetworkViewModel.kt`, `feature/privacy` off line | Treat `PAUSED` like not running, with "paused for banking" wording. |
| `app/MainActivity.kt` + Advanced hub | Banking row and route. |

Not touched: the DNS engine, filter compilation, firewall policy compilation, Room schema, the backup format, the
Onboarding flow, `addDisallowedApplication` (unless Q1 says otherwise).

### 5.3 Why inside the existing session
- One `VpnService`, one source of truth (`Protection.status`), and `protectionWanted` is untouched.
- The foreground service stays up while paused, so detection keeps running and Android does not kill the process for being in the background.
- The existing recovery loop and its `MAX_FAILURES` cap still cover rebuild failures after a pause, so there is no new retry loop.

### 5.4 Lifecycle
| Event | Behaviour |
|---|---|
| Service starts (user, tile, always-on, `restore()` after process death or reboot) | `enterForeground()` as today, then the monitor computes its first decision **before** `establish()`. If a selected app is in front, go straight to `PAUSED`. The tunnel is never briefly built. |
| Process killed while paused | `protectionWanted` is still true → watchdog (≤ 15 min) or the next app open calls `restore()` → the service starts → the first decision says paused or tunnel. No wrong "Protected". The status is `OFF` until the service runs again, which is true. |
| Reboot | `RestoreReceiver` → `restore()` → as above. |
| `onRevoke()` (another VPN, consent withdrawn) while ON or PAUSED | `OFF_REVOKED`, `protectionWanted = false` (existing). The monitor stops. |
| Rebuild fails after a pause | The existing `runWithRecovery()` retries with backoff, then `OFF_FAILED` and `protectionWanted = false`. No new loop. |
| Usage Access revoked while paused | The next poll sees `hasAccess() == false` → immediate resume, and the Banking screen shows "Usage access needed". |
| Screen off while paused | Grace starts. When it ends the tunnel is back, so a locked phone is always protected. |
| Banking Mode turned off / app removed while paused | Immediate resume. |
| Lockdown on | Never pause. Banking screen: "Turn off 'Block connections without VPN' in Android's VPN settings to use Banking Mode." |

### 5.5 Battery and background limits
- Polling runs only while the screen is on, the feature is on, the list is non-empty, access is granted and a session runs. Each poll is one `queryEvents` over a 10 s window, which is cheap (it reads a local system service).
- No alarms, no extra jobs and no wake locks. Everything runs in the VPN foreground service that already exists, which is exempt from background limits (`FOREGROUND_SERVICE_SYSTEM_EXEMPTED`).
- Doze: the screen is off, so there is no polling and the tunnel is up.

## 6. Error handling summary
| Situation | Result | What the user sees |
|---|---|---|
| No Usage Access | Never pauses | "Usage access needed" row with a link to Settings → Usage access |
| Lockdown on | Never pauses | Warning on the Banking screen and in the notification text the first time a selected app opens |
| Rebuild after a pause fails | Existing recovery, then `OFF_FAILED` | Existing "Protection stopped" state |
| VPN revoked | `OFF_REVOKED` | Existing |
| Stale or missing events | 30 min cap, then rebuild | Notification "Protection is back on…" |
| Rapid switching | Flap guard | Nothing visible; at worst a 5 s delay |
| Selected app uninstalled | Ignored. The package stays in the list as "Not installed" with ✕ to remove it. | Row says "Not installed" |

## 7. Testing plan

### JVM unit tests (vpn module, `BankingPolicyTest`, `ForegroundAppTest`), fake clock
1. Selected app enters the foreground → `Pause(pkg)`.
2. Selected app leaves → still paused until grace ends → `Tunnel`.
3. Switching A → B (both selected) → `Pause(B)`, no `Tunnel` in between.
4. A → unselected → back to A inside grace → stays paused, no rebuild.
5. Grace boundaries: grace − 1 ms still paused, grace + 0 → tunnel.
6. Banking Mode disabled → never pauses. Disabled while paused → immediate tunnel.
7. Usage Access missing → never pauses. Revoked while paused → immediate tunnel.
8. Lockdown → never pauses.
9. Screen off while paused → grace → tunnel.
10. Max pause 30 min → tunnel. Same package with no new resume event → stays tunnel.
11. "Resume now" → tunnel. The same package stays ignored until it leaves.
12. Flap guard: 7 transitions in 60 s → held.
13. `latestForeground`: out-of-order events, a RESUMED with no PAUSED, a PAUSED for a different package, an empty window (keeps the last answer), a stale RESUMED older than the window.
14. Service-start decision: a selected app in front at start → first decision is `Pause` (no tunnel).

### Compose UI tests (feature/settings, `BankingScreenTest`)
Toggle, add from the picker, remove, missing Usage Access row, status line for paused / waiting / lockdown, grace picker.

### Existing suites to run (targeted)
`:feature:home` (PAUSED copy), the tile look (unit), `:feature:settings`, `:feature:firewall` (not-running copy), app `ProtectionTest`.

### Emulator validation (needs approval first, see Q4)
Granting Usage Access to AdZero on the emulator (`appops set app.adzero GET_USAGE_STATS allow`) changes app state
on the emulator. Then: install a tiny test app (the existing probe APK) and select it. Open it, check `dumpsys
connectivity` shows no AdZero VPN and the status is `PAUSED`. Go home, wait for grace, check the tunnel is back.
Process death: `am kill app.adzero` while paused, then `restore()` through the app opening, then check it goes
straight to `PAUSED`. Nothing on the S20 is changed by tests.

### Physical device (S20) instructions, run by the user
1. Advanced → Banking mode → grant Usage access → add bKash (or any app) → turn on.
2. Open bKash: the notification reads "Protection paused · bKash is open", Home reads "Paused for bKash", and the tile reads "Paused (banking)".
3. Switch to Nagad (if selected): still paused, with no notification flicker.
4. Go home: within about 8 s the notification shows protection on again.
5. With bKash open, tap **Resume now**: protection comes back. Leave bKash and reopen it: it pauses again.
6. Turn protection off from Home with bKash selected, then open bKash: nothing changes and protection stays off.
7. If Android's "Block connections without VPN" is on: the Banking screen shows the warning, and opening bKash does not pause.

## 8. Known limitations
- **Detection delay.** The pause happens within about 1–2 s of the app opening (poll interval plus event delay). An app that checks for a VPN in its very first frame may still complain. Reopening it once works, because the VPN is down by then. The tips say this.
- **Interface-level checks.** Some apps scan `NetworkInterface` for `tun0`. After teardown the interface is gone, so this is covered, but only after the delay above.
- **Lockdown is incompatible.** By Android's own design, apps have no internet while the VPN is down under lockdown.
- **Everything is unfiltered while paused**, for every app, not only the banking app. Ads, trackers, malware lists and the firewall are all off. This is inherent to "pause the VPN" (see Q1).
- **Usage Access is broad.** It lets AdZero see app usage history. AdZero reads only the last few seconds of events, keeps nothing and sends nothing. The OS still shows the grant as general usage access.
- **OEM variance.** Some OEM builds batch usage events. The 30 min cap and the grace period limit the damage, but a pause or resume can occasionally come a few seconds late.
- **Play distribution.** Usage Access is allowed on Play with a declared purpose. AdZero already declares it for data usage.

## 9. Decisions (approved 2026-12-24)
- **Q1 — Exclude instead of pause:** not in scope now. Pause ships as specified; a per-app "Bypass always" (`addDisallowedApplication`) can follow later.
- **Q2 — Accent colour:** Mangrove on OLED black is final. The violet `#7658F6` in the brief is superseded.
- **Q3 — Backups:** Banking Mode settings are not backed up. The backup format is unchanged.
- **Q4 — Emulator validation:** approved, emulator only.
- **Q5 — Longest pause:** 30 minutes.

## 10. Changes made during implementation
- **Lockdown before the first tunnel.** Android reports lockdown only while a tunnel is up, so the last answer is kept in DataStore (`lockdown_seen`) and corrected as soon as a tunnel runs. Without it, a restart with a banking app open could pause under lockdown and cut that app off.
- **"Leaving" needs another app in front.** For *Resume now* and the 30 minute limit, a moment with no app in front (between two screens of the same app, or the screen turning off) does not count as leaving.
- **Home shows the resting mark while paused**, not the moving "starting" one, because a pause can last half an hour.
- **The service notification says "Protection is starting" until a tunnel is up.** It used to say "Protection is on" from the first moment, which was wrong when the first decision is to pause.
- **Counts continue** across a pause instead of restarting.
- **Not built:** the lockdown warning in the notification (§6). The Banking screen shows it.
