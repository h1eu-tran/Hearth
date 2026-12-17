package dev.hearth.app.ui

import dev.hearth.ui.components.cardScroll
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import dev.hearth.model.BrightnessSchedule
import dev.hearth.ui.components.Divider
import dev.hearth.ui.components.TextLink
import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.hearth.app.Kiosk
import dev.hearth.data.BackupManager
import dev.hearth.data.PinCheck
import dev.hearth.model.HearthConfig
import dev.hearth.model.Language
import dev.hearth.model.Link
import dev.hearth.model.ReconnectPolicy
import dev.hearth.model.UiSize
import dev.hearth.model.TabletSettings
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.CardHeader
import dev.hearth.ui.components.HButton
import dev.hearth.ui.components.HSlider
import dev.hearth.ui.components.HearthCard
import dev.hearth.ui.components.HearthPager
import dev.hearth.ui.components.IconButtonH
import dev.hearth.ui.components.Segmented
import dev.hearth.app.UpdatePhase
import dev.hearth.ui.components.Sheet
import dev.hearth.ui.components.StatusPill
import dev.hearth.ui.components.Toggle
import dev.hearth.ui.components.Tone
import dev.hearth.ui.icons.Logos
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pin sheet state for the kiosk exit and PIN change flows. */
private enum class PinMode { EXIT, SET, RELEASE }

@Composable
fun TabletScreen(onRestart: () -> Unit, activity: Activity?) {
    var pin by remember { mutableStateOf<PinMode?>(null) }
    Box(Modifier.fillMaxSize()) {
        HearthPager(
            listOf(tr("Hiển thị", "Display"), tr("Kết nối", "Connections"), tr("Bảo mật", "Security"), tr("Màn hình chờ", "Rest screen")),
            state = rememberSectionPager(Section.TABLET, 4), prevLabel = tr("Trang trước", "Previous page"), nextLabel = tr("Trang sau", "Next page"),
        ) { p ->
            when (p) {
                0 -> DisplayPage()
                1 -> ConnectionsPage(onRestart)
                TABLET_SECURITY_PAGE -> SecurityPage(onRestart, activity) { pin = it }
                else -> IdleSettingsPage()
            }
        }
        PinSheet(pin, activity) { pin = null }
    }
}

/** A setting with its control on the right, or on its own line below when [wide]. */
@Composable
private fun SettingRow(title: String, sub: String? = null, wide: Boolean = false, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = if (wide) 10.dp else 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = HearthType.Label)
                sub?.let { Text(it, style = HearthType.Tiny) }
            }
            if (!wide) { Spacer(Modifier.width(14.dp)); content() }
        }
        if (wide) { Spacer(Modifier.height(10.dp)); content() }
    }
}

@Composable
private fun DisplayPage() {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    val t = cfg.tablet
    fun set(f: (TabletSettings) -> TabletSettings) = g.scope.launchUpdate(g) { it.copy(tablet = f(it.tablet)) }
    fun bright(f: (BrightnessSchedule) -> BrightnessSchedule) = set { it.copy(brightness = f(it.brightness)) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            val b = t.brightness
            CardHeader("sun-medium", tr("Độ sáng theo giờ", "Brightness by time")) { Toggle(b.enabled, { on -> bright { it.copy(enabled = on) } }, label = tr("Độ sáng theo giờ", "Brightness by time")) }
            Spacer(Modifier.height(18.dp))
            BrightnessDay(b)
            Spacer(Modifier.height(22.dp))
            var day by remember(b.day) { mutableStateOf(b.day.toFloat()) }
            var eve by remember(b.evening) { mutableStateOf(b.evening.toFloat()) }
            var night by remember(b.night) { mutableStateOf(b.night.toFloat()) }
            // Each part of the day has its level and, beside it, when it starts.
            @Composable fun Part(name: String, start: Int, onStart: (Int) -> Unit, slider: @Composable (Modifier) -> Unit) = Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                slider(Modifier.weight(1f))
                Stepper(minuteLabel(start), { onStart(start - BRIGHTNESS_STEP_MIN) }, { onStart(start + BRIGHTNESS_STEP_MIN) }, enabled = b.enabled, label = tr("giờ bắt đầu $name", "start of $name"))
            }
            Part(tr("ban ngày", "day"), b.dayStartMinute, { m -> bright { it.copy(dayStartMinute = m.coerceIn(0, it.eveningStartMinute - BRIGHTNESS_STEP_MIN)) } }) { mod ->
                HSlider(day, { day = it }, label = tr("Ban ngày", "Day"), icon = "sun", color = HearthColors.Amber, range = 5f..100f, onDone = { v -> bright { it.copy(day = v.toInt()) } }, enabled = b.enabled, modifier = mod)
            }
            Spacer(Modifier.height(10.dp))
            Part(tr("buổi tối", "evening"), b.eveningStartMinute, { m -> bright { it.copy(eveningStartMinute = m.coerceIn(it.dayStartMinute + BRIGHTNESS_STEP_MIN, it.nightStartMinute - BRIGHTNESS_STEP_MIN)) } }) { mod ->
                HSlider(eve, { eve = it }, label = tr("Buổi tối", "Evening"), icon = "sunset", color = HearthColors.Amber, range = 5f..100f, onDone = { v -> bright { it.copy(evening = v.toInt()) } }, enabled = b.enabled, modifier = mod)
            }
            Spacer(Modifier.height(10.dp))
            Part(tr("ban đêm", "night"), b.nightStartMinute, { m -> bright { it.copy(nightStartMinute = m.coerceIn(it.eveningStartMinute + BRIGHTNESS_STEP_MIN, 24 * 60 - BRIGHTNESS_STEP_MIN)) } }) { mod ->
                HSlider(night, { night = it }, label = tr("Ban đêm", "Night"), icon = "moon", color = HearthColors.Sky, range = 1f..100f, onDone = { v -> bright { it.copy(night = v.toInt()) } }, enabled = b.enabled, modifier = mod)
            }
            Spacer(Modifier.weight(1f))
            Divider()
            val current by g.env.brightness.state()
            var now by remember(current) { mutableStateOf((current ?: 70).toFloat()) }
            Spacer(Modifier.height(16.dp))
            HSlider(now, { now = it }, label = tr("Ngay bây giờ", "Right now"), icon = "sun-medium", color = HearthColors.Text, range = 5f..100f, onDone = { g.env.tabletControl.setBrightness(it.toInt()) })
            Text(tr("Chỉnh tay giữ trong 1 giờ, sau đó về lại lịch.", "A manual change holds for 1 hour, then the schedule takes over."), style = HearthType.Tiny)
        }
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("tablet-smartphone", tr("Màn hình", "Screen")) { TextLink(tr("Màn hình chờ", "Rest screen"), { shell.open(Section.TABLET, TABLET_IDLE_PAGE) }) }
            Spacer(Modifier.height(8.dp))
            SettingRow(tr("Tự nghỉ sau khi không ai chạm", "Rest after nobody touches it"), wide = true) {
                Segmented(listOf(0 to lang.t("Không", "Never"), 2 to lang.t("2 phút", "2 min"), 5 to lang.t("5 phút", "5 min"), 10 to lang.t("10 phút", "10 min"), 30 to lang.t("30 phút", "30 min")), t.screensaverAfterMin, { v -> set { it.copy(screensaverAfterMin = v) } }, Modifier.fillMaxWidth(), fill = true)
            }
            var dim by remember(t.screensaverDimPercent) { mutableStateOf(t.screensaverDimPercent.toFloat()) }
            HSlider(dim, { dim = it }, label = tr("Độ sáng màn hình chờ", "Rest screen brightness"), color = HearthColors.Sky, range = 10f..100f, onDone = { v -> set { it.copy(screensaverDimPercent = v.toInt()) } })
            SettingRow(tr("Luôn sáng khi cắm sạc", "Stay awake while charging")) { Toggle(t.keepAwakeWhileCharging, { v -> set { it.copy(keepAwakeWhileCharging = v) } }, label = tr("Luôn sáng khi cắm sạc", "Stay awake while charging")) }
            SettingRow(tr("Giảm chuyển động", "Reduce motion")) { Toggle(t.reduceMotion, { v -> set { it.copy(reduceMotion = v) } }, label = tr("Giảm chuyển động", "Reduce motion")) }
            SettingRow(tr("Đồng hồ 24 giờ", "24-hour clock")) { Toggle(t.use24h, { v -> set { it.copy(use24h = v) } }, label = tr("Đồng hồ 24 giờ", "24-hour clock")) }
            SettingRow(tr("Cỡ giao diện", "Interface size")) { Segmented(listOf(UiSize.SMALL to lang.t("Nhỏ", "Small"), UiSize.NORMAL to lang.t("Vừa", "Medium"), UiSize.LARGE to lang.t("Lớn", "Large")), t.uiSize, { v -> set { it.copy(uiSize = v) } }) }
            SettingRow(tr("Ngôn ngữ", "Language")) { Segmented(listOf(Language.VI to "Tiếng Việt", Language.EN to "English"), t.language, { v -> set { it.copy(language = v) } }) }
            SettingRow(
                tr("Nối lại khi mất kết nối", "Reconnecting"),
                if (t.reconnect == ReconnectPolicy.AGGRESSIVE) lang.t("Thử lại dày hơn, nối lại nhanh hơn nhưng tốn pin hơn", "Retries more often: back sooner, but uses more battery")
                else lang.t("Thử lại thưa dần, đỡ tốn pin", "Retries less and less often, saving battery"),
            ) {
                Segmented(listOf(ReconnectPolicy.GENTLE to lang.t("Nhẹ", "Gentle"), ReconnectPolicy.AGGRESSIVE to lang.t("Nhanh", "Fast")), t.reconnect, { v -> set { it.copy(reconnect = v) } })
            }
        }
    }
}

/** How far one tap moves when a part of the day starts; the day chart shows half hours too. */
private const val BRIGHTNESS_STEP_MIN = 30

/** A whole day of screen brightness at a glance, with a marker for now. */
@Composable
private fun BrightnessDay(b: BrightnessSchedule) {
    rememberNow(60_000)
    val minute = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
    fun level(m: Int) = when { m >= b.nightStartMinute || m < b.dayStartMinute -> b.night; m >= b.eveningStartMinute -> b.evening; else -> b.day }
    Canvas(Modifier.fillMaxWidth().height(150.dp).graphicsLayer { alpha = if (b.enabled) 1f else 0.4f }) {
        val n = 48; val gap = 3.dp.toPx(); val w = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val m = i * 30; val v = level(m)
            val h = size.height * (0.1f + 0.9f * v / 100f)
            val c = if (m >= b.nightStartMinute || m < b.dayStartMinute) HearthColors.Sky else HearthColors.Amber
            val here = minute in m until m + 30
            drawRoundRect(if (here) HearthColors.Text else c.copy(alpha = 0.25f + 0.45f * v / 100f), Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(w / 2))
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) { listOf("00", "06", "12", "18", "24").forEach { Text(it, style = HearthType.Tiny) } }
}

/** Parsed `hearth://pair?h=..&t=..&p=..&c=..&s=..&n=..` from the agent's QR code. */
data class PairQr(val lanHost: String?, val tsHost: String?, val port: Int, val code: String, val sha256: String, val name: String?) {
    companion object {
        fun parse(text: String): PairQr? {
            if (!text.startsWith("hearth://pair")) return null
            val q = text.substringAfter('?', "").split('&').mapNotNull { kv -> kv.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to Uri.decode(it[1]) } }.toMap()
            val code = q["c"] ?: return null
            val sha = q["s"] ?: return null
            return PairQr(q["h"]?.ifBlank { null }, q["t"]?.ifBlank { null }, q["p"]?.toIntOrNull() ?: 7710, code, sha, q["n"])
        }
    }
}

/** Leaves the sample home for the real one. Real mode keeps its own configuration, so setup happens after the restart. */
private fun ShellState.askRealMode(g: dev.hearth.app.AppGraph, lang: Language, scope: kotlinx.coroutines.CoroutineScope, onRestart: () -> Unit) = ask(
    lang.t("Thiết lập nhà thật?", "Set up your real home?"),
    lang.t("App khởi động lại, bỏ dữ liệu mẫu. Sau đó điền Home Assistant và ghép nối PC ở trang Kết nối này.", "The app restarts without the sample data. Then fill in Home Assistant and pair the PC on this Connections page."),
    lang.t("Khởi động lại", "Restart"), hold = false, danger = false,
) { scope.launch { g.prefs.setDemoMode(false); onRestart() } }

/**
 * In demo mode nothing typed here would be kept: demo runs on an in-memory copy, and real mode has its own.
 * So instead of fields that look like they save, it offers the way out of the demo.
 */
@Composable
private fun DemoConnections(onRestart: () -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val shell = LocalShell.current
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        HearthCard(Modifier.width(560.dp)) {
            CardHeader("sparkles", tr("Đang xem dữ liệu mẫu", "You're looking at sample data")) { StatusPill(tr("Demo", "Demo"), Tone.INFO) }
            Spacer(Modifier.height(10.dp))
            Text(tr("Nhà, PC và các thiết bị ở đây là giả lập để bạn thử. Kết nối điền trong chế độ này sẽ không được giữ lại.", "The home, PC and devices here are pretend, for trying things out. Connections typed in this mode aren't kept."), style = HearthType.Small)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HButton(tr("Thiết lập nhà thật", "Set up my home"), { shell.askRealMode(g, lang, scope, onRestart) }, icon = "house", style = ButtonStyle.PRIMARY)
                HButton(tr("Xem tiếp bản mẫu", "Keep exploring"), { shell.open(Section.HOME) }, style = ButtonStyle.GHOST)
            }
        }
    }
}

@Composable
private fun ConnectionsPage(onRestart: () -> Unit) {
    if (LocalGraph.current.demo) { DemoConnections(onRestart); return }
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val home by g.home.link.state()
    val c = cfg.connections
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1f)) {
            CardHeader(Logos.or("Home Assistant", "house"), "Home Assistant") { StatusPill(home.label(lang), home.tone()) }
            Column(Modifier.cardScroll(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.height(2.dp))
                Field(tr("Địa chỉ (qua Tailscale)", "Address (over Tailscale)"), c.haUrl, { v -> g.scope.launchUpdate(g) { it.copy(connections = it.connections.copy(haUrl = v.trim())) } }, hint = "http://100.x.y.z:8123", mono = true, key = "ha")
                SecretField(c.haToken.name, tr("Mã truy cập dài hạn", "Long-lived access token"))
                Text(tr("Tạo mã trong HA: bấm ảnh đại diện, vào Bảo mật, chọn Mã truy cập dài hạn. Dán trực tiếp ở đây, đừng gửi qua chat.", "Create it in HA: open your profile, then Security, then Long-lived access tokens. Paste it here, never in a chat."), style = HearthType.Tiny)
                Field(tr("Tên Wi-Fi ở nhà (cách nhau bằng dấu phẩy)", "Home Wi-Fi names (comma separated)"), c.homeSsids.joinToString(", "), { v -> g.scope.launchUpdate(g) { it.copy(connections = it.connections.copy(homeSsids = v.split(',').map { s -> s.trim() }.filter { s -> s.isNotEmpty() })) } }, hint = lang.t("Để trống: Wi-Fi nào cũng tính là ở nhà", "Empty: any Wi-Fi counts as home"), key = "ssid")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(tr("Vĩ độ (thời tiết)", "Latitude (weather)"), c.latitude.toString(), { v -> coord(v, 90.0)?.let { d -> g.scope.launchUpdate(g) { it.copy(connections = it.connections.copy(latitude = d)) } } }, Modifier.weight(1f), number = true, key = "lat", error = { if (coord(it, 90.0) == null) lang.t("Chưa lưu. Nhập số, ví dụ 10.77", "Not saved. Enter a number, such as 10.77") else null })
                    Field(tr("Kinh độ", "Longitude"), c.longitude.toString(), { v -> coord(v, 180.0)?.let { d -> g.scope.launchUpdate(g) { it.copy(connections = it.connections.copy(longitude = d)) } } }, Modifier.weight(1f), number = true, key = "lon", error = { if (coord(it, 180.0) == null) lang.t("Chưa lưu. Nhập số, ví dụ 106.7", "Not saved. Enter a number, such as 106.7") else null })
                }
            }
        }
        AgentPairCard(Modifier.weight(1f))
    }
}

/** Pairing this tablet with Hearth Agent on the PC: scan its QR, or type what its window shows. */
@Composable
internal fun AgentPairCard(modifier: Modifier) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val ui = LocalUi.current
    val cfg by g.config.config.state()
    val pc by g.pc.state.state()
    val c = cfg.connections
    val shell = LocalShell.current
    val manualHost = shell.drafts["pair:host"].orEmpty()
    val manualCode = shell.drafts["pair:code"].orEmpty()
    val manualSha = shell.drafts["pair:sha"].orEmpty()
    fun pair(q: PairQr) {
        val host = (if (g.env.atHome.value) q.lanHost else q.tsHost) ?: q.lanHost ?: q.tsHost ?: return ui.say(lang.t("Mã QR thiếu địa chỉ", "The QR code has no address"), Tone.BAD)
        ui.run(lang.t("Đã ghép nối với ${q.name ?: "PC"}", "Paired with ${q.name ?: "PC"}")) {
            g.pc.pair(host, q.port, q.code, q.sha256, android.os.Build.MODEL ?: "Tablet").onSuccess {
                listOf("pair:host", "pair:code", "pair:sha").forEach { shell.drafts.remove(it) }
                g.saves.update { x ->
                    x.copy(connections = x.connections.copy(
                        agentLanHost = q.lanHost ?: x.connections.agentLanHost,
                        agentTailscaleHost = q.tsHost ?: x.connections.agentTailscaleHost,
                    ), pc = if (q.name != null && x.pc.name == "PC") x.pc.copy(name = q.name) else x.pc)
                }
            }
        }
    }
    val scan = rememberLauncherForActivityResult(ScanContract()) { r ->
        val q = r.contents?.let { PairQr.parse(it) }
        if (q != null) pair(q) else if (r.contents != null) ui.say(lang.t("Đây không phải mã ghép nối Hearth", "That isn't a Hearth pairing code"), Tone.WARN)
    }
HearthCard(modifier) {
        CardHeader("monitor", tr("Agent trên PC", "PC agent")) { StatusPill(pc.agent.label(lang), pc.agent.tone()) }
        Column(Modifier.cardScroll(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Spacer(Modifier.height(2.dp))
            if (c.agentCertSha256.isNotBlank()) Text(tr("Đã ghép nối. Mạng nhà ${c.agentLanHost.ifBlank { "–" }}, Tailscale ${c.agentTailscaleHost.ifBlank { "–" }}", "Paired. Home network ${c.agentLanHost.ifBlank { "–" }}, Tailscale ${c.agentTailscaleHost.ifBlank { "–" }}"), style = HearthType.Small)
            HButton(tr("Quét mã QR trên PC", "Scan the QR on the PC"), {
                scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(lang.t("Hướng camera vào mã QR trong cửa sổ Hearth Agent", "Point at the QR in the Hearth Agent window")).setBeepEnabled(false).setOrientationLocked(false))
            }, icon = "qr-code")
            Text(tr("Hoặc nhập tay (xem cửa sổ Hearth Agent):", "Or type it in (see the Hearth Agent window):"), style = HearthType.Small)
            Field(tr("Địa chỉ PC", "PC address"), manualHost, { shell.draft("pair:host", it) }, hint = "192.168.1.20", mono = true)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field(tr("Mã 6 số", "6-digit code"), manualCode, { shell.draft("pair:code", it) }, Modifier.width(150.dp), number = true)
                Field(tr("Vân tay chứng chỉ (SHA-256)", "Certificate fingerprint (SHA-256)"), manualSha, { shell.draft("pair:sha", it) }, Modifier.weight(1f), mono = true)
            }
            HButton(tr("Ghép nối", "Pair"), {
                val ts = manualHost.startsWith("100.") || manualHost.endsWith(".ts.net")
                pair(PairQr(manualHost.trim().takeIf { !ts }, manualHost.trim().takeIf { ts }, 7710, manualCode.trim(), manualSha.trim().replace(":", "").lowercase(), null))
            }, enabled = manualHost.isNotBlank() && manualCode.length == 6 && manualSha.length >= 64, style = ButtonStyle.TONAL)
        }
    }
}

/** Everything about reaching the PC, opened from the PC screen. Fields save as they are typed, like the rest of setup. */
fun ShellState.openPcSetup() { sheet = SheetRequest(1180.dp) { close -> PcSetupSheet(close) } }

@Composable
private fun ColumnScope.PcSetupSheet(close: () -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val p = cfg.pc
    val c = cfg.connections
    fun setPc(f: (dev.hearth.model.PcConfig) -> dev.hearth.model.PcConfig) = g.scope.launchUpdate(g) { it.copy(pc = f(it.pc)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Thiết lập PC", "PC setup"), style = HearthType.Title, modifier = Modifier.weight(1f))
        SaveBadge()
        Spacer(Modifier.width(10.dp))
        HButton(tr("Xong", "Done"), close, compact = true, style = ButtonStyle.TONAL)
    }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth().weight(1f, fill = false).height(560.dp), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        if (g.demo) HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("monitor", tr("Agent trên PC", "PC agent"))
            Spacer(Modifier.height(10.dp))
            Text(tr("Đang dùng PC giả lập. Ghép nối PC thật sau khi rời chế độ demo, ở Tablet › Kết nối.", "This is a pretend PC. Pair your real one after leaving demo mode, in Tablet › Connections."), style = HearthType.Small)
        } else AgentPairCard(Modifier.weight(1f).fillMaxHeight())
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("monitor", tr("PC trong mạng nhà", "PC on the home network"))
            Column(Modifier.weight(1f).cardScroll(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.height(2.dp))
                Field(tr("Tên hiển thị", "Display name"), p.name, { v -> setPc { it.copy(name = v) } }, key = "pn")
                Field(tr("IP tĩnh của PC", "PC static IP"), p.lanIp.orEmpty(), { v -> setPc { it.copy(lanIp = v.trim().ifBlank { null }) } }, hint = "192.168.1.20", mono = true, key = "ip")
                Field(tr("MAC (để bật PC qua mạng)", "MAC (to wake the PC over the network)"), p.wolMac.orEmpty(), { v -> setPc { it.copy(wolMac = v.trim().ifBlank { null }) } }, hint = "AA:BB:CC:DD:EE:FF", mono = true, key = "mac", error = { if (it.isBlank() || runCatching { dev.hearth.integrations.pc.WolSender.parseMac(it) }.isSuccess) null else lang.t("Chưa đúng. Cần 12 ký tự, ví dụ AA:BB:CC:DD:EE:FF", "Not right yet. It has 12 characters, such as AA:BB:CC:DD:EE:FF") })
                Text(tr("Nút Bật PC gửi Wake-on-LAN qua Home Assistant (cần tích hợp Wake on LAN), và từ tablet khi ở nhà.", "Turn on PC sends Wake-on-LAN through Home Assistant (needs its Wake on LAN integration), and from the tablet at home."), style = HearthType.Tiny)
                Field(tr("Ổ cắm đo điện của PC (entity HA, nếu có)", "PC's power plug (HA entity, optional)"), p.plugPowerEntity.orEmpty(), { v -> setPc { it.copy(plugPowerEntity = v.trim().ifBlank { null }) } }, hint = "sensor.pc_plug_power", mono = true, key = "plug")
                SettingRow(tr("Chờ PC khởi động tối đa", "Wait for boot up to"), wide = true) {
                    Segmented(listOf(120 to lang.t("2 phút", "2 min"), 180 to lang.t("3 phút", "3 min"), 300 to lang.t("5 phút", "5 min")), p.bootTimeoutSec, { v -> setPc { it.copy(bootTimeoutSec = v) } }, Modifier.fillMaxWidth(), fill = true)
                }
                Text(tr("Thứ tự đoán trạng thái PC: agent, ổ cắm đo điện, thử kết nối mạng nhà, rồi Blynk nếu có.", "Power state comes from the agent, then plug watts, the home network, and Blynk if set up."), style = HearthType.Tiny)
            }
        }
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader(Logos.or("Blynk", "zap"), tr("Blynk (không bắt buộc)", "Blynk (optional)"))
            Column(Modifier.weight(1f).cardScroll(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Thêm một cách bật PC qua ESP, và cách tắt PC khi agent không chạy. Không dùng thì để trống token.", "One more way to turn the PC on, through an ESP, and a way to turn it off when the agent isn't running. Leave the token empty if you don't use it."), style = HearthType.Tiny)
                Field(tr("Máy chủ Blynk", "Blynk server"), c.blynkServer, { v -> g.scope.launchUpdate(g) { it.copy(connections = it.connections.copy(blynkServer = v.trim())) } }, mono = true, key = "bs")
                SecretField(c.blynkToken.name, tr("Auth token của thiết bị", "Device auth token"))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(tr("Chân bật/tắt PC", "PC switch pin"), p.blynkPowerPin, { v -> setPc { it.copy(blynkPowerPin = v.trim()) } }, Modifier.weight(1f), hint = "V0", key = "bp")
                    Field(tr("Chân trạng thái mạng", "Network status pin"), p.blynkStatusPin.orEmpty(), { v -> setPc { it.copy(blynkStatusPin = v.trim().ifBlank { null }) } }, Modifier.weight(1f), hint = "V2", key = "bst")
                }
                val perMonth = blynkReadsPerMonth(p.blynkPollSec, lang)
                SettingRow(tr("Đọc trạng thái mỗi", "Read state every"), lang.t("Gói miễn phí có 30.000 lượt một tháng. Mức này tốn khoảng $perMonth lượt.", "The free plan has 30,000 messages a month. This uses about $perMonth."), wide = true) {
                    Segmented(listOf(30 to lang.t("30 giây", "30 s"), 60 to lang.t("1 phút", "1 min"), 120 to lang.t("2 phút", "2 min"), 300 to lang.t("5 phút", "5 min")), p.blynkPollSec, { v -> setPc { it.copy(blynkPollSec = v) } }, Modifier.fillMaxWidth(), fill = true)
                }
            }
        }
    }
}

/** Blynk messages a month of polling every [sec] seconds, rounded to the thousand and grouped the way [lang] writes numbers. */
private fun blynkReadsPerMonth(sec: Int, lang: Language): String {
    val n = Math.round(30L * 24 * 3600 / sec.coerceAtLeast(1) / 1000.0) * 1000
    return String.format(java.util.Locale.US, "%,d", n).let { if (lang == Language.VI) it.replace(',', '.') else it }
}

@Composable
private fun SecurityPage(onRestart: () -> Unit, activity: Activity?, askPin: (PinMode) -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasPin by g.prefs.hasPin.collectAsStateWithLifecycle(false)
    val exportDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(g.backup.export().toByteArray()) } }.isSuccess }
            ui.say(if (ok) lang.t("Đã xuất cấu hình (không gồm khóa bí mật)", "Exported (secrets not included)") else lang.t("Không ghi được file", "Couldn't write the file"), if (ok) Tone.GOOD else Tone.BAD)
        }
    }
    val importDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull() }
            val pv = text?.let { g.backup.preview(it) } ?: BackupManager.Preview(null, emptyList(), lang.t("Không đọc được file", "Couldn't read the file"))
            shell.sheet = SheetRequest(760.dp) { close -> ImportSheet(pv, close) }
        }
    }
    val owner = remember { Kiosk.isOwner(ctx) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.fillMaxWidth()) {
            CardHeader("lock", tr("Chế độ kiosk", "Kiosk mode")) {
                StatusPill(if (owner) tr("Đang khóa vào Hearth", "Locked to Hearth") else tr("Chưa bật", "Off"), if (owner) Tone.GOOD else Tone.NEUTRAL)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (owner) tr("Tablet chỉ chạy Hearth. Thoát kiosk cần mã PIN.", "The tablet runs only Hearth. Leaving kiosk needs the PIN.")
                else tr("Để khóa tablet vào Hearth, đặt app làm Device Owner bằng lệnh adb trong hướng dẫn cài đặt.", "To lock the tablet to Hearth, make the app Device Owner with the adb command in the setup guide."),
                style = HearthType.Small,
            )
            Spacer(Modifier.height(12.dp))
            SettingRow(tr("Mã PIN", "PIN"), if (hasPin) tr("Đã đặt", "Set") else tr("Chưa đặt: ai cũng thoát được", "Not set: anyone can leave")) {
                HButton(if (hasPin) tr("Đổi", "Change") else tr("Đặt PIN", "Set PIN"), { askPin(PinMode.SET) }, compact = true, style = ButtonStyle.TONAL)
            }
            if (owner && activity != null) {
                HButton(tr("Thoát kiosk tạm thời", "Leave kiosk for now"), { askPin(PinMode.EXIT) }, icon = "log-out", style = ButtonStyle.GHOST)
                Spacer(Modifier.height(8.dp))
                HButton(tr("Gỡ kiosk hẳn (bỏ Device Owner)", "Remove kiosk (drop Device Owner)"), { askPin(PinMode.RELEASE) }, icon = "circle-x", style = ButtonStyle.DANGER, compact = true)
            }
        }
        HearthCard(Modifier.fillMaxWidth()) {
            CardHeader("sparkles", tr("Chế độ demo", "Demo mode")) {
                Toggle(g.demo, { on ->
                    if (!on) shell.askRealMode(g, lang, scope, onRestart)
                    else shell.ask(
                        lang.t("Chuyển sang dữ liệu mẫu?", "Switch to demo data?"),
                        lang.t("App khởi động lại với nhà và PC giả lập. Cấu hình thật vẫn được giữ, quay lại lúc nào cũng được.", "The app restarts with a pretend home and PC. Your real setup is kept for when you come back."),
                        lang.t("Khởi động lại", "Restart"), hold = false, danger = false,
                    ) { scope.launch { g.prefs.setDemoMode(true); onRestart() } }
                })
            }
            Text(tr("Cấu hình ở chế độ thật được lưu riêng, không lẫn với dữ liệu mẫu.", "Real mode keeps its own configuration, separate from the demo."), style = HearthType.Small)
        }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.fillMaxWidth()) {
            CardHeader("download", tr("Sao lưu", "Backup"))
            Spacer(Modifier.height(8.dp))
            Text(tr("File JSON gồm phòng, thiết bị, cảnh, nút và bố cục. Khóa bí mật không bao giờ nằm trong file.", "A JSON file with rooms, devices, scenes, buttons and layout. Secrets are never in it."), style = HearthType.Small)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HButton(tr("Xuất file", "Export"), { exportDoc.launch("hearth-config.json") }, icon = "download")
                HButton(tr("Nhập file", "Import"), { importDoc.launch(arrayOf("application/json", "text/plain")) }, icon = "upload", style = ButtonStyle.TONAL)
            }
        }
        UpdateCard()
        }
    }
}

/** One button for the tablet's app and the PC's agent. */
@Composable
private fun UpdateCard() {
    val g = LocalGraph.current
    val u by g.updates.state.state()
    HearthCard(Modifier.fillMaxWidth()) {
        CardHeader("refresh-cw", tr("Cập nhật", "Updates")) {
            when {
                u.busy -> StatusPill(tr("Đang làm", "Working"), Tone.INFO)
                u.any -> StatusPill(tr("Có bản mới", "New version"), Tone.GOOD)
                u.checked -> StatusPill(tr("Mới nhất", "Up to date"), Tone.NEUTRAL)
            }
        }
        Spacer(Modifier.height(4.dp))
        SettingRow(tr("App trên tablet", "Tablet app"), newer(u.version, u.available)) {}
        u.pc?.let { p ->
            SettingRow(tr("Hearth Agent trên PC", "Hearth Agent on the PC"), when {
                p.version.isEmpty() -> tr("Bản cũ. Tải HearthAgent.exe mới và thay bằng tay lần này", "An older one. Download the new HearthAgent.exe and replace it by hand this once")
                p.available != null && !p.canInstall -> tr("${p.version}, bản tự build nên không tự cập nhật", "${p.version}, built by hand, so it doesn't update itself")
                else -> newer(p.version, p.available)
            }) {}
        }
        val line = when (u.phase) {
            UpdatePhase.CHECKING -> tr("Đang kiểm tra…", "Checking…")
            UpdatePhase.PC -> tr("Đang cập nhật PC. Kết nối sẽ ngắt một lúc…", "Updating the PC. The connection drops for a moment…")
            UpdatePhase.DOWNLOADING -> tr("Đang tải ${(u.progress * 100).toInt()}%", "Downloading ${(u.progress * 100).toInt()}%")
            UpdatePhase.INSTALLING -> tr("Đang cài. Nếu Hearth không tự mở lại, chạm vào thông báo hoặc biểu tượng của app.", "Installing. If Hearth doesn't reopen, tap its notification or icon.")
            UpdatePhase.IDLE -> u.error
        }
        line?.let { Text(it, style = HearthType.Small, color = if (u.error != null && !u.busy) HearthColors.Amber else HearthColors.Muted); Spacer(Modifier.height(12.dp)) }
        if (u.any) HButton(tr("Cập nhật", "Update"), { g.updates.install() }, icon = "download", enabled = !u.busy)
        else HButton(tr("Kiểm tra bản mới", "Check for updates"), { g.updates.check() }, icon = "refresh-cw", style = ButtonStyle.TONAL, enabled = !u.busy)
    }
}

@Composable
private fun newer(now: String, next: String?) = if (next == null) tr("Bản $now", "Version $now") else tr("Bản $now, có bản $next", "Version $now, $next is out")

private fun waitText(ms: Long, lang: Language): String {
    val sec = ((ms + 999) / 1000).toInt()
    return if (sec < 60) lang.t("$sec giây", "$sec seconds") else lang.t("${(sec + 59) / 60} phút", "${(sec + 59) / 60} minutes")
}

@Composable
private fun BoxScope.PinSheet(mode: PinMode?, activity: Activity?, onClose: () -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val ui = LocalUi.current
    val scope = rememberCoroutineScope()
    var entry by remember(mode) { mutableStateOf("") }
    // Changing a PIN needs the current one first.
    val hasPin by g.prefs.hasPin.collectAsStateWithLifecycle(true)
    var verified by remember(mode) { mutableStateOf(false) }
    val setting = mode == PinMode.SET && (verified || !hasPin)
    Sheet(mode != null, onClose, maxWidth = 460.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (mode == PinMode.SET && !setting) tr("Nhập PIN hiện tại", "Enter the current PIN") else if (mode == PinMode.SET) tr("Mã PIN mới (4–8 số)", "New PIN (4–8 digits)") else if (mode == PinMode.RELEASE) tr("Nhập PIN để gỡ kiosk hẳn", "Enter the PIN to remove kiosk") else tr("Nhập PIN để thoát kiosk", "Enter the PIN to leave kiosk"), style = HearthType.Title, modifier = Modifier.weight(1f))
            IconButtonH("x", onClose, bare = true, contentDescription = tr("Đóng", "Close"))
        }
        Spacer(Modifier.height(14.dp))
        Text(entry.map { '•' }.joinToString(" ").ifEmpty { " " }, style = HearthType.Big, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(14.dp))
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("Xóa", "0", "OK")).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                row.forEach { k ->
                    HButton(k, {
                        when (k) {
                            "Xóa" -> entry = entry.dropLast(1)
                            "OK" -> scope.launch {
                                if (setting) {
                                    if (entry.length in 4..8) { g.prefs.setPin(entry); ui.say(lang.t("Đã lưu PIN", "PIN saved"), Tone.GOOD); onClose() } else ui.say(lang.t("PIN cần 4 đến 8 số", "Use 4 to 8 digits"), Tone.WARN)
                                } else {
                                    when (val check = g.prefs.checkPin(entry)) {
                                        PinCheck.Ok -> {
                                            if (mode == PinMode.SET) { verified = true; entry = ""; return@launch }
                                            runCatching { activity?.stopLockTask() }
                                            if (mode == PinMode.RELEASE) activity?.let { a -> Kiosk.release(a); ui.say(lang.t("Đã gỡ quyền Device Owner. Có thể gỡ app như bình thường.", "Device Owner removed. The app can be uninstalled normally."), Tone.GOOD) }
                                            onClose()
                                        }
                                        is PinCheck.Wrong -> {
                                            entry = ""
                                            ui.say(if (check.ms == 0L) lang.t("Sai PIN", "Wrong PIN") else lang.t("Sai PIN. Thử lại sau ${waitText(check.ms, lang)}", "Wrong PIN. Try again in ${waitText(check.ms, lang)}"), Tone.BAD)
                                        }
                                        is PinCheck.Wait -> { entry = ""; ui.say(lang.t("Nhập sai nhiều lần. Thử lại sau ${waitText(check.ms, lang)}", "Too many wrong PINs. Try again in ${waitText(check.ms, lang)}"), Tone.WARN) }
                                    }
                                }
                            }
                            else -> if (entry.length < 8) entry += k
                        }
                    }, Modifier.weight(1f), style = if (k == "OK") ButtonStyle.PRIMARY else ButtonStyle.TONAL)
                }
            }
        }
    }
}

/** Degrees, typed with a dot or a comma. */
private fun coord(v: String, max: Double): Double? = v.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in -max..max }
