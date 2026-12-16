package dev.hearth.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

class CalendarsTest {
    private val now = LocalDateTime.parse("2026-12-14T12:00")
    private fun day(d: String) = LocalDate.parse(d)
    private fun timed(title: String, from: String, to: String, cal: String = "a") = CalendarEvent(cal, title, LocalDateTime.parse(from), LocalDateTime.parse(to), false)
    private fun whole(title: String, from: String, until: String, cal: String = "a") = CalendarEvent(cal, title, day(from).atStartOfDay(), day(until).atStartOfDay(), true)

    @Test
    fun all_day_ends_before_its_end_date() {
        val e = whole("Lễ", "2026-12-15", "2026-12-16")
        assertEquals(day("2026-12-15"), e.lastDay)
        assertTrue(e.isOn(day("2026-12-15"))); assertFalse(e.isOn(day("2026-12-16")))
        assertEquals(null to null, e.timesOn(day("2026-12-15")))
    }

    @Test
    fun a_timed_event_over_several_days_has_its_own_times_each_day() {
        val e = timed("Bay", "2026-12-15T22:00", "2026-12-17T06:00")
        assertEquals(LocalTime.of(22, 0) to null, e.timesOn(day("2026-12-15")))
        assertEquals(null to null, e.timesOn(day("2026-12-16")))
        assertEquals(null to LocalTime.of(6, 0), e.timesOn(day("2026-12-17")))
        // Ending at midnight doesn't reach into the next day.
        assertEquals(day("2026-12-15"), timed("Tiệc", "2026-12-15T22:00", "2026-12-16T00:00").lastDay)
        assertEquals(day("2026-12-15"), timed("Nhắc", "2026-12-15T00:00", "2026-12-15T00:00").lastDay)
    }

    @Test
    fun upcoming_groups_by_day_and_drops_what_is_over() {
        val events = Calendars.merge(listOf(
            listOf(timed("Sáng", "2026-12-14T08:00", "2026-12-14T09:00"), timed("Đang họp", "2026-12-14T11:00", "2026-12-14T13:00"), timed("Xa", "2026-12-21T08:00", "2026-12-21T09:00")),
            listOf(whole("Chuyến đi", "2026-12-13", "2026-12-16", "b"), timed("Tối", "2026-12-15T19:00", "2026-12-15T20:00", "b")),
        ))
        val days = Calendars.upcoming(events, now)
        assertEquals(listOf("2026-12-14", "2026-12-15"), days.map { it.date.toString() })
        assertEquals(listOf("Chuyến đi", "Đang họp"), days[0].events.map { it.title })
        assertEquals(listOf("Chuyến đi", "Tối"), days[1].events.map { it.title })
        assertEquals(listOf("Chuyến đi", "Đang họp", "Tối"), Calendars.next(events, now, 3).map { it.title })
    }

    @Test
    fun the_same_event_in_two_calendars_stays_twice_but_never_twice_in_one() {
        val e = timed("Họp", "2026-12-15T08:00", "2026-12-15T09:00")
        assertEquals(listOf("a", "b"), Calendars.merge(listOf(listOf(e, e), listOf(e.copy(calendarId = "b")))).map { it.calendarId })
    }

    @Test
    fun the_grid_starts_on_monday_and_marks_every_day_of_a_trip() {
        val g = Calendars.grid(YearMonth.of(2026, 12))
        assertEquals(listOf(null, day("2026-12-01")), g[0].take(2))
        assertTrue(g.all { it.size == 7 }); assertEquals(day("2026-12-31"), g.last()[3])
        val m = Calendars.marks(listOf(whole("Đi", "2026-11-29", "2026-12-03"), timed("Họp", "2026-12-02T08:00", "2026-12-02T09:00", "b")), YearMonth.of(2026, 12))
        assertEquals(mapOf(day("2026-12-01") to listOf("a"), day("2026-12-02") to listOf("a", "b")), m)
    }

    @Test
    fun hidden_calendars_are_left_out_and_colours_stay() {
        val s = CalendarState(listOf(CalendarInfo("a", "A"), CalendarInfo("b", "B")), listOf(timed("x", "2026-12-15T08:00", "2026-12-15T09:00"), timed("y", "2026-12-15T08:00", "2026-12-15T09:00", "b")))
        assertEquals(listOf("y"), s.shown(listOf("a")).events.map { it.title })
        assertEquals(1, s.shown(listOf("a")).colorIndex("b"))
        // A broken calendar that is turned off doesn't make the others look old.
        val broken = s.copy(readAt = mapOf("b" to 9L), missed = setOf("a"))
        assertTrue(broken.shown(emptyList()).stale); assertFalse(broken.shown(listOf("a")).stale); assertEquals(9L, broken.shown(listOf("a")).updatedAtMs)
    }

    @Test
    fun a_month_looked_at_widens_what_is_read() {
        assertEquals(day("2026-12-01") to day("2027-01-14"), Calendars.range(now))
        assertEquals(day("2026-09-01") to day("2027-01-14"), Calendars.range(now, YearMonth.of(2026, 9)))
        assertEquals(day("2026-12-01") to day("2027-04-01"), Calendars.range(now, YearMonth.of(2027, 3)))
    }

    @Test
    fun a_day_lists_whole_days_and_carried_over_first() {
        val trip = whole("Đi Đà Lạt", "2026-12-15", "2026-12-18")
        val late = timed("Tiệc", "2026-12-15T22:00", "2026-12-16T01:00")
        val morning = timed("Họp", "2026-12-16T09:00", "2026-12-16T10:00")
        val early = timed("Chạy bộ", "2026-12-16T06:00", "2026-12-16T07:00")
        assertEquals(listOf(trip, late, early, morning), Calendars.on(listOf(morning, late, early, trip), day("2026-12-16")))
    }

    @Test
    fun what_a_calendar_allows_decides_change_and_delete() {
        val google = CalendarInfo("g", "Google", canCreate = true, canDelete = true)
        val local = CalendarInfo("l", "Local", canCreate = true, canUpdate = true, canDelete = true)
        val holidays = CalendarInfo("h", "Holidays")
        val s = CalendarState(listOf(google, local, holidays))
        val one = timed("Họp", "2026-12-16T09:00", "2026-12-16T10:00", cal = "g").copy(uid = "1")
        // Google only adds and deletes: a copy in its place would lose its guests and reminders.
        assertFalse(s.canChange(one)); assertTrue(s.canDelete(one)); assertTrue(s.canDelete(one.copy(repeats = true)))
        assertTrue(s.canChange(one.copy(calendarId = "l", repeats = true)))
        assertFalse(s.canChange(one.copy(calendarId = "h"))); assertFalse(s.canDelete(one.copy(calendarId = "h")))
        assertFalse("nothing to point Home Assistant at", s.canDelete(one.copy(uid = null)))
    }
}
