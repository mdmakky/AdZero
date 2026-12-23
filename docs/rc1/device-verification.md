# RC1 device verification (Samsung S20)

Run on 2026-12-23 against branch `rc1/main`. Each check ran once. "PASS" means it was seen on the S20; anything not seen there is listed as pending.

## Device

| | |
|---|---|
| Model | Samsung Galaxy S20 5G, SM-G981W, serial `RFCN2001MLV` |
| Android | 13 (API 33), arm64 |
| Display | 1080 × 2400 override, density 480, font scale 1.1 |
| Networks | Office Wi-Fi and cellular data (both used) |
| Before RC1 | AdZero 0.5.0 (5000), signed with the public Android debug key, protection on |
| Installed for RC1 | 0.8.0 (8000) release builds from `rc1/main`, signed with the same debug key, installed with `adb install -r` (data kept). This is a test key, not the release key. |
| Helpers | Probe apps `app.adzero.probe.a` (uid 10588) and `app.adzero.probe.b` (uid 10558) for lookups and TCP connections |

## Upgrade 0.5.0 → 0.8.0

- PASS: `adb install -r` accepted the upgrade; settings, lists, the profile and Activity history were kept.
- Android stops the VPN while an app is replaced. Reopening AdZero turned protection back on by itself.
- Home counts (Blocked/Checked) restart each time protection starts. That is by design (`ProtectionStatus`), not data loss.
- No crash in logcat during the session.

## Results

### A. Encrypted backup: PASS
- Encrypted export: the file holds only the header (format `adzero-backup-encrypted` v1, PBKDF2 600,000 iterations) and ciphertext.
- Wrong password: refused with the right message; nothing applied.
- Right password: preview shows "The password is right and the file has not been changed…", then restore; protection stays on.
- A plain backup exported by 0.5.0 on this phone restores in 0.8.0.
- Key derivation on the S20: 2.6 s (`BackupRepositoryTest`, "unlock took 2592 ms"); emulator 1.1 s.
- Bug found and fixed: the password fields and the Save button were behind the keyboard (commit `13a26bf`). Rechecked on the S20: type, Next, type, Done, and the save step is visible.
- Pending on device: a backup that contains automation rules (unit and instrumented tests cover it; on the S20 the rules were created after the backup check).

### B. Onboarding: PENDING on the S20
- It shows only on a fresh install or after clearing data, which the RC1 rules forbid on this phone.
- `OnboardingScreenTest` passes on the emulator (API 35), including the fourth page "What AdZero asks for".
- The instrumented run on the S20 fails with "No compose hierarchies found" on the first test, a flake seen since M5 on this phone, not an onboarding fault.

### C. Quick Settings: PASS (protection and firewall tiles)
- Settings, "Add protection tile" and "Add firewall tile" open Android 13's system prompt. Both tiles were added to the S20's panel. **They are still there; remove them by hand if you do not want them.**
- The tiles show the real state ("On · Cloudflare"; firewall "Off" / "Filtering apps"). The protection tile turns the VPN off and on. The firewall tile switches firewall mode (the default route via `tun0` appears and disappears).
- Pending: the profile tile (added only through the panel's edit screen), the "already added" toast on the S20 (seen on the emulator), and the fallback when another VPN holds the slot or consent is missing.

### D. Encrypted DNS: PASS (custom entry pending)
- Cloudflare (DoT) and Quad9 (DoT) as main: status "Answering". AdZero's sockets (`/proc/net/tcp6`, uid 10601) go only to port 853.
- Fallback Cloudflare (DoT) set; status shows "Fallback · Cloudflare (DoT)".
- Wi-Fi turned off: the VPN moved to cellular (underlying network changed), lookups kept working, still only port 853. Wi-Fi back on: the same. **No port 53 socket at any point.**
- Custom resolver: the format check shows "Enter a full address, like https://dns.example/dns-query" for a bad entry. Typing a full URL through `adb` did not work on the Samsung keyboard (it drops letters), so the check that the server really answers DoH is pending; on the emulator (M7) a non-DoH server gave the HTTP 405 message and `dns.google` worked as a DoT fallback.
- Pending: live failover when the main resolver stops answering (the engine tests cover it; nothing on the S20 broke the main resolver).

### E. Firewall and automation: PASS
- Per-app rule: probe.a "Mobile only" in Default. On Wi-Fi its lookups fail and TCP gets `ECONNREFUSED`; probe.b connects (HTTPS 200). With Wi-Fi off, probe.a connects on cellular; with Wi-Fi back, it is blocked again.
- Automation, Wi-Fi → Work: "Now: Screen on · Wi-Fi · Unmetered network. Using Work."; probe.a connects (Work has no rule). On cellular: "No rule applies."
- Metered → Work: on cellular "Using Work"; on Wi-Fi "No rule applies".
- Screen off → Default: with the screen off probe.a is blocked and probe.b connects; once the screen is awake probe.a connects again.
- Per-app "When the screen is off" (probe.b in Work): blocked while the screen is off, connects as soon as it is on.
- Manual pick: Default chosen by hand while Wi-Fi → Work applied. It held for 60 s and the Default rule still blocked probe.a. After a network change automation took over again.
- Rules stayed intact through firewall restarts, profile switches, network switches and the in-place APK update.
- Bug found and fixed: with no automation rule the screen said "Protection is off, so no condition is being watched." while protection was on (commit `f19de43`, new test `AutomationScreenTest`).

### F. Threat intelligence: PASS, memory above the ceiling
Lists turned on: StevenBlack (92k, already there), HaGeZi Multi Pro (239,598), HaGeZi TIF medium (284,743). Total 616,315 names. All downloaded and compiled without error.

- Blocked (answer `0.0.0.0`): `doubleclick.net`, `adservice.google.com`, `googleadservices.com`.
- Not blocked, no false positive seen: `wikipedia.org`, `github.com`, `google.com`, `youtube.com`, `whatsapp.net`, `graph.facebook.com`, `bkash.com`.

Memory, `dumpsys meminfo app.adzero` TOTAL PSS, app in the background, sampled 2–3 minutes after the lists compiled (last of three samples):

| Lists | Names | PSS |
|---|---|---|
| StevenBlack only (default) | 92k | 64.7 MB |
| + Multi Pro | 332k | 67.1 MB |
| + Multi Pro + TIF medium | 616k | 69.0 MB |
| 0.5.0 before the upgrade, StevenBlack, long idle | 92k | 53.2 MB (+13.9 MB swapped) |

- The 60 MB ceiling is **not met**, with or without the big lists. It was already exceeded in M5 (63.6 MB).
- The big lists cost little: about 4 MB for 524k more names.
- The 0.5.0 figure is not directly comparable: after hours idle, 13.9 MB of it was swapped out. PSS plus swap is about the same (67 MB vs 66 MB).
- With the app open, PSS is about 106 MB (UI and graphics).
- Not measured: battery and network use (no reliable method in this session). Phishing.Database (~393k) was not turned on.
- The two HaGeZi lists were removed again afterwards; the phone is back to StevenBlack only.

### G. Network intelligence: PASS (data usage pending)
- Live connections: "Open connections: 52", updating; a probe.b connection to `1.1.1.1:443` and a blocked probe.a connection to the same address showed with the right app and state. The kernel listed 62 established sockets, which also include loopback and sockets that do not use the tunnel.
- Network diagnostics: "Everything checked is working". Passed: internet, DNS resolution, encrypted DNS, DNS provider, AdZero VPN, other VPN apps, IPv4. IPv6 "Unsupported" (this network has none).
- Data usage: needs Usage access, a phone setting only the owner should grant. Pending.
- Limits: connections are seen only while the firewall is on (the tunnel carries the traffic). An app with its own encrypted DNS skips the blocklists.

## Phone changes left for the owner to review

- AdZero is now 0.8.0, signed with the debug key (as 0.5.0 was).
- Protection and firewall Quick Settings tiles added.
- Test files in `Download/`: `adzero-rc1-before-080-plain.json`, `adzero-backup-2026-12-23-encrypted.json` (test password, not a real one). Delete them if you like.
- The settings changed for the tests were set back after the session (below).

## Final S20 state (checked on the phone after restoring, 2026-12-23)

| Setting | State |
|---|---|
| AdZero | 0.8.0 (8000), debug-key build from `rc1/main`; protection on, VPN connected |
| Firewall | Off (switch off, no default route via `tun0`) |
| Automation | All five conditions Off; the screen says "No condition is set, so none is being watched." |
| Profiles | Default active, 0 app rules. Work (created for the tests) kept, 0 app rules |
| Probe app rules | Removed: probe.a and probe.b follow the default. The probe apps stay installed. |
| Encrypted DNS | Main Cloudflare (DoH), "Answering", no fallback; AdZero's DNS sockets use only port 443 |
| Blocklists | StevenBlack only (the HaGeZi lists added for test F were removed) |
| Quick Settings | Protection and Firewall tiles kept in the panel |
| Wi-Fi | On |

## Not verified on the S20

These checks were not done on the S20. Where an emulator or automated test covers them, that is **not** S20 verification.

| Check | Why not | Other coverage |
|---|---|---|
| Fresh-install onboarding | Needs a fresh install or cleared data, which the rules forbid | Emulator `OnboardingScreenTest` only |
| Custom resolver entered by hand | `adb` typing drops letters on the Samsung keyboard | Format message seen on the S20; M7 emulator run for the server checks |
| Usage access and data usage | Granting Usage access is the owner's choice | None on the S20 |
| Profile Quick Settings tile | Added only through the panel's edit screen | None on the S20 |
| Live switch to the fallback resolver | The main resolver never failed during the session | Engine unit tests only |
| Battery use | No reliable measurement in this session | None |
| Backup that contains automation rules | No rule existed when the backup was tested | Unit and instrumented tests |
