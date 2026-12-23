package app.adzero.engine

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * A time window in which [profileId] should be active; mirrors `:core:data`'s `ProfileSchedule`.
 * @param days one bit per weekday, Monday = bit 0 … Sunday = bit 6. The bit names the day the window starts.
 * @param startMinute minutes after local midnight, 0..1439. [endMinute] < [startMinute] crosses midnight;
 *   [endMinute] == [startMinute] is an empty window and never active.
 */
data class ScheduleWindow(
    val id: Long,
    val profileId: Long,
    val days: Int,
    val startMinute: Int,
    val endMinute: Int,
    val enabled: Boolean = true,
)

/**
 * @param profileId the profile to switch to now, or null to leave the current one: no live schedule exists,
 *   or a manual choice still holds (D6).
 * @param nextBoundary the next instant at which the scheduled profile changes; null when no live schedule exists.
 */
data class ScheduleState(val profileId: Long?, val nextBoundary: Instant?)

/** "Which profile now", computed from scratch at every trigger, so late, duplicate or missed alarms converge. */
object Schedules {
    const val ALL_DAYS = 0b111_1111

    /**
     * Rules (docs/m5/lane-la.md "Resolution rules"):
     * - Disabled schedules, an empty day mask and empty windows are ignored. None left: `ScheduleState(null, null)`.
     * - Inside a window its profile applies; where windows overlap, the higher [ScheduleWindow.id] (created later) wins.
     * - Outside every window [outside] (the Default profile) applies.
     * - Local times come from [now]'s zone. A time inside a DST gap means the end of the gap; a time inside a
     *   repeated hour means its first occurrence, so the window runs once.
     * - While `now < manualUntil` (wall clock ms) a manual choice holds and [ScheduleState.profileId] is null.
     */
    fun activeAt(schedules: List<ScheduleWindow>, manualUntil: Long, now: ZonedDateTime, outside: Long): ScheduleState {
        val live = schedules.filter {
            it.enabled && it.days and ALL_DAYS != 0 && it.startMinute != it.endMinute &&
                it.startMinute in 0 until MINUTES_PER_DAY && it.endMinute in 0 until MINUTES_PER_DAY
        }
        if (live.isEmpty()) return ScheduleState(null, null)
        val zone = now.zone
        val today = now.toLocalDate()
        // Yesterday for windows that cross midnight; a week and a day ahead so every weekly window has a next start.
        val windows = live.flatMap { s ->
            (-1L..8L).map(today::plusDays).filter { s.days shr (it.dayOfWeek.value - 1) and 1 == 1 }.map { day ->
                val endDay = if (s.endMinute < s.startMinute) day.plusDays(1) else day
                Occurrence(s.id, s.profileId, instant(day, s.startMinute, zone), instant(endDay, s.endMinute, zone))
            }
        }
        fun profileAt(t: Instant) = windows.filter { t >= it.start && t < it.end }.maxByOrNull { it.id }?.profileId ?: outside
        val t = now.toInstant()
        val current = profileAt(t)
        val boundaries = windows.flatMap { listOf(it.start, it.end) }.filter { it > t }.sorted()
        // A boundary where nothing changes (two adjacent windows of one profile) would end a manual hold too early.
        val next = boundaries.firstOrNull { profileAt(it) != current } ?: boundaries.firstOrNull()
        return ScheduleState(current.takeUnless { t.toEpochMilli() < manualUntil }, next)
    }

    private class Occurrence(val id: Long, val profileId: Long, val start: Instant, val end: Instant)

    private const val MINUTES_PER_DAY = 24 * 60

    private fun instant(day: LocalDate, minute: Int, zone: ZoneId): Instant {
        val local = day.atTime(minute / 60, minute % 60)
        val rules = zone.rules
        // atZone() would shift a gap time by the gap's length (02:30 to 03:30); the window starts when the gap ends.
        return if (rules.getValidOffsets(local).isEmpty()) rules.getTransition(local).instant else local.atZone(zone).toInstant()
    }
}
