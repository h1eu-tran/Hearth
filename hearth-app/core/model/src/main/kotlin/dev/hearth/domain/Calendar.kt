package dev.hearth.domain

import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/** Events are always shown in the home's time zone, whatever the tablet is set to. */
val CalendarZone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")

fun calendarNow(ms: Long): LocalDateTime = Instant.ofEpochMilli(ms).atZone(CalendarZone).toLocalDateTime()

/** What Home Assistant lets the tablet do to a calendar. Google calendars can be added to and deleted from, but not changed. */
data class CalendarInfo(val id: String, val name: String, val canCreate: Boolean = false, val canUpdate: Boolean = false, val canDelete: Boolean = false)

/** Times are in [CalendarZone]. [end] is exclusive, so an all-day event on the 5th ends at 00:00 on the 6th. */
data class CalendarEvent(
    val calendarId: String, val title: String, val start: LocalDateTime, val end: LocalDateTime, val allDay: Boolean,
    val location: String? = null, val description: String? = null,
    /** Who it is to Home Assistant, needed to change or delete it. [recurrenceId] picks one time of an event that repeats. */
    val uid: String? = null, val recurrenceId: String? = null, val repeats: Boolean = false,
) {
    val firstDay: LocalDate get() = start.toLocalDate()
    /** The last day it touches. One that ends at midnight belongs to the evening before. */
    val lastDay: LocalDate get() = if (end > start && end.toLocalTime() == LocalTime.MIDNIGHT) end.toLocalDate().minusDays(1) else end.toLocalDate()
    fun isOn(day: LocalDate) = day in firstDay..lastDay
    fun isOver(now: LocalDateTime) = if (end > start) end <= now else start < now

    /** When it starts and ends on [day]. Null means it runs on past that side of the day. */
    fun timesOn(day: LocalDate): Pair<LocalTime?, LocalTime?> =
        if (allDay) null to null else start.toLocalTime().takeIf { day == firstDay } to end.toLocalTime().takeIf { day == lastDay }
}

data class CalendarDay(val date: LocalDate, val events: List<CalendarEvent>)

/** What the event form fills in. [end] is exclusive, as on [CalendarEvent]. */
data class EventDraft(
    val title: String, val start: LocalDateTime, val end: LocalDateTime, val allDay: Boolean, val location: String? = null, val description: String? = null,
    /** Only for a new event: changing one that repeats is about a single time of it. */
    val repeat: Repeat? = null,
)

fun CalendarEvent.draft() = EventDraft(title, start, end, allDay, location, description)

data class CalendarState(
    /** Every calendar, in a fixed order that decides its colour. */
    val calendars: List<CalendarInfo> = emptyList(),
    val events: List<CalendarEvent> = emptyList(),
    /** The oldest of the times the calendars were last read. */
    val updatedAtMs: Long? = null,
    /** The last read failed for at least one calendar, so some of this is old. */
    val stale: Boolean = false,
    val readAt: Map<String, Long> = emptyMap(),
    /** Calendars the last read didn't get. */
    val missed: Set<String> = emptySet(),
) {
    /** Without the calendars turned off in settings. One of those failing doesn't make the rest look old. */
    fun shown(hidden: Collection<String>): CalendarState {
        val kept = events.filter { it.calendarId !in hidden }
        val ids = calendars.map { it.id }.filter { it !in hidden }
        if (ids.isEmpty() || (readAt.isEmpty() && missed.isEmpty())) return copy(events = kept)
        return copy(events = kept, updatedAtMs = ids.mapNotNull { readAt[it] }.minOrNull(), stale = ids.any { it in missed })
    }
    fun info(calendarId: String) = calendars.firstOrNull { it.id == calendarId }
    /**
     * Only where the calendar changes events in place. Google through Home Assistant can't: putting a new copy in its
     * place would drop its guests, reminders and meeting link, and deleting the old one can send guests a cancellation.
     */
    fun canChange(e: CalendarEvent) = e.uid != null && info(e.calendarId)?.canUpdate == true
    fun canDelete(e: CalendarEvent) = e.uid != null && info(e.calendarId)?.canDelete == true
    fun colorIndex(calendarId: String) = calendars.indexOfFirst { it.id == calendarId }.coerceAtLeast(0)
    fun name(calendarId: String) = calendars.firstOrNull { it.id == calendarId }?.name.orEmpty()
}

interface CalendarRepository {
    val state: StateFlow<CalendarState>
    suspend fun refresh()
    /** Reads [month] too from now on, when the screen moves to it; null goes back to just what's near. */
    suspend fun look(month: YearMonth?) {}
    suspend fun create(calendarId: String, e: EventDraft): Result<Unit> = Result.failure(UnsupportedOperationException("Lịch này chỉ đọc"))
    suspend fun update(old: CalendarEvent, e: EventDraft): Result<Unit> = Result.failure(UnsupportedOperationException("Lịch này chỉ đọc"))
    /** With [series], every time of an event that repeats, past ones too; otherwise only this one. */
    suspend fun delete(e: CalendarEvent, series: Boolean = false): Result<Unit> = Result.failure(UnsupportedOperationException("Lịch này chỉ đọc"))
}

object Calendars {
    /** All-day events lead their day, then by time. */
    private val order = compareBy<CalendarEvent>({ it.start }, { !it.allDay }, { it.end }, { it.title })

    fun merge(lists: Collection<List<CalendarEvent>>): List<CalendarEvent> = lists.flatten().distinct().sortedWith(order)

    /** The next [days] days that have something left in them. An event over several days is listed on each. */
    fun upcoming(events: List<CalendarEvent>, now: LocalDateTime, days: Int = 7): List<CalendarDay> = (0L until days).mapNotNull { i ->
        val day = now.toLocalDate().plusDays(i)
        // What carries over from the day before has no start time here, so it goes above the timed ones.
        val on = events.filter { it.isOn(day) && !it.isOver(now) }.sortedWith(compareBy<CalendarEvent> { it.timesOn(day).first ?: LocalTime.MIN }.then(order))
        if (on.isEmpty()) null else CalendarDay(day, on)
    }

    fun next(events: List<CalendarEvent>, now: LocalDateTime, count: Int): List<CalendarEvent> = events.filter { !it.isOver(now) }.sortedWith(order).take(count)

    /** Weeks from Monday to Sunday. Days outside the month are null. */
    fun grid(month: YearMonth): List<List<LocalDate?>> {
        val lead = month.atDay(1).dayOfWeek.value - 1
        return (List<LocalDate?>(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }).chunked(7).map { w -> w + List(7 - w.size) { null } }
    }

    /** Which calendars have something on each day of [month]. */
    fun marks(events: List<CalendarEvent>, month: YearMonth): Map<LocalDate, List<String>> {
        val out = mutableMapOf<LocalDate, MutableSet<String>>()
        events.forEach { e ->
            var d = maxOf(e.firstDay, month.atDay(1))
            val to = minOf(e.lastDay, month.atEndOfMonth())
            while (d <= to) { out.getOrPut(d) { linkedSetOf() } += e.calendarId; d = d.plusDays(1) }
        }
        return out.mapValues { it.value.toList() }
    }

    /** What has to be read for the whole month on the rest screen and for what comes after it, and for a [month] being looked at. */
    fun range(now: LocalDateTime, month: YearMonth? = null): Pair<LocalDate, LocalDate> {
        val today = now.toLocalDate()
        val from = today.withDayOfMonth(1); val to = maxOf(YearMonth.from(today).atEndOfMonth().plusDays(1), today.plusDays(31))
        return if (month == null) from to to else minOf(from, month.atDay(1)) to maxOf(to, month.atEndOfMonth().plusDays(1))
    }

    /** Everything on [day]: the all-day ones and what carries over from before first, then by time. */
    fun on(events: List<CalendarEvent>, day: LocalDate): List<CalendarEvent> =
        events.filter { it.isOn(day) }.sortedWith(compareBy<CalendarEvent>({ !it.allDay && it.timesOn(day).first != null }, { it.timesOn(day).first ?: LocalTime.MIN }).then(order))
}
