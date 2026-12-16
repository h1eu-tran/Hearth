package dev.hearth.integrations

import dev.hearth.domain.CalendarInfo
import dev.hearth.domain.Clock
import dev.hearth.domain.EventDraft
import dev.hearth.domain.Repeat
import dev.hearth.domain.RepeatUnit
import dev.hearth.integrations.ha.HaCalendar
import dev.hearth.integrations.ha.HaCalendarRepository
import dev.hearth.integrations.ha.HaClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime

class HaCalendarTest {
    private val sample = """[
        {"summary":"Họp","start":{"dateTime":"2026-12-14T18:30:00+00:00"},"end":{"dateTime":"2026-12-14T19:30:00+00:00"},"location":" Phòng 3 ","description":"Dòng 1<br>Dòng 2 &amp; <b>hết</b>"},
        {"summary":"Nghỉ lễ","start":{"date":"2026-12-24"},"end":{"date":"2026-12-26"}},
        {"summary":"Một ngày","start":{"date":"2026-12-20"},"end":{"date":"2026-12-20"}},
        {"summary":"Hỏng","start":{"dateTime":"không phải giờ"},"end":{}},
        {"start":{"dateTime":"2026-12-16T08:00:00"},"end":{"dateTime":"2026-12-16T09:00:00"},"location":null}
    ]"""

    @Test
    fun times_move_to_vietnam_and_whole_days_stay_put() {
        val e = HaCalendar.events("calendar.a", sample)
        assertEquals(4, e.size)
        assertEquals(LocalDateTime.parse("2026-12-15T01:30"), e[0].start); assertFalse(e[0].allDay)
        assertEquals("Phòng 3", e[0].location); assertEquals("Dòng 1\nDòng 2 & hết", e[0].description)
        assertTrue(e[1].allDay); assertEquals(LocalDate.parse("2026-12-25"), e[1].lastDay)
        assertEquals(LocalDate.parse("2026-12-20"), e[2].lastDay)
        assertEquals("", e[3].title); assertEquals(LocalDateTime.parse("2026-12-16T08:00"), e[3].start)
    }

    @Test
    fun events_carry_what_is_needed_to_change_them_and_drafts_go_back_in_home_time() {
        val e = HaCalendar.events("calendar.a", """[
            {"summary":"Họp","uid":"u1","start":{"dateTime":"2026-12-16T09:00:00+07:00"},"end":{"dateTime":"2026-12-16T10:00:00+07:00"}},
            {"summary":"Tập","uid":"u2","recurrence_id":"20261216T060000","rrule":"FREQ=DAILY","start":{"dateTime":"2026-12-16T06:00:00+07:00"},"end":{"dateTime":"2026-12-16T07:00:00+07:00"}}
        ]""")
        assertEquals("u1", e[0].uid); assertFalse(e[0].repeats)
        assertEquals("20261216T060000", e[1].recurrenceId); assertTrue(e[1].repeats)
        assertEquals("""{"entity_id":"calendar.a","uid":"u2","recurrence_id":"20261216T060000"}""", HaCalendar.target(e[1]).toString())
        assertEquals("the whole series has no time of its own", """{"entity_id":"calendar.a","uid":"u2"}""", HaCalendar.target(e[1], series = true).toString())
        val timed = HaCalendar.body(EventDraft("Họp", LocalDateTime.parse("2026-12-16T09:00"), LocalDateTime.parse("2026-12-16T10:30"), false, " ", "Ghi chú"))
        assertEquals("""{"summary":"Họp","dtstart":"2026-12-16T09:00:00+07:00","dtend":"2026-12-16T10:30:00+07:00","description":"Ghi chú"}""", timed.toString())
        val whole = HaCalendar.body(EventDraft("Nghỉ", LocalDate.parse("2026-12-24").atStartOfDay(), LocalDate.parse("2026-12-26").atStartOfDay(), true, "Nhà"))
        assertEquals("""{"summary":"Nghỉ","dtstart":"2026-12-24","dtend":"2026-12-26","location":"Nhà"}""", whole.toString())
        val often = HaCalendar.body(EventDraft("Tập", LocalDateTime.parse("2026-12-15T06:00"), LocalDateTime.parse("2026-12-15T07:00"), false, repeat = Repeat(RepeatUnit.WEEK, times = 8)))
        assertEquals("""{"summary":"Tập","dtstart":"2026-12-15T06:00:00+07:00","dtend":"2026-12-15T07:00:00+07:00","rrule":"FREQ=WEEKLY;BYDAY=TU;COUNT=8"}""", often.toString())
        val g = HaCalendar.withFeatures(CalendarInfo("calendar.g", "G"), 3)
        assertTrue(g.canCreate && g.canDelete); assertFalse(g.canUpdate)
    }

    @Test
    fun a_failure_keeps_what_was_read_before() = runTest {
        var now = OffsetDateTime.parse("2026-12-14T09:00:00+07:00").toInstant().toEpochMilli()
        var down = setOf<String>()
        var list = """[{"entity_id":"calendar.b","name":"B"},{"entity_id":"calendar.a","name":"A"}]"""
        val seen = mutableListOf<String>()
        val http = HttpClient(MockEngine { req ->
            seen += req.url.toString()
            assertEquals("Bearer t", req.headers["Authorization"])
            val path = req.url.encodedPath
            when {
                down.any { path.endsWith(it) } -> respond("", HttpStatusCode.InternalServerError)
                path == "/api/calendars" -> respond(list)
                else -> respond("""[{"summary":"${path.takeLast(1)}","start":{"date":"2026-12-15"},"end":{"date":"2026-12-16"}}]""")
            }
        })
        val repo = HaCalendarRepository(HaClient(http, { "http://ha:8123" }, { "t" }), object : Clock { override fun nowMs() = now })
        repo.refresh()
        assertEquals(listOf("A", "B"), repo.state.value.calendars.map { it.name })
        assertEquals(listOf("a", "b"), repo.state.value.events.map { it.title })
        assertEquals(now, repo.state.value.updatedAtMs); assertFalse(repo.state.value.stale)
        assertTrue(seen.toString(), seen.any { it.contains("/api/calendars/calendar.a?start=2026-11-30T17") && it.contains("end=2027-01-13T17") })
        val first = now
        now += 300_000
        down = setOf("calendar.a"); repo.refresh()
        assertEquals(listOf("a", "b"), repo.state.value.events.map { it.title }); assertTrue(repo.state.value.stale); assertEquals(first, repo.state.value.updatedAtMs)
        down = setOf("calendars"); repo.refresh()
        assertEquals(2, repo.state.value.events.size); assertEquals(first, repo.state.value.updatedAtMs)
        down = emptySet(); repo.refresh()
        assertFalse(repo.state.value.stale); assertEquals(now, repo.state.value.updatedAtMs)
        // Home Assistant is starting up: an empty list doesn't empty the wall, unless it stays that way.
        list = "[]"
        repeat(3) { repo.refresh(); assertEquals(2, repo.state.value.events.size); assertTrue(repo.state.value.stale) }
        repo.refresh()
        assertEquals(0, repo.state.value.calendars.size); assertFalse(repo.state.value.stale)
    }
}
