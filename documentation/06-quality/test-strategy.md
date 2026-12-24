# Test strategy

## 1. Levels

```mermaid
flowchart TD
    D["Manual device checks<br/>Samsung Galaxy S20, Android 13"]
    I["Instrumented tests on an emulator<br/>real VPN, probe apps, Compose UI: 281 cases"]
    U["JVM unit tests: 253 cases"]
    U --> I --> D
```

| Level | Scope | Tooling |
|---|---|---|
| Unit | Codecs, rules, policies, repositories | JUnit 4 |
| UI component | Each screen in isolation | Compose UI test |
| Integration | Real tunnel, traffic from separate probe applications | Instrumentation, `testing/probe`, `testing/hostservers.py` |
| Device | Vendor behaviour: lockdown, reboot, banking app | `testing/lockdown-s20.sh`, manual |
| Performance | Memory, CPU, latency | `testing/bench.sh`, `dns-latency.sh`, `memspike` |

## 2. Test counts by module

| Module | Unit | Instrumented |
|---|---|---|
| `:app` | 0 | 56 |
| `:core:data` | 62 | 58 |
| `:core:design` | 4 | 0 |
| `:engine` | 99 | 0 |
| `:vpn` | 61 | 0 |
| `:firewall` | 19 | 4 |
| Feature modules | 8 | 163 |
| **Total** | **253** | **281** |

Counts of declared test methods on 2026-12-24.

## 3. Entry and exit criteria

A change may be merged when its targeted tests pass and existing tests of the touched modules pass. A release additionally needs the device checks and the release checklist.

## 4. Rules

- An emulator result is reported as an emulator result.
- Debug-only failure injection is compiled out of the release build.
- A test that could not run is recorded as not run, never as passed.

## 5. Gaps

- No automated continuous integration.
- No code-coverage measurement.
- 32-bit behaviour is checked only at screen level.
