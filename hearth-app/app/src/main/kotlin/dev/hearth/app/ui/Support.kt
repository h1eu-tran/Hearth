package dev.hearth.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hearth.app.AppGraph
import dev.hearth.model.DeviceState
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
    fun run(success: String? = null, block: suspend () -> Result<*>) {
        scope.launch {
            val r = runCatching { block() }.getOrElse { Result.failure<Unit>(it) }
            r.onSuccess { if (success != null) toast.show(success, Tone.GOOD) }
                .onFailure { toast.show(it.message ?: lang().t("Có lỗi xảy ra", "Something went wrong"), Tone.BAD) }
        }
    }
    fun say(text: String, tone: Tone = Tone.NEUTRAL) = toast.show(text, tone)
}

private val hm = DateTimeFormatter.ofPattern("HH:mm")
private val hma = DateTimeFormatter.ofPattern("h:mm a")
fun clock(ms: Long, use24h: Boolean = true): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(if (use24h) hm else hma)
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
}

/** A short state line for a device tile. */
fun deviceSub(type: DeviceType, s: DeviceState?, lang: Language): String {
    if (s == null) return "…"
    if (!s.available) return lang.t("Không phản hồi", "Unavailable")
    return when (type) {
        DeviceType.LIGHT, DeviceType.STRIP -> if (s.on) (s.brightness?.let { "$it%" } ?: lang.t("Bật", "On")) else lang.t("Tắt", "Off")
        DeviceType.FAN, DeviceType.PURIFIER -> if (s.on) listOfNotNull(s.speed?.let { "$it%" }, s.mode, s.pm25?.let { "PM2.5 $it" }).joinToString(" · ").ifEmpty { lang.t("Bật", "On") } else lang.t("Tắt", "Off")
        DeviceType.PLUG -> if (s.on) (s.powerW?.let { "${it.toInt()} W" } ?: lang.t("Bật", "On")) else lang.t("Tắt", "Off")
        DeviceType.CLIMATE -> listOfNotNull(s.currentTempC?.let { "%.0f°".format(it) }, s.humidity?.let { "$it%" }).joinToString(" · ").ifEmpty { if (s.on) lang.t("Bật", "On") else lang.t("Tắt", "Off") }
        DeviceType.CAMERA -> if (s.personDetected) lang.t("Có người", "Person") else lang.t("Trực tuyến", "Live")
        DeviceType.SENSOR -> listOfNotNull(s.currentTempC?.let { "%.1f°".format(it) }, s.humidity?.let { "$it%" }).joinToString(" · ").ifEmpty { "—" }
        DeviceType.SCENE_BUTTON -> lang.t("Điều khiển IR", "IR remote")
    }
}

/** Tile glow colour: a light shows its real colour, everything else mint. */
fun glowFor(s: DeviceState?): androidx.compose.ui.graphics.Color {
    val rgb = s?.colorRgb
    if (rgb != null) return androidx.compose.ui.graphics.Color(0xFF000000.toInt() or rgb)
    val k = s?.colorTempK
    if (k != null) return if (k < 3500) dev.hearth.ui.theme.HearthColors.Amber else androidx.compose.ui.graphics.Color(0xFFF4F1E8)
    return dev.hearth.ui.theme.HearthColors.Mint
}

fun isToggleable(t: DeviceType) = t != DeviceType.SENSOR && t != DeviceType.CAMERA && t != DeviceType.SCENE_BUTTON
