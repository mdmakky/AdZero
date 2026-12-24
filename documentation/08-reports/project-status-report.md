# Project status report, 2026-12-24

## 1. Summary

The planned features of 0.8.0 are implemented and merged to the local `main` branch. The application is not yet released. The remaining work is verification and release preparation.

| Area | Status |
|---|---|
| Features | Complete for 0.8.0 |
| Automated tests | Unit tests passing; instrumented suites passing where run |
| Device verification | Partly complete |
| Performance | Memory above goal; battery not measured |
| Release | Waiting for signing key and publication steps |

## 2. Timeline

```mermaid
%%{init: {"gantt": {"useWidth": 900, "barHeight": 24, "fontSize": 13, "leftPadding": 90}}}%%
gantt
    title Delivery timeline
    dateFormat YYYY-MM-DD
    axisFormat %d %b
    todayMarker off
    section Core
    M1, M2     :done, 2026-12-21, 2d
    M3             :done, 2026-12-22, 1d
    M4              :done, 2026-12-22, 2d
    section Product
    M5            :done, 2026-12-23, 1d
    M6             :done, 2026-12-23, 1d
    M7              :done, 2026-12-23, 1d
    M8     :done, 2026-12-23, 1d
    Redesign                            :done, 2026-12-23, 1d
    section Latest
    Banking mode                        :done, 2026-12-24, 1d
    Kill switch                         :done, 2026-12-24, 1d
    Live speed      :done, 2026-12-24, 1d
    section Next
    Release prep            :active, 2026-12-25, 7d
```

Milestones: M1 DNS blocking, M2 firewall, M3 privacy and profiles, M4 reward intelligence, M5 automation and backup, M6 network intelligence, M7 advanced protection, M8 encrypted backup and release. Dates follow the repository history. The "Next" bar is a placeholder, not a commitment.

## 3. Risks

| Risk | Likelihood | Impact | Response |
|---|---|---|---|
| Vendor battery management ends the process | Medium | High | Watchdog; document Always-on VPN |
| Very recent features have little field use | High | Medium | Several days of daily use before release |
| Battery cost unknown | Medium | High | Measure before release |
| Loss of the signing key | Low | Critical | Owner keeps an offline copy |
| Android policy change for sideloaded apps | Medium | High | Register for developer verification |

## 4. Next steps

1. Daily use for several days, recording faults.
2. Battery measurement.
3. Release checklist and publication of 0.8.0.
