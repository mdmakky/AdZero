# M8: Privacy ecosystem and official release

Branch `m8/main`, from `main` at `9c556d6` (M7 merge). Database stays at version 7: M8 needs no schema change.

| # | Feature | Summary |
|---|---|---|
| 1 | Encrypted backup | Optional password-protected backup (PBKDF2-HMAC-SHA256 to AES-256-GCM) around the existing M5 JSON. Restore asks for the password, then shows the same preview, then replaces in one transaction. Plain M5 to M7 backups still restore. |
| 2 | Community filters | More vetted catalog sources with licence, size and false-positive notes. Adblock-style `\|\|name^` lines are read. A list already added (same address or same content) is refused. Your own rules are checked against the lists. The overlap between lists is shown on request. |
| 3 | Reproducible builds | Gradle dependency verification (SHA-256 of every artifact), a pinned toolchain, and a script that compares a published APK with a local build apart from its signature. |
| 4 | Release system | `versionCode` derived from `versionName`, a release script (signed or unsigned, apksigner check, SHA-256), release notes, installation and upgrade guide, an F-Droid metadata draft. |
| 5 | Polish | Onboarding page on permissions (VPN, Usage access, tiles), a Quick Settings tile prompt on Android 13 and later, clearer backup and filter messages. |

Documents: [research](research.md), [architecture](architecture.md), [execution plan](execution-plan.md), [test plan](test-plan.md), [risks](risks.md). Owner-facing release steps: [release.md](release.md).

## Owner decisions carried forward
- **D18 versioning:** stay on 0.x until the owner calls 1.0. M8 is `0.8.0` (code 8000). Moving to `1.0.0` is a one-line change in `app/build.gradle.kts`.
- **D19 F-Droid signing:** route A (developer-signed, reproducible) is still recommended. It is not verified on F-Droid's Linux build server.
- **D14 release key:** only the owner creates and holds it. Engineering never sees it.
