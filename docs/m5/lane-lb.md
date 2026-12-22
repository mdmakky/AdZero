# Lane LB: backup and restore

Decisions D9 to D12 as approved. This note records what was built and the choices made inside them.

## Pieces

| File | What |
|---|---|
| `core/data/.../Backup.kt` | Task 0 model. Unchanged. |
| `core/data/.../BackupCodec.kt` | `write(Backup): String` and `parse(ByteArray): Backup`. `parse` throws `BackupException(errors)`. |
| `core/data/.../BackupDao.kt` | Snapshot reads and `replace(backup, downloads)`, one `@Transaction`. |
| `core/data/.../BackupRepository.kt` | `snapshot()`, `export(uri)`, `read(uri)`, `restore(backup): Restored`. |
| `feature/settings/.../BackupSection.kt` | Export and restore rows, the warning, summary, error and result dialogs. `BackupPrompt` is the state the caller passes in. |

## File format (version 1)

One UTF-8 JSON object, pretty-printed: `format` (`"adzero-backup"`), `version`, `createdAt`, `app`, `settings`,
`rules`, `lists`, `profiles`, `appRules`, `domainRules`, `rewardApps`, `schedules`. App rules carry a `mask`
(the four `Mask` bits) and the package name, never a UID. Profile and schedule ids are written as they are; a
restore replaces everything, so they cannot collide.

## Validation (all before any write)

Size at most 1 MB (the stream read stops one byte over). Strict UTF-8, no BOM. A pre-pass rejects duplicate keys
and nesting deeper than 8, because Android's `org.json` keeps the last duplicate and recurses without a limit.
Then `org.json`, with no text after the object. `format` must match; `version` above 1 gets its own message
("made by a newer AdZero"). Every object must have exactly its known keys. Types are strict: no numbers as
strings, no fractions, no `null` except a list's `url`. Enums must be known. Ranges: masks within the known bits
(an app rule needs at least one), days 0..127, minutes 0..1439, update interval 1..8784 hours. Domains go
through `Domains.normalize`; package names match Android syntax; list URLs must be HTTPS. Every `profileId` and
`activeProfileId` must name a profile in the file; exactly one profile 1; no duplicates (rules by domain, app
and domain rules by profile and key, reward apps by package, profiles and schedules by id, lists by URL); at most
one default list. Caps: 10,000 rows per table, 100 lists, 64 profiles, 1,000 schedules. All problems are
collected, up to 20 shown.

## Apply

1. `BackupDao.replace` in one transaction: delete rules, lists other than 1, profiles other than 1, app rules,
   domain rules, reward choices and schedules; update list 1's enabled flag and profile 1's fields; insert the
   rest; insert URL lists as disabled, empty descriptors.
2. One DataStore `edit` with the `BackupSettings` keys, and `manualProfileUntil = 0` (the hold referred to the
   replaced profiles). `onboardingComplete` and `protectionWanted` are never written (B3). If this edit fails,
   the database stays restored and `Restored.settingsSaved` is false; the UI says so.
3. After the commit, in the repository's own scope, one after another: delete the files of the removed lists,
   then `FilterRepository.update(id)` for each URL list and enable it if the backup had it on.

## Choices to check

- **A failed download keeps the list**, disabled, with `lastError = DOWNLOAD_FAILED`. This follows test-plan B7
  and research Q4 ("never silently dropped"). It differs from adding a list by hand, where a failed download
  leaves no list. Alternative, if the brief's wording should win: download with `addPreset` after the commit and
  drop failures (the user loses the list from their backup without seeing it in the list screen).
- **Lists imported from a file are skipped**, not restored as empty rows. The summary dialog counts them before
  the restore, and the result dialog names them ("Import these files again"). An empty row could be enabled and
  would block nothing, with no way to update it.
- **Downloads are in memory.** If the process dies before they finish, those lists stay disabled and empty until
  the user taps update. Marked `ponytail:` in the code.
- The bundled list keeps its file and validators; only its enabled flag comes from the backup.

## Tests

- JVM `BackupCodecTest`: round trip, top-level keys, excluded words absent from the text, the corpus
  (`core/data/src/test/resources/backup/`, 48 files: one valid base, 47 malformed, each with the message it must
  produce), the 1 MB + 1 byte file and 10,001 rules (generated in the test), several problems reported at once.
- Device `BackupRepositoryTest` (B1 to B7 except a successful download): export then restore on a fresh install,
  with logs, statistics, ad sessions and an allowance seeded and their markers absent from the file; full
  replacement keeping ids 1 and removing old list files; onboarding and protection untouched; an injected
  failure (duplicate schedule id, the last insert) leaves database and settings equal; the whole corpus
  refused by the platform's `org.json` with no change.
- Device `BackupSectionTest` (`feature/settings`): warning before export, summary before restore, error list,
  result.
- Not covered: a successful download after restore (needs an HTTPS server the app trusts; `FilterRepository`'s
  client cannot be injected). B4 (UIDs on a new install) follows from package-name keys; no device test.
