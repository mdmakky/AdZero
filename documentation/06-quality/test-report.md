# Test report, 2026-12-24

## 1. Summary

```mermaid
pie showData title Unit tests run on 2026-12-24
    "Passed" : 253
    "Failed" : 0
```

Unit tests were rerun in full at commit `3f9ff63`: **253 passed, 0 failed, 0 skipped.**

## 2. Instrumented runs on an Android 15 emulator

These ran during the day on the feature branches that were then merged. They were not all repeated at the final commit.

| Suite | Result |
|---|---|
| Kill switch, Banking mode and handover (real VPN) | 25 of 25 |
| Live speed | 3 of 3 |
| Firewall screens | 52 of 52 |
| Privacy screens | 31 of 31 |
| Settings screens | 20 of 20 |
| Network screens | build successful |
| Home screen | 3 of 3 |
| Handover, Banking, Protection, Profiles, Firewall | 29 of 29 |

The remaining `:app` suites of earlier milestones (onboarding flow, privacy, reward, list update job) were not run on this date.

## 3. Device checks (Samsung Galaxy S20, Android 13)

| Check | Result |
|---|---|
| Firewall handover over Wi-Fi and mobile data | Pass, no observed gap |
| Banking app pause, use and resume | Pass |
| Process crash with lockdown on | Pass: restarted within 2 s, traffic refused meanwhile |
| Process crash with lockdown off | Open: not restarted after 68 s; the 15-minute watchdog is the fallback |
| Restart with lockdown on, before unlock | Pass for connections; some name lookups still resolved from the debug shell |
| Force stop with lockdown on | Pass: probe applications blocked |
| Live speed against interface counters | Pass: about 3.3 MB/s shown against about 3.5 MB/s measured |
| One-day everyday use with the kill switch | Not run |
| Message on Home after turning off under lockdown | Not run |

## 4. Open items

| Item | Severity |
|---|---|
| Unprotected period after process death without lockdown | Medium, platform limit |
| Battery use not measured over a discharge | Medium |
| Memory above the 60 MB goal | Low |
| Everyday-use check not completed | Medium |
