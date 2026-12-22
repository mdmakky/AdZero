# Lane LU: scheduled list updates (notes)

Branch `m5/lu`, from `m5/main` at `67a6bcc`. Decisions D2, D3 and D4 as approved.

## What was built

| Task | Piece | Where |
|---|---|---|
| LU-1 | `ListFetch.fetch`: conditional GET (`If-None-Match`, `If-Modified-Since`). 304 gives `NotModified`. 200 streams into a temp file in the list directory and returns its SHA-256 and the validators. 4xx/5xx, a timeout, the 32 MB cap (by `Content-Length` and by bytes read) and a body shorter than its `Content-Length` throw and leave no file. `ListFetch.copy` is the one copy loop, also used by `stage()`. | `engine/.../ListFetch.kt` |
| LU-2 | `FilterRepository.update(id, acceptSmaller = false)`. One `Mutex` for every update, manual or from the job. Validators are sent only if the list file exists. 304, or the same SHA-256 as the file in use: `setChecked` only, so nothing is compiled. Otherwise the file is counted, refused under 50 % of the current count (`ImportError.SHRANK`, D4), then installed with `replaceContent`. Every attempt records `checkedAt`; a failure records `lastError` and keeps the list. `acceptSmaller` skips only the 50 % rule, for that one call. `ListUpdater.updateAll()` is the job's pass over enabled URL lists and never accepts a smaller list. | `core/data/.../FilterRepository.kt`, `ListUpdater.kt` |
| LU-3 | `ListUpdateJob` with job ID 2 (the watchdog is 1). `sync(context, settings)` cancels the job while the switch is off. Otherwise: periodic every `updateIntervalHours`, persisted, `NETWORK_TYPE_UNMETERED` when "Wi-Fi only" is on, else `NETWORK_TYPE_ANY`, battery not low. It schedules again only when the interval, network type or flags differ, because scheduling again restarts the period. `onStopJob` cancels the pass, which waits for the next period. | `vpn/.../ListUpdateJob.kt`, manifest |
| LU-4 | Filters screen. An "Automatic updates" section after the rules: the switch (off by default), "Every day" or "Every week" (weekly is the default), and "Wi-Fi only". Each URL list shows its last check. "Up to date" appears only when the last check succeeded. A failure says so and names the date of the list in use. After `SHRANK`, the row offers "Use the smaller list", behind a confirmation dialog. | `feature/filters/**` |

## Facts found

- **raw.githubusercontent.com** (one `curl -sI` of the StevenBlack hosts URL, 2026-12-22) returns a strong `ETag` (a quoted SHA-256 hex string). It sends **no `Last-Modified`**. It also sends `cache-control: max-age=300`, `vary: Authorization,Accept-Encoding` and `content-length`. Not checked: whether it answers `If-None-Match` with 304 (that would need a second request), and whether the ETag differs for a gzip response, which OkHttp requests transparently. Without validators the design still works: it then downloads, compares SHA-256 and skips the compile.
- **Truncated body:** in `ListFetchTest`, OkHttp did not throw for a body cut short with `Content-Length` set. `ListFetch` checks the bytes written against `Content-Length` itself. When OkHttp unzips a gzip body the length is unknown (-1), so the check is skipped.

## LP-3: kept as is (on purpose)

`stage()` and `update()` still count with `DomainSet.of(...).size`. A unique count needs the hashes, either sorted or in a hash set. `DomainSet.of` already uses the smallest structure for that (`LongArray`). The only saving would be its final `copyOf` (8 bytes × N), and that needs a change in `Filter.kt`, which this lane must not touch. Most of the cost is `Domains.normalize` (the regex, C-1). Any count pays that cost, including a plain line count of valid domains. Instead, the update path skips the count completely when the download's SHA-256 equals the file in use. That is the common case for a weekly check of an unchanged list. Revisit after C-1: an `engine` function `DomainSet.count(seq)` that sorts in place and does not copy would save the final copy.

## Limits (deliberate)

- Same SHA-256 but new validators: the old validators stay (`setChecked` does not write them). The next check downloads again and compiles nothing. A DAO method `setChecked(id, at, error, etag, lastModified)` fixes it, but `Database.kt` belongs to Task 0.
- Lists added with `add*` get no SHA-256 or validators, so their first update compiles once. The same happens for the bundled default list, which has no file until its first update.
- `onStopJob` returns `false`, so an interrupted pass waits for the next period (the architecture says the same).
- The count during an update does not take LP's `compileLock`. A tunnel-start compile and an update count can overlap; two updates cannot.

## Integration hooks (I5 / LA)

`ListUpdateJob.sync(context, settings.settings.first())` is idempotent and cheap. It must be called from:
1. `RestoreReceiver` (lane LA) on `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`. Persisted jobs normally survive both; this call is a safety net.
2. After `BackupRepository.apply`, because a restore can change `autoUpdate` and the interval.
3. Already wired: `FiltersViewModel` calls it after each of the three settings changes.

## Tests

- `:engine:test` `ListFetchTest`: 8 tests (304, 200 with and without validators, 404 and 500, timeout, oversize by length and by stream, truncated body, copy).
- `:core:data` device `ListUpdaterTest`: 8 tests. Covers U1–U4 and U8, the 50 % rule and its boundary, the accept path, and the job pass skipping disabled and file lists. A failed or refused update keeps the old file, the row and the compiled filter, checked with `FilterRepository.compiles`.
- `:feature:filters` device `FiltersScreenTest`: 5 new tests (U5, "up to date" only after success, the shrink action with its confirmation, the default-off switch, the interval and Wi-Fi only).
- `:app` device `ListUpdateJobTest`: 1 test (U6, scheduling follows the settings). Not run here: the forced run with `cmd jobscheduler run -f app.adzero 2` and the `dumpsys jobscheduler` check, U7 (lookups during a forced update) and U10 (lockdown). Those are for I5.
