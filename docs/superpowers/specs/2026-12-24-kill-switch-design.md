# Network Kill Switch: design spec

Date: 2026-12-24 · Status: **draft, awaiting approval** · Branch: `spec/kill-switch`

**In one paragraph.** Without root, only Android can block traffic while AdZero is not running, and only the user can turn that on (*Always-on VPN* + *Block connections without VPN*, "lockdown" below). What AdZero can do itself is stop the leaks that happen **while its process is alive**: a crashed tunnel, a retry wait, a rebuild, a start. It does that by putting up a *blocking tunnel*, a VPN interface that carries everything and forwards nothing, until the real tunnel is back. The feature is therefore one switch for what AdZero controls, plus an honest status row for what Android controls. It must never claim that the first covers the second.

Evidence labels: **[code]** AdZero's source on `main` (`d9cc076`). **[docs]** Android's documentation. **[AOSP]** Android source, `master`/`main` branch, not checked per release. **[tested]** seen in an AdZero validation run. **[inferred]** reasoned, not confirmed; each one has a check in §14.

---

## 1. Problem

If protection stops unexpectedly today and lockdown is off, every app silently falls back to the normal network: lookups are unfiltered and unencrypted, and apps the firewall blocks get their connection back. The user sees it only if they look.

### Where traffic escapes today (lockdown off)

| # | Situation | What the code does | Traffic outside AdZero |
|---|---|---|---|
| G1 | Firewall switched on or off, or lockdown changed | `ModeChanged`: the old descriptor is closed when `tun.use {}` ends, then a new tunnel is built **[code]** | Short gap on every switch |
| G2 | Tunnel breaks | `runWithRecovery()` waits 1, 2, 4, 8, 16 s between tries, with no interface **[code]** | Up to about 31 s, plus the tries |
| G3 | Sixth failure in a row | `OFF_FAILED`; `stop()` then sets `protectionWanted = false` and cancels the watchdog **[code]** | **Indefinitely, and nothing tries again** |
| G4 | Process crashes or is killed | Android removes the interface and restores the network **[docs]**. `WatchdogJob` calls `restore()` at most every 15 min; `START_STICKY` did not restart a killed VPN service on Android 15 **[code comment, tested]** | Until restart: usually up to 15 min, longer in Doze |
| G5 | Reboot | `RestoreReceiver` on `BOOT_COMPLETED`, which arrives after the first unlock **[code]** | From boot until shortly after the unlock |
| G6 | App update | Process replaced, then `MY_PACKAGE_REPLACED` → `restore()` **[code]** | Seconds |
| G7 | Force stop, or an OEM battery manager doing the same | Jobs and receivers are cancelled | Until AdZero is opened |
| G8 | Another VPN takes over, or consent is withdrawn | `onRevoke()` → `OFF_REVOKED` **[code]** | AdZero has no say any more |
| G9 | Start (by the user or by `restore()`) | Lists are compiled **before** the tunnel is established **[code]** | A few seconds with large lists |
| G10 | Banking Mode ends its pause | Same as G9, after the grace period | Same as G9 |

Not a gap: when the DNS provider stops answering, lookups fail. AdZero never falls back to plaintext **[code]**.

## 2. Scope

**In scope**
- One setting, *Kill switch*, off by default.
- A blocking tunnel for G1, G2, G3, G9 and G10.
- No permanent give-up while the switch is on (fixes G3).
- A clear status when the internet is blocked, with a way out.
- Setup and status for Android's lockdown, which covers G4–G7.

**Not in scope**
- Blocking anything while AdZero's process is not running. Android does not allow an app to do that.
- Turning lockdown on for the user. No public API lets a normal app do it.
- Root, Shizuku, device-owner mode, AccessibilityService, or a second VPN service.
- Changes to DNS filtering, firewall rules, the Room schema or the backup format.
- Closing leaks inside Android itself (§12).

## 3. What Android allows

| Question | Answer |
|---|---|
| Can an app block all traffic without root? | Only through its own VPN interface, and only while that interface exists. |
| What happens when the app dies? | "The network is restored automatically when the file descriptor is closed. It also covers the cases when a VPN application is crashed or killed by the system." **[docs]** So an app-managed kill switch **fails open** on process death. |
| What does lockdown do? | "The system blocks any network traffic that doesn't use the VPN." **[docs]** The block is held by the system, not by the interface: it stays when the interface disappears, and is set up again from stored settings at boot **[AOSP `Vpn.java`]**. AdZero force-stopped under lockdown: nothing connected, not even DNS, on the Android 15 emulator and the S20 on Android 13 **[tested, M2]**. |
| Who can turn it on? | The user, in Android's VPN settings, or a device/profile owner app **[docs]**. AdZero can open that screen. Samsung also asks for the screen PIN **[tested]**. |
| Can AdZero read it? | `isAlwaysOn()` and `isLockdownEnabled()` answer only for the app that owns the *current* VPN network **[AOSP `VpnManagerService.java`]**. With no tunnel both are false, which means "unknown", not "off". There is no change callback. |
| Does Android restart a crashed always-on VPN? | The documentation says the system restarts the service "when necessary, e.g. after reboot". In the source, always-on starts at user unlock, on package replacement and when it is set; no restart after a crash was found **[AOSP]**. AdZero must keep its own watchdog. |
| Can one tunnel replace another without a gap? | Yes. "The old interface will be deactivated when the new one is created successfully. … If the new interface cannot be created, the existing interface and its file descriptor remain untouched." **[docs]** The source comment says the same: the new agent comes up "to prevent the data leakage before tearing down the old". **AdZero does not use this today: it closes first.** |
| Do open connections survive when a VPN comes up? | Android destroys live TCP sockets of the covered apps when a non-bypassable VPN's app ranges are added or removed **[AOSP `ConnectivityService.java`]**. It is not called when the same VPN network only changes its routes. UDP is not covered. §6.2 deals with this. |
| When does `establish()` return null? | When consent is gone or another app owns the VPN **[docs, AOSP]**. |

### Android 13 and newer
- **13 (S20):** lockdown works as described **[tested]**. Without the notification permission the user cannot see AdZero's notification, so Home and the tile must carry the message too.
- **14+:** the service needs a foreground service type. AdZero already uses `systemExempted` **[code]**.
- **16+:** Mullvad documents a way for any app to send traffic around a VPN *even under lockdown*. GrapheneOS fixed it; Mullvad's page gives no fix for stock Android.

### OEM behaviour
- Battery managers can stop VPN apps in the background. Proton documents exemption steps for Samsung and others. Such a stop is G4 or G7: only lockdown covers it.
- VPN settings are in different places. `ACTION_VPN_SETTINGS` opens the right screen on the S20 and the emulator **[tested]**. If no activity handles it, open the main Settings.
- Some phones and builds report lost internet after a reboot under lockdown (for example a LineageOS report). The screen must therefore say how to turn it off.

## 4. Approaches

| | A. Android lockdown | B. Blocking tunnel in AdZero | C1. Faster watchdog only | C2. Second VPN or helper service | C3. Device owner / root / Shizuku |
|---|---|---|---|---|---|
| Tunnel failure, retry, rebuild | Blocks | **Blocks** | Leaks | Leaks between the two | Blocks |
| Process killed, force stop, reboot | **Blocks** | Leaks | Leaks for less time | Leaks | Blocks |
| Another VPN takes over | Blocks other VPNs while always-on is set | Leaks | Leaks | Leaks | Depends |
| Works without a manual step | No | **Yes** | Yes | Yes | No |
| Works with Banking Mode | No, a pause would cut the bank off | **Yes** | Yes | — | — |
| Verdict | **Offer, explain, show status** | **Build** | Keep the current one | Rejected: Android runs one VPN at a time | Rejected: not for normal users |

IVPN removed its own Android kill switch in 2021 for two reasons: it was a second VPN service that could start only after the first stopped, and the system can kill it. The first does not apply to B, because the same service hands over from tunnel to tunnel. **The second applies fully**, and is why A stays part of the feature.

**Recommendation: B + A.** Is a reliable kill switch possible without root? With lockdown on, yes, within the limits in §12. Without lockdown, only against failures AdZero survives.

## 5. User experience

### 5.1 Where it lives
Advanced → *Network* group → **Kill switch**. Detail: "Off", "On", or "Blocking the internet now". It opens one small screen. The "Keep the firewall on" section in the firewall defaults, which explains the same Android settings, is replaced by a link to it, so the number of places does not grow.

### 5.2 The screen
```
←  Kill switch                                     💡
   No internet if protection stops by mistake.

   ┌───────────────────────────────────────────────┐
   │ Kill switch                          [switch] │
   │ On · ready                                    │
   └───────────────────────────────────────────────┘

   If Android closes AdZero
   ┌───────────────────────────────────────────────┐
   │ 🔒 Block connections without VPN      Off    › │
   │    An Android setting. Covers restarts too.   │
   └───────────────────────────────────────────────┘
```
- **Switch line:** Off · "Ready, but protection is off" · "On · ready" · "Blocking the internet now".
- **Android row value:** On / Off, or "Unknown" while no tunnel runs. Tapping opens Android's VPN settings. On a 32-bit-only phone the row says "Not for this phone", because lockdown would cut every app off there.
- **With Banking Mode on**, the row's detail becomes "Stops Banking mode from working." The user has to choose; AdZero does not recommend lockdown to them.
- **Tips:** the switch works only while AdZero is running · if Android closes AdZero, only the Android setting blocks · turning protection off yourself always gives the internet back, unless the Android setting is on · some system traffic, such as Android's own connection checks, is never blocked.

Words that must not appear: "guaranteed", "never leaks", "100%", "fully protected".

### 5.3 While blocking
| Surface | Shows |
|---|---|
| Home | Resting mark. Title **"Internet blocked"**. Body "Protection stopped unexpectedly. AdZero is trying again." Banner button **Try now**. The power switch stays on; turning it off gives the internet back. |
| Notification | At once, on the existing channel: "Internet blocked · trying to reconnect", actions **Try now** and **Turn off**. After 10 s, one alert on a new channel "Kill switch" (default importance): "Internet blocked. AdZero could not reconnect." It is removed when protection is back. |
| Tile | `STATE_ACTIVE`, subtitle "Internet blocked". Tap = turn off, as for ON; needs an unlock from the lock screen, as today. |
| Activity, firewall, connections, health, diagnostics | "Internet blocked by the kill switch", not "off". |

A failure that is fixed within 10 s never makes a sound. "Protected" is shown only in `ON`.

### 5.4 Turning things off
- **Protection off** always releases the block. The user is in charge.
- **Under lockdown**, Android keeps blocking after that. Home then adds: "Android is still blocking the internet. Turn AdZero on, or change it in VPN settings." It relies on the last known value (`lockdown_seen`), so it says "may still be" when that is all AdZero knows.
- **Kill switch turned off while blocking** goes back to today's behaviour: the block is released and recovery continues, with a new count of six tries.

## 6. Architecture

One `VpnService`, one session, one source of truth (`Protection.status`), as today.

### 6.1 Make-before-break
Today `runTunnel()` owns its descriptor and closes it on the way out. Ownership moves to a small `TunnelSlot` held by the session:

```
TunnelSlot
  replace(build): ParcelFileDescriptor?   // establish the new one; on success close the old one
  release()                               // close; the network is normal again
```

- `replace` establishes first and closes second. If `establish()` throws or returns null, the old descriptor is untouched.
- The engine using the old descriptor is always stopped **before** `replace` closes it. The native engine works on `tun.fd`, so a descriptor closed under it could be reused by another file. This order is a hard rule.
- After the old engine stops and until the new tunnel is up, the old interface still takes the packets it is routed. Nobody reads them, so they are dropped.
- Handover is used for every rebuild, with or without the kill switch: it is simply the correct order and closes G1.

### 6.2 The blocking tunnel
`establishBlocking()`: the normal client addresses and virtual DNS servers, routes `0.0.0.0/0` and `::/0`, and **nothing reads the descriptor**. The kernel queue fills and the rest is dropped, so it costs no CPU.

- **Full routes, also in DNS-only mode.** Otherwise only lookups would stop, and apps that already know an address would go on. A kill switch that lets part of the traffic through is not one.
- **DNS servers are set** even though nothing answers. Mullvad found that a VPN without a DNS server lets some lookups out.
- **AdZero itself is not excluded** (changed in stage 2). Excluding it would make the app list differ from the normal tunnel's, so Android would connect a new VPN network, and stage 1 measured about 30 ms without any VPN in that case on Android 15. With equal lists the interface is swapped with no gap. AdZero's DNS sockets are protected and work anyway; list downloads wait until the block ends.
- The app keeps connections it opened before the failure, but they carry nothing: **[tested]** on the emulator for an open UDP flow and an open TCP download. The blocking tunnel has its own address, so connections that went through the firewall are reset.
- `allowBypass()` is never called.
- Apps see timeouts, not refusals. Answering with "unreachable" would need a packet loop. Not worth it.
- It works on 32-bit phones, because it does not use the native engine.

### 6.3 Status
- New `ProtectionState.BLOCKED`: the blocking tunnel is up because the real one failed. The compiler then finds every `when` that has to handle it. `if` checks (`!= ON`) are listed in §9.
- `RECOVERING` keeps its meaning, "not filtered, not blocked", and so appears only with the switch off or when the blocking tunnel could not be built.
- During a planned rebuild or a start, the state stays `STARTING`. Its text changes to "The internet is blocked until it is ready" when the blocking tunnel is up (`ProtectionStatus.blocking: Boolean`).
- `RUNNING` includes `BLOCKED`, so `stop()` works. `restore()` already ignores every state but `OFF`.

### 6.4 Setting
DataStore `kill_switch_enabled`, default false. Not in backups, like Banking Mode: a restored phone must not lose its internet because of a setting the user does not remember. No other stored state.

## 7. State machine

```
                    start (user, tile, boot, watchdog)
                                 │
                    Banking decision first (unchanged)
                 bank in front   │   otherwise
             ┌───────────────────┴──────────────┐
             ▼                                  ▼
         PAUSED ───── grace over ────────▶ STARTING ── tunnel up ──▶ ON
       (no tunnel)                      switch on: blocking        │   │
             ▲                          tunnel first               │   │ firewall/lockdown changed:
             │                                  ▲                  │   └─ STARTING, handover
             │ bank in front                    │                  │
             │                                  │ try succeeds     │ tunnel fails
             │                                  │ (handover)       ▼
             └──────────────────────────── BLOCKED ◀──── switch on, blocking tunnel up
                                            │  ▲ retries: no limit
                                            └──┘
                                          RECOVERING ◀── switch off, or blocking tunnel failed
                                            └─ 6 failures ─▶ OFF_FAILED (as today)

  Any state: user turns off ─▶ STOPPING ─▶ OFF          (block released)
             onRevoke / establish() null ─▶ OFF_REVOKED (AdZero owns no VPN; it cannot block)
```

Retry rules in `BLOCKED`:
1. Waits of 1, 2, 4, 8, 16, 30, then 60 s, repeated. No limit, and `protectionWanted` stays true.
2. At once on **Try now**, on a new network, and when the screen turns on. At most one such early try per 5 s.
3. A tunnel that stayed up for 60 s resets the waits (the existing `STABLE_MS` rule).
4. No alarms and no wake locks. In deep sleep a retry waits until the phone wakes. The block holds meanwhile.

The wait and alert timing goes in a pure `RetryPolicy` with an injected clock, like `BankingPolicy`.

## 8. Scenarios

Traffic of normal apps in the main user profile. "Filtered" means the normal AdZero tunnel. "Blocked" allows for the exceptions in §12.

| Scenario | Today, lockdown off | Kill switch on, lockdown off | Lockdown on (switch on or off) |
|---|---|---|---|
| Protection on | Filtered | Filtered | Filtered |
| Tunnel breaks | **Open**, up to ~31 s | Blocked (a very short moment: note 1) | Blocked |
| Repeated failures | **Open for good** | Blocked, keeps trying | Blocked. Switch off: gives up. On: keeps trying |
| Firewall switched | Open briefly | Handover, no gap | Handover, no gap |
| Starting, lists loading | Open | Blocked | Blocked |
| Process killed or crashed | **Open** until restart | **Open** until restart | Blocked |
| Force stop | **Open** | **Open** | Blocked until AdZero is opened |
| Reboot, before the unlock | **Open** | **Open** | Blocked **[inferred, V6]** |
| Reboot, after the unlock | Open until restored | Open until restored, then blocked while starting | Blocked, then filtered |
| App update | Open for seconds | Open for seconds | Blocked, then filtered |
| User turns protection off | Open, as asked | Open, as asked | Blocked by Android; Home says so |
| Another VPN takes over | The other VPN | The other VPN | Android refuses the takeover |
| Consent withdrawn | Open | Open | Blocked |
| Banking app in front | Open (paused) | Open (paused) | No pause; filtered |
| Leaving the banking app, after the grace period | Open while starting | Blocked while starting | — |
| Banking app opened while `BLOCKED` | — | Open (paused): Q2 | Blocked |
| Network switch, captive portal | Filtered | Filtered | Filtered; portal login may fail |
| DNS provider down | Lookups fail, never plaintext | Same | Same |

Note 1: if the engine fails, the old interface is still up and handover has no gap. If Android itself removed the interface, the gap lasts from then until `establish()` returns.

## 9. Files likely to change

| File | Change |
|---|---|
| `vpn/TunnelSlot.kt` (new) | Descriptor ownership and handover |
| `vpn/RetryPolicy.kt` (new) | Pure waits, early tries, alert after 10 s |
| `vpn/AdZeroVpnService.kt` | Use the slot in `runTunnel`; `establishBlocking()`; `BLOCKED` in `runWithRecovery`; block first on start and after a pause; *Try now* action; alert |
| `vpn/Protection.kt` | `BLOCKED`, `blocking`, `RUNNING` |
| `vpn/ProtectionHealth.kt`, `NetworkDiagnostics.kt` | Wording for `BLOCKED` |
| `core/data/SettingsRepository.kt` | `killSwitchEnabled` |
| `feature/settings/KillSwitchScreen.kt` (new) | The screen |
| `feature/firewall/DefaultsScreen.kt` | "Keep the firewall on" becomes a link |
| `feature/home/HomeScreen.kt`, `app/ProtectionTiles.kt`, `app/Shell.kt`, `app/MainActivity.kt`, `app/NetworkViewModel.kt`, `feature/firewall/FirewallScreen.kt`, `feature/privacy/PrivacyScreen.kt` | State, route, wording |

Untouched: `:engine`, `:firewall` and its native code, Room, backups, `WatchdogJob`, `RestoreReceiver`, `BankingPolicy`. No new permission and no new dependency.

## 10. Edge cases

| Case | Behaviour |
|---|---|
| Blocking tunnel cannot be built (exception) | `RECOVERING`, honestly unblocked; build it again at each try. After six failures `OFF_FAILED`, as today |
| `establish()` returns null at any point | `OFF_REVOKED`. No claim of blocking |
| Turned off while a try is running | The session is cancelled and joined, then the slot is released, then `OFF` |
| Process dies while `BLOCKED` | The block is gone (fail-open). `protectionWanted` is true, so the watchdog restores |
| A bug crashes the process again and again | Fail-open between crashes. Only lockdown covers it |
| Switch turned on while `ON` | Nothing is rebuilt |
| Switch turned on while `RECOVERING` | The blocking tunnel goes up at the next step, without waiting for the delay to end |
| Lockdown on, first tunnel | Handover also covers the existing DNS-only → full rebuild |
| List downloads while `BLOCKED` | Fail and are tried again later: AdZero is behind the blocking tunnel too |
| Notification permission denied | Home and the tile carry the message |
| Calls and SMS | Not carried by a VPN interface. Internet calling apps are blocked: the tips say so |
| Work profile, second user | A VPN covers its own profile. Not covered, and the help text says so |

## 11. Cost, security and privacy
- **Battery:** idle cost is zero; there is no polling. While blocked: one try a minute at most when awake, and no packet loop. Apps retrying in vain can use some power of their own.
- **Speed:** no change on the packet path. A start puts up one extra interface.
- **Memory:** nothing notable: one descriptor and a small policy object. The 0.8.0 budget (about 65 MB) must not grow.
- **Security:** the switch closes G1, G2, G3, G9 and G10. The new risk is a user without internet who does not know why. The answer is the notification, Home, the tile, and a switch that always releases the block.
- **Privacy:** nothing new is recorded or sent. No new permission.

## 12. Known limitations
These belong in the tips or the release notes.
1. **Without lockdown, the switch cannot block when AdZero is not running:** killed, force-stopped, crashed, updated, or before it starts after a reboot.
2. **Lockdown and Banking Mode exclude each other.**
3. **Android itself lets some traffic out, even under lockdown** (as documented by Mullvad): its connection checks when joining Wi-Fi; lookups by apps that call `getaddrinfo` directly, while a tunnel is being rebuilt or its app is killed; Private DNS in the same moments; a NAT keep-alive API that apps can misuse; and the Android 16 leak. The first and the last have no fix an app can apply. Handover should make the rebuild case rarer; Mullvad does not think it can be fully prevented.
4. Local broadcast and multicast traffic, tethered devices, and other profiles are outside AdZero's VPN.
5. In DNS-only mode, apps that use their own encrypted DNS skip the lists. That is unchanged; the kill switch is not about filtering.
6. The lockdown value is "Unknown" while no tunnel runs.

## 13. Tests

**JVM**
- `RetryPolicyTest`: the waits; early tries limited to one per 5 s; no limit with the switch on, six with it off; the alert once after 10 s and never for a shorter failure; reset after a stable tunnel.
- `ProtectionHealth` and `NetChecks` wording for `BLOCKED`; the settings round trip.
- `BankingPolicyTest` unchanged and passing.

**UI:** `KillSwitchScreenTest` (every switch line; lockdown On, Off, Unknown; Banking Mode wording; 32-bit). Home and tile in `BLOCKED`.

**Emulator, real VPN (`KillSwitchTest`, with the probe apps).** Needs a debug-only way to make a tunnel fail (Q4).
1. Switch on, forced failure: `BLOCKED`; probes A and B get no TCP, UDP or DNS, over IPv4 and IPv6; AdZero itself can connect.
2. The failure ends: `ON`, probes online, ads filtered.
3. More than six failures: still `BLOCKED`, `protectionWanted` still true.
4. Switch off, forced failure: today's behaviour, unchanged.
5. Turned off while `BLOCKED`: probes online, no VPN network left.
6. Handover: a probe sends UDP continuously to a host server while the firewall is switched ten times. The server sees **no packet from outside AdZero**. Run on `main` first, to prove that the test can see the gap.
7. An open TCP connection and a UDP flow from before the failure: both stop.
8. Banking pause and resume with the switch on.
9. Both modes (DNS-only, firewall). No descriptor left open after 20 forced failures.

Existing suites: `BankingTest`, `ProtectionTest`, `ProfilesTest`, `FirewallTest`, and the settings, firewall and privacy UI tests.

## 14. Physical device (S20, Android 13)
The owner turns Android's VPN settings on and off. No data is cleared, nothing is uninstalled.

| # | Check | How |
|---|---|---|
| V1 | Everyday use with the switch on: Wi-Fi to mobile, sleep overnight, firewall on and off | Owner, one day |
| V2 | bKash with the switch on: pause, use, leave | Owner |
| V3 | Process killed, lockdown off: internet comes back open, then AdZero returns; measure how long | `adb`; force stop is not used without the owner's OK |
| V4 | UDP/QUIC flow open before a failure stops when blocked | Probe and host server, debug build on the **emulator** first |
| V5 | Lockdown on: killed, reopened, rebuilt | `testing/lockdown-s20.sh`, phases `fw-on`, `killed`, `restarted` |
| V6 | Lockdown on, reboot: no traffic before the unlock | Owner reboots; the host server or router log is watched |
| V7 | Does Android restart AdZero by itself after a kill with always-on set? | Seen during V5 |
| V8 | Turning protection off under lockdown: Home says why there is no internet | Owner |

**Results, 2026-12-24.** V1 and V8 are open: they need the owner.
- **V3, V7:** always-on set, lockdown off, process crashed with `am crash`: the tunnel was gone 0.5 s later, lookups went unfiltered, and Android had not restarted AdZero 68 s later. The watchdog job brought protection back when it was run by hand; by itself it was due 11 to 26 minutes later. After an app update the process was back in under 2 s.
- **V2:** bKash with the kill switch on paused, worked and resumed (owner).
- **V5:** lockdown and kill switch on. Crashed with `am crash`: Android restarted AdZero within 2 s, unlike without lockdown; a connection made meanwhile was refused by the blocking tunnel, then everything worked again. Force-stopped: not restarted in 40 s; the probe apps got `EACCES` for TCP and no lookup worked; reopening AdZero restored filtering.
- **V6:** lockdown on, restarted, not unlocked: TCP from the `adb` shell was refused (`EACCES`) for as long as the phone stayed locked, with Wi-Fi connected. After the unlock AdZero started by itself, and traffic stayed blocked until its tunnel was up about 20 s later.
- **Lookups under lockdown while AdZero is down:** the `adb` shell's `ping` still got real answers for names, before the unlock and after a force stop, while the probe apps' Java lookups failed. This fits limit 3 in §12 (`getaddrinfo`). Native lookups from an app were not measured.
- **V4:** covered on the emulator by `KillSwitchTest` (UDP and TCP opened before the failure).

The debug failure switch must not exist in the release build, so on the S20 forced failures are not tested. Stated here so the report does not claim it.

## 15. Implementation stages
Each ends with its tests and its own commit. Stop between stages if a check fails.
1. **Handover.** `TunnelSlot`, no visible change. Closes G1. Tests 6 and 9, and all existing VPN suites. This is the riskiest change, so it goes in alone.
2. **Blocking.** Setting, `RetryPolicy`, `BLOCKED`, block on start and after a pause. Tests 1–5, 7, 8.
3. **Interface.** Screen, Home, tile, notification, wording. UI tests.
4. **Device checks** V1–V8, then the changelog and the website text.

## 16. Risks
| Risk | Level | Answer |
|---|---|---|
| Handover breaks the native engine (descriptor closed or reused under it) | High impact | Hard order in §6.1; stage 1 alone; 20-failure loop |
| Android's handover behaves differently on Samsung or older versions | Medium | Test 6 on the emulator; V5 on the S20; if it fails, blocking still covers G2 and G3 |
| User is stuck without internet | Medium | Off by default; Home, notification and tile; protection off always releases |
| Users read "kill switch" as a guarantee | Medium | Copy rules in §5.2; Android row on the same screen |
| A lasting fault (such as a broken list) means blocked for good | Medium | That is the promise; *Turn off* is on the notification |

## 17. Questions for review
- **Q1 — Name.** "Kill switch" is the known term. Alternative: "Block internet if protection stops". Proposal: **Kill switch**, with the plain sentence under it.
- **Q2 — A banking app opened while the internet is blocked.** Proposal: **pause as usual**, because the user chose that app and it needs the internet. For that time every app is open. The alternative is to stay blocked, and then the bank fails.
- **Q3 — Default.** Proposal: **off**, also for new users.
- **Q4 — A debug-only failure trigger** (in `src/debug`, not in the release APK). Without it the blocking can be tested only by unit tests. Proposal: **yes**.
- **Q5 — DNS-only mode blocks everything, not only lookups.** Proposal: **yes**, for the reason in §6.2.
- **Q6 — Handover for everyone,** also with the switch off. Proposal: **yes**.

## Sources
- Android: [VPN guide](https://developer.android.com/develop/connectivity/vpn) · [VpnService](https://developer.android.com/reference/android/net/VpnService) · [VpnService.Builder](https://developer.android.com/reference/android/net/VpnService.Builder)
- AOSP: [Vpn.java](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/master/services/core/java/com/android/server/connectivity/Vpn.java) · [VpnManagerService.java](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/master/services/core/java/com/android/server/VpnManagerService.java) · [ConnectivityService.java](https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/heads/main/service/src/com/android/server/ConnectivityService.java)
- Leaks: [Mullvad known issues](https://github.com/mullvad/mullvadvpn-app/blob/main/docs/known-issues.md) · [Mullvad on DNS leaks](https://mullvad.net/en/blog/dns-traffic-can-leak-outside-the-vpn-tunnel-on-android) · [Mullvad on connection checks](https://mullvad.net/en/blog/android-leaks-connectivity-check-traffic) · [IVPN on removing its kill switch](https://ivpn.net/blog/kill-switch-changes-ivpn-android)
- OEM: [Proton on Android stopping VPN apps](https://protonvpn.com/support/android-killing-proton-vpn) · [LineageOS lockdown report](https://gitlab.com/LineageOS/issues/android/-/issues/5231)
- AdZero: `docs/m2/validation.md` (lockdown), `ARCHITECTURE.md`, `docs/superpowers/specs/2026-12-23-banking-mode-design.md`
