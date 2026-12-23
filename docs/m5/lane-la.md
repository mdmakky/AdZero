# Lane LA: time-based profile automation

Decisions D5 to D8 as approved, with the three conditions of spike S-A. This note records what was built and the
choices made inside them.

## Pieces

| File | What |
|---|---|
| `engine/.../Schedule.kt` | `ScheduleWindow`, `ScheduleState(profileId?, nextBoundary?)`, `Schedules.activeAt(schedules, manualUntil, now: ZonedDateTime, outside)`. Pure JVM, `java.time`. |
| `core/data/.../Schedule.kt` | Entity and DAO unchanged (schema v5). `ScheduleRepository` gains `anyLive`, `state(now)`, `apply(now)`; `put` and `delete` end a manual hold. |
| `core/data/.../ProfileRepository.kt` | `setActive(id, manual = true)` writes `manualProfileUntil` = next boundary (0 with no live schedule), then the profile. The tile and the app use the default, so both hold. |
| `vpn/.../ScheduleReceiver.kt` | `ScheduleReceiver` (the alarm) and `ScheduleAlarm`: `sync()` = `apply()` then arm; `follow()` is the service hook; `armed(context)` for tests. |
| `vpn/.../RestoreReceiver.kt` | Adds `TIME_SET` and `TIMEZONE_CHANGED`; every action calls `sync()`; only boot and update call `protection.restore()`. |
| `vpn/.../AdZeroVpnService.kt` | One line in the tunnel scope: `launch { schedule.follow() }`. |
| `feature/firewall/.../ScheduleScreen.kt` | `SchedulesScreen`, its add/edit dialog, `SchedulesLink`, `ScheduleTags`. |

## Alarm (change from architecture.md)

`AlarmManager.setAndAllowWhileIdle(RTC_WAKEUP, nextBoundary, pendingIntent)`, not `setWindow(…, 10 min)`. Still
inexact, still no exact-alarm permission, so D5 holds. Reason (spike S-A): in deep Doze `setWindow` waited for an
idle exit (more than 10 min); the while-idle alarm fired 1.5 to 2.6 min late. Quota is 72 per hour; one alarm per
boundary. One `PendingIntent` (request code 0); each sync replaces it, or cancels it when there is no live schedule.

## Triggers

Every trigger runs `ScheduleAlarm.sync()`: compute from scratch, switch if needed, arm the next boundary. Never
"apply the next step", so late, duplicate and missed alarms converge.

| Trigger | Where |
|---|---|
| Alarm | `ScheduleReceiver` (never starts the VPN) |
| Tunnel start (and each rebuild) | `follow()` in the service |
| Screen on | `follow()`: a runtime `ACTION_SCREEN_ON` receiver, registered only while `anyLive` is true |
| Boot, app update, `TIME_SET`, `TIMEZONE_CHANGED` | `RestoreReceiver` |
| Schedule edit | the editor's caller (integration) |

The work per trigger is one table read, one settings read and at most one settings write.

## Resolution rules (`Schedules.activeAt`)

- **Live schedules**: enabled, at least one day bit, start ≠ end, both minutes in 0..1439. The rest are ignored.
  No live schedule: `profileId = null` (leave the current profile), no boundary, no alarm, no screen-on receiver.
- **Day bit** names the day the window starts. `endMinute < startMinute` crosses midnight into the next day.
- **Overlap**: the schedule with the higher id (created later) wins for the whole overlap.
- **Outside every window**: the Default profile (id 1). See the open question below.
- **DST gap**: a local time that does not exist means the end of the gap (Berlin 02:30 on 29 March is 03:00). A
  window wholly inside the gap does not run that day.
- **DST repeated hour**: a local time means its first occurrence, so a window runs once.
- **Time zone**: local times are read in the zone of `now`. A zone change moves every boundary; `TIMEZONE_CHANGED`
  re-arms.
- **Next boundary**: the next start or end at which the scheduled profile changes. A boundary between two adjacent
  windows of one profile is skipped, so a manual hold does not end there. If no change lies within 8 days (all
  windows the same profile and contiguous), the next raw start or end.
- **Manual hold (D6)**: while `now < manualProfileUntil`, `profileId = null`. A manual choice records the next
  boundary; the scheduler's own switch writes `activeProfileId` directly and never sets a hold. After the boundary,
  the next trigger applies the schedule, even if the alarm was missed.
- **Editing a schedule** (put or delete) ends a hold, because the hold was until a boundary of the old schedules.
  The caller's `sync()` then applies the new schedules at once.

## Open question for the owner: outside every window

Built: **outside every window the Default profile applies**, but only while at least one live schedule exists.
With no schedules nothing ever switches. So "Work, weekdays 09:00 to 17:00" means Work during the window and
Default otherwise; a manual choice of Home at 18:00 holds until 09:00.

Why: it is stateless, so the pure function decides from `now` alone and missed boundaries converge. The
alternative, "at a window end return to the profile that was on before", needs remembered state that a missed
alarm, a reboot or a manual switch inside the window can make wrong. Second alternative: "outside every window,
leave the profile alone" (schedules only switch at starts). That keeps a manual choice indefinitely but means a
window never ends visibly. A third option is a user-picked "otherwise" profile (one setting); not built.

Please confirm Default, or pick one of the alternatives.

## Choices to check

- The screen-on hook needs the tunnel (the service's runtime receiver). With protection off, profiles do nothing
  (research Q3) and the alarm still writes the right profile, so the next tunnel starts with it.
- Deleting a profile cascades to its schedules without a `sync()`; the stale alarm fires once and cancels itself.
- A restore that replaces schedules (lane LB) needs a `sync()` afterwards; otherwise the next trigger re-arms.
- The editor allows every profile, including Default (useful inside an overlap).

## Tests

| Test | Where | Result |
|---|---|---|
| `ScheduleTest` (2 JUnit tests: a 35-row table, a week of boundaries across a DST change) | `:engine` JVM | 2/2 |
| `ScheduleRepositoryTest` (CRUD, cascade, apply without a hold, no schedules, manual hold until the boundary) | `:core:data` emulator | 5/5 |
| `ProfilesTest.aScheduleAlarmSwitchesTheProfileWithoutANewTunnel` (A3) | `:app` emulator | pass: boundary 03:30, switched at 03:30:03, same tunnel, never restarted |
| `ScheduleScreenTest` (9: empty state, row as one switch, toggle, next day, add, validation, edit, delete, 200 % font) | `:feature:firewall` emulator | 9/9 |

Not tested: a real reboot; `TIME_SET` and `TIMEZONE_CHANGED` end to end (delivery shown in spike S-A); the S20
run with a boundary 2 to 3 min ahead (I5).
