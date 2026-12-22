# M2 validation: app firewall

Results of task I6 (`execution-plan.md`), 22 December 2026, branch `m2/main`.
Devices: Android 15 emulator (`adzero_api35`), and a Galaxy S20 on Android 13 (Wi-Fi only, IPv4 only, no mobile data).
Host servers: `testing/hostservers.py` on the development Mac.

## Device test matrix

`FirewallTest` (10 tests) drives two probe apps with their own UIDs (`testing/probe`). The app's other device tests are M1's suites plus `AppFlowTest`.

| Check | Emulator | S20 |
|---|---|---|
| `FirewallTest` | 10/10 | 9/9 passed, 1 skipped: `keepsThePolicyAcrossNetworkSwitches` needs mobile data to switch to, and skips itself without it |
| Whole app device suite (M1 + `AppFlowTest` + `FirewallTest`) | 14/14 | not run (M1's suites were validated on the S20 in M1) |
| Unit tests (all modules) | 89/89 | — |
| Native engine host tests (ASan + UBSan) | 34/34 | — |
| Fuzzing (`adzfwd_fuzz`, 500k packets, seed 7) | clean | — |
| `NativeEngineTest` (JNI bridge) | 4/4 | — |

Final code: 3 consecutive green runs on each device (run log at the end).

## What the tests prove

- **Attribution and enforcement:** the blocked probe is refused within 1 s and the other one connects. This covers TCP (also IPv6 on the emulator), connected and unconnected UDP, an 8,000-byte UDP datagram, and HTTPS. Every flow-log row carries the right app and verdict.
- **DNS:** M1's blocklist still applies in firewall mode. A blocked app's lookups are refused, and the refusal is not cached for other apps.
- **Address families:** without IPv6 underneath (the S20), apps receive only IPv4 addresses.
- **Traffic the firewall cannot carry:** `ping` gets an immediate "unreachable" or "filtered" answer rather than silence.
- **Private DNS:** a Private DNS hostname never bypasses the filter.
- **Network switch:** the policy holds across Wi-Fi off and on (emulator only; see the matrix).
- **Screen off:** open connections of an app blocked "when the screen is off" are aborted when the screen turns off.
- **Reinstall:** a rule survives the app being reinstalled under a new UID.
- **Mode switch:** turning the firewall off brings back M1's DNS-only tunnel (MTU 1500, DNS routes only, ads still filtered, every app online), and turning it on again re-applies the rules.
- **Revocation:** another VPN taking over stops AdZero cleanly.

Attribution: every controlled probe flow was attributed correctly in every run. In one S20 run, Android could not name the owner of 1 of 361 flows (unknown UID), which the default setting allows.

## Always-on and lockdown (I5)

Emulator, toggled by hand in Android's VPN settings, with the checks scripted through the probes:

| State | Probe A (blocked) | Probe B |
|---|---|---|
| Lockdown on, firewall off | online, ads resolve to `0.0.0.0` | online |
| Lockdown on, firewall on | refused | online |
| AdZero force-stopped | EACCES | EACCES: nothing connects |
| AdZero relaunched | refused | online |
| Lockdown off again | — | online |

The defaults screen showed "Now: Always-on VPN on · Block connections without VPN on". After the switch, the tunnel was rebuilt once and then stayed up (0 rebuilds in 20 s).

### S20 (Android 13): prepared, waiting for the owner

Device: Samsung Galaxy S20 (SM-G981W), Android 13, build `samsung/x1qcsx/x1q:13/TP1A.220624.014/G981WVLSCHYC1:user/release-keys`. Wi-Fi only (IPv4), no mobile data.

Samsung asks for the screen-lock PIN to open Settings › Connections › More connection settings › VPN, so only the owner can switch "Always-on VPN" and "Block connections without VPN". They are not changed through `adb` either: Android only applies them through that screen, and doing it around the owner would change a protected setting without their consent. Everything else is scripted in `testing/lockdown-s20.sh`, which checks each phase against its expected result.

Phone settings recorded before this validation (22 December 2026), to be restored at the end:

| Setting | Value |
|---|---|
| `global private_dns_mode` | `opportunistic` (earlier device tests set this; the stored `private_dns_specifier` is `dns.google`, so the owner may have used "dns.google" before; to be confirmed by the owner) |
| `secure always_on_vpn_app` / `always_on_vpn_lockdown` | `null` / `0` |
| `global wifi_on` / `mobile_data` | `1` / `0` |
| `system screen_off_timeout` | 600000 |
| Other VPN apps installed | ProtonVPN (`ch.protonvpn.android`), not started by these tests |

Preparation done (no protected setting touched): release build installed with `testing/bench.sh`, probes installed, `testing/lockdown-s20.sh … setup` passed (probe A blocked on every network, firewall on, full tunnel up). Dry run of the `fw-on` checks without lockdown: all 8 network checks passed, and only "lockdown on" failed, as expected.

Results, 22 December 2026, on `f3d4744`, with Always-on VPN and Block connections without VPN turned on by the owner (`always_on_vpn_app = app.adzero`, `always_on_vpn_lockdown = 1`). Each phase is `testing/lockdown-s20.sh RFCN2001MLV 192.168.0.144 <phase>`:

| Phase | What it checks | Result |
|---|---|---|
| `fw-on` | firewall on: A refused (TCP, LAN HTTP); B online (TCP, HTTPS, UDP); ads filtered; DNS works; full tunnel | 9/9 PASS |
| `killed` | AdZero force-stopped: A and B get no TCP, no LAN, no UDP, no DNS (EACCES from Android); no tunnel | 6/6 PASS |
| `restarted` | AdZero relaunched: the `fw-on` checks again | 9/9 PASS |
| `fw-off` | firewall switched off in AdZero, confirmed by the "Firewall is off" banner before any check: A and B online, ads filtered, still the full tunnel | 10/10 PASS |
| extra, after `fw-off` | probe A: `ad.doubleclick.net` resolves to `0.0.0.0`, `example.com` resolves, HTTPS `status=200` | PASS |
| `restore` | probe A's rule removed ("Follows the default for apps without a rule."), firewall off (banner shown) | 2/2 PASS |

Afterwards: protection on, firewall off, lockdown still on, both probes online. Wi-Fi and Private DNS unchanged from the recorded values. VPN settings are left to the owner.

The first `fw-off` attempt failed 2 checks: probe A was still refused. **The cause was the test script, not AdZero.** The script's `tap()` matched only the `text` attribute, and the "Firewall settings" icon is labelled with `content-desc`. So the switch was never flipped, the firewall stayed on, and A was correctly blocked. The firewall screen confirmed it (no "Firewall is off" banner). The script was fixed in three ways:
- `tap()` matches `text` or `content-desc`.
- `fw-off` and `restore` stop unless the banner is shown.
- `restore` clears the rule with "Use the default for apps without a rule" instead of flipping the network switches, which would have left an explicit allow.

One rerun then exited before tapping anything, because AdZero was not on its home screen. The script now presses Back until the home screen shows. It never uses `am start -S`, which would kill the VPN service under lockdown.

Not covered on the S20: lockdown across a network switch (no mobile data), and an interruption by another VPN taking over (ProtonVPN is installed, but it was not started, to keep the phone's other apps out of the test).

## Performance (S20, release build, firewall on, MTU 65535)

Re-measured on `c544886` (after every fix), 22 December 2026, with `testing/bench.sh RFCN2001MLV 192.168.0.144 3`:

| Metric | Target | Result |
|---|---|---|
| CPU per MiB, bulk TCP download, 3 × 64 MiB | ≤ 20 ms/MiB | **9 ms/MiB, met** (1,850 ms for 192 MiB; downloads of 3.9, 4.0 and 4.2 s) |
| Idle CPU, app in the background, 3 × 20 s | ≤ 0.5 % of a core | **0.40–0.45 %, met** (90, 80 and 80 ms) |
| Idle CPU, app in the foreground, right after the transfer | — | 340 ms (1.7 %) |
| PSS, app in the background | ≤ 45 MB | **55 MB, not met** |
| PSS, app in the foreground, right after the transfer | — | 141 MB |

The first measurement, before the last two fixes, is kept below for comparison. The download rate and CPU per MiB depend on the Wi-Fi link, which varies between runs.

Measured from outside the process with `testing/bench.sh` (CPU is `utime + stime` of the app process, which includes the UI).

| Metric | Target | Result |
|---|---|---|
| CPU per MiB, bulk TCP download, 3 × 64 MiB | ≤ 20 ms/MiB | **14 ms/MiB** (2,830 ms for 192 MiB; downloads of 6.9, 6.3 and 4.8 s) |
| Idle CPU, app in the background, 20 s | ≤ 0.5 % of a core | firewall 80–120 ms (0.4–0.6 %); M1 mode on the same phone 30–80 ms (0.15–0.4 %) |
| Idle CPU, app in the foreground, right after the transfer | — | 350 ms (1.75 %) |
| PSS | ≤ 45 MB | **not met:** 68 MB in the background with the firewall on; 112 MB in the foreground right after the transfer |

Notes:
- MTU 1500 is not recorded: the production tunnel's MTU is fixed at 65535, and there is no switch to change it.
- **Idle:** the engine thread used under 10 ms in 20 s. The rest is Kotlin work driven by the phone's own background traffic (new flows, DNS lookups, flow-log writes), not timers. The firewall adds about 0.1–0.3 % of a core over M1.
- **PSS:** the 45 MB target came from the spike, whose process had no UI. The production process holds Compose, Room and the app icons the firewall screens load. After those screens were opened, PSS in M1 mode was 160 MB, so PSS here tracks the UI rather than the engine. Not investigated further in M2.

## Native engine on the host (re-run on `c544886`)

Apple clang, `cmake -S firewall/src/main/cpp -B /tmp/adzfwd-host -DADZ_HOST_TESTS=ON -DADZ_SANITIZE=ON -DCMAKE_BUILD_TYPE=Debug`:

- `adzfwd_host_tests`: 34 passed, 0 failed, under ASan and UBSan.
- `adzfwd_fuzz 500000 7`: exit 0, no sanitizer report (500,000 packets, 500 liveness echoes, 230,952 rejected as malformed).
- Not covered: leak detection (LeakSanitizer is not available with Apple clang), and coverage-guided fuzzing (no libFuzzer). The fuzzer is a seeded mutation loop.

## Bugs found by this validation

- **The app crashed when a firewall session ended while a verdict was on its way** (Galaxy S20, twice: `pthread_mutex_lock called on a destroyed mutex`, then SIGSEGV, both in `nativeVerdict` on the decisions thread). The session freed the native engine while the decisions thread could still call it. Now every `NativeEngine` call after `close()` does nothing (a read-write lock around the free), and the session stops the decisions thread before it frees the engine. `NativeEngineTest.callsAfterCloseDoNothing` covers it.
- **Blocked apps could connect in the tunnel's first moments.** Until `UnderlyingNetwork` first reports, the network type is `NONE`, and `FirewallPolicy.decide` treated `NONE` as matching no network rule, so it allowed every app. A protected socket still reaches the default network then, so a blocked app's first connection got out. It showed up as an intermittent `ALLOWED` row for the blocked probe. An unknown network type now counts as every network (fail closed), a unit test covers it, and `FirewallTest` now probes the blocked app right after the tunnel comes up, with no retry.
- **Release builds crashed** as soon as the firewall started (`UnsatisfiedLinkError` for `nativeCreate`). `CMakeLists.txt` added `jni.c` only `if(EXISTS …)`, a check made once at configure time, and the release tree had been configured before `jni.c` existed. `jni.c` is now always compiled, and the release `.so` exports all 9 JNI functions. Debug builds and every device test were unaffected, because they use the debug build.
- **Lockdown with the firewall off cut every app off** (EACCES), because M1's DNS-only tunnel carries nothing else. Fixed in I5.
- **A mode switch reported ON before the new tunnel was up.** It now reports STARTING until the rebuild is done.
- **A firewall switch made while the tunnel was starting could be missed**, leaving the tunnel in the old mode until the next switch. The watcher dropped the setting's first value instead of comparing it with the mode the tunnel was built for. Found by an intermittent S20 failure, and fixed.
- **Test isolation:** a reinstalled probe can reuse a UID that an earlier test used, so `attributesEveryFlowAndEnforcesThePolicy` now ignores flow-log rows from before it started. The two `ALLOWED` rows it once saw were the reinstalled probe's correct verdicts while it had no rule yet.

## Not covered

- A network switch on the S20 (no mobile data), and IPv6 on the S20 (its Wi-Fi is IPv4 only).
- A forced-fragment test on a device: fragment reassembly is covered by the host tests only.
- Lane E's known limits: IPv6 extension headers, losses that are not counted, the TIME_WAIT timer.
- `FirewallStatus` is not shown in the UI yet.

## Run log

Earlier runs failed and led to the fixes above (in order): a missed mode switch at startup (S20), stale flow-log rows after a reinstall (emulator), the unknown-network gap (emulator), and the crash on a freed engine (S20). Two emulator runs also timed out once on a plain UDP query to 8.8.8.8:53. One of these was in M1 mode, where that traffic does not pass through AdZero at all, so the cause is taken to be the emulator's network. It did not recur.

With all fixes in place, alternating devices:

| Run | Emulator, whole app suite | S20, `FirewallTest` |
|---|---|---|
| 1 | 14/14 | 9/9 (1 skipped), no native crash |
| 2 | 14/14 | 9/9 (1 skipped), no native crash |
| 3 | 14/14 | 9/9 (1 skipped), no native crash |
