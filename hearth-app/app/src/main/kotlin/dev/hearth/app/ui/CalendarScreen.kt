package dev.hearth.app.ui

import dev.hearth.ui.components.rememberCardListState
import dev.hearth.ui.components.cardScroll
import dev.hearth.app.AppGraph
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.border
import dev.hearth.domain.EventDraft
import dev.hearth.domain.draft
import java.time.LocalDateTime
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.hearth.domain.CalendarDay
import dev.hearth.domain.CalendarEvent
import dev.hearth.domain.CalendarState
import dev.hearth.domain.CalendarZone
import dev.hearth.domain.Calendars
import dev.hearth.domain.calendarNow
import dev.hearth.model.Language
import dev.hearth.model.Link
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.HIcon
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthType
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val calendarColors = listOf(HearthColors.Mint, HearthColors.Sky, HearthColors.Amber, HearthColors.Rose, Color(0xFFC9A9FF), Color(0xFF7FD8E6), Color(0xFFF5A8D6), Color(0xFFC8DD7E))
internal fun CalendarState.color(calendarId: String): Color = calendarColors[colorIndex(calendarId) % calendarColors.size]

internal fun dayName(day: LocalDate, today: LocalDate, lang: Language): String = when (day) {
    today -> lang.t("Hôm nay", "Today")
    today.plusDays(1) -> lang.t("Ngày mai", "Tomorrow")
    else -> weekday(day, lang) + " " + "%02d/%02d".format(day.dayOfMonth, day.monthValue)
}

internal fun weekday(day: LocalDate, lang: Language) =
    if (lang == Language.EN) day.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
    else if (day.dayOfWeek == DayOfWeek.SUNDAY) "Chủ nhật" else "Thứ ${day.dayOfWeek.value + 1}"

private fun hour(t: LocalTime, use24h: Boolean) = t.format(DateTimeFormatter.ofPattern(if (use24h) "HH:mm" else "h:mm a", Locale.ENGLISH))

/** "09:00–10:00", "Cả ngày", or the side of it that falls on [day]. */
internal fun CalendarEvent.timeText(day: LocalDate, lang: Language, use24h: Boolean): String {
    val (from, to) = timesOn(day)
    return when {
        from != null && to != null -> if (start == end) hour(from, use24h) else "${hour(from, use24h)}–${hour(to, use24h)}"
        from != null -> lang.t("từ ", "from ") + hour(from, use24h)
        to != null -> lang.t("đến ", "until ") + hour(to, use24h)
        else -> lang.t("Cả ngày", "All day")
    }
}

/** "ngày 2/3" for an event over several days. */
private fun CalendarEvent.part(day: LocalDate, lang: Language): String? {
    val all = ChronoUnit.DAYS.between(firstDay, lastDay) + 1
    return if (all < 2) null else (ChronoUnit.DAYS.between(firstDay, day) + 1).let { lang.t("ngày $it/$all", "day $it/$all") }
}

internal fun CalendarEvent.name(lang: Language) = title.ifBlank { lang.t("Không có tiêu đề", "No title") }

/** Reads the calendars again, and says so when that didn't work for one that is shown. */
private suspend fun reloadCalendar(g: AppGraph, lang: Language): Result<Unit> {
    g.calendar.refresh()
    val failed = g.calendar.state.value.shown(g.config.config.value.calendar.hidden).stale
    return if (failed) Result.failure(IllegalStateException(lang.t("Chưa tải được lịch từ Home Assistant", "Couldn't load the calendars from Home Assistant"))) else Result.success(Unit)
}

internal fun updatedText(s: CalendarState, lang: Language): String? =
    s.updatedAtMs?.let { (if (s.stale) lang.t("Chưa tải được, cập nhật lúc ", "Not loaded, updated at ") else lang.t("Cập nhật lúc ", "Updated at ")) + Instant.ofEpochMilli(it).atZone(CalendarZone).let { t -> if (t.toLocalDate() == LocalDate.now(CalendarZone)) t.format(DateTimeFormatter.ofPattern("HH:mm")) else t.format(DateTimeFormatter.ofPattern("HH:mm, dd/MM")) } }
        ?: if (s.stale) lang.t("Chưa đọc được hết lịch", "Some calendars can't be read") else null

@Composable
fun CalendarScreen() {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val all by g.calendar.state.state()
    val s = remember(all, cfg.calendar.hidden) { all.shown(cfg.calendar.hidden) }
    val link by g.home.link.state()
    val now = calendarNow(rememberNow(30_000))
    val today = now.toLocalDate()
    val events = s.events
    val days = Calendars.upcoming(events, now)
    // The month on the right, and the day shown on the left; no day means the next 7 days.
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var day by remember { mutableStateOf<LocalDate?>(null) }
    fun show(d: LocalDate?) { day = d; if (d != null) month = YearMonth.from(d) }
    LaunchedEffect(month) { g.calendar.look(month.takeIf { it != YearMonth.from(today) }) }
    DisposableEffect(Unit) { onDispose { g.scope.launch { g.calendar.look(null) } } }
    val addable = s.calendars.filter { it.canCreate && it.id !in cfg.calendar.hidden }
    fun add(at: LocalDateTime) {
        val cal = addable.firstOrNull() ?: return
        shell.sheet = SheetRequest(720.dp) { close -> EventEditor(null, EventDraft("", at, at.plusHours(1), false), cal.id, close) }
    }
    fun open(e: CalendarEvent, on: LocalDate) { shell.sheet = SheetRequest(560.dp) { close -> EventDetail(e, on, s, close) } }
    Row(Modifier.fillMaxSize().padding(bottom = HearthDims.Page), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1.45f).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Segmented(listOf(false to lang.t("7 ngày tới", "Next 7 days"), true to lang.t("Theo ngày", "By day")), day != null, { by -> show(if (by) day ?: today else null) })
                day?.let { d ->
                    Spacer(Modifier.width(6.dp))
                    IconButtonH("chevron-left", { show(d.minusDays(1)) }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Ngày trước", "Day before"))
                    Text(dayName(d, today, lang), Modifier.weight(1f, fill = false), style = HearthType.Title.copy(color = if (d == today) HearthColors.Mint else HearthColors.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButtonH("chevron-right", { show(d.plusDays(1)) }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Ngày sau", "Day after"))
                }
                Spacer(Modifier.weight(1f))
                if (s.stale) updatedText(s, lang)?.let { StatusPill(it, Tone.WARN, icon = "wifi-off") }
                IconButtonH("refresh-cw", { ui.run { reloadCalendar(g, lang) } }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Tải lại lịch", "Reload the calendar"))
                if (addable.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    HButton(tr("Thêm", "Add"), { add(newEventTime(day ?: today, now)) }, icon = "plus", compact = true)
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val d = day
                when {
                    d != null -> DayTimeline(d, now, s, cfg.tablet.use24h, { e -> open(e, d) }, if (addable.isEmpty()) null else { t -> add(d.atTime(t)) })
                    days.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp), state = rememberCardListState()) {
                        days.forEach { x -> item(x.date.toString()) { DaySection(x, today, s, cfg.tablet.use24h, { show(x.date) }) { e, on -> open(e, on) } } }
                    }
                    s.calendars.isEmpty() && link != Link.CONNECTED -> Middle { Unreachable(tr("Chưa đọc được lịch", "Can't read the calendar"), tr("Home Assistant: ", "Home Assistant: ") + link.label(lang).lowercase(), tr("Kết nối", "Connections"), { shell.open(Section.TABLET, TABLET_CONNECTIONS_PAGE) }, icon = "calendar", actionIcon = null) }
                    s.calendars.isEmpty() && s.stale -> Middle { Unreachable(tr("Chưa đọc được lịch", "Can't read the calendar"), tr("Home Assistant không trả lời phần lịch.", "Home Assistant didn't answer for calendars."), tr("Thử lại", "Try again"), { ui.run { reloadCalendar(g, lang) } }, icon = "calendar") }
                    s.calendars.isEmpty() && s.updatedAtMs == null -> Middle { Text(tr("Đang tải lịch…", "Loading calendars…"), style = HearthType.Body.copy(color = HearthColors.Muted)) }
                    s.calendars.isEmpty() -> Middle { Unreachable(tr("Chưa có lịch nào", "No calendars yet"), tr("Trong Home Assistant, thêm tích hợp Google Calendar. Lịch sẽ tự hiện ở đây.", "Add the Google Calendar integration in Home Assistant. Calendars show up here by themselves."), null, {}, icon = "calendar") }
                    s.stale -> Middle { Unreachable(tr("Chưa đọc được hết lịch", "Some calendars can't be read"), tr("Có thể còn sự kiện chưa hiện ở đây.", "There may be events that aren't shown here."), tr("Thử lại", "Try again"), { ui.run { reloadCalendar(g, lang) } }, icon = "calendar") }
                    else -> Middle { Unreachable(tr("7 ngày tới chưa có sự kiện nào", "Nothing in the next 7 days"), if (cfg.calendar.hidden.isNotEmpty()) tr("Có lịch đang ẩn, xem ở cột bên phải.", "Some calendars are hidden; see the list on the right.") else null, if (addable.isEmpty()) null else tr("Thêm sự kiện", "Add an event"), { add(newEventTime(today, now)) }, icon = "calendar", actionIcon = "plus") }
                }
            }
        }
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            MonthGrid(month, today, events, s, cell = 46.dp, number = HearthType.Label, title = HearthType.Title, selected = day, onPick = { show(it) }, onMonth = { by -> month = if (by == 0L) YearMonth.from(today) else month.plusMonths(by) })
            Spacer(Modifier.height(18.dp))
            Divider()
            Spacer(Modifier.height(10.dp))
            val scroll = rememberScrollState()
            // The legend is also where a calendar is shown or hidden: tap its name.
            Column(Modifier.weight(1f).fadeEnd(scroll).cardScroll(scroll)) {
                s.calendars.forEach { c ->
                    val shown = c.id !in cfg.calendar.hidden
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = HearthDims.Touch)
                            .semantics(mergeDescendants = true) { stateDescription = if (shown) lang.t("Đang hiện", "Shown") else lang.t("Đang ẩn", "Hidden") }
                            .pressable({ g.scope.launchUpdate(g) { x -> x.copy(calendar = x.calendar.copy(hidden = if (shown) (x.calendar.hidden + c.id).distinct() else x.calendar.hidden - c.id)) } }, shape = HearthShapeSmall)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Dot(if (shown) s.color(c.id) else HearthColors.Border2, 10.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(c.name, Modifier.weight(1f), style = HearthType.Small.copy(color = if (shown) HearthColors.Text else HearthColors.Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!c.canCreate && !c.canDelete) { Text(tr("chỉ xem", "view only"), style = HearthType.Tiny); Spacer(Modifier.width(10.dp)) }
                        HIcon(if (shown) "eye" else "eye-off", tint = if (shown) HearthColors.Muted else HearthColors.Faint, size = 16.dp)
                    }
                }
            }
            if (s.calendars.isNotEmpty()) Text(tr("Chạm vào một lịch để ẩn hoặc hiện. Chạm vào một ngày để xem cả ngày đó.", "Tap a calendar to hide or show it. Tap a day to see all of it."), style = HearthType.Tiny)
        }
    }
}

/** A new event starts at the next whole hour today, at 09:00 tomorrow late at night, or at 09:00 on another day. */
internal fun newEventTime(day: LocalDate, now: LocalDateTime): LocalDateTime = when {
    day != now.toLocalDate() -> day.atTime(9, 0)
    now.hour < 23 -> day.atTime(now.hour + 1, 0)
    else -> day.plusDays(1).atTime(9, 0)
}

@Composable
private fun Middle(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }

@Composable
private fun DaySection(d: CalendarDay, today: LocalDate, s: CalendarState, use24h: Boolean, showDay: () -> Unit, open: (CalendarEvent, LocalDate) -> Unit) {
    val lang = LocalLang.current
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Row(Modifier.pressable(showDay, shape = HearthShapeSmall).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(dayName(d.date, today, lang), style = HearthType.Title.copy(color = if (d.date == today) HearthColors.Mint else HearthColors.Text))
            if (d.date <= today.plusDays(1)) {
                Spacer(Modifier.width(10.dp))
                Text(weekday(d.date, lang) + " %02d/%02d".format(d.date.dayOfMonth, d.date.monthValue), style = HearthType.Tiny)
            }
        }
        Spacer(Modifier.height(4.dp))
        d.events.forEach { e ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).pressable({ open(e, d.date) }, shape = HearthShapeSmall).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(e.timeText(d.date, lang, use24h), Modifier.width(if (use24h) 112.dp else 148.dp), style = HearthType.Label.copy(color = HearthColors.Muted), maxLines = 1)
                Dot(s.color(e.calendarId), 10.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.name(lang), style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val under = listOfNotNull(e.location, e.part(d.date, lang)).joinToString(", ")
                    if (under.isNotEmpty()) Text(under, style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(12.dp))
                Text(s.name(e.calendarId), Modifier.widthIn(max = 130.dp), style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Everything about one event, with a way to change or delete it where its calendar allows. */
@Composable
internal fun ColumnScope.EventDetail(e: CalendarEvent, day: LocalDate, s: CalendarState, close: () -> Unit) {
    val lang = LocalLang.current
    val g = LocalGraph.current
    val use24h = g.config.config.value.tablet.use24h
    val today = LocalDate.now(CalendarZone)
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(e.name(lang), style = HearthType.Display, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) { Dot(s.color(e.calendarId), 10.dp); Spacer(Modifier.width(10.dp)); Text(s.name(e.calendarId), style = HearthType.Small) }
        }
        IconButtonH("x", close, bare = true, tint = HearthColors.Muted, contentDescription = tr("Đóng", "Close"))
    }
    Spacer(Modifier.height(18.dp))
    val whole = if (e.firstDay == e.lastDay) "${dayName(day, today, lang)}, ${e.timeText(day, lang, use24h)}"
    else if (e.allDay) "${dayName(e.firstDay, today, lang)} – ${dayName(e.lastDay, today, lang)}, ${lang.t("cả ngày", "all day")}"
    else "${hour(e.start.toLocalTime(), use24h)} ${dayName(e.firstDay, today, lang)} – ${hour(e.end.toLocalTime(), use24h)} ${dayName(e.end.toLocalDate(), today, lang)}"
    DetailRow("clock", whole)
    e.location?.let { DetailRow("map-pin", it) }
    e.description?.let { text ->
        Spacer(Modifier.height(12.dp))
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).fadeEnd(scroll).cardScroll(scroll)) { Text(text, style = HearthType.Body) }
    }
    Spacer(Modifier.height(18.dp))
    val shell = LocalShell.current
    val ui = LocalUi.current
    val now by g.calendar.state.state()
    val change = now.canChange(e); val remove = now.canDelete(e)
    // One that repeats has more buttons, so what can't be done here is said above them.
    val note = when {
        !change && !remove -> tr("Lịch “${s.name(e.calendarId)}” chỉ xem được, không sửa ở đây.", "“${s.name(e.calendarId)}” can only be viewed here.")
        !change -> tr("Lịch này chỉ cho thêm và xóa qua Home Assistant. Muốn sửa thì sửa trên điện thoại.", "This calendar can only be added to and deleted from here. Change it on your phone.")
        else -> null
    }
    val series = remove && e.repeats
    if (series && note != null) { Text(note, style = HearthType.Tiny); Spacer(Modifier.height(12.dp)) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (!series && note != null) Text(note, Modifier.weight(1f), style = HearthType.Tiny) else Spacer(Modifier.weight(1f))
        if (series) HButton(tr("Xóa cả chuỗi", "Delete all"), { askDeleteSeries(shell, ui, g, lang, e, now, close) }, icon = "trash-2", style = ButtonStyle.DANGER)
        if (series && e.recurrenceId != null) Spacer(Modifier.width(10.dp))
        // Without something that picks out this time, deleting it would take the others along.
        if (remove && (!series || e.recurrenceId != null)) HButton(if (series) tr("Xóa lần này", "Delete this one") else tr("Xóa", "Delete"), { askDeleteEvent(shell, ui, g, lang, e, now, close) }, icon = "trash-2")
        if (change) { Spacer(Modifier.width(10.dp)); HButton(tr("Sửa", "Edit"), { shell.sheet = SheetRequest(720.dp) { c -> EventEditor(e, e.draft(), e.calendarId, c) } }, icon = "pencil", style = ButtonStyle.PRIMARY) }
    }
    Spacer(Modifier.height(4.dp))
}

/** Asks first: a deleted event leaves Google too. It comes back with Undo where the calendar can add. */
private fun askDeleteEvent(shell: ShellState, ui: Ui, g: AppGraph, lang: Language, e: CalendarEvent, s: CalendarState, close: () -> Unit) {
    val body = if (e.repeats) lang.t("Chỉ xóa lần này, các lần khác vẫn giữ.", "Only this time goes; the others stay.") else lang.t("Sự kiện bị xóa khỏi lịch “${s.name(e.calendarId)}”, cả trên điện thoại.", "It's deleted from “${s.name(e.calendarId)}”, on your phone too.")
    val back = s.info(e.calendarId)?.canCreate == true && !e.repeats
    shell.ask(lang.t("Xóa “${e.name(lang)}”?", "Delete “${e.name(lang)}”?"), body, lang.t("Xóa", "Delete"), hold = false) {
        // Undo adds it back with what the tablet knows of it: title, time, place and notes.
        val undo: (suspend () -> Unit)? = if (back) suspend { g.calendar.create(e.calendarId, e.draft()).onFailure { ui.toast.show(friendlyError(it, lang), Tone.BAD) }; Unit } else null
        ui.run(lang.t("Đã xóa “${e.name(lang)}”", "“${e.name(lang)}” deleted"), undo = undo) {
            g.calendar.delete(e).also { if (it.isSuccess) close() }
        }
    }
}

/** Every time of an event that repeats. There is no Undo, so it takes a press and hold. */
private fun askDeleteSeries(shell: ShellState, ui: Ui, g: AppGraph, lang: Language, e: CalendarEvent, s: CalendarState, close: () -> Unit) = shell.ask(
    lang.t("Xóa cả chuỗi “${e.name(lang)}”?", "Delete every “${e.name(lang)}”?"),
    lang.t("Mọi lần lặp, kể cả các lần đã qua, bị xóa khỏi lịch “${s.name(e.calendarId)}”, cả trên điện thoại. Không hoàn tác được.", "Every time it repeats, past ones too, is deleted from “${s.name(e.calendarId)}”, on your phone too. This can't be undone."),
    lang.t("Giữ để xóa", "Hold to delete"), hold = true,
) {
    ui.run(lang.t("Đã xóa cả chuỗi “${e.name(lang)}”", "Every “${e.name(lang)}” deleted")) { g.calendar.delete(e, series = true).also { if (it.isSuccess) close() } }
}

@Composable
private fun DetailRow(icon: String, text: String) = Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
    HIcon(icon, tint = HearthColors.Muted, size = 18.dp)
    Spacer(Modifier.width(14.dp))
    Text(text, style = HearthType.Body, maxLines = 3, overflow = TextOverflow.Ellipsis)
}

/** One month, Monday first. Today is filled, and each day carries a dot per calendar that has something on it. */
@Composable
internal fun MonthGrid(
    month: YearMonth, today: LocalDate, events: List<CalendarEvent>, s: CalendarState, cell: Dp, number: TextStyle, title: TextStyle, modifier: Modifier = Modifier,
    /** Ringed, for the day shown beside it. */
    selected: LocalDate? = null,
    onPick: ((LocalDate) -> Unit)? = null,
    /** Months to move by; 0 goes back to this month. Without it the month stays put, as on the rest screen. */
    onMonth: ((Long) -> Unit)? = null,
) {
    val lang = LocalLang.current
    val marks = remember(month, events) { Calendars.marks(events, month) }
    val big = cell >= 60.dp
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (lang == Language.VI) "Tháng ${month.monthValue}, ${month.year}" else month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)), Modifier.weight(1f), style = title)
            if (onMonth != null) {
                if (month != YearMonth.from(today)) TextLink(tr("Hôm nay", "Today"), { onMonth(0) }, icon = null)
                IconButtonH("chevron-left", { onMonth(-1) }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Tháng trước", "Month before"))
                IconButtonH("chevron-right", { onMonth(1) }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Tháng sau", "Month after"))
            }
        }
        Spacer(Modifier.height(if (big) 18.dp else 12.dp))
        val heads = if (lang == Language.VI) listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN") else listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
        Row(Modifier.fillMaxWidth()) { heads.forEach { Text(it, Modifier.weight(1f), style = number.copy(color = HearthColors.Faint, fontSize = number.fontSize * 0.8f), textAlign = TextAlign.Center) } }
        Spacer(Modifier.height(6.dp))
        Calendars.grid(month).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { d ->
                    Column(Modifier.weight(1f).height(cell).then(if (d != null && onPick != null) Modifier.pressable({ onPick(d) }, shape = HearthShapeSmall) else Modifier), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (d == null) return@Column
                        val here = d == today
                        Box(Modifier.size(cell * 0.68f).clip(CircleShape).background(if (here) HearthColors.Mint else Color.Transparent).then(if (d == selected && !here) Modifier.border(2.dp, HearthColors.Mint, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                            Text("${d.dayOfMonth}", style = number.copy(color = if (here) HearthColors.OnMint else if (d < today) HearthColors.Faint else HearthColors.Text, fontWeight = if (here) FontWeight.SemiBold else number.fontWeight), softWrap = false)
                        }
                        Spacer(Modifier.height(cell * 0.05f))
                        Row(horizontalArrangement = Arrangement.spacedBy(if (big) 4.dp else 3.dp)) { marks[d].orEmpty().take(4).forEach { Dot(s.color(it), if (big) 8.dp else 5.dp) } }
                    }
                }
            }
        }
    }
}

/** What's next, large enough to read from across the room. */
@Composable
internal fun RestEvents(events: List<CalendarEvent>, s: CalendarState, use24h: Boolean) {
    val lang = LocalLang.current
    val now = calendarNow(rememberNow(30_000))
    val today = now.toLocalDate()
    val next = Calendars.next(events, now, 4)
    val title = HearthType.Display.copy(fontSize = HearthType.Display.fontSize * 1.15f, lineHeight = HearthType.Display.lineHeight * 1.15f)
    val time = HearthType.Title.copy(fontSize = HearthType.Title.fontSize * 1.3f, lineHeight = HearthType.Title.lineHeight * 1.25f, fontWeight = FontWeight.Medium)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (next.isEmpty() && s.calendars.isNotEmpty() && !s.stale) Text(tr("Chưa có sự kiện sắp tới", "Nothing coming up"), style = time.copy(color = HearthColors.Muted))
        next.forEach { e ->
            val day = maxOf(e.firstDay, today)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 5.dp, height = 54.dp).clip(CircleShape).background(s.color(e.calendarId)))
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.name(lang), style = title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${dayName(day, today, lang)}, ${e.timeText(day, lang, use24h).replaceFirstChar { it.lowercase() }}", style = time, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (s.stale) updatedText(s, lang)?.let { Text(it, style = time.copy(color = HearthColors.Amber)) }
    }
}

