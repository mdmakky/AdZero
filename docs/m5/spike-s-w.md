# Spike S-W: Wi-Fi SSID from the background (emulator only)

Status: done, report only. Feeds D7. No production code (D7 approved as "emulator spike only").
Branch: `spike/m5-alarms`. Spike app: `testing/alarmspike` (throwaway, not part of AdZero). Runner: `testing/alarmspike/ssid.sh`.

## Question

Can a background foreground service read the current Wi-Fi SSID with only `ACCESS_FINE_LOCATION`? Or does it need `ACCESS_BACKGROUND_LOCATION`? AdZero's VPN service is a `systemExempted` foreground service. What does Android show the user?

## Method

- Device: emulator `emulator-5554`, Android 15 (API 35). Connected to the emulator Wi-Fi "AndroidWifi". Location toggle on. `device_config privacy location_indicators_enabled` = `false`.
- Spike app: targetSdk 36. It has a plain foreground service of type `specialUse`. It stands in for AdZero's `systemExempted` VPN service. Neither type is `location`. **[assumption]** The two types behave the same for location access. We could not run a real `systemExempted` service without making the spike a VPN app.
- Each read uses two APIs:
  1. `WifiManager.getConnectionInfo().ssid`, which is deprecated.
  2. `ConnectivityManager.registerNetworkCallback` for `TRANSPORT_WIFI`. Each read registers it twice: once without `FLAG_INCLUDE_LOCATION_INFO` and once with it. The SSID comes from `NetworkCapabilities.transportInfo`.
- Background reads come from a 30 s timer inside the foreground service. No broadcast is involved. The app is sent home, and each case runs about 70 s with the screen on, then 65 s with the screen off.
- Reads without a foreground service use a shell broadcast at two moments: 70 s after the app went to the background with its process alive, and after a force-stop, as a cold receiver.
- Permissions were granted and revoked with `pm grant` and `pm revoke`. The dialogs were opened once through `requestPermissions` and captured with `screencap` and `uiautomator dump`.
- Raw logs are in `testing/alarmspike/results/ssid3/` (log.txt, appops.txt, marks.txt, dialog-*.png/xml). We also ran `ssid` and `ssid2`. Their foreground-service cases did not run: `am start` brought the existing task to the front without delivering the intent, so the service never started. Run 3 fixed this with clear-task flags. Their other rows agree with run 3.

## Results (run 3; SSID "AndroidWifi")

| Permissions | Process state at read | WifiManager | Callback, no flag | Callback + `FLAG_INCLUDE_LOCATION_INFO` | AppOps |
|---|---|---|---|---|---|
| none | foreground activity | `<unknown ssid>` | unknown | unknown | – |
| none | background, any | unknown | unknown | unknown | – |
| fine (while in use) | foreground activity | `"AndroidWifi"` | unknown | `"AndroidWifi"` | Access `[top-s]` |
| fine (while in use) | **FGS, background, screen on and off** (importance 125) | **unknown** | unknown | **unknown** | **Reject `[fgsvc-s]`** |
| fine (while in use) | no FGS, 70 s in background | unknown | unknown | unknown | Reject `[bg-s]` |
| fine (while in use) | no FGS, cold receiver | unknown | unknown | unknown | Reject `[bg-s]` |
| fine + background ("all the time") | FGS, background, screen on and off | `"AndroidWifi"` | unknown | `"AndroidWifi"` | Access `[fgsvc-s]` |
| fine + background | no FGS, 70 s in background, and cold | `"AndroidWifi"` | unknown | `"AndroidWifi"` | Access `[bg-s]` |

Side observation: in run 1, a read made about 5 s after the app left the screen returned the SSID with fine-only. The read 70 s later was rejected. This looks like a short grace period after the app leaves the screen. It is no use for a trigger.

## What the user sees

- **Fine location request:** a system dialog says "Allow AdZero alarm spike to access this device's location?". It offers Precise or Approximate, then "While using the app", "Only this time" and "Don't allow". There is no "all the time" choice. Screenshot: `dialog-fine.png`.
- **Background location request** (API 30+): no dialog. The system opens the app's *Location permission* settings page. The page shows "Location access for this app" with "Allow all the time", "Allow only while using the app", "Ask every time" and "Don't allow", plus a "Use precise location" switch. From `dialog-bg.xml`.
- **Location indicator:** this emulator shows no status-bar location indicator, because `location_indicators_enabled` is `false`. Whether the S20 or other OEM builds show one was not tested. **[unknown]**
- **Access record:** AppOps records every SSID read as a `FINE_LOCATION` access, with the state (`fgsvc-s`, `bg-s`). **[assumption]** Android 12+ shows this in the Privacy dashboard and location-access history as "AdZero used location".
- The location toggle must be on. A read with the toggle off was not tested. The NetworkCallback docs say the flag makes the system check the toggle. [doc] https://developer.android.com/reference/android/net/ConnectivityManager.NetworkCallback

## Answer

- **`ACCESS_FINE_LOCATION` alone is not enough.** A foreground service without the `location` type is treated as background for location. Reads were rejected with the screen on and with the screen off (evidence: AppOps `Reject [fgsvc-s]`).
- **SSID triggers need `ACCESS_BACKGROUND_LOCATION`.** The user grants it on a settings page ("Allow all the time"), and the location toggle must be on. The alternative is a `location`-type foreground service. That needs foreground-service location rules and contradicts research Q7 ("do not add a `location` FGS type"). We did not test it.
- The `NetworkCallback` path also needs `FLAG_INCLUDE_LOCATION_INFO`. Without the flag the SSID is always redacted, even with every permission.

## Recommendation for D7

Keep D7 as approved: no SSID triggers in M5 production. Working triggers would need precise plus background location ("all the time"), with the location toggle on. AppOps would record location use on every check. That conflicts with AdZero's privacy promise (research Q3). Network-type triggers stay the permission-free alternative. They add little, because the firewall already separates Wi-Fi and mobile.

## Evidence vs assumption

- Evidence (emulator, API 35): all rows of the results table; the dialog texts; the AppOps records; `location_indicators_enabled=false`.
- Assumption: `specialUse` stands in for `systemExempted`; the Privacy dashboard wording; S20/OneUI behaviour (not run, per the test plan); behaviour with the location toggle off.
