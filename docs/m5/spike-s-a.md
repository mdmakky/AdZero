# Spike S-A: alarm lateness for profile schedules

Status: done. Branch: `spike/m5-alarms`. Spike app: `testing/alarmspike` (throwaway, not part of AdZero). Runner: `testing/alarmspike/run.sh`. Raw logs: `testing/alarmspike/results/`.

## Questions (execution-plan.md, S-A row)

1. How late does `setWindow(RTC_WAKEUP, t, 10 min)` fire with the screen off, and in forced idle? How do `set()` and `setAndAllowWhileIdle()` compare?
2. Does a running foreground service change delivery?
3. Does a screen-on recompute fix the state within 2 s?
4. Which broadcasts must re-arm the alarm, and do they reach manifest receivers on API 34+?

Go criterion: median lateness ≤ 10 min with the screen off, **and** a screen-on recompute fixes the state within 2 s.

## Method

- **Spike app** (targetSdk 36, no exact-alarm permission) has four parts:
  - `Cmd` arms one alarm per call: `RTC_WAKEUP` with `setWindow(…, 10 min)`, `set()` or `setAndAllowWhileIdle()`.
  - `Fired` logs the lateness (`now − target`, wall clock).
  - `Fgs` is a plain `specialUse` foreground service. It approximates AdZero's `systemExempted` VPN service **[assumption: same alarm treatment]**. It registers `ACTION_SCREEN_ON` at runtime and, on screen-on, runs a stand-in recompute: a pure "active now" function plus one synchronous SharedPreferences commit.
  - `Sys` is a manifest receiver for `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_SET` and `TIMEZONE_CHANGED`.
- **One sample set** is 7 alarms armed together, with targets 60 s to 240 s ahead:
  - `setWindow`: w1, w2, w3
  - `set`: s1, s2
  - `setAndAllowWhileIdle`: i1, i2

  Alarms armed together can batch, so the samples are not independent.
- **Emulator** `emulator-5554`, Android 15 (API 35). Spike app standby bucket set to `active` (10). The AlarmManager config was read from `dumpsys alarm`:
  - `min_window=10m`
  - `min_futurity=5s`
  - `allow_while_idle_quota=72` per 1 h
  - `allow_while_idle_compat_quota=7` per 1 h
- **Emulator phases**, each with a watch of 14 min at most:
  - **screenoff:** `dumpsys battery unplug`, screen off, no forcing. The device reached light idle naturally (`Light state: IDLE, deep state: INACTIVE`).
  - **idle:** like screenoff, plus `dumpsys deviceidle force-idle` (deep IDLE) and no foreground service. After the watch: `unforce`, battery reset, wake.
  - **idle-fgs:** like idle, with the spike's foreground service running (importance 125).
  - **screenon:** foreground service running. 6 cycles of screen off for 20 s, then `KEYCODE_WAKEUP`. Cycles 4–6 ran in forced deep idle. The delay is measured from logcat `PowerManagerService: Waking up from Asleep` to the spike's "recompute done" log line, which is logged after the commit.
  - **rearm:** `cmd alarm set-time <now>`, then `cmd alarm set-timezone Europe/Berlin` and back to `Asia/Dhaka`, then `adb install -r`.
- **S20** (`RFCN2001MLV`, SM-G981W, Android 13 / API 33, One UI). Natural screen-off only. No settings changed: no deviceidle commands, no battery commands, no Private DNS change. The phone was USB-powered at 100 %, and `deviceidle` stayed `ACTIVE`.
  - **Runs:**
    - s20: invalid, see below.
    - s20b: 7 alarms.
    - s20c: 3 alarms, plus a `dumpsys alarm` snapshot (filtered to the spike's lines).
    - s20d: 3 alarms with the foreground service running.
  - **Launch and bucket:** the spike activity was launched once per run, which puts the bucket at 10 (active).
  - **Run s20 is invalid** and excluded: a shell word-splitting bug gave all alarms the same id, and the app was in bucket 50 (never used).

## Results

### Emulator, screen off (light idle reached naturally), no foreground service

| id | API | lateness (s) |
|---|---|---|
| i1 | setAndAllowWhileIdle | 0.9 |
| s1 | set | 30.9 |
| w1 | setWindow | 61.0 |
| w3 | setWindow | 110.1 |
| i2 | setAndAllowWhileIdle | 140.0 |
| s2 | set | 150.0 |
| w2 | setWindow | 200.1 |

- All APIs: **median 110 s, max 200 s.**
- `setWindow` only: median 110 s, max 200 s (n = 3).
- Deliveries came in two batches, at +121 s and +350 s from arming. These look like light-idle maintenance windows.

### Emulator, forced deep idle

| API | no foreground service | foreground service running (importance 125) |
|---|---|---|
| setAndAllowWhileIdle | i1 90.0 s, i2 157.5 s (delivered **during** idle) | i1 90.0 s, i2 157.5 s |
| setWindow | not delivered during the 14 min watch; fired on `unforce`: 790, 700, 610 s | same: 791, 701, 611 s |
| set | not delivered during the watch; fired on `unforce`: 760, 650 s | same: 761, 651 s |

- In deep idle, `setWindow` and `set` wait for an idle exit or a maintenance window. Their lateness is not bounded by the 10 min window. The values above are censored by the 14 min watch.
- The spike's foreground service changed nothing. Both runs matched to within 1 s.
- `setAndAllowWhileIdle` fired 1.5–2.6 min late in deep idle. The current per-app quota is 72 per hour (`allow_while_idle_quota`). The "once per 9 minutes" rule in the Doze page is the older compat quota. One alarm per schedule boundary is far below the quota.

### S20, natural screen off (USB power; deviceidle ACTIVE throughout)

| run | alarms | fired while the screen was off | fired at the next screen-on |
|---|---|---|---|
| s20b | 7 (3 window, 2 set, 2 while-idle) | 1: w1 at 42.7 s, at the same moment as an adb broadcast | 6, at **642–813 s**, when the spike woke the screen after the 14 min watch |
| s20c | 3 (window, set, while-idle) | 0 | 3, at **482–552 s**, when the screen was turned on by something outside the spike (not us; `mWakefulness=Awake` before our wake) |
| s20d (foreground service running, importance 125) | 3 | **3**: w1 125.8 s, s1 90.7 s, i1 50.7 s (`interactive=false`) | – |

- **With a foreground service running (s20d), the S20 delivered every alarm with the screen off.** Median 91 s, max 126 s (n = 3). AdZero runs its VPN foreground service whenever protection is on, so this is the case that matters for AdZero.
- On wake, the s20d service's screen-on receiver ran the recompute (18 ms). It logged less than 2 s after the host issued the wake. That figure is an upper bound that includes adb round trips; there was no logcat timing on the S20.

- `dumpsys alarm` on the S20 showed the alarms queued with normal windows: `WL=600000` for `setWindow`, about 75 % of the delay for `set` and `setAndAllowWhileIdle`. It also showed `lazy_batching=true`.
- Without a foreground service (s20b, s20c), on this phone with the screen off and no Doze, `RTC_WAKEUP` inexact alarms were held until the next screen-on. Samples s20b and s20c are censored by screen-on: the true lateness was at least 8–13.5 min, and would have been longer without the wake.
- **[assumption]** The cause is a One UI alarm policy. It does not appear in the AOSP settings dump, and we did not identify it.

### Screen-on recompute (emulator, foreground service running)

| wake | idle state | wake → state written (ms) |
|---|---|---|
| 1 | active | 48 |
| 2 | active | 97 |
| 3 | active | 66 |
| 4 | forced deep idle | 29 |
| 5 | forced deep idle | 27 |
| 6 | forced deep idle | 64 |

- **Median 56 ms, max 97 ms.** The criterion is 2 s.
- The recompute itself took 0.07–32 ms, including a synchronous prefs commit.
- `ACTION_SCREEN_ON` was delivered to the runtime receiver even in forced deep idle.

### Re-arm broadcasts (emulator API 35, targetSdk 36, manifest receiver)

| Broadcast | Delivered? | Doc |
|---|---|---|
| `TIME_SET` (`cmd alarm set-time`) | yes | On the implicit-broadcast exception list: https://developer.android.com/develop/background-work/background-tasks/broadcasts/broadcast-exceptions |
| `TIMEZONE_CHANGED` (×2) | yes | Same exception list |
| `MY_PACKAGE_REPLACED` (`adb install -r`) | yes | Sent only to the replaced app: "A new version of your application has been installed over an existing one." https://developer.android.com/reference/android/content/Intent#ACTION_MY_PACKAGE_REPLACED. Unlike `PACKAGE_REPLACED`, it is not an implicit broadcast. |
| `BOOT_COMPLETED` | Not tested by reboot (shared emulator). Observed on API 35 each time the app left the stopped state (first broadcast after install, after force-stop). | Exception list. "all alarms are canceled when a device shuts down": https://developer.android.com/develop/background-work/services/alarms/schedule. Android 15: "When the user's actions remove the app from the stopped state, the ACTION_BOOT_COMPLETED broadcast is delivered": https://developer.android.com/about/versions/15/behavior-changes-all |

Android 15 also "cancels all pending intents when the app enters the stopped state" (same page). A force-stop therefore wipes the schedule alarm. The `BOOT_COMPLETED` re-arm covers it. AdZero's existing `RestoreReceiver` already handles `BOOT_COMPLETED`, so this case needs no new code.

## GO / NO-GO

| Criterion | Emulator | S20 |
|---|---|---|
| Median lateness ≤ 10 min, screen off | **Met**: 110 s (all APIs and `setWindow` alone); max 200 s | **Met with a foreground service** (AdZero's case when protection is on): median 91 s, max 126 s (n = 3). Not met without one: ≥ 8–13.5 min, held until screen-on |
| Screen-on recompute ≤ 2 s | **Met**: max 97 ms | Met with an upper bound: < 2 s from the host wake command (18 ms of work) |

**Verdict: GO**, on these conditions:

1. LA uses `setAndAllowWhileIdle` (see below), because `setWindow` is unbounded in deep Doze.
2. The screen-on recompute is required.
3. Recompute on tunnel start covers protection-off periods. With protection off there is no foreground service, so the S20 holds alarms until screen-on. Profiles do nothing while protection is off (research Q3), so this lateness has no effect.

The S20 sample sizes are small (n = 3 with the foreground service). The I5 S20 validation should repeat this test with the real AdZero service and a boundary 2–3 min ahead (test-plan).

## Recommendation for LA

1. **Alarm type: `setAndAllowWhileIdle(RTC_WAKEUP, boundary, pi)`**, not `setWindow`. Both are inexact and need no permission, so D5's "inexact alarms, no exact-alarm permission" still holds. `setWindow` was the API named in `architecture.md`, and this changes it.
   - Reason: in deep Doze, `setWindow` waits for an idle exit, which took more than 10 min in our runs. The while-idle alarm fired 1.5–2.6 min late.
   - Screen-off lateness without Doze was the same for both.
   - Quota: 72 per hour, against one alarm per boundary.
   - LA should record this in `architecture.md`, not change D5.
2. **Window:** none to choose with the while-idle alarm. The UI wording stays: "Switches within about 10 minutes of the set time. Later if the phone is idle."
3. **The screen-on hook is mandatory**, not optional. On the S20 without a foreground service, alarms were held until screen-on. The service's runtime `ACTION_SCREEN_ON` receiver must recompute `activeAt(now)` and re-arm. Measured cost: under 100 ms. Also recompute on tunnel start.
4. **Re-arm triggers:**
   - Manifest receivers: `BOOT_COMPLETED` (existing), `MY_PACKAGE_REPLACED`, `TIME_SET` and `TIMEZONE_CHANGED`.
   - Runtime receiver: screen-on.
   - On every trigger, compute the active profile with the pure function, then arm the next boundary. Never "apply the next step".
   - A time-zone change shifts a local-time boundary to a different UTC instant, so it needs a re-arm, not only a recompute.
5. The alarm receiver must not start the VPN (research Q3). It only writes the active profile.

## Evidence vs assumption

- **Evidence:**
  - Every lateness and latency number above, from the logs in `testing/alarmspike/results/`.
  - AlarmManager config values from `dumpsys alarm` on both devices.
  - Delivery of the re-arm broadcasts.
  - `BOOT_COMPLETED` delivered when the app left the stopped state.
- **Assumptions:**
  - A `specialUse` foreground service behaves like AdZero's `systemExempted` VPN service for alarm delivery.
  - The S20 holding is a One UI policy.
  - The emulator's light idle stands in for a real phone's early screen-off.
  - Deep-idle lateness is censored by the 14 min watch; the real value is the time to the next maintenance window, which we did not measure.
- **Not tested:**
  - A real reboot.
  - Battery Saver.
  - S20 forced idle (not allowed).
  - AdZero's real VPN service.
