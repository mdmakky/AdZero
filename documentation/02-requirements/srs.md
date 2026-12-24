# Software requirements specification

Structure follows ISO/IEC/IEEE 29148 in reduced form.

## 1. Introduction

### 1.1 Purpose
This document states what AdZero 0.8.0 must do. It is the reference for design and verification.

### 1.2 Scope
An Android application for on-device filtering of DNS lookups, optional per-application network control, and reporting. Cloud services, accounts and a remote VPN are out of scope.

### 1.3 Definitions

| Term | Meaning |
|---|---|
| Tunnel | The virtual network interface created through Android's `VpnService` |
| DNS-only mode | Only AdZero's virtual DNS addresses are routed into the tunnel |
| Full tunnel | All traffic is routed into the tunnel and forwarded on the device |
| Lockdown | Android's setting "Block connections without VPN" |
| Kill switch | AdZero's blocking tunnel, used while the normal tunnel is missing |

## 2. Overall description

### 2.1 Context

```mermaid
flowchart LR
    User((User)) --> AdZero[AdZero on the phone]
    Apps[Other apps] --> AdZero
    AdZero --> Resolver[(Encrypted DNS resolver)]
    AdZero --> Lists[(Blocklist publishers)]
    Apps -. traffic forwarded or left on the network .-> Internet((Internet))
    Android[Android system] --> AdZero
```

### 2.2 User classes
- **Standard user:** turns protection on and reads what was blocked.
- **Advanced user:** manages lists, rules, the firewall, profiles and automation.

### 2.3 Constraints
- No root access.
- Android 10 or later. The firewall needs a 64-bit device.
- One active VPN per Android user.
- Android system components are never blocked by the firewall.

### 2.4 Assumptions
- The user grants VPN consent. Usage access is optional.
- Blocklist publishers and the chosen resolver are reachable.

## 3. Functional requirements

Priority: **M** must, **S** should.

### 3.1 Protection

| ID | Requirement | Priority |
|---|---|---|
| FR-01 | The user shall turn protection on and off from the home screen and a Quick Settings tile. | M |
| FR-02 | The application shall show a disclosure before Android's VPN consent dialog. | M |
| FR-03 | Protection shall be restored after a reboot or an application update if the user left it on. | M |
| FR-04 | A broken tunnel shall be rebuilt with increasing delays. | M |

### 3.2 Filtering

| ID | Requirement | Priority |
|---|---|---|
| FR-10 | A lookup for a listed domain or its subdomain shall be answered with an unroutable address. | M |
| FR-11 | A user rule shall take precedence over every blocklist. The most specific rule wins. | M |
| FR-12 | Allowed lookups shall be sent only over DNS over HTTPS or DNS over TLS, never in plain text. | M |
| FR-13 | Blocklist categories (ads, trackers, malware, general) shall be switchable independently. | M |
| FR-14 | A failed or invalid list update shall keep the previous list. | M |
| FR-15 | The user shall be able to allow advertisements for one application for 5, 15 or 60 minutes. | S |

### 3.3 Firewall, profiles and automation

| ID | Requirement | Priority |
|---|---|---|
| FR-20 | The user shall block an application separately on Wi-Fi, mobile data, roaming and while the screen is off. | M |
| FR-21 | Profiles shall switch without restarting protection. | S |
| FR-22 | Profiles shall switch on a schedule, a screen event or a network change. | S |
| FR-23 | Turning the firewall on or off shall not leave a moment without a tunnel. | M |

### 3.4 Kill switch

| ID | Requirement | Priority |
|---|---|---|
| FR-30 | With the kill switch on, a failed tunnel shall block all application traffic until protection returns. | M |
| FR-31 | While blocked, the application shall keep retrying and offer "Try now" and "Turn off". | M |
| FR-32 | One audible alert shall be raised if blocking lasts 10 seconds. | S |
| FR-33 | Turning protection off by hand shall release the block. | M |
| FR-34 | The kill switch shall be off by default. | M |

### 3.5 Banking mode

| ID | Requirement | Priority |
|---|---|---|
| FR-40 | The tunnel shall be taken down while a selected application is in the foreground. | S |
| FR-41 | Protection shall resume after a configurable delay (default 8 s) and no later than 30 minutes after the pause began. | S |
| FR-42 | Banking mode shall not pause while lockdown is on, and shall say why. | M |

### 3.6 Reporting and data

| ID | Requirement | Priority |
|---|---|---|
| FR-50 | The application shall report blocked and allowed lookups by day, category and application where known. | M |
| FR-51 | The user shall be able to disable and clear activity logging. | M |
| FR-52 | A privacy checklist shall report each check as passed, failed, not applicable or not measurable. | S |
| FR-53 | Download speed shall be shown in the status bar, and download and upload in the notification, when enabled. | S |
| FR-54 | Settings, rules and profiles shall be exportable, optionally encrypted with a password. | S |
| FR-55 | Restore shall reject a malformed or altered file without changing any setting. | M |

## 4. Non-functional requirements

| ID | Category | Requirement | Status |
|---|---|---|---|
| NFR-01 | Privacy | No packet payload or browsing content is stored. No analytics or advertising SDK. | Met |
| NFR-02 | Privacy | Activity data stays on the device and is bounded in size and age. | Met |
| NFR-03 | Performance | Background memory (PSS) under 60 MB with the default list. | **Not met** (about 65 MB) |
| NFR-04 | Performance | A blocked lookup is answered in under 20 ms at the median. | Met (7 ms) |
| NFR-05 | Reliability | An unrecoverable failure is reported as off or blocked, never as protected. | Met |
| NFR-06 | Security | Restore and list parsing treat input as untrusted and enforce size limits. | Met |
| NFR-07 | Usability | Screens state limits in plain words; longer explanation is behind a tips button. | Met |
| NFR-08 | Accessibility | Controls have semantic labels and remain usable with large text. | Partly verified |
| NFR-09 | Portability | 64-bit: all features. 32-bit: DNS filtering only. | Met |
| NFR-10 | Energy | Battery cost is measured and documented before release. | **Open** |
