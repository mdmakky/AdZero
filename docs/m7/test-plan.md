# M7 test plan

Targeted only (owner rule): no full regression or benchmark cycle.

| Area | Test |
|---|---|
| DoT framing and pooling | JVM: `DotUpstreamTest` against a local plain socket server (TLS wrapper swapped out) |
| Fallback | JVM: `FallbackUpstreamTest`: primary fails → fallback answers, cooldown, both fail → error, never another path |
| Resolver codec and validation | JVM: `ResolverTest` (presets, custom DoH/DoT, bad input) |
| Automation precedence and hold | JVM: `AutomationTest`; device: `ScheduleRepositoryTest` still passes |
| Migration v6 → v7 | Device: `MigrationTest` (existing, plus v6 rows survive) |
| Health assessment | JVM: `ProtectionHealthTest` (never "protected" with a gap) |
| Screens | Compose tests for the Encrypted DNS and health screens |
| Build | `assembleDebug` |

## Remaining device checks (manual)

- Custom DoT to a real resolver on the S20 and through a network switch.
- The Quick Settings tile on Android 13 (S20) and 15 (emulator): tap when consent is missing, after another VPN took over, and the lock screen.
- Automation on a real phone: screen off for a few minutes in Doze, and a Wi-Fi to mobile switch.
- Memory and CPU are not re-measured. The M5 figures stand: highest PSS 52.3 MB (60 MB ceiling, the 45 MB target is not met), screen-on idle CPU 0.233%, screen-off not fully met.
