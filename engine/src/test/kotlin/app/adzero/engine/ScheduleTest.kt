package app.adzero.engine

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** Table tests for [Schedules.activeAt] (test-plan A1, A2, A5). 2026-03-02 is a Monday. */
class ScheduleTest {
    private class Case(
        val name: String,
        val schedules: List<ScheduleWindow>,
        val now: String,
        val profile: Long?,
        val next: String?,
        val zone: String = BERLIN,
        val manualUntil: String? = null,
    )

    private val workdays = listOf(w(1, 2, WEEKDAYS, "09:00", "17:00"))

    private val cases = listOf(
        // Inside, outside, edges
        Case("inside", workdays, "2026-03-02T10:00+01:00", 2, "2026-03-02T17:00+01:00"),
        Case("start is inclusive", workdays, "2026-03-02T09:00+01:00", 2, "2026-03-02T17:00+01:00"),
        Case("end is exclusive", workdays, "2026-03-02T17:00+01:00", DEFAULT, "2026-03-03T09:00+01:00"),
        Case("outside: Default", workdays, "2026-03-02T18:00+01:00", DEFAULT, "2026-03-03T09:00+01:00"),
        Case("weekend: Default until Monday", workdays, "2026-03-07T10:00+01:00", DEFAULT, "2026-03-09T09:00+01:00"),
        // Overlap: the higher id wins
        Case(
            "overlap: later schedule wins", listOf(w(1, 2, WEEKDAYS, "09:00", "17:00"), w(2, 3, WEEKDAYS, "12:00", "13:00")),
            "2026-03-02T12:30+01:00", 3, "2026-03-02T13:00+01:00",
        ),
        Case(
            "overlap: before the inner window", listOf(w(1, 2, WEEKDAYS, "09:00", "17:00"), w(2, 3, WEEKDAYS, "12:00", "13:00")),
            "2026-03-02T11:00+01:00", 2, "2026-03-02T12:00+01:00",
        ),
        Case(
            "overlap: higher id wins though the other started later; no-op boundaries skipped",
            listOf(w(5, 4, MON, "09:00", "17:00"), w(2, 3, MON, "12:00", "13:00")),
            "2026-03-02T12:30+01:00", 4, "2026-03-02T17:00+01:00",
        ),
        Case(
            "adjacent windows of one profile: one boundary", listOf(w(1, 2, MON, "09:00", "12:00"), w(2, 2, MON, "12:00", "17:00")),
            "2026-03-02T10:00+01:00", 2, "2026-03-02T17:00+01:00",
        ),
        // Across midnight: the day bit names the start day
        Case("midnight: after midnight", listOf(w(1, 2, FRI, "22:00", "06:00")), "2026-03-07T03:00+01:00", 2, "2026-03-07T06:00+01:00"),
        Case("midnight: Thursday night is not Friday's", listOf(w(1, 2, FRI, "22:00", "06:00")), "2026-03-06T03:00+01:00", DEFAULT, "2026-03-06T22:00+01:00"),
        Case("midnight: Saturday bit not set", listOf(w(1, 2, FRI, "22:00", "06:00")), "2026-03-07T22:30+01:00", DEFAULT, "2026-03-13T22:00+01:00"),
        Case("midnight: Sunday into Monday", listOf(w(1, 2, SUN, "23:00", "01:00")), "2026-03-02T00:30+01:00", 2, "2026-03-02T01:00+01:00"),
        // DST forward: Berlin 2026-03-29 02:00 -> 03:00, New York 2026-03-08 02:00 -> 03:00
        Case("DST gap: start in the gap means the gap end", listOf(w(1, 2, SUN, "02:30", "04:00")), "2026-03-29T01:59+01:00", DEFAULT, "2026-03-29T03:00+02:00"),
        Case("DST gap: after the gap", listOf(w(1, 2, SUN, "02:30", "04:00")), "2026-03-29T03:10+02:00", 2, "2026-03-29T04:00+02:00"),
        Case(
            "DST gap: a window wholly in the gap never runs", listOf(w(1, 2, SUN, "02:00", "03:00")),
            "2026-03-08T01:59-05:00", DEFAULT, "2026-03-15T02:00-04:00", zone = NEW_YORK,
        ),
        Case(
            "DST gap: end in the gap means the gap end", listOf(w(1, 2, SUN, "01:30", "02:30")),
            "2026-03-08T01:45-05:00", 2, "2026-03-08T03:00-04:00", zone = NEW_YORK,
        ),
        // DST back: Berlin 2026-10-25 03:00 -> 02:00, New York 2026-11-01 02:00 -> 01:00
        Case("DST repeat: first pass is inside", listOf(w(1, 2, SUN, "02:00", "02:30")), "2026-10-25T02:15+02:00", 2, "2026-10-25T02:30+02:00"),
        Case("DST repeat: second pass is not", listOf(w(1, 2, SUN, "02:00", "02:30")), "2026-10-25T02:15+01:00", DEFAULT, "2026-11-01T02:00+01:00"),
        Case(
            "DST repeat: New York first pass", listOf(w(1, 2, SUN, "01:00", "01:30")),
            "2026-11-01T01:10-04:00", 2, "2026-11-01T01:30-04:00", zone = NEW_YORK,
        ),
        Case(
            "DST repeat: New York second pass", listOf(w(1, 2, SUN, "01:00", "01:30")),
            "2026-11-01T01:10-05:00", DEFAULT, "2026-11-08T01:00-05:00", zone = NEW_YORK,
        ),
        Case(
            "DST repeat: a long window spans the repeated hour once", listOf(w(1, 2, SUN, "00:00", "04:00")),
            "2026-11-01T01:10-05:00", 2, "2026-11-01T04:00-05:00", zone = NEW_YORK,
        ),
        // Time-zone change: one instant, two zones
        Case("zone: Dhaka 11:00 is inside", workdays, "2026-03-02T11:00+06:00", 2, "2026-03-02T17:00+06:00", zone = DHAKA),
        Case("zone: the same instant in Berlin (06:00) is outside", workdays, "2026-03-02T06:00+01:00", DEFAULT, "2026-03-02T09:00+01:00"),
        // Ignored schedules
        Case("no schedules", emptyList(), "2026-03-02T10:00+01:00", null, null),
        Case("disabled only", listOf(w(1, 2, ALL, "09:00", "17:00", enabled = false)), "2026-03-02T10:00+01:00", null, null),
        Case(
            "disabled is ignored in an overlap", listOf(workdays[0], w(9, 3, ALL, "00:00", "23:59", enabled = false)),
            "2026-03-02T10:00+01:00", 2, "2026-03-02T17:00+01:00",
        ),
        Case("empty day mask", listOf(w(1, 2, 0, "09:00", "17:00")), "2026-03-02T10:00+01:00", null, null),
        Case("start equals end", listOf(w(1, 2, ALL, "09:00", "09:00")), "2026-03-02T10:00+01:00", null, null),
        // Manual hold (D6)
        Case("manual: holds before the boundary", workdays, "2026-03-02T10:00+01:00", null, "2026-03-02T17:00+01:00", manualUntil = "2026-03-02T17:00+01:00"),
        Case("manual: ends at the boundary", workdays, "2026-03-02T17:00+01:00", DEFAULT, "2026-03-03T09:00+01:00", manualUntil = "2026-03-02T17:00+01:00"),
        Case("manual: a missed boundary still ends it", workdays, "2026-03-03T10:00+01:00", 2, "2026-03-03T17:00+01:00", manualUntil = "2026-03-02T17:00+01:00"),
        // Missed boundaries converge: the answer depends only on now
        Case("missed start (phone off at 09:00)", workdays, "2026-03-02T09:30+01:00", 2, "2026-03-02T17:00+01:00"),
        Case("missed end (alarm 6 h late)", workdays, "2026-03-02T23:00+01:00", DEFAULT, "2026-03-03T09:00+01:00"),
        Case("missed a whole week", workdays, "2026-03-09T10:00+01:00", 2, "2026-03-09T17:00+01:00"),
    )

    @Test fun table() {
        for (c in cases) {
            val zone = ZoneId.of(c.zone)
            val now = OffsetDateTime.parse(c.now).atZoneSameInstant(zone)
            val until = c.manualUntil?.let { instant(it).toEpochMilli() } ?: 0
            val expected = ScheduleState(c.profile, c.next?.let(::instant))
            assertEquals(c.name, expected, Schedules.activeAt(c.schedules, until, now, DEFAULT))
            // Duplicate triggers give the same answer.
            assertEquals(c.name, expected, Schedules.activeAt(c.schedules, until, now, DEFAULT))
        }
    }

    @Test fun everyBoundaryOfAWeekLeadsToTheNext() {
        // Walking the boundaries visits each start and end of a week once, in order, in a zone with DST.
        val schedules = listOf(w(1, 2, WEEKDAYS, "09:00", "17:00"), w(2, 3, SAT or SUN, "22:00", "02:00"))
        val zone = ZoneId.of(BERLIN)
        var now: ZonedDateTime = OffsetDateTime.parse("2026-03-23T03:00+01:00").atZoneSameInstant(zone)
        val seen = mutableListOf<Pair<Long?, String>>()
        repeat(14) {
            val s = Schedules.activeAt(schedules, 0, now, DEFAULT)
            now = s.nextBoundary!!.atZone(zone)
            seen += Schedules.activeAt(schedules, 0, now, DEFAULT).profileId to now.toLocalDateTime().toString()
        }
        assertEquals(
            listOf(
                2L to "2026-03-23T09:00", DEFAULT to "2026-03-23T17:00", 2L to "2026-03-24T09:00", DEFAULT to "2026-03-24T17:00",
                2L to "2026-03-25T09:00", DEFAULT to "2026-03-25T17:00", 2L to "2026-03-26T09:00", DEFAULT to "2026-03-26T17:00",
                2L to "2026-03-27T09:00", DEFAULT to "2026-03-27T17:00", 3L to "2026-03-28T22:00", DEFAULT to "2026-03-29T03:00",
                3L to "2026-03-29T22:00", DEFAULT to "2026-03-30T02:00",
            ),
            seen,
        )
    }

    private fun instant(s: String): Instant = OffsetDateTime.parse(s).toInstant()

    private fun w(id: Long, profile: Long, days: Int, start: String, end: String, enabled: Boolean = true) =
        ScheduleWindow(id, profile, days, minutes(start), minutes(end), enabled)

    private fun minutes(hm: String) = hm.substring(0, 2).toInt() * 60 + hm.substring(3).toInt()

    private companion object {
        const val DEFAULT = 1L
        const val MON = 1
        const val FRI = 1 shl 4
        const val SAT = 1 shl 5
        const val SUN = 1 shl 6
        const val WEEKDAYS = 0b1_1111
        const val ALL = Schedules.ALL_DAYS
        const val BERLIN = "Europe/Berlin"
        const val NEW_YORK = "America/New_York"
        const val DHAKA = "Asia/Dhaka"
    }
}
