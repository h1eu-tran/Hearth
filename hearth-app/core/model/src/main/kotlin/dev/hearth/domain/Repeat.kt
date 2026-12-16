package dev.hearth.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

enum class RepeatUnit { DAY, WEEK, MONTH, YEAR }

/**
 * How a new event comes back. It is told relative to the day the event starts, so "weekly" follows when that day is moved.
 * The end is a number of [times] and never a date: calendars disagree on how an end date is written, but all of them count.
 */
data class Repeat(
    val unit: RepeatUnit, val every: Int = 1,
    /** For weeks: which days. Empty means the weekday it starts on. */
    val days: Set<DayOfWeek> = emptySet(),
    /** For months: the third Tuesday rather than the 15th. */
    val byWeekday: Boolean = false,
    /** How many in all; null goes on without end. */
    val times: Int? = null,
) {
    private fun daysFrom(start: LocalDate) = days.ifEmpty { setOf(start.dayOfWeek) }.sorted()

    /** Every day it falls on, from [start] on. Months without a 31st and years without a 29 February are passed over. */
    fun dates(start: LocalDate): Sequence<LocalDate> {
        val step = every.coerceAtLeast(1).toLong()
        val turns = generateSequence(0L) { it + step }
        val all = when (unit) {
            RepeatUnit.DAY -> turns.map { start.plusDays(it) }
            RepeatUnit.WEEK -> {
                val on = daysFrom(start)
                val monday = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                // When none of its days is left in the first week, the next one is the first week.
                val first = if (on.any { it >= start.dayOfWeek }) monday else monday.plusWeeks(1)
                turns.flatMap { w -> on.asSequence().map { first.plusWeeks(w).with(TemporalAdjusters.nextOrSame(it)) } }.filter { it >= start }
            }
            RepeatUnit.MONTH -> turns.mapNotNull { m ->
                val month = YearMonth.from(start).plusMonths(m)
                if (byWeekday) month.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(nth(start), start.dayOfWeek))
                else if (start.dayOfMonth <= month.lengthOfMonth()) month.atDay(start.dayOfMonth) else null
            }
            RepeatUnit.YEAR -> turns.mapNotNull { y -> YearMonth.from(start).plusYears(y).let { if (start.dayOfMonth <= it.lengthOfMonth()) it.atDay(start.dayOfMonth) else null } }
        }
        return if (times == null) all else all.take(times)
    }

    /** As calendars write it (RFC 5545), for an event that starts on [start]. */
    fun rule(start: LocalDate): String = buildList {
        add("FREQ=" + when (unit) { RepeatUnit.DAY -> "DAILY"; RepeatUnit.WEEK -> "WEEKLY"; RepeatUnit.MONTH -> "MONTHLY"; RepeatUnit.YEAR -> "YEARLY" })
        if (every > 1) add("INTERVAL=$every")
        if (unit == RepeatUnit.WEEK) add("BYDAY=" + daysFrom(start).joinToString(",") { it.name.take(2) })
        if (unit == RepeatUnit.MONTH) add(if (byWeekday) "BYDAY=${nth(start)}${start.dayOfWeek.name.take(2)}" else "BYMONTHDAY=${start.dayOfMonth}")
        times?.let { add("COUNT=$it") }
    }.joinToString(";")

    companion object {
        val WORKDAYS = Repeat(RepeatUnit.WEEK, days = DayOfWeek.entries.take(5).toSet())

        /** Which of its weekday in the month [day] is: 1 to 4, or -1 for a fifth, as not every month has one. */
        fun nth(day: LocalDate): Int = ((day.dayOfMonth - 1) / 7 + 1).let { if (it == 5) -1 else it }
    }
}

/** Moved to the first day its repeat falls on: "every weekday" picked on a Saturday starts on Monday. */
fun EventDraft.onFirstRepeat(): EventDraft {
    val from = start.toLocalDate()
    val by = ChronoUnit.DAYS.between(from, repeat?.dates(from)?.firstOrNull() ?: from)
    return if (by == 0L) this else copy(start = start.plusDays(by), end = end.plusDays(by))
}
