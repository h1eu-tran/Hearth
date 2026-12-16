package dev.hearth.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hearth.domain.CalendarEvent
import dev.hearth.domain.CalendarState
import dev.hearth.domain.CalendarZone
import dev.hearth.domain.Calendars
import dev.hearth.domain.EventDraft
import dev.hearth.domain.onFirstRepeat
import dev.hearth.ui.components.*
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val HourHeight = 64.dp
private val Gutter = 64.dp

/** An event's place on a day: its minutes, and which of how many side-by-side columns it takes. */
internal data class Placed(val event: CalendarEvent, val from: Int, val to: Int, val lane: Int, val lanes: Int)

/** When it starts and ends on [day] in minutes; one that runs on to midnight or later ends at 24:00. */
internal fun minutesOn(e: CalendarEvent, day: LocalDate): Pair<Int, Int> {
    val (a, b) = e.timesOn(day)
    val from = a?.let { it.toSecondOfDay() / 60 } ?: 0
    val to = if (b == null || (b == LocalTime.MIDNIGHT && e.end.toLocalDate() > day)) 24 * 60 else b.toSecondOfDay() / 60
    return from to to
}

/** Events that overlap share the width; each group of overlapping ones is laid out on its own. */
internal fun placeOnDay(day: LocalDate, timed: List<CalendarEvent>): List<Placed> {
    val items = timed.map { e ->
        val (from, to) = minutesOn(e, day)
        Triple(e, from, maxOf(to, from + 20))
    }.sortedWith(compareBy({ it.second }, { -it.third }))
    val out = mutableListOf<Placed>()
    var i = 0
    while (i < items.size) {
        var end = items[i].third; var j = i
        while (j + 1 < items.size && items[j + 1].second < end) { j++; end = maxOf(end, items[j].third) }
        val ends = mutableListOf<Int>()
        val group = items.subList(i, j + 1)
        val lanes = group.map { (_, from, to) ->
            val free = ends.indexOfFirst { it <= from }
            if (free == -1) { ends += to; ends.size - 1 } else { ends[free] = to; free }
        }
        group.forEachIndexed { k, (e, from, to) -> out += Placed(e, from, to, lanes[k], ends.size) }
        i = j + 1
    }
    return out
}

/** One day hour by hour, like a paper diary. Tapping an empty hour starts an event there. */
@Composable
internal fun DayTimeline(day: LocalDate, now: LocalDateTime, s: CalendarState, use24h: Boolean, open: (CalendarEvent) -> Unit, add: ((LocalTime) -> Unit)?) {
    val lang = LocalLang.current
    val on = remember(day, s.events) { Calendars.on(s.events, day) }
    // A timed event that covers the whole of this day sits with the all-day ones.
    val (whole, timed) = on.partition { e -> e.allDay || minutesOn(e, day) == (0 to 24 * 60) }
    val placed = remember(day, timed) { placeOnDay(day, timed) }
    Column(Modifier.fillMaxSize()) {
        if (whole.isNotEmpty()) {
            ChipFlow {
                whole.forEach { e ->
                    Row(Modifier.clip(HearthShapeSmall).background(s.color(e.calendarId).copy(alpha = 0.18f)).pressable({ open(e) }, shape = HearthShapeSmall).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Dot(s.color(e.calendarId), 8.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(e.name(lang), style = HearthType.Small.copy(color = HearthColors.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (on.isEmpty()) Text(if (add != null) tr("Ngày này chưa có gì. Chạm vào một giờ để thêm sự kiện.", "Nothing on this day. Tap an hour to add an event.") else tr("Ngày này chưa có gì.", "Nothing on this day."), Modifier.padding(bottom = 8.dp), style = HearthType.Small.copy(color = HearthColors.Muted))
        val scroll = rememberScrollState()
        val density = LocalDensity.current
        // Opens on what matters: the hour before now today, otherwise the first event or the morning.
        LaunchedEffect(day) {
            val h = if (day == now.toLocalDate()) now.hour - 1 else placed.minOfOrNull { it.from / 60 } ?: 7
            scroll.scrollTo(with(density) { (HourHeight * h.coerceIn(0, 23)).roundToPx() })
        }
        Box(Modifier.weight(1f).fillMaxWidth().fadeEnd(scroll).verticalScroll(scroll)) {
            // Room above the first hour, so its label isn't cut when the day opens on it.
            BoxWithConstraints(Modifier.padding(top = 12.dp).fillMaxWidth().height(HourHeight * 24)) {
                for (h in 0 until 24) {
                    Row(Modifier.offset(y = HourHeight * h).fillMaxWidth().height(HourHeight)) {
                        Text(hourLabel(h, use24h), Modifier.width(Gutter).offset(y = (-8).dp), style = HearthType.Tiny, maxLines = 1)
                        Box(Modifier.weight(1f).fillMaxHeight().then(if (add != null) Modifier.pressable({ add(LocalTime.of(h, 0)) }, shape = HearthShapeSmall) else Modifier)) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(HearthColors.Border))
                        }
                    }
                }
                val width = maxWidth - Gutter
                placed.forEach { p ->
                    val w = width / p.lanes
                    val tall = HourHeight * ((p.to - p.from) / 60f)
                    val c = s.color(p.event.calendarId)
                    Column(
                        Modifier.offset(x = Gutter + w * p.lane, y = HourHeight * (p.from / 60f)).width(w - 4.dp).height(tall - 2.dp)
                            .clip(HearthShapeSmall).background(c.copy(alpha = 0.22f)).pressable({ open(p.event) }, shape = HearthShapeSmall)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(p.event.name(lang), style = HearthType.Small.copy(color = HearthColors.Text), maxLines = if (tall >= 56.dp) 2 else 1, overflow = TextOverflow.Ellipsis)
                        if (tall >= 48.dp) Text(p.event.timeText(day, lang, use24h), style = HearthType.Tiny, maxLines = 1)
                    }
                }
                if (day == now.toLocalDate()) {
                    val y = HourHeight * ((now.hour * 60 + now.minute) / 60f)
                    Box(Modifier.offset(x = Gutter - 6.dp, y = y - 5.dp).size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(HearthColors.Rose))
                    Box(Modifier.offset(x = Gutter, y = y - 1.dp).fillMaxWidth().height(2.dp).background(HearthColors.Rose))
                }
            }
        }
    }
}

private fun hourLabel(h: Int, use24h: Boolean) = if (use24h) "%02d:00".format(h) else LocalTime.of(h, 0).format(DateTimeFormatter.ofPattern("h a", Locale.ENGLISH))

private const val STEP_MIN = 15L

/** Adds an event, or changes one. Times move in quarter hours; an all-day event counts in days. */
@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.EventEditor(old: CalendarEvent?, initial: EventDraft, calendarId: String, close: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val shell = LocalShell.current
    val s by g.calendar.state.state()
    val use24h = g.config.config.value.tablet.use24h
    val today = LocalDate.now(CalendarZone)
    var d by remember { mutableStateOf(initial) }
    var cal by remember { mutableStateOf(calendarId) }
    var busy by remember { mutableStateOf(false) }
    val dirty = d != initial || cal != calendarId
    // Tapping outside or going back asks too, not only the X and Cancel.
    androidx.compose.runtime.SideEffect { shell.sheetDirty = dirty }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { shell.sheetDirty = false } }
    fun leave() = if (dirty) shell.ask(lang.t("Bỏ sự kiện này?", "Discard this event?"), lang.t("Phần vừa nhập chưa được lưu.", "What you typed isn't saved."), lang.t("Bỏ thay đổi", "Discard"), hold = false) { close() } else close()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (old == null) tr("Sự kiện mới", "New event") else tr("Sửa sự kiện", "Edit event"), Modifier.weight(1f), style = HearthType.Title)
        IconButtonH("x", { leave() }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Đóng", "Close"))
    }
    Spacer(Modifier.height(14.dp))
    val scroll = rememberScrollState()
    Column(Modifier.weight(1f, fill = false).fadeEnd(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Field(tr("Tên sự kiện", "Title"), d.title, { t -> d = d.copy(title = t) }, hint = tr("Ví dụ: Họp tuần", "For example: Weekly meeting"), autosave = false)
        // One that is hidden would lose the event from sight the moment it is saved.
        val hidden = g.config.config.value.calendar.hidden
        val choices = s.calendars.filter { it.canCreate && it.id !in hidden }
        if (old == null && choices.size > 1) Column {
            Text(tr("Lịch", "Calendar"), style = HearthType.Small)
            Spacer(Modifier.height(8.dp))
            ChipFlow { choices.forEach { c -> Chip(c.name, c.id == cal, { cal = c.id }) } }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Cả ngày", "All day"), Modifier.weight(1f), style = HearthType.Label)
            Toggle(d.allDay, { on ->
                val date = d.start.toLocalDate()
                d = if (on) d.copy(allDay = true, start = date.atStartOfDay(), end = date.plusDays(1).atStartOfDay()) else d.copy(allDay = false, start = date.atTime(9, 0), end = date.atTime(10, 0))
            }, label = tr("Cả ngày", "All day"))
        }
        EditRow(tr("Ngày", "Date")) {
            Stepper(dayName(d.start.toLocalDate(), today, lang), { d = d.copy(start = d.start.minusDays(1), end = d.end.minusDays(1)) }, { d = d.copy(start = d.start.plusDays(1), end = d.end.plusDays(1)) }, label = tr("ngày", "date"))
        }
        if (d.allDay) {
            val count = ChronoUnit.DAYS.between(d.start.toLocalDate(), d.end.toLocalDate()).coerceAtLeast(1)
            EditRow(tr("Số ngày", "Days")) {
                Stepper(tr("$count ngày", "$count days"), { if (count > 1) d = d.copy(end = d.end.minusDays(1)) }, { d = d.copy(end = d.end.plusDays(1)) }, label = tr("số ngày", "days"))
            }
        } else {
            val length = ChronoUnit.MINUTES.between(d.start, d.end)
            val dayStart = d.start.toLocalDate().atStartOfDay()
            EditRow(tr("Bắt đầu", "Starts")) {
                // The length stays as it was, so moving the start moves the whole event.
                fun moveTo(t: LocalDateTime) { val at = t.coerceIn(dayStart, dayStart.plusDays(1).minusMinutes(STEP_MIN)); d = d.copy(start = at, end = at.plusMinutes(length)) }
                Stepper(clock(d.start.toLocalTime(), use24h), { moveTo(d.start.minusMinutes(STEP_MIN)) }, { moveTo(d.start.plusMinutes(STEP_MIN)) }, label = tr("giờ bắt đầu", "start time"))
            }
            EditRow(tr("Kết thúc", "Ends")) {
                val later = ChronoUnit.DAYS.between(d.start.toLocalDate(), d.end.toLocalDate())
                val after = when (later) { 0L -> ""; 1L -> tr(" hôm sau", " next day"); else -> tr(" +$later ngày", " +$later days") }
                // A longer event already in the calendar is never cut short by a tap.
                val most = maxOf(initial.end, dayStart.plusDays(2))
                Stepper(clock(d.end.toLocalTime(), use24h) + after, { d = d.copy(end = maxOf(d.end.minusMinutes(STEP_MIN), d.start.plusMinutes(STEP_MIN))) }, { d = d.copy(end = minOf(d.end.plusMinutes(STEP_MIN), most)) }, label = tr("giờ kết thúc", "end time"))
            }
        }
        if (old == null) RepeatEditor(d) { r -> d = d.copy(repeat = r) }
        Field(tr("Địa điểm", "Place"), d.location.orEmpty(), { t -> d = d.copy(location = t.ifBlank { null }) }, autosave = false)
        Field(tr("Ghi chú", "Notes"), d.description.orEmpty(), { t -> d = d.copy(description = t.ifBlank { null }) }, lines = 3, autosave = false)
    }
    Spacer(Modifier.height(18.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Lưu vào lịch “${s.name(cal)}” trên Home Assistant.", "Saved to “${s.name(cal)}” through Home Assistant."), Modifier.weight(1f), style = HearthType.Tiny, maxLines = 2)
        HButton(tr("Hủy", "Cancel"), { leave() })
        Spacer(Modifier.width(10.dp))
        HButton(if (busy) tr("Đang lưu…", "Saving…") else tr("Lưu", "Save"), {
            busy = true
            val draft = d.copy(title = d.title.trim()).onFirstRepeat()
            ui.run(if (old == null) lang.t("Đã thêm “${draft.title}” vào lịch", "“${draft.title}” added") else lang.t("Đã lưu “${draft.title}”", "“${draft.title}” saved")) {
                val r = if (old == null) g.calendar.create(cal, draft) else g.calendar.update(old, draft)
                busy = false
                if (r.isSuccess) close()
                r
            }
        }, icon = "check", style = ButtonStyle.PRIMARY, enabled = d.title.isNotBlank() && d.repeat?.times != 0 && !busy && (old == null || dirty))
    }
}

@Composable
internal fun EditRow(label: String, content: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), style = HearthType.Label)
    content()
}

private fun clock(t: LocalTime, use24h: Boolean) = t.format(DateTimeFormatter.ofPattern(if (use24h) "HH:mm" else "h:mm a", Locale.ENGLISH))
