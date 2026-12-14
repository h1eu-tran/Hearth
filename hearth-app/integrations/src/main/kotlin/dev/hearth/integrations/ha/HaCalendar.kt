package dev.hearth.integrations.ha

import dev.hearth.domain.CalendarEvent
import dev.hearth.domain.CalendarInfo
import dev.hearth.domain.CalendarRepository
import dev.hearth.domain.CalendarState
import dev.hearth.domain.CalendarZone
import dev.hearth.domain.Calendars
import dev.hearth.domain.Clock
import dev.hearth.domain.SystemClock
import dev.hearth.domain.calendarNow
import dev.hearth.integrations.WireJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime

/** Reads what Home Assistant's calendar API answers. Pure, so it is tested on the JVM. */
object HaCalendar {
    fun calendars(json: String): List<CalendarInfo> = rows(json)
        .mapNotNull { o -> o.text("entity_id")?.let { CalendarInfo(it, o.text("name") ?: HaImport.prettify(it)) } }
        .distinctBy { it.id }.sortedBy { it.id }

    /** One event that can't be read is left out; it never hides the others. */
    fun events(calendarId: String, json: String): List<CalendarEvent> = rows(json).mapNotNull { o -> runCatching { event(calendarId, o) }.getOrNull() }

    private fun event(calendarId: String, o: JsonObject): CalendarEvent? {
        val (start, allDay) = moment(o["start"]) ?: return null
        val end = moment(o["end"])?.first
        // An all-day event lasts a day at least, even when its end is missing or the same date.
        val atLeast = if (allDay) start.plusDays(1) else start
        return CalendarEvent(
            calendarId, o.text("summary") ?: "", start, if (end == null || end < atLeast) atLeast else end, allDay,
            o.text("location"), o.text("description")?.let(::plain)?.ifBlank { null },
        )
    }

    /** `{"date": "2026-12-14"}` for a whole day, `{"dateTime": "2026-12-14T09:00:00+07:00"}` for a time. */
    private fun moment(v: Any?): Pair<LocalDateTime, Boolean>? {
        val o = v as? JsonObject
        o?.text("date")?.let { return LocalDate.parse(it).atStartOfDay() to true }
        val s = o?.text("dateTime") ?: (v as? JsonPrimitive)?.contentOrNull ?: return null
        if (s.length == 10) return LocalDate.parse(s).atStartOfDay() to true
        // Without an offset it is already local time.
        val at = runCatching { OffsetDateTime.parse(s).atZoneSameInstant(CalendarZone).toLocalDateTime() }.getOrElse { LocalDateTime.parse(s) }
        return at to false
    }

    /** Google keeps descriptions as HTML. */
    internal fun plain(html: String): String = html
        .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>"), "\n").replace(Regex("(?i)<li[^>]*>"), "• ")
        .replace(Regex("</?[a-zA-Z][^>]*>"), "")
        .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
        .replace(Regex("\n{3,}"), "\n\n").trim()

    private fun rows(json: String) = (WireJson.parseToJsonElement(json) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}

/** Google Calendar and any other calendar Home Assistant has. Read only. */
class HaCalendarRepository(private val client: HaClient, private val clock: Clock = SystemClock) : CalendarRepository {
    private val _state = MutableStateFlow(CalendarState())
    override val state: StateFlow<CalendarState> = _state.asStateFlow()
    private val lock = Mutex()
    /** How many reads in a row each known calendar has been absent from Home Assistant's list. */
    private var absent = emptyMap<String, Int>()

    /** Reads every calendar. One that fails keeps the events it had. */
    override suspend fun refresh() = lock.withLock {
        val old = _state.value
        try {
            val (from, to) = Calendars.range(calendarNow(clock.nowMs())).let { (a, b) -> a.atStartOfDay(CalendarZone).toInstant() to b.atStartOfDay(CalendarZone).toInstant() }
            val listed = HaCalendar.calendars(client.calendars())
            // While Home Assistant starts up, its list is empty or short. A calendar is only gone once it stays away.
            absent = old.calendars.map { it.id }.filter { id -> listed.none { it.id == id } }.associateWith { (absent[it] ?: 0) + 1 }
            val waiting = old.calendars.filter { (absent[it.id] ?: GONE_AFTER) < GONE_AFTER }
            val list = (listed + waiting).sortedBy { it.id }
            val read = coroutineScope {
                list.map { c ->
                    async {
                        if (c in waiting) return@async null
                        try {
                            HaCalendar.events(c.id, client.calendarEvents(c.id, from, to))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                }.map { it.await() }
            }
            val missed = list.filterIndexed { i, _ -> read[i] == null }.map { it.id }.toSet()
            val now = clock.nowMs()
            val readAt = list.mapNotNull { c -> (if (c.id in missed) old.readAt[c.id] else now)?.let { c.id to it } }.toMap()
            val events = list.mapIndexed { i, c -> read[i] ?: old.events.filter { it.calendarId == c.id } }
            _state.value = CalendarState(list, Calendars.merge(events), now, readAt = readAt, missed = missed).shown(emptyList())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _state.value = old.copy(stale = true, missed = old.calendars.map { it.id }.toSet())
        }
    }

    private companion object { const val GONE_AFTER = 4 }
}
