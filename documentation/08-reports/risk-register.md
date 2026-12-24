# Risk register, 2026-12-24

Likelihood and impact: 1 low, 3 high. Score is their product.

| ID | Risk | L | I | Score | Response | Owner |
|---|---|---|---|---|---|---|
| R1 | Phone vendor ends the background process | 2 | 3 | 6 | Watchdog, Always-on VPN guidance | Developer |
| R2 | Defect in recently added features | 3 | 2 | 6 | Daily use, fixes in a point release | Developer |
| R3 | Battery cost higher than expected | 2 | 3 | 6 | Measure over a discharge | Developer |
| R4 | Signing key lost or exposed | 1 | 3 | 3 | Offline copy, never in the repository | Release owner |
| R5 | Platform policy change for sideloaded apps | 2 | 3 | 6 | Developer verification | Release owner |
| R6 | Blocklist breaks a needed service | 2 | 2 | 4 | User rules, temporary allowance | User support |
| R7 | Memory fault in native forwarding code | 1 | 3 | 3 | Native tests, feature marked experimental | Developer |
| R8 | Published APK has a defect not seen in debug builds | 2 | 3 | 6 | Verify on a device, publish a fix release | Developer |
