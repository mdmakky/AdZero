# M5 risks

Likelihood and impact: H high, M medium, L low. All are judgements, not measurements.

| # | Risk | L | I | Mitigation |
|---|---|---|---|---|
| K1 | **Background PSS crosses the 60 MB ceiling.** M4 is at 59.7 MB. Any resident state, or garbage left after a compile, can push it over. | H | H | Spike S-M before features. No new resident caches. PSS within 1 MB of before, 6 min after an update. The 45 MB target stays reported as unmet. |
| K2 | **The one-collector fix reproduces M3's hang** before `establish()` | M | H | Spike S-F with 5 runs of `turningTheFirewallOffBringsBackM1`. No-go keeps the double compile; LP-1 (per-category cache) still lands. |
| K3 | **A background compile adds DNS latency** through CPU contention on the S20 | M | M | S-F measures latency during a compile. Default constraints (unmetered, battery not low) make it rare; charging can be required if needed. |
| K4 | **An unattended update installs a bad list** (captive portal, truncated, hijacked mirror) | M | M | HTTPS only; 32 MB cap; "≥ 50 % of the old count" rule; old file kept on any failure; status shown. A list that grows a lot is still accepted: the user can disable it. |
| K5 | **Schedules fire late** in Doze or under Samsung battery management | H | L | Inexact by design; recompute on screen on, boot and time change; show "Switches within about 10 minutes"; S-A records real lateness. Profiles are not a security boundary. |
| K6 | **Restore leaves a half-applied state** because Room and DataStore are separate stores | L | M | Validate everything first; one Room transaction; DataStore last in one `edit`; tested with injected failures (B6). |
| K7 | **A malformed or hostile backup crashes the parser** (deep nesting, huge strings) | M | M | 1 MB cap before parsing; depth and count limits; corpus tests (B2). |
| K8 | **The backup file leaks the user's app list** when stored in a cloud folder | M | M | Warning on export; D10 decides on encryption. |
| K9 | **F-Droid cannot reproduce the APK**, mostly from the native library | M | M | LR-3 compares two clean builds before the fdroiddata request. Fallback: F-Droid signs its own build (users then cannot switch channels without reinstalling). |
| K10 | **No licence blocks F-Droid** and any outside contribution | H (today) | H | D13; owner action before release. |
| K11 | **Release key lost or leaked** | L | H | Offline key, two encrypted copies, password stored apart; verification registration bound to it. |
| K12 | **Developer verification not done in time**: users in the first regions get the slow install flow; later, globally | M | M | Owner registers `app.adzero` before the first public release. ADB installs are unaffected for testing. |
| K13 | **SSID triggers would require background location**, against the product's privacy stance | H (if built) | H | Not built in M5. S-W reports; owner decides (D7). |
| K14 | **Device tests stay flaky on the S20** (`AppFlowTest`, `ProtectionTest`, `FirewallTest` under memory pressure) | H | M | Report pass, fail and flaky per run; never mark flaky as passed; C4 as a candidate. |
| K15 | **Device time is shared** with M4 validation and other work | M | M | Spikes on the emulator first; M5 implementation starts only after M4 validation finishes. |
| K16 | **Changing S20 settings by accident** (Private DNS, location, clock) | L | H | Rule in `test-plan.md`: emulator for those tests; any S20 change only with the owner's agreement, recorded and reverted. |
