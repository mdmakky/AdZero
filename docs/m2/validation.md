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

S20: not run. Samsung asks for the screen-lock PIN to open VPN settings, so this check needs the phone's owner to toggle the two settings.

## Performance (S20, release build, firewall on, MTU 65535)

Measured before the last two fixes (the engine's close lock and the unknown-network rule). Neither touches the per-byte path, and they were not re-measured. Measured from outside the process with `testing/bench.sh` (CPU is `utime + stime` of the app process, which includes the UI).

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
