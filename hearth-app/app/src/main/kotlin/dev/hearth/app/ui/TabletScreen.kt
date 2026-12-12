package dev.hearth.app.ui

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import dev.hearth.model.HearthConfig
import dev.hearth.model.Language
import dev.hearth.model.Link
import dev.hearth.model.ReconnectPolicy
import dev.hearth.model.TabletSettings
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.CardHeader
import dev.hearth.ui.components.HButton
import dev.hearth.ui.components.HSlider
import dev.hearth.ui.components.HearthCard
import dev.hearth.ui.components.HearthPager
import dev.hearth.ui.components.IconButtonH
import dev.hearth.ui.components.PageHeader
import dev.hearth.ui.components.Segmented
import dev.hearth.ui.components.Sheet
import dev.hearth.ui.components.StatusPill
import dev.hearth.ui.components.Toggle
import dev.hearth.ui.components.Tone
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
    val shell = LocalShell.current
    val pager = androidx.compose.foundation.pager.rememberPagerState(shell.tabletPage) { 5 }
    androidx.compose.runtime.LaunchedEffect(pager.currentPage) { shell.tabletPage = pager.currentPage }
    androidx.compose.runtime.LaunchedEffect(shell.tabletPage) { if (pager.currentPage != shell.tabletPage) pager.scrollToPage(shell.tabletPage) }
    Box(Modifier.fillMaxSize()) {
        HearthPager(
            state = pager,
            labels = listOf(tr("Hiển thị", "Display"), tr("Kết nối", "Connections"), tr("Phòng & thiết bị", "Rooms & devices"), tr("PC & Blynk", "PC & Blynk"), tr("Bảo mật & sao lưu", "Security & backup")),
            header = { ind -> PageHeader(tr("Cài đặt trên máy này", "Settings on this tablet"), tr("Tablet", "Tablet"), Modifier.padding(bottom = 18.dp)) { ind() } },
        ) { p ->
            when (p) {
                0 -> DisplayPage()
                1 -> ConnectionsPage()
                2 -> DevicesPage()
                3 -> PcPage()
                else -> SecurityPage(onRestart, activity) { pin = it }
            }
        }
        PinSheet(pin, activity) { pin = null }
    }
}

@Composable
private fun SettingRow(title: String, sub: String? = null, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = HearthType.Body)
            sub?.let { Text(it, style = HearthType.Tiny) }
        }
        content()
    }
}

@Composable
private fun DisplayPage() {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val t = cfg.tablet
    fun set(n: TabletSettings) = g.scope.launchUpdate(g) { it.copy(tablet = n) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("sun-medium", tr("Độ sáng theo giờ", "Brightness by time"), HearthColors.Amber) { Toggle(t.brightness.enabled, { set(t.copy(brightness = t.brightness.copy(enabled = it))) }) }
            Spacer(Modifier.height(10.dp))
            val b = t.brightness
            var day by remember(b.day) { mutableStateOf(b.day.toFloat()) }
            var eve by remember(b.evening) { mutableStateOf(b.evening.toFloat()) }
            var night by remember(b.night) { mutableStateOf(b.night.toFloat()) }
            HSlider(day, { day = it }, label = tr("Ban ngày từ ${minuteLabel(b.dayStartMinute)}", "Day from ${minuteLabel(b.dayStartMinute)}"), icon = "sun", color = HearthColors.Amber, range = 5f..100f, onDone = { set(t.copy(brightness = b.copy(day = it.toInt()))) }, enabled = b.enabled)
            Spacer(Modifier.height(10.dp))
            HSlider(eve, { eve = it }, label = tr("Buổi tối từ ${minuteLabel(b.eveningStartMinute)}", "Evening from ${minuteLabel(b.eveningStartMinute)}"), icon = "sunset", color = HearthColors.Amber, range = 5f..100f, onDone = { set(t.copy(brightness = b.copy(evening = it.toInt()))) }, enabled = b.enabled)
            Spacer(Modifier.height(10.dp))
            HSlider(night, { night = it }, label = tr("Ban đêm từ ${minuteLabel(b.nightStartMinute)}", "Night from ${minuteLabel(b.nightStartMinute)}"), icon = "moon", color = HearthColors.Sky, range = 1f..100f, onDone = { set(t.copy(brightness = b.copy(night = it.toInt()))) }, enabled = b.enabled)
            Spacer(Modifier.weight(1f))
            Text(tr("Chỉnh tay ở thanh trên cùng sẽ giữ trong 1 giờ rồi quay về lịch.", "A manual change holds for 1 hour, then the schedule takes over."), style = HearthType.Tiny)
        }
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("moon", tr("Màn chờ và hiển thị", "Screensaver and display"))
            Spacer(Modifier.height(6.dp))
            SettingRow(tr("Bật màn chờ sau", "Screensaver after")) {
                Segmented(listOf(0 to lang.t("Tắt", "Off"), 2 to "2′", 5 to "5′", 10 to "10′", 30 to "30′"), t.screensaverAfterMin, { set(t.copy(screensaverAfterMin = it)) })
            }
            SettingRow(tr("Giữ màn hình sáng khi sạc", "Stay awake while charging")) { Toggle(t.keepAwakeWhileCharging, { set(t.copy(keepAwakeWhileCharging = it)) }) }
            SettingRow(tr("Ngôn ngữ", "Language")) { Segmented(listOf(Language.VI to "Tiếng Việt", Language.EN to "English"), t.language, { set(t.copy(language = it)) }) }
            SettingRow(tr("Giờ 24h", "24-hour clock")) { Toggle(t.use24h, { set(t.copy(use24h = it)) }) }
            SettingRow(tr("Giảm chuyển động", "Reduce motion")) { Toggle(t.reduceMotion, { set(t.copy(reduceMotion = it)) }) }
            SettingRow(tr("Xem trước màn hình PC", "PC screen preview"), tr("Chỉ hiện khi agent trên PC cũng cho phép.", "Shows only when the PC agent allows it too.")) { Toggle(t.screenPreviewEnabled, { set(t.copy(screenPreviewEnabled = it)) }) }
            SettingRow(tr("Kết nối lại", "Reconnect"), tr("“Nhẹ” đỡ tốn pin và lượt gọi Blynk.", "Gentle saves battery and Blynk messages.")) {
                Segmented(listOf(ReconnectPolicy.GENTLE to lang.t("Nhẹ", "Gentle"), ReconnectPolicy.AGGRESSIVE to lang.t("Nhanh", "Fast")), t.reconnect, { set(t.copy(reconnect = it)) })
            }
        }
    }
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

@Composable
private fun ConnectionsPage() {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val ui = LocalUi.current
    val cfg by g.config.config.state()
    val home by g.home.link.state()
    val pc by g.pc.state.state()
    val c = cfg.connections
    val scope = rememberCoroutineScope()
    var manualHost by remember { mutableStateOf("") }
    var manualCode by remember { mutableStateOf("") }
    var manualSha by remember { mutableStateOf("") }
    fun pair(q: PairQr) {
        val host = (if (g.env.atHome.value) q.lanHost else q.tsHost) ?: q.lanHost ?: q.tsHost ?: return ui.say(lang.t("Mã QR thiếu địa chỉ", "The QR code has no address"), Tone.BAD)
        ui.run(lang.t("Đã ghép nối với ${q.name ?: "PC"}", "Paired with ${q.name ?: "PC"}")) {
            g.pc.pair(host, q.port, q.code, q.sha256, android.os.Build.MODEL ?: "Tablet").onSuccess {
                g.config.update { x ->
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
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("house", tr("Home Assistant", "Home Assistant")) { StatusPill(home.label(lang), home.tone()) }
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.height(2.dp))
                Field(tr("Địa chỉ (qua Tailscale)", "Address (over Tailscale)"), c.haUrl, { v -> g.scope.launchUpdate(g) { it.copy(connections = it.connections.copy(haUrl = v.trim())) } }, hint = "http://100.x.y.z:8123", mono = true, key = "ha")
                SecretField(c.haToken.name, tr("Mã truy cập dài hạn", "Long-lived access token"))
                Text(tr("Tạo mã trong HA: ảnh đại diện → Bảo mật → Mã truy cập dài hạn. Dán trực tiếp ở đây, đừng gửi qua chat.", "Create it in HA: profile → Security → Long-lived access tokens. Paste it here, never in a chat."), style = HearthType.Tiny)
                Field(tr("Tên Wi-Fi ở nhà (cách nhau bằng dấu phẩy)", "Home Wi-Fi names (comma separated)"), c.homeSsids.joinToString(", "), { v -> g.scope.launchUpdate(g) { it.copy(connections = it.connections.copy(homeSsids = v.split(',').map { s -> s.trim() }.filter { s -> s.isNotEmpty() })) } }, hint = lang.t("Để trống: Wi-Fi nào cũng tính là ở nhà", "Empty: any Wi-Fi counts as home"), key = "ssid")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(tr("Vĩ độ (thời tiết)", "Latitude (weather)"), c.latitude.toString(), { v -> v.toDoubleOrNull()?.let { d -> g.scope.launchUpdate(g) { it.copy(connections = it.connections.copy(latitude = d)) } } }, Modifier.weight(1f), number = true, key = "lat")
                    Field(tr("Kinh độ", "Longitude"), c.longitude.toString(), { v -> v.toDoubleOrNull()?.let { d -> g.scope.launchUpdate(g) { it.copy(connections = it.connections.copy(longitude = d)) } } }, Modifier.weight(1f), number = true, key = "lon")
                }
            }
        }
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("monitor", tr("Agent trên PC", "PC agent")) { StatusPill(pc.agent.label(lang), pc.agent.tone()) }
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.height(2.dp))
                if (c.agentCertSha256.isNotBlank()) Text(tr("Đã ghép nối · LAN ${c.agentLanHost.ifBlank { "—" }} · Tailscale ${c.agentTailscaleHost.ifBlank { "—" }}", "Paired · LAN ${c.agentLanHost.ifBlank { "—" }} · Tailscale ${c.agentTailscaleHost.ifBlank { "—" }}"), style = HearthType.Small)
                HButton(tr("Quét mã QR trên PC", "Scan the QR on the PC"), {
                    scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(lang.t("Hướng camera vào mã QR trong cửa sổ Hearth Agent", "Point at the QR in the Hearth Agent window")).setBeepEnabled(false).setOrientationLocked(false))
                }, icon = "qr-code")
                Text(tr("Hoặc nhập tay (xem cửa sổ Hearth Agent):", "Or type it in (see the Hearth Agent window):"), style = HearthType.Small)
                Field(tr("Địa chỉ PC", "PC address"), manualHost, { manualHost = it }, hint = "192.168.1.20", mono = true)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(tr("Mã 6 số", "6-digit code"), manualCode, { manualCode = it }, Modifier.width(150.dp), number = true)
                    Field(tr("Vân tay chứng chỉ (SHA-256)", "Certificate fingerprint (SHA-256)"), manualSha, { manualSha = it }, Modifier.weight(1f), mono = true)
                }
                HButton(tr("Ghép nối", "Pair"), {
                    val ts = manualHost.startsWith("100.") || manualHost.endsWith(".ts.net")
                    pair(PairQr(manualHost.trim().takeIf { !ts }, manualHost.trim().takeIf { ts }, 7710, manualCode.trim(), manualSha.trim().replace(":", "").lowercase(), null))
                }, enabled = manualHost.isNotBlank() && manualCode.length == 6 && manualSha.length >= 64, style = ButtonStyle.TONAL)
            }
        }
    }
}

@Composable
private fun PcPage() {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val p = cfg.pc
    val c = cfg.connections
    fun setPc(f: (dev.hearth.model.PcConfig) -> dev.hearth.model.PcConfig) = g.scope.launchUpdate(g) { it.copy(pc = f(it.pc)) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("zap", tr("Blynk (ESP8266 Wake on LAN)", "Blynk (ESP8266 Wake on LAN)"), HearthColors.Amber)
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.height(2.dp))
                Field(tr("Máy chủ Blynk", "Blynk server"), c.blynkServer, { v -> g.scope.launchUpdate(g) { it.copy(connections = it.connections.copy(blynkServer = v.trim())) } }, mono = true, key = "bs")
                SecretField(c.blynkToken.name, tr("Auth token của thiết bị", "Device auth token"))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(tr("Chân bật/tắt PC", "PC switch pin"), p.blynkPowerPin, { v -> setPc { it.copy(blynkPowerPin = v.trim()) } }, Modifier.weight(1f), hint = "V0", key = "bp")
                    Field(tr("Chân trạng thái mạng", "Network status pin"), p.blynkStatusPin.orEmpty(), { v -> setPc { it.copy(blynkStatusPin = v.trim().ifBlank { null }) } }, Modifier.weight(1f), hint = "V2", key = "bst")
                }
                SettingRow(tr("Đọc trạng thái mỗi", "Read state every"), tr("Gói Free có 30.000 lượt/tháng. 60 giây ≈ 43.000 lượt nếu chạy cả tháng, nên app chỉ đọc khi màn hình bật.", "Free has 30,000 messages a month; the app reads only while the screen is on.")) {
                    Segmented(listOf(30 to "30s", 60 to "60s", 120 to "2′", 300 to "5′"), p.blynkPollSec, { v -> setPc { it.copy(blynkPollSec = v) } })
                }
            }
        }
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("monitor", tr("PC trong mạng nhà", "PC on the home network"))
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.height(2.dp))
                Field(tr("Tên hiển thị", "Display name"), p.name, { v -> setPc { it.copy(name = v) } }, key = "pn")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(tr("IP tĩnh của PC", "PC static IP"), p.lanIp.orEmpty(), { v -> setPc { it.copy(lanIp = v.trim().ifBlank { null }) } }, Modifier.weight(1f), hint = "192.168.1.20", mono = true, key = "ip")
                    Field(tr("MAC (để tablet tự gửi WoL)", "MAC (for the tablet's own WoL)"), p.wolMac.orEmpty(), { v -> setPc { it.copy(wolMac = v.trim().ifBlank { null }) } }, Modifier.weight(1f), hint = "AA:BB:CC:DD:EE:FF", mono = true, key = "mac")
                }
                Field(tr("Ổ cắm đo điện của PC (entity HA, nếu có)", "PC's power plug (HA entity, optional)"), p.plugPowerEntity.orEmpty(), { v -> setPc { it.copy(plugPowerEntity = v.trim().ifBlank { null }) } }, hint = "sensor.pc_plug_power", mono = true, key = "plug")
                SettingRow(tr("Chờ PC khởi động tối đa", "Wait for boot up to")) {
                    Segmented(listOf(120 to "2′", 180 to "3′", 300 to "5′"), p.bootTimeoutSec, { v -> setPc { it.copy(bootTimeoutSec = v) } })
                }
                Text(tr("Thứ tự đoán trạng thái PC: agent → Blynk V0 → ổ cắm đo điện → thử kết nối LAN.", "Power state comes from: agent → Blynk V0 → plug watts → LAN reachability."), style = HearthType.Tiny)
            }
        }
    }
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
    var preview by remember { mutableStateOf<BackupManager.Preview?>(null) }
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
            preview = text?.let { g.backup.preview(it) } ?: BackupManager.Preview(null, emptyList(), lang.t("Không đọc được file", "Couldn't read the file"))
        }
    }
    val owner = remember { Kiosk.isOwner(ctx) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("lock", tr("Chế độ kiosk", "Kiosk mode"), HearthColors.Mint) {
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
            Spacer(Modifier.weight(1f))
            CardHeader("sparkles", tr("Chế độ demo", "Demo mode"), HearthColors.Sky) {
                Toggle(g.demo, { on ->
                    shell.ask(
                        if (on) lang.t("Chuyển sang dữ liệu mẫu?", "Switch to demo data?") else lang.t("Chuyển sang kết nối thật?", "Switch to real connections?"),
                        if (on) lang.t("App khởi động lại với nhà và PC giả lập.", "The app restarts with a pretend home and PC.") else lang.t("App khởi động lại và dùng Home Assistant, Blynk và agent thật. Điền phần Kết nối trước nhé.", "The app restarts and uses your real Home Assistant, Blynk and agent. Fill in Connections first."),
                        lang.t("Khởi động lại", "Restart"), hold = false, danger = false,
                    ) { scope.launch { g.prefs.setDemoMode(on); onRestart() } }
                })
            }
            Text(tr("Cấu hình ở chế độ thật được lưu riêng, không lẫn với dữ liệu mẫu.", "Real mode keeps its own configuration, separate from the demo."), style = HearthType.Tiny)
        }
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("download", tr("Sao lưu", "Backup"))
            Spacer(Modifier.height(8.dp))
            Text(tr("File JSON gồm phòng, thiết bị, cảnh, nút và bố cục. Khóa bí mật không bao giờ nằm trong file.", "A JSON file with rooms, devices, scenes, buttons and layout. Secrets are never in it."), style = HearthType.Small)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HButton(tr("Xuất file", "Export"), { exportDoc.launch("hearth-config.json") }, icon = "download")
                HButton(tr("Nhập file", "Import"), { importDoc.launch(arrayOf("application/json", "text/plain")) }, icon = "upload", style = ButtonStyle.TONAL)
            }
            val pv = preview
            if (pv != null) {
                Spacer(Modifier.height(14.dp))
                pv.error?.let { StatusPill(it, Tone.BAD, icon = "circle-x") }
                pv.config?.let { x -> Text(tr("${x.rooms.size} phòng · ${x.devices.size} thiết bị · ${x.scenes.size} cảnh · ${x.actions.size} nút", "${x.rooms.size} rooms · ${x.devices.size} devices · ${x.scenes.size} scenes · ${x.actions.size} buttons"), style = HearthType.Body) }
                pv.issues.take(5).forEach { i -> Text((if (i.error) "✕ " else "! ") + i.message, style = HearthType.Small, color = if (i.error) HearthColors.Rose else HearthColors.Amber) }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HButton(tr("Thay cấu hình hiện tại", "Replace current config"), {
                        scope.launch {
                            val ok = g.backup.import(pv)
                            ui.say(if (ok) lang.t("Đã nhập cấu hình", "Imported") else lang.t("Không nhập được", "Import failed"), if (ok) Tone.GOOD else Tone.BAD)
                            preview = null
                        }
                    }, enabled = pv.canImport, style = ButtonStyle.DANGER, compact = true)
                    HButton(tr("Hủy", "Cancel"), { preview = null }, style = ButtonStyle.GHOST, compact = true)
                }
            }
            Spacer(Modifier.weight(1f))
            Text("Hearth 0.1.0 · ${if (g.demo) "demo" else lang.t("thật", "real")}", style = HearthType.Tiny)
        }
    }
}

@Composable
private fun BoxScope.PinSheet(mode: PinMode?, activity: Activity?, onClose: () -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val ui = LocalUi.current
    val scope = rememberCoroutineScope()
    var entry by remember(mode) { mutableStateOf("") }
    Sheet(mode != null, onClose, maxWidth = 460.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (mode == PinMode.SET) tr("Mã PIN mới (4–8 số)", "New PIN (4–8 digits)") else if (mode == PinMode.RELEASE) tr("Nhập PIN để gỡ kiosk hẳn", "Enter the PIN to remove kiosk") else tr("Nhập PIN để thoát kiosk", "Enter the PIN to leave kiosk"), style = HearthType.Title, modifier = Modifier.weight(1f))
            IconButtonH("x", onClose, size = 42.dp)
        }
        Spacer(Modifier.height(14.dp))
        Text(entry.map { '•' }.joinToString(" ").ifEmpty { " " }, style = HearthType.Big, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(14.dp))
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "OK")).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                row.forEach { k ->
                    HButton(k, {
                        when (k) {
                            "⌫" -> entry = entry.dropLast(1)
                            "OK" -> scope.launch {
                                if (mode == PinMode.SET) {
                                    if (entry.length in 4..8) { g.prefs.setPin(entry); ui.say(lang.t("Đã lưu PIN", "PIN saved"), Tone.GOOD); onClose() } else ui.say(lang.t("PIN cần 4 đến 8 số", "Use 4 to 8 digits"), Tone.WARN)
                                } else {
                                    if (g.prefs.checkPin(entry)) {
                                        runCatching { activity?.stopLockTask() }
                                        if (mode == PinMode.RELEASE) activity?.let { a -> Kiosk.release(a); ui.say(lang.t("Đã gỡ quyền Device Owner. Có thể gỡ app như bình thường.", "Device Owner removed. The app can be uninstalled normally."), Tone.GOOD) }
                                        onClose()
                                    } else { entry = ""; ui.say(lang.t("Sai PIN", "Wrong PIN"), Tone.BAD) }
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
