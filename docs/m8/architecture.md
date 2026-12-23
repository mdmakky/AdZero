# M8 architecture

## 1. Encrypted backup
- **`core:data/BackupCrypto` (new, pure JVM):**
  - `encrypt(json, password)` and `decrypt(bytes, password)`, plus `isEncrypted(bytes)`.
  - Envelope: a JSON object with `format: "adzero-backup-encrypted"`, `version: 1`, `kdf`, `iterations`, `salt`, `cipher`, `iv`, and `data` (base64 of ciphertext plus tag).
  - The plaintext is exactly the M5 `BackupCodec` JSON, so every check, cap and compatibility rule is reused.
- **`BackupRepository`:**
  - `export(uri, password?)`.
  - `read(uri)` returns `Plain(backup)` or `Locked(bytes)`; `unlock(bytes, password)` returns the backup or throws `BackupException`.
  - The password is a `CharArray`, wiped after use and never stored.
  - Restore is unchanged: one Room transaction, then one DataStore edit.
- **UI (`BackupSection`):**
  - Export asks: encrypted (password twice, at least 8 characters) or unencrypted (the old warning).
  - Restore of a locked file asks for the password, then shows the same preview. The preview now also lists automation rules and the resolvers, and says everything listed is replaced.

## 2. Community filters
- **`Domains.fromHostsLine`** also reads `||name^` (adblock basic rule). Lines with options (`$`), exceptions (`@@`) or paths are skipped.
- **`ImportError.DUPLICATE`:** `FilterRepository.add` refuses a URL that is already a list, or content whose SHA-256 equals a list in use. The new list's SHA-256 is stored when it is added (`Blocklist.sha256`), not only on update.
- **`RuleCheck` (engine):** notes on the user's own rules from the compiled filter:
  - `ALREADY_LISTED`: a block rule the lists already cover.
  - `ALLOWS_THREAT`: an allow rule a malware list covers.
  - `OVERRIDES_PARENT`: a rule under a rule of the other kind.
  - Computed on the existing compiled sets via a new `Filter.listed(domain)`; no extra memory.
- **`FilterRepository.overlap()`:** on request, for each enabled list, how many of its names other enabled lists already cover. It builds one temporary `DomainSet` (8 bytes per name) per list. Nothing runs in the background.
- **Catalog:** `BlocklistPreset` gains `size`; three HaGeZi presets added. The Filters screen gains a coverage and false-positive note.

## 3 and 4. Build and release
- `gradle/verification-metadata.xml`: SHA-256 for every resolved artifact.
- `app/build.gradle.kts`: `versionName` is the single source; `versionCode = major*10000 + minor*1000 + patch` (keeps `0.5.0` = 5000; minor ≤ 9, patch ≤ 999).
- `scripts/release.sh`:
  - Requires a clean tree and builds `assembleRelease` with `--no-configuration-cache`. Signed when `ADZERO_KEYSTORE` is set, unsigned otherwise.
  - Runs `apksigner verify`, prints the certificate digest, copies to `release/AdZero-<version>.apk` and writes `SHA256SUMS`.
- `scripts/apkcompare.py`: compares two APKs after removing the APK Signing Block, with no dependency; this is the check `apksigcopier compare` does.
- `release/` is git-ignored.

## 5. Polish
- Onboarding page 4 "What AdZero asks for": VPN connection, Usage access (optional), Quick Settings tiles (optional).
- On Android 13 and later, Settings has "Add Quick Settings tile" (`requestAddTileService`); below that, an instruction.
