package dev.hearth.app.ui

import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import dev.hearth.model.HearthConfig
import dev.hearth.model.Route
import dev.hearth.model.PcState
import dev.hearth.model.StepStatus
import dev.hearth.model.Tint
import dev.hearth.model.Trigger
import dev.hearth.ui.components.PcHearth
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.LocalReduceMotion
import dev.hearth.domain.SunCalc
import dev.hearth.model.Schedule
import dev.hearth.model.SunEvent
import java.time.LocalDate
import java.time.LocalDateTime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hearth.app.AppGraph
import dev.hearth.domain.DeviceWords
import dev.hearth.model.ControlKind
import dev.hearth.model.Device
import dev.hearth.model.DeviceControl
import dev.hearth.model.DeviceState
import java.util.Locale
import dev.hearth.model.DeviceType
import dev.hearth.model.Language
import dev.hearth.model.Link
import dev.hearth.model.PcPower
import dev.hearth.ui.components.Tone
import dev.hearth.ui.components.ToastState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val LocalGraph = staticCompositionLocalOf<AppGraph> { error("No graph") }
val LocalLang = staticCompositionLocalOf { Language.VI }
val LocalUi = staticCompositionLocalOf<Ui> { error("No ui") }

/** Pick the Vietnamese or English text for the current language. */
@Composable
fun tr(vi: String, en: String): String = if (LocalLang.current == Language.VI) vi else en

fun Language.t(vi: String, en: String) = if (this == Language.VI) vi else en

@Composable
fun <T> StateFlow<T>.state(): State<T> = collectAsStateWithLifecycle()

/** Runs work off the UI thread and shows a toast when it fails, or a success message if given. */
class Ui(val scope: CoroutineScope, val toast: ToastState, private val lang: () -> Language) {
    fun run(success: String? = null, undo: (suspend () -> Unit)? = null, block: suspend () -> Result<*>) {
        scope.launch {
            val r = runCatching { block() }.getOrElse { Result.failure<Unit>(it) }
            r.onSuccess { if (success != null) say(success, Tone.GOOD, undo) }
                .onFailure { toast.show(friendlyError(it, lang()), Tone.BAD) }
        }
    }

    fun say(text: String, tone: Tone = Tone.NEUTRAL, undo: (suspend () -> Unit)? = null) =
        if (undo == null) toast.show(text, tone) else toast.show(text, tone, lang().t("Hoàn tác", "Undo")) { scope.launch { undo() } }
}

/**
 * A failure in words a person can act on. Raw exception text ("failed to connect to /100.x… after 10000ms")
 * never reaches the screen; messages the app wrote itself for people (no stack-trace look) pass through.
 */
fun friendlyError(e: Throwable, lang: Language): String {
    val all = generateSequence(e) { it.cause }.toList()
    val msg = e.message.orEmpty()
    return when {
        all.any { it is java.net.SocketTimeoutException || it is kotlinx.coroutines.TimeoutCancellationException } ->
            lang.t("Chờ lâu quá mà không có trả lời. Thiết bị có đang bật và cùng mạng không?", "No answer in time. Is it on and on the same network?")
        all.any { it is java.net.UnknownHostException } -> lang.t("Không tìm thấy địa chỉ này. Kiểm tra Internet hoặc Tailscale.", "Couldn't find that address. Check the internet or Tailscale.")
        all.any { it is java.net.ConnectException || it is java.net.NoRouteToHostException } -> lang.t("Không kết nối được. Máy kia có đang bật không?", "Couldn't connect. Is the other end on?")
        all.any { it is javax.net.ssl.SSLException } -> lang.t("Kết nối bảo mật bị từ chối. Thử ghép nối lại.", "The secure connection was refused. Try pairing again.")
        Regex("\\b401\\b|\\b403\\b|unauthori[sz]ed", RegexOption.IGNORE_CASE).containsMatchIn(msg) -> lang.t("Mã truy cập không đúng hoặc đã hết hạn.", "The access token is wrong or expired.")
        Regex("\\b404\\b").containsMatchIn(msg) -> lang.t("Không tìm thấy mục này ở phía bên kia.", "The other end doesn't have that.")
        msg.isBlank() || Regex("Exception|/\\d+\\.\\d+|\\bat [a-z]+\\.|\\d+\\s?ms\\b|port \\d").containsMatchIn(msg) -> lang.t("Chưa làm được. Thử lại sau chút nữa.", "That didn't work. Try again in a moment.")
        else -> msg
    }
}

/** Changes the configuration and offers Undo. [undo] reverses only this change, so anything edited since then stays. */
fun Ui.change(g: AppGraph, text: String, undo: (HearthConfig) -> HearthConfig, change: (HearthConfig) -> HearthConfig) {
    g.scope.launchUpdate(g, change)
    say(text, Tone.NEUTRAL) { g.saves.update(undo) }
}

/** Saves a finished form, and says so only once it is on disk. [change] gives null when what was being edited is gone. */
fun Ui.save(g: AppGraph, text: String, change: (HearthConfig) -> HearthConfig?) {
    g.scope.launch {
        var gone = false
        val saved = g.saves.update { old -> change(old).also { gone = it == null } ?: old }.isSuccess
        val lang = g.config.config.value.tablet.language
        if (gone) say(lang.t("Chưa lưu: mục này đã bị xóa", "Not saved: this item was removed"), Tone.WARN) else if (saved) say(text, Tone.GOOD)
    }
}

/** Puts a removed item back where it was, unless it's already there. */
fun <T> List<T>.putBack(item: T, index: Int): List<T> =
    if (item in this) this else toMutableList().also { it.add(index.coerceIn(0, size), item) }

/** Runs a config change on the graph scope. */
fun CoroutineScope.launchUpdate(g: AppGraph, change: (HearthConfig) -> HearthConfig) {
    launch { g.saves.update(change) }
}

/** A pager whose page the shell remembers, so other screens and the palette can jump straight to a page. */
@Composable
fun rememberSectionPager(section: Section, count: Int): PagerState {
    val shell = LocalShell.current
    val state = rememberPagerState((shell.pages[section] ?: 0).coerceIn(0, (count - 1).coerceAtLeast(0))) { count }
    LaunchedEffect(state.settledPage) { shell.pages[section] = state.settledPage }
    val want = shell.pages[section]
    val reduce = LocalReduceMotion.current
    // Also waits for the page itself: a new button can ask for a page that only exists a moment later.
    LaunchedEffect(want, count) {
        if (want != null && want != state.settledPage && want < count) { if (reduce) state.scrollToPage(want) else state.animateScrollToPage(want) }
    }
    return state
}

private val hm = DateTimeFormatter.ofPattern("HH:mm")
private val hma = DateTimeFormatter.ofPattern("h:mm a")
fun clock(ms: Long, use24h: Boolean = true): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(if (use24h) hm else hma)
/** A past moment: the time alone for today, with its day before that. */
fun pastClock(ms: Long, lang: Language, use24h: Boolean = true, today: LocalDate = LocalDate.now()): String {
    val day = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    return when (day) {
        today -> clock(ms, use24h)
        today.minusDays(1) -> lang.t("Hôm qua ", "Yesterday ") + clock(ms, use24h)
        else -> "${day.dayOfMonth}/${day.monthValue} " + clock(ms, use24h)
    }
}
fun minuteLabel(m: Int): String = "%02d:%02d".format(m / 60, m % 60)

fun ago(ms: Long, lang: Language, now: Long = System.currentTimeMillis()): String {
    val s = ((now - ms) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> lang.t("vừa xong", "just now")
        s < 3600 -> lang.t("${s / 60} phút trước", "${s / 60} min ago")
        s < 86400 -> lang.t("${s / 3600} giờ trước", "${s / 3600} h ago")
        else -> lang.t("${s / 86400} ngày trước", "${s / 86400} d ago")
    }
}

fun duration(sec: Long, lang: Language): String {
    val d = sec / 86400; val h = (sec % 86400) / 3600; val m = (sec % 3600) / 60
    return when {
        d > 0 -> lang.t("${d} ngày ${h} giờ", "${d}d ${h}h")
        h > 0 && m == 0L -> lang.t("${h} giờ", "${h}h")
        h > 0 -> lang.t("${h} giờ ${m} phút", "${h}h ${m}m")
        else -> lang.t("${m} phút", "${m} min")
    }
}

fun mmss(sec: Int) = "%d:%02d".format(sec / 60, sec % 60)

fun PcPower.label(lang: Language) = when (this) {
    PcPower.OFF -> lang.t("Đang tắt", "Off")
    PcPower.BOOTING -> lang.t("Đang khởi động", "Starting")
    PcPower.ON -> lang.t("Đang bật", "On")
    PcPower.SHUTTING_DOWN -> lang.t("Đang tắt máy", "Shutting down")
    PcPower.SLEEPING -> lang.t("Đang ngủ", "Asleep")
    PcPower.UNKNOWN -> lang.t("Không rõ", "Unknown")
}

fun PcPower.tone() = when (this) {
    PcPower.ON -> Tone.GOOD
    PcPower.BOOTING, PcPower.SHUTTING_DOWN -> Tone.WARN
    PcPower.SLEEPING -> Tone.INFO
    else -> Tone.NEUTRAL
}

fun Link.label(lang: Language) = when (this) {
    Link.CONNECTED -> lang.t("Đã kết nối", "Connected")
    Link.CONNECTING -> lang.t("Đang kết nối", "Connecting")
    Link.OFFLINE -> lang.t("Mất kết nối", "Offline")
    Link.NOT_SET_UP -> lang.t("Chưa thiết lập", "Not set up")
}

fun Link.tone() = when (this) {
    Link.CONNECTED -> Tone.GOOD
    Link.CONNECTING -> Tone.WARN
    Link.OFFLINE -> Tone.BAD
    Link.NOT_SET_UP -> Tone.NEUTRAL
}

fun DeviceType.icon() = when (this) {
    DeviceType.LIGHT -> "lightbulb"
    DeviceType.STRIP -> "audio-lines"
    DeviceType.PLUG -> "plug"
    DeviceType.FAN -> "fan"
    DeviceType.PURIFIER -> "wind"
    DeviceType.CLIMATE -> "snowflake"
    DeviceType.CAMERA -> "cctv"
    DeviceType.SENSOR -> "thermometer"
    DeviceType.SCENE_BUTTON -> "radio"
    DeviceType.PHONE -> "smartphone"
}

/** A short state line for a device tile. */
fun deviceSub(type: DeviceType, s: DeviceState?, lang: Language): String {
    if (s == null) return "…"
    if (!s.available) return lang.t("Không phản hồi", "Unavailable")
    return when (type) {
        DeviceType.LIGHT, DeviceType.STRIP -> if (s.on) (s.channels.takeIf { it.isNotEmpty() }?.let { c -> lang.t("${c.count { it.on }}/${c.size} đang bật", "${c.count { it.on }}/${c.size} on") } ?: s.brightness?.let { "$it%" } ?: lang.t("Bật", "On")) else lang.t("Tắt", "Off")
        DeviceType.FAN -> if (s.on) listOfNotNull(speedText(s, lang), s.mode?.let { DeviceWords.mode(it, lang) }).joinToString(", ").ifEmpty { lang.t("Bật", "On") }
            else if (s.controls.any { it.kind == ControlKind.LIGHT && it.on }) lang.t("Tắt, đèn đang bật", "Off, light on") else lang.t("Tắt", "Off")
        DeviceType.PURIFIER -> listOfNotNull(if (s.on) s.mode?.let { DeviceWords.mode(it, lang) } ?: speedText(s, lang) ?: lang.t("Bật", "On") else lang.t("Tắt", "Off"), s.pm25?.let { "PM2.5 $it" }).joinToString(", ")
        DeviceType.PLUG -> if (s.on) (s.powerW?.let { "${it.toInt()} W" } ?: lang.t("Bật", "On")) else lang.t("Tắt", "Off")
        // What it's set to comes first; the room's own temperature is named, so the two can't be confused.
        DeviceType.CLIMATE -> listOfNotNull(
            if (!s.on) lang.t("Tắt", "Off") else s.targetTempC?.let { "%.0f°".format(it) } ?: lang.t("Bật", "On"),
            s.currentTempC?.let { lang.t("phòng ${num(it, lang)}°", "room ${num(it, lang)}°") },
        ).joinToString(", ")
        DeviceType.CAMERA -> if (s.personDetected) lang.t("Có người", "Person") else lang.t("Trực tuyến", "Live")
        DeviceType.SENSOR -> listOfNotNull(s.currentTempC?.let { "${num(it, lang)}°" }, s.humidity?.let { "$it%" }).joinToString(", ").ifEmpty { s.pm25?.let { "PM2.5 $it" } ?: s.mode ?: "—" }
        DeviceType.SCENE_BUTTON -> s.mode?.let { lang.t("Vừa gửi: $it", "Last sent: $it") } ?: lang.t("Điều khiển từ xa", "Remote")
        DeviceType.PHONE -> s.phone?.let { p -> listOfNotNull(placeText(p.place, lang), p.battery?.let { b -> if (p.charging) lang.t("$b%, đang sạc", "$b%, charging") else "$b%" }).joinToString(", ") }.orEmpty().ifEmpty { "—" }
    }
}

/** Where a phone is, in words. A zone goes by the name it has in Home Assistant. */
fun placeText(place: String?, lang: Language): String? = when (place) {
    null -> null
    "home" -> lang.t("Ở nhà", "Home")
    "not_home" -> lang.t("Đi vắng", "Away")
    else -> place
}

/** The fan's own speed number when it has one, percent when it is smooth. */
fun speedText(s: DeviceState, lang: Language): String? = s.level?.let { lang.t("Số $it", "Speed $it") } ?: s.speed?.let { "$it%" }

/** One decimal at most, with a comma in Vietnamese. */
fun num(v: Double, lang: Language): String = (if (v % 1.0 == 0.0) v.toInt().toString() else "%.1f".format(Locale.ENGLISH, v)).let { if (lang == Language.VI) it.replace('.', ',') else it }

/** Air colour by PM2.5, calm until it is worth acting on. */
/** Filter life: fine above a quarter, amber below, red when it's nearly spent. */
fun filterColor(percent: Double): Color = when { percent <= 10 -> HearthColors.Rose; percent <= 25 -> HearthColors.Amber; else -> HearthColors.Mint }

fun airColor(pm25: Int?): Color = when {
    pm25 == null -> HearthColors.Faint
    pm25 <= 35 -> HearthColors.Mint
    pm25 <= 55 -> HearthColors.Amber
    else -> HearthColors.Rose
}

/** The colour follows the same verdict as the word next to it: the purifier's own when it gives one. */
fun airTint(s: DeviceState): Color = when (s.reading(dev.hearth.model.ReadingKind.AIR_QUALITY)?.value?.trim()?.lowercase()) {
    "excellent", "good" -> HearthColors.Mint
    "moderate", "fair" -> HearthColors.Amber
    "poor", "bad", "unhealthy", "serious", "severe" -> HearthColors.Rose
    else -> airColor(s.pm25)
}

/** A light shows its real colour; everything else uses the colour of what it does. */
fun deviceTint(type: DeviceType, s: DeviceState?): Color? = when (type) {
    DeviceType.LIGHT, DeviceType.STRIP -> s?.colorRgb?.let { Color(0xFF000000.toInt() or it) } ?: if ((s?.colorTempK ?: 0) >= 4800) Color(0xFFF4F1E8) else HearthColors.Amber
    DeviceType.CLIMATE, DeviceType.FAN, DeviceType.SCENE_BUTTON -> HearthColors.Sky
    DeviceType.PLUG, DeviceType.PURIFIER -> HearthColors.Mint
    DeviceType.CAMERA, DeviceType.SENSOR, DeviceType.PHONE -> null
}

/** The lamp built into a fan, while it is lit. It burns on its own, also when the fan is off. */
fun fanLamps(d: Device, s: DeviceState?): List<DeviceControl> = if (d.type == DeviceType.FAN && s?.available == true) s.controls.filter { it.kind == ControlKind.LIGHT && it.available } else emptyList()

/** Whether anything on this device is on, for counting. */
fun isActive(d: Device, s: DeviceState?): Boolean = isToggleable(d.type) && (s?.on == true || fanLamps(d, s).any { it.on })

fun isToggleable(t: DeviceType) = t != DeviceType.SENSOR && t != DeviceType.CAMERA && t != DeviceType.SCENE_BUTTON && t != DeviceType.PHONE

// ---------- The PC, described one way everywhere ----------

/** Why PC controls can't be used right now, or null when they can. */
fun PcState.blocked(lang: Language): String? = when {
    power == PcPower.ON && agent == Link.CONNECTED -> null
    power == PcPower.ON -> lang.t("PC đang bật nhưng chưa nối được agent", "The PC is on, but its agent isn't connected")
    power == PcPower.BOOTING -> lang.t("PC đang khởi động", "The PC is starting")
    power == PcPower.SHUTTING_DOWN -> lang.t("PC đang tắt máy", "The PC is shutting down")
    power == PcPower.SLEEPING -> lang.t("PC đang ngủ", "The PC is asleep")
    power == PcPower.OFF -> lang.t("PC đang tắt", "The PC is off")
    else -> lang.t("Chưa biết PC đang bật hay tắt", "Can't tell whether the PC is on")
}

/** One sentence under the PC's state: what it's doing, or what to do about it. */
fun PcState.sentence(lang: Language): String = when (power) {
    PcPower.ON -> when {
        agent != Link.CONNECTED -> lang.t("Chưa nối được agent nên chưa có số liệu.", "The agent isn't connected, so there are no readings.")
        stats == null -> lang.t("Đang chờ số liệu đầu tiên…", "Waiting for the first readings…")
        foreground != null -> lang.t("Đang dùng $foreground", "Using $foreground")
        else -> if (route == Route.TAILSCALE) lang.t("Kết nối qua Tailscale", "Connected over Tailscale") else lang.t("Kết nối qua mạng nhà", "Connected at home")
    }
    PcPower.OFF -> lastSeenMs?.let { lang.t("Lần cuối thấy bật: ${ago(it, lang)}", "Last seen on ${ago(it, lang)}") } ?: lang.t("Sẵn sàng bật từ xa.", "Ready to turn on from here.")
    PcPower.SLEEPING -> lang.t("Bật lại để dùng tiếp việc đang mở.", "Wake it to pick up where you left off.")
    PcPower.BOOTING -> bootSteps.firstOrNull { it.status == StepStatus.RUNNING }?.label ?: lang.t("Thường mất dưới 1 phút.", "Usually under a minute.")
    PcPower.SHUTTING_DOWN -> lang.t("Chờ Windows đóng ứng dụng…", "Waiting for Windows to close apps…")
    PcPower.UNKNOWN -> lang.t("Chưa nhận được tín hiệu nào từ PC.", "Nothing heard from the PC yet.")
}

/** The light behind the monitor: the real colour of the LED strip in the PC's room, when it's on. */
@Composable
private fun deskBacklight(): Color? {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    val room = cfg.rooms.firstOrNull { it.icon == "monitor" } ?: return null
    val strip = cfg.devicesIn(room.id).firstOrNull { it.type == DeviceType.STRIP } ?: return null
    val s = devices[strip.id]?.takeIf { it.on && it.available } ?: return null
    return deviceTint(strip.type, s)
}

/** [PcHearth] fed with live readings. */
@Composable
fun LivePc(modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val pc by g.pc.state.state()
    val st = pc.stats
    PcHearth(
        pc.power, "PC, ${pc.power.label(lang)}", modifier,
        load = maxOf(st?.cpuPercent ?: 0f, st?.gpuPercent ?: 0f) / 100f,
        tempC = listOfNotNull(st?.cpuTempC, st?.gpuTempC).maxOrNull(),
        backlight = deskBacklight(),
        signal = pc.power != PcPower.UNKNOWN,
    )
}

// ---------- Schedules ----------

data class Upcoming(val at: LocalDateTime, val name: String, val icon: String, val tint: Tint?) {
    val minute get() = at.hour * 60 + at.minute
}

/** Everything that runs by the clock or the sun in the next seven days, soonest first. */
fun upcoming(cfg: HearthConfig, now: LocalDateTime = LocalDateTime.now()): List<Upcoming> = buildList {
    for (n in 0L..6L) {
        val day = now.toLocalDate().plusDays(n)
        val sun by lazy { SunCalc.times(day, cfg.connections.latitude, cfg.connections.longitude, ZoneId.systemDefault()) }
        fun sunAt(e: SunEvent, offset: Int) = sun?.let { (if (e == SunEvent.SUNRISE) it.first else it.second).plusMinutes(offset.toLong()) }
        fun minuteAt(m: Int) = day.atStartOfDay().plusMinutes(m.toLong())
        cfg.scenes.forEach { s ->
            val sch = s.schedule?.takeIf { it.enabled && day.dayOfWeek.value in it.days } ?: return@forEach
            val e = sch.sun
            (if (e != null) sunAt(e, sch.sunOffsetMin) else minuteAt(sch.minuteOfDay))?.let { add(Upcoming(it, s.name, s.icon, s.tint)) }
        }
        cfg.automations.filter { it.enabled }.forEach { a ->
            when (val t = a.trigger) {
                is Trigger.Time -> if (day.dayOfWeek.value in t.days) add(Upcoming(minuteAt(t.minuteOfDay), a.name, "timer", null))
                is Trigger.Sun -> sunAt(t.event, t.offsetMin)?.let { add(Upcoming(it, a.name, if (t.event == SunEvent.SUNSET) "sunset" else "sunrise", null)) }
                else -> Unit
            }
        }
    }
}.filter { it.at > now }.sortedBy { it.at }

fun dayShort(d: Int, lang: Language) = if (lang == Language.VI) listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")[d - 1] else listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[d - 1]

/** "08:30, ngày thường", or null when nothing is scheduled. */
fun scheduleText(s: Schedule?, lang: Language): String? {
    if (s == null || !s.enabled) return null
    val time = when (s.sun) {
        SunEvent.SUNRISE -> lang.t("Bình minh", "Sunrise")
        SunEvent.SUNSET -> lang.t("Hoàng hôn", "Sunset")
        null -> minuteLabel(s.minuteOfDay)
    } + if (s.sun != null && s.sunOffsetMin != 0) " ${if (s.sunOffsetMin > 0) "+" else "−"}${kotlin.math.abs(s.sunOffsetMin)}′" else ""
    val days = when {
        s.days.isEmpty() -> lang.t("chưa chọn ngày", "no days picked")
        s.days.size == 7 -> lang.t("mỗi ngày", "every day")
        s.days == setOf(1, 2, 3, 4, 5) -> lang.t("ngày thường", "weekdays")
        s.days == setOf(6, 7) -> lang.t("cuối tuần", "weekends")
        else -> s.days.sorted().joinToString(" ") { dayShort(it, lang) }
    }
    return "$time, $days"
}
