# Product overview

## Problem

Advertising and tracking in Android applications costs data, battery and privacy. System-wide blocking normally needs root access, or sends the user's traffic to a third-party server.

## Solution

AdZero runs a VPN that ends on the phone itself. It inspects DNS lookups, refuses the ones on a blocklist, and forwards the rest over an encrypted connection to the resolver the user chose. Nothing passes through a server operated by AdZero.

## Capabilities

```mermaid
flowchart LR
    A((AdZero))
    A --- G0[Blocking]
    G0 --- L0["Blocklists by category<br/>User rules<br/>Encrypted DNS<br/>Temporary ad allowance"]
    A --- G1[Control]
    G1 --- L1["Per-app firewall<br/>Profiles and schedules<br/>Automation"]
    A --- G2[Safety]
    G2 --- L2["Kill switch<br/>Banking mode<br/>Health and privacy checks"]
    A --- G3[Insight]
    G3 --- L3["Activity log and reports<br/>Data usage<br/>Live speed"]
    A --- G4[Portability]
    G4 --- L4["Encrypted backup<br/>Quick Settings tiles"]
    classDef group fill:#0f3d2d,color:#ffffff,stroke:#0f3d2d
    class A,G0,G1,G2,G3,G4 group
```

## Intended users

- People who want fewer advertisements and trackers without rooting their phone.
- People who want to decide which applications may use the network.

## Product principles

1. The interface never shows a state the engine cannot confirm.
2. Limits are stated to the user, not hidden.
3. Data stays on the device. There is no analytics or advertising SDK.
4. Reward approvals in other applications are never faked or replayed.

## What AdZero does not do

| Limit | Reason |
|---|---|
| Remove advertisements served from the same address as the content (most social feeds and video platforms) | Traffic is encrypted and the address is shared with the content |
| Filter applications that run their own encrypted DNS or use fixed addresses | Their lookups never reach the filter |
| Run beside another VPN | Android allows one active VPN |
| Act as an anonymity or location-hiding service | There is no remote server |
| Hide from applications that refuse to run behind a VPN | Android reports the VPN to them; Banking mode pauses instead |

## Distribution

Direct APK download and F-Droid. Google Play's policies do not permit an application that blocks advertisements in other applications.
