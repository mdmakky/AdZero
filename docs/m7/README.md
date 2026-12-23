# M7 Advanced Protection

Branch `m7/main`, from `main` at 443444d (M6 merged). Database v6 at the start.

| Doc | Contents |
|---|---|
| [research.md](research.md) | Code and platform findings, threat-list licences |
| [architecture.md](architecture.md) | How each feature fits the existing engine |
| [execution-plan.md](execution-plan.md) | Order and commits |
| [test-plan.md](test-plan.md) | Targeted tests and the remaining device checks |
| [risks.md](risks.md) | Risks and limitations |

Features: advanced encrypted DNS (custom DoH and DoT, primary and fallback, health), smart firewall automation, threat intelligence, Quick Settings tiles, and a protection health overview.

## Status (m7/main)

All five features are implemented, one commit each after the docs:
- `58ac25d` DoT and fallback engine
- `3ab1164` Encrypted DNS app side
- `604c353` Quick Settings tiles
- `3444f42` automation (database v7)
- `e62ed41` threat intelligence
- `8318cbe` protection health

**Checked, targeted only:**
- JVM tests:
  - engine (`ResolverTest`, `AutomationTest`, the DoH tests)
  - `:core:data` (`BackupCodecTest` with resolvers and automation)
  - `:vpn` (`ProtectionHealthTest`, `NetChecksTest`)
  - `:feature:network`, `:app`, `:firewall`
- Emulator:
  - `MigrationTest` (v6 to v7)
  - `ScheduleRepositoryTest` (automation and hold), `ProfileRepositoryTest`, `BackupRepositoryTest`, `FilterRepositoryTest` (listed-in, presets)
  - Filters, Settings (`EncryptedDnsScreenTest`) and Network/health UI tests
  - `DetailScreensTest`
- Manual run on the emulator:
  - Protection tile off and on, with the firewall tile following
  - Cloudflare DoT answering
  - A bad custom DoH explained ("HTTP 405")
  - Custom DoT `dns.google` checked and saved as the fallback
  - The health overview showing "Protected, with gaps" with no threat list on

**Not run:** a full regression and the memory and CPU benchmarks (owner rule). The M5 figures stand: highest PSS 52.3 MB (60 MB ceiling, the 45 MB target is not met), screen-on idle CPU 0.233%, screen-off not fully met, upstream DNS ±1 ms not proven. The larger threat lists (TIF medium, Phishing.Database) will raise memory when turned on; they are opt-in and unmeasured.

**Remaining device checks:** see [test-plan.md](test-plan.md). Specifically:
- DoT and fallback failover on the S20 through a network switch
- The tiles on Android 13
- Automation over a long screen-off in Doze, and a Wi-Fi to mobile switch
- Memory with TIF medium or Phishing.Database on
