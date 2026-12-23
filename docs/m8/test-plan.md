# M8 test plan

| Area | Test | Where |
|---|---|---|
| Crypto | round trip; wrong password; changed header, data or iterations; iterations out of range; a plain backup is not taken for encrypted | `BackupCryptoTest` (JVM) |
| Backup compat | existing `BackupCodecTest` corpus still passes | JVM |
| Backup UI | export choice, password mismatch, password prompt on restore | `BackupSectionTest` (emulator) |
| Filters | `\|\|name^` read, options and exceptions skipped | `DomainsTest` (JVM) |
| Rules | `RuleCheck` notes | `RuleCheckTest` (JVM) |
| Lists | duplicate URL and duplicate content refused; overlap counts | `FilterRepositoryTest` (emulator) |
| Release | `assembleRelease` unsigned; `release.sh` unsigned run; `apkcompare.py` on two checkouts | host |

## Manual, on a device (owner or later)
- Encrypted backup on the S20: export, restore with the right and a wrong password; time the key derivation.
- Tile prompt on Android 13 or later.
- Signed release: `scripts/release.sh` with the owner's key, then `apksigner` fingerprint check.
- F-Droid: `fdroid build` on Linux, then `scripts/apkcompare.py` or `apksigcopier compare`.
