# User interface design

## 1. Navigation

```mermaid
flowchart LR
    App((AdZero)) --> Home
    App --> Blocking
    App --> Activity
    App --> Advanced
    Blocking --> Lists[Blocklists and rules]
    Blocking --> Threats[Threat protection]
    Blocking --> DNS[Encrypted DNS]
    Activity --> Report
    Activity --> Log
    Advanced --> Firewall
    Advanced --> Banking[Banking mode]
    Advanced --> Profiles
    Advanced --> Kill[Kill switch]
    Advanced --> Network[Usage and connections]
    Advanced --> Health
```

## 2. Visual language

Pure black background for OLED screens, a single green accent, Hanken Grotesk type. Each screen keeps one short line of explanation; details are behind a tips button. The full system is in `docs/redesign/design-system.md`.

## 3. Screens

Captured on an Android 15 emulator. Screens added after the capture (Kill switch, Live speed) are not shown.

<p>
<img src="../../website/assets/screens/home.webp" width="230" alt="Home with protection on">
<img src="../../website/assets/screens/home-off.webp" width="230" alt="Home with protection off">
<img src="../../website/assets/screens/blocking.webp" width="230" alt="Blocking tab">
</p><p>
<img src="../../website/assets/screens/lists.webp" width="230" alt="Blocklists">
<img src="../../website/assets/screens/dns.webp" width="230" alt="Encrypted DNS">
<img src="../../website/assets/screens/fw.webp" width="230" alt="App firewall">
</p><p>
<img src="../../website/assets/screens/log.webp" width="230" alt="Activity log">
<img src="../../website/assets/screens/health.webp" width="230" alt="Protection health">
<img src="../../website/assets/screens/banking.webp" width="230" alt="Banking mode">
</p>
