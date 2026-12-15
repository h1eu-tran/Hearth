package dev.hearth.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.key
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.hearth.domain.Calendars
import dev.hearth.domain.Holidays
import dev.hearth.domain.Lunar
import dev.hearth.domain.calendarNow
import dev.hearth.model.Alert
import dev.hearth.model.AlertLevel
import dev.hearth.model.ClockStyle
import dev.hearth.model.Language
import dev.hearth.model.Link
import dev.hearth.model.TabletSettings
import dev.hearth.model.Weather
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthMotion
import dev.hearth.ui.theme.HearthShapeTile
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.LocalReduceMotion
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Night by the brightness schedule: the hours the tablet dims anyway. */
internal fun isNight(t: TabletSettings, at: LocalTime = LocalTime.now()): Boolean {
    val m = at.hour * 60 + at.minute
    return m >= t.brightness.nightStartMinute || m < t.brightness.dayStartMinute
}

/** How much the shared background darkens while the rest screen shows. */
internal fun restDim(t: TabletSettings): Float = if (isNight(t)) 0.6f else (0.25f - t.screensaverDimPercent / 400f).coerceIn(0f, 0.25f)

/**
 * The rest screen. It lies over the same moving background as the app, so going to rest is the app fading away
 * and the clock rising out of the light. A tap on any empty space goes back; notifications and the calendar
 * answer taps themselves. Everything drifts a few pixels each minute so a wall tablet doesn't burn in.
 */
@Composable
internal fun BoxScope.Screensaver() {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    val last by g.env.lastInteractionMs.state()
    val run by g.scenes.current.state()
    val shell = LocalShell.current
    val now = rememberNow(5_000)
    val idle = cfg.tablet.screensaverAfterMin > 0 && now - last > cfg.tablet.screensaverAfterMin * 60_000L
    val show = shell.resting || (idle && run == null && !shell.paletteOpen && shell.deviceSheet == null)
    LaunchedEffect(show) { shell.covered = show }
    val reduce = LocalReduceMotion.current
    AnimatedVisibility(show, enter = fadeIn(if (reduce) snap() else HearthMotion.ignite()), exit = fadeOut(if (reduce) snap() else HearthMotion.normal())) {
        fun wake() { shell.resting = false; g.env.touched() }
        if (show) BackHandler { wake() }
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) { wake() }) {
            IdleContent(now, onWake = ::wake)
        }
    }
}

@Composable
private fun IdleContent(now: Long, onWake: () -> Unit) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val idle = cfg.tablet.idle
    val weather by g.weather.weather.state()
    val alerts by g.alerts.alerts.state()
    val allCalendars by g.calendar.state.state()
    val cal = remember(allCalendars, cfg.calendar.hidden) { allCalendars.shown(cfg.calendar.hidden) }
    val today = calendarNow(now).toLocalDate()
    val night = idle.nightMinimal && isNight(cfg.tablet)
    // Drifts a little every minute so the wall panel doesn't burn in.
    val step = (now / 60_000L % 8).toInt()
    val shift = Modifier.offset(x = ((step % 4) * 6 - 9).dp, y = ((step / 2) * 5 - 8).dp)

    Column(Modifier.fillMaxSize().then(shift).padding(horizontal = 56.dp, vertical = 40.dp)) {
        if (!night && idle.showStatus) Box(Modifier.appear(order = 0, sheen = false)) { StatusStrip(alerts) }
        if (night) {
            Spacer(Modifier.weight(1f))
            Column(Modifier.fillMaxWidth().graphicsLayer { alpha = 0.72f }, horizontalAlignment = Alignment.CenterHorizontally) {
                BigClock(now, cfg.tablet.use24h, idle.clockStyle, scale = 1.1f)
                DateLines(today, lang, idle.showLunar, center = true)
                Spacer(Modifier.height(22.dp))
                NextUp(now, today, center = true)
            }
            Spacer(Modifier.weight(1f))
            return@Column
        }
        Spacer(Modifier.height(18.dp))
        val right = idle.showCalendar || idle.showAlerts
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Column(Modifier.weight(1.12f).fillMaxHeight(), horizontalAlignment = if (right) Alignment.Start else Alignment.CenterHorizontally) {
                Spacer(Modifier.weight(0.6f))
                Column(Modifier.appear(order = 1, sheen = false), horizontalAlignment = if (right) Alignment.Start else Alignment.CenterHorizontally) {
                    BigClock(now, cfg.tablet.use24h, idle.clockStyle)
                    DateLines(today, lang, idle.showLunar, center = !right)
                }
                Spacer(Modifier.height(18.dp))
                Box(Modifier.appear(order = 2, sheen = false)) { NextUp(now, today, center = !right) }
                Spacer(Modifier.weight(1f))
                if (idle.showWeather) weather?.let { WeatherPane(it, Modifier.fillMaxWidth().appear(order = 4, shape = RoundedCornerShape(32.dp))) }
            }
            if (right) Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                if (idle.showCalendar) MonthPane(today, cal, Modifier.fillMaxWidth().appear(order = 2, shape = RoundedCornerShape(32.dp)))
                if (idle.showAlerts) AlertsPane(alerts, Modifier.fillMaxWidth().weight(1f, fill = false).appear(order = 3, shape = RoundedCornerShape(32.dp))) { onWake(); shell.alertsOpen = true }
            }
        }
    }
}

@Composable
private fun BigClock(now: Long, use24h: Boolean, style: ClockStyle, scale: Float = 1f) {
    val base = HearthType.Clock.copy(
        fontSize = (148 * scale).sp, lineHeight = (150 * scale).sp, letterSpacing = (-0.04).em,
        fontWeight = if (style == ClockStyle.THIN) FontWeight.Light else FontWeight.SemiBold,
    )
    val text = clock(now, use24h)
    val reduce = LocalReduceMotion.current
    // Each digit rolls on its own when it changes, like a flip clock made of light.
    Row {
        text.forEachIndexed { i, ch ->
            key(i) {
                AnimatedContent(
                    ch,
                    transitionSpec = {
                        if (reduce) fadeIn(snap()) togetherWith fadeOut(snap())
                        else (slideInVertically(Liquid.settle()) { it / 2 } + fadeIn(HearthMotion.slow())) togetherWith (slideOutVertically(HearthMotion.slow()) { -it / 2 } + fadeOut(HearthMotion.fast()))
                    },
                    label = "digit",
                ) { c -> Text(c.toString(), style = base, maxLines = 1, softWrap = false) }
            }
        }
    }
}

@Composable
private fun DateLines(today: LocalDate, lang: Language, lunar: Boolean, center: Boolean) {
    Column(horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!center) { Box(Modifier.size(width = 3.dp, height = 26.dp).background(HearthColors.Mint, CircleShape)); Spacer(Modifier.width(14.dp)) }
            Text(longDate(lang), style = HearthType.Display.copy(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Normal))
        }
        if (lunar && lang == Language.VI) {
            val l = remember(today) { Lunar.of(today) }
            Spacer(Modifier.height(6.dp))
            Text(
                "Âm lịch ${l.day} tháng ${l.month}${if (l.leap) " nhuận" else ""}, năm ${l.yearName}",
                style = HearthType.Title.copy(color = HearthColors.Muted, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp),
                modifier = if (center) Modifier else Modifier.padding(start = 17.dp),
            )
        }
    }
}

/** The one next thing: a calendar event, or else a holiday. */
@Composable
private fun NextUp(now: Long, today: LocalDate, center: Boolean) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val all by g.calendar.state.state()
    val cal = remember(all, cfg.calendar.hidden) { all.shown(cfg.calendar.hidden) }
    val event = Calendars.next(cal.events, calendarNow(now), 1).firstOrNull()
    val holiday = remember(today) { Holidays.next(today) }
    val (icon, text) = when {
        event != null -> {
            val day = maxOf(event.firstDay, today)
            "calendar" to "${event.name(lang)} · ${dayName(day, today, lang)}, ${event.timeText(day, lang, cfg.tablet.use24h).replaceFirstChar { it.lowercase() }}"
        }
        holiday != null -> {
            val days = ChronoUnit.DAYS.between(today, holiday.date)
            "sparkles" to "${holiday.name} · " + when (days) { 0L -> tr("hôm nay", "today"); 1L -> tr("ngày mai", "tomorrow"); else -> tr("còn $days ngày", "in $days days") }
        }
        else -> return
    }
    Row(
        Modifier.padding(start = if (center) 0.dp else 17.dp).glass(CircleShape, HearthColors.Card).heightIn(min = 44.dp).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HIcon(icon, tint = HearthColors.Mint, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, style = HearthType.Label.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Home safe, Wi-Fi, battery, Home Assistant and the PC, each a small glass pill. */
@Composable
private fun StatusStrip(alerts: List<Alert>) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val wifi by g.env.wifiName.state()
    val battery by g.env.battery.state()
    val home by g.home.link.state()
    val pc by g.pc.state.state()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(greeting(), style = HearthType.Title.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = HearthColors.Text.copy(alpha = 0.85f)), modifier = Modifier.weight(1f))
        val problems = alerts.count { !it.read && it.level == AlertLevel.ERROR }
        StatusPill(if (problems == 0) tr("Không có sự cố", "No problems") else tr("$problems sự cố", "$problems problems"), if (problems == 0) Tone.GOOD else Tone.BAD, icon = if (problems == 0) "circle-check" else "triangle-alert", height = 40.dp)
        StatusPill(wifi ?: tr("Không có Wi-Fi", "No Wi-Fi"), if (wifi != null) Tone.GOOD else Tone.WARN, icon = if (wifi != null) "wifi" else "wifi-off", height = 40.dp)
        StatusPill(
            if (g.demo) tr("HA mẫu", "Demo HA") else "HA " + home.label(lang).lowercase(),
            when (home) { Link.CONNECTED -> Tone.GOOD; Link.NOT_SET_UP -> Tone.NEUTRAL; else -> Tone.WARN }, icon = "house", height = 40.dp,
        )
        StatusPill("PC " + pc.power.label(lang).lowercase(), if (pc.isOn) Tone.GOOD else Tone.NEUTRAL, icon = "monitor", height = 40.dp)
        battery?.let { b ->
            StatusPill("${b.percent}%" + if (b.charging) tr(" · đang sạc", " · charging") else "", if (b.percent <= 15 && !b.charging) Tone.BAD else Tone.GOOD,
                icon = when { b.charging -> "battery-charging"; b.percent <= 15 -> "battery-low"; b.percent <= 60 -> "battery-medium"; else -> "battery-full" }, height = 40.dp)
        }
    }
}

private fun aqiTone(aqi: Int) = when { aqi <= 50 -> Tone.GOOD; aqi <= 100 -> Tone.WARN; else -> Tone.BAD }
@Composable private fun aqiWord(aqi: Int) = when { aqi <= 50 -> tr("Tốt", "Good"); aqi <= 100 -> tr("Trung bình", "Moderate"); aqi <= 150 -> tr("Kém", "Poor"); else -> tr("Xấu", "Unhealthy") }

/** Outdoors on the left in large type; the details and the indoor sensors on the right. */
@Composable
private fun WeatherPane(w: Weather, modifier: Modifier) {
    val g = LocalGraph.current
    val devices by g.home.devices.state()
    val indoor = devices.values.firstOrNull { it.currentTempC != null && it.humidity != null } ?: devices.values.firstOrNull { it.currentTempC != null }
    val pm = devices.values.firstNotNullOfOrNull { it.pm25 }
    Row(modifier.glass(RoundedCornerShape(32.dp), HearthColors.Card).padding(horizontal = 26.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically) {
        HIcon(weatherIcon(w.code), tint = if (w.code <= 2) HearthColors.Amber else HearthColors.Sky, size = 56.dp)
        Spacer(Modifier.width(20.dp))
        Column {
            Text("${w.tempC}°", style = HearthType.Hero.copy(fontSize = 54.sp, lineHeight = 58.sp))
            Text(w.label + (if (w.highC != null && w.lowC != null) "  ·  ${w.lowC}° – ${w.highC}°" else ""), style = HearthType.Small.copy(color = HearthColors.Text.copy(alpha = 0.8f), fontSize = 14.sp), maxLines = 1)
        }
        Spacer(Modifier.width(26.dp))
        Box(Modifier.width(1.dp).height(78.dp).background(HearthColors.Border2))
        Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                w.feelsLikeC?.let { Mini("thermometer", tr("Cảm giác", "Feels"), "$it°") }
                w.humidity?.let { Mini("droplets", tr("Độ ẩm", "Humidity"), "$it%") }
                w.aqi?.let { Mini("wind", "AQI · ${aqiWord(it).lowercase()}", "$it", aqiTone(it).color()) }
            }
            if (indoor != null) Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                Mini("house", tr("Trong nhà", "Indoors"), "%.1f°".format(indoor.currentTempC).replace('.', ',') + (indoor.humidity?.let { " · $it%" } ?: ""))
                pm?.let { Mini("leaf", "PM2.5", "$it", if (it <= 25) HearthColors.Mint else if (it <= 50) HearthColors.Amber else HearthColors.Rose) }
            }
        }
    }
}

@Composable
private fun Mini(icon: String, label: String, value: String, tint: Color = HearthColors.Text) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        HIcon(icon, tint = HearthColors.Muted, size = 16.dp)
        Spacer(Modifier.width(7.dp))
        Column {
            Text(label, style = HearthType.Tiny, maxLines = 1)
            Text(value, style = HearthType.Label.copy(color = tint, fontSize = 14.sp), maxLines = 1)
        }
    }
}

/** This month with today lit; the arrows look at other months without waking the app. */
@Composable
private fun MonthPane(today: LocalDate, cal: dev.hearth.domain.CalendarState, modifier: Modifier) {
    var month by remember(today.monthValue) { mutableStateOf(YearMonth.from(today)) }
    Box(modifier.glass(RoundedCornerShape(32.dp), HearthColors.Card).padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 8.dp)) {
        MonthGrid(month, today, cal.events, cal, cell = 44.dp, number = HearthType.Label.copy(fontSize = 15.sp), title = HearthType.Title.copy(fontSize = 17.sp))
        Row(Modifier.align(Alignment.TopEnd).offset(y = (-6).dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButtonH("chevron-left", { month = month.minusMonths(1) }, size = 38.dp, bare = true, tint = HearthColors.Muted, contentDescription = tr("Tháng trước", "Previous month"))
            if (month != YearMonth.from(today)) IconButtonH("calendar", { month = YearMonth.from(today) }, size = 38.dp, bare = true, tint = HearthColors.Mint, contentDescription = tr("Về tháng này", "This month"))
            IconButtonH("chevron-right", { month = month.plusMonths(1) }, size = 38.dp, bare = true, tint = HearthColors.Muted, contentDescription = tr("Tháng sau", "Next month"))
        }
    }
}

/** The few notifications that matter: unread first, errors before warnings. A tap opens the detail; × dismisses. */
@Composable
private fun AlertsPane(alerts: List<Alert>, modifier: Modifier, onAll: () -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val shown = remember(alerts) { alerts.sortedWith(compareBy<Alert> { it.read }.thenBy { it.level.ordinal.let { o -> -o } }.thenByDescending { it.atMs }).take(3) }
    var open by remember { mutableStateOf<String?>(null) }
    Column(modifier.glass(RoundedCornerShape(32.dp), HearthColors.Card).padding(horizontal = 18.dp, vertical = 16.dp).animateContentSize(HearthMotion.normal())) {
        Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            HIcon("bell", tint = HearthColors.Muted, size = 18.dp)
            Spacer(Modifier.width(10.dp))
            Text(tr("Thông báo", "Notifications"), style = HearthType.Title.copy(fontSize = 17.sp), modifier = Modifier.weight(1f))
            TextLink(tr("Xem tất cả", "See all"), onAll)
        }
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) Text(tr("Không có gì cần để ý.", "Nothing needs you."), style = HearthType.Small, modifier = Modifier.padding(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            shown.forEach { a ->
                val c = when (a.level) { AlertLevel.ERROR -> HearthColors.Rose; AlertLevel.WARN -> HearthColors.Amber; AlertLevel.INFO -> HearthColors.Sky }
                val expanded = open == a.id
                Row(
                    Modifier.fillMaxWidth().pressable({ open = if (expanded) null else a.id }, shape = HearthShapeTile)
                        .glass(HearthShapeTile, if (a.read) HearthColors.Card else HearthColors.Card2, rim = false)
                        .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBadge(if (a.level == AlertLevel.INFO) "info" else "triangle-alert", c, 38.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.title, style = HearthType.Label.copy(fontSize = 14.sp, color = if (a.read) HearthColors.Muted else HearthColors.Text), maxLines = if (expanded) 3 else 1, overflow = TextOverflow.Ellipsis)
                        a.detail?.let { Text(it, style = HearthType.Tiny, maxLines = if (expanded) 4 else 1, overflow = TextOverflow.Ellipsis) }
                    }
                    Text(ago(a.atMs, lang), style = HearthType.Tiny.copy(color = HearthColors.Faint), modifier = Modifier.padding(start = 8.dp))
                    if (expanded) IconButtonH("x", { g.alerts.dismiss(a.id); open = null }, size = 40.dp, bare = true, tint = HearthColors.Muted, contentDescription = tr("Bỏ thông báo", "Dismiss"))
                    else Spacer(Modifier.width(10.dp))
                }
            }
        }
    }
}
