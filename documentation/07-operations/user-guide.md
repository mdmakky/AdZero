# User guide

## Getting started

1. Install the APK and open AdZero.
2. Turn **Protection** on and accept Android's VPN request.
3. Open **Activity** to see what was blocked.

## Common tasks

| Task | Where |
|---|---|
| Allow a blocked site | Activity → Log → Blocked → choose the name → Always allow |
| Add a blocklist | Blocking → Blocklists and rules |
| Block an app's internet | Advanced → App firewall |
| Use a banking app that refuses a VPN | Advanced → Banking mode |
| Block the internet if protection fails | Advanced → Kill switch |
| See download speed | Advanced → Live speed |
| Back up settings | Settings → export |

## Troubleshooting

| Symptom | Cause | Action |
|---|---|---|
| Sites do not load while protection is on | Private DNS hostname set in Android | Set Private DNS to Automatic or Off |
| One app or site breaks | A needed name is on a list | Allow it from the log |
| A banking app warns about VPN | It refuses to run behind one | Add it to Banking mode |
| Banking mode does not pause | "Block connections without VPN" is on | Turn that Android setting off |
| "Internet blocked" | Kill switch is holding a failed tunnel | Tap Try now, or turn protection off |
| Ads remain in a social or video app | Served from the content's own address | Not removable by DNS filtering |
| Protection stops after a while | The phone's battery manager ended the app | Turn on Always-on VPN and allow background activity |
