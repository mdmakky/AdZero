# M5 owner decisions after the first S20 measurements (23 December 2026)

These follow the M5 approval in [README.md](README.md). They answer the questions raised by spike S-M, lane LA, lane LB and the S20 measurements in [validation.md](validation.md).

| # | Question | Decision | Where in the code |
|---|---|---|---|
| 1 | D17 memory: candidate C-1 | **Approved.** Check DNS labels with a character loop instead of a regex, with a unit test. | `Domains.isLabel` in `engine/.../Filter.kt`; `DomainsTest` checks it against the old regex. Commit 8521987. |
| 2 | 32-bit-only phones | **Keep them, DNS blocking only.** The firewall and native forwarding are unsupported on them. | `FirewallSupport.available`. The service runs the DNS-only tunnel whatever the setting, and under lockdown. Both firewall switches are disabled with an explanation. The lockdown check tells these phones to turn "Block connections without VPN" off, because there it cuts other apps off. Commit 69978f0. |
| 3 | D19 distribution | **Route A.** Reproducible builds, signed with the owner's offline release key. The key is never committed to the repository or uploaded to CI. | [release-guide.md](release-guide.md). Signing reads only environment variables, and no key material is in the repository. |
| 4 | Outside every schedule window | **With at least one live schedule, the Default profile applies outside the windows. With no schedule, the active profile is left unchanged.** | `Schedules.activeAt` returns no profile when no schedule is live (built in lane LA). |
| 5 | A list download fails during restore | **Keep the list descriptor, disabled.** The restore does not fail as a whole. The UI clearly shows which lists did not download. | `BackupRepository.restore` keeps the row, disabled, with the reason. The Filters screen shows "not downloaded" and "Download failed on …: … This list blocks nothing until it downloads", and never a "list in use" date. |

## Verification required after C-1

1. Measure PSS on the S20 again. It must stay under the 60 MB ceiling.
2. Run the new M5 tests and the migration tests.
3. Run the S20 reboot test.
4. Run the M1–M5 DNS and firewall regression tests.
5. Measure idle CPU again, including samples with the screen off.
6. Keep reporting the upstream DNS ±1 ms budget as NOT PROVEN.

## Merge condition

M5 is merged into `main` only when all of these hold, and only with the owner's explicit approval:

- the S20 maximum PSS is under 60 MB;
- the regression tests pass;
- the reboot test passes.

**If memory is still over the ceiling after optimization, M5 is not merged.**
