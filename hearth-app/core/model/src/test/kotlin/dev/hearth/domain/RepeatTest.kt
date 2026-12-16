package dev.hearth.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class RepeatTest {
    private val tuesday = LocalDate.parse("2026-12-15")
    private fun Repeat.first(n: Int, from: String) = dates(LocalDate.parse(from)).take(n).joinToString(" ")

    @Test
    fun rules_are_written_for_the_day_it_starts_on() {
        assertEquals("FREQ=DAILY", Repeat(RepeatUnit.DAY).rule(tuesday))
        assertEquals("FREQ=WEEKLY;BYDAY=TU", Repeat(RepeatUnit.WEEK).rule(tuesday))
        assertEquals("FREQ=MONTHLY;BYDAY=3TU", Repeat(RepeatUnit.MONTH, byWeekday = true).rule(tuesday))
        assertEquals("FREQ=MONTHLY;BYDAY=-1TU", Repeat(RepeatUnit.MONTH, byWeekday = true).rule(LocalDate.parse("2026-12-29")))
        assertEquals("FREQ=MONTHLY;INTERVAL=2;BYMONTHDAY=15;COUNT=6", Repeat(RepeatUnit.MONTH, every = 2, times = 6).rule(tuesday))
        assertEquals("FREQ=YEARLY", Repeat(RepeatUnit.YEAR).rule(tuesday))
        assertEquals("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", Repeat.WORKDAYS.rule(tuesday))
    }

    @Test
    fun dates_follow_the_rule() {
        assertEquals("2026-12-15 2027-01-19 2027-02-16", Repeat(RepeatUnit.MONTH, byWeekday = true).first(3, "2026-12-15"))
        assertEquals("2026-12-29 2027-01-26 2027-02-23", Repeat(RepeatUnit.MONTH, byWeekday = true).first(3, "2026-12-29"))
        // A month without a 31st is passed over, and so is a year without a 29 February.
        assertEquals("2026-12-31 2027-01-31 2027-03-31", Repeat(RepeatUnit.MONTH).first(3, "2026-12-31"))
        assertEquals("2028-02-29 2032-02-29", Repeat(RepeatUnit.YEAR).first(2, "2028-02-29"))
        // Every other week counts from the week it starts in.
        assertEquals("2026-12-15 2026-12-17 2026-12-29 2026-12-31", Repeat(RepeatUnit.WEEK, every = 2, days = setOf(DayOfWeek.THURSDAY, DayOfWeek.TUESDAY), times = 4).first(9, "2026-12-15"))
    }

    @Test
    fun an_event_moves_to_the_first_day_it_repeats_on() {
        val saturday = LocalDate.parse("2026-12-19")
        val d = EventDraft("Họp", saturday.atTime(23, 0), saturday.plusDays(1).atTime(1, 0), false, repeat = Repeat.WORKDAYS.copy(every = 2))
        val moved = d.onFirstRepeat()
        assertEquals("2026-12-21T23:00" to "2026-12-22T01:00", moved.start.toString() to moved.end.toString())
        // What was shown before saving is what is saved.
        assertEquals(d.repeat!!.dates(saturday).take(8).toList(), d.repeat!!.dates(moved.start.toLocalDate()).take(8).toList())
        assertEquals(d.copy(repeat = null), d.copy(repeat = null).onFirstRepeat())
    }
}
