package dev.hearth.app.ui

import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hearth.domain.HomeRepository
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import dev.hearth.domain.DeviceWords
import java.time.Instant
import java.time.ZoneId
import dev.hearth.model.ControlKind
import dev.hearth.model.ReadingKind
import dev.hearth.model.Device
import dev.hearth.model.DeviceCommand
import dev.hearth.model.DeviceControl
import dev.hearth.model.DeviceState
import dev.hearth.model.DeviceType
import dev.hearth.model.Language
import dev.hearth.model.PhoneState
import dev.hearth.model.HearthConfig
import dev.hearth.model.Link
import dev.hearth.model.Room
import dev.hearth.model.Scene
import dev.hearth.model.Step
import dev.hearth.model.deep
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthShapeTile
import dev.hearth.ui.theme.HearthType

private const val PER_PAGE = 9

/** One page per room. A room with more than nine devices continues on another page. */
private fun roomPages(cfg: HearthConfig): List<Pair<Room, List<Device>>> =
    cfg.rooms.flatMap { r -> cfg.devicesIn(r.id).chunked(PER_PAGE).ifEmpty { listOf(emptyList()) }.map { r to it } }

/** Opens the Rooms section at one room. */
fun ShellState.openRoom(cfg: HearthConfig, roomId: String) {
    roomPage = roomId
    open(Section.ROOMS, roomPages(cfg).indexOfFirst { it.first.id == roomId }.coerceAtLeast(0))
}

@Composable
fun RoomsScreen() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    val pages = roomPages(cfg)
    if (pages.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Unreachable(tr("Chưa có phòng nào", "No rooms yet"), tr("Tạo phòng rồi thêm đèn, quạt, điều hòa từ Home Assistant.", "Create a room, then add lights, fans and ACs from Home Assistant."), tr("Tạo phòng", "Create a room"), { shell.openRoomEditor() }, icon = "sofa", actionIcon = "plus")
        }
        return
    }
    val state = rememberSectionPager(Section.ROOMS, pages.size)
    LaunchedEffect(state.settledPage) { shell.roomPage = pages.getOrNull(state.settledPage)?.first?.id }
    val labels = pages.mapIndexed { i, (r, _) ->
        val n = pages.take(i).count { it.first.id == r.id }
        if (n == 0) r.name else "${r.name} ${n + 1}"
    }
    HearthPager(
        labels, state = state, prevLabel = tr("Phòng trước", "Previous room"), nextLabel = tr("Phòng sau", "Next room"),
        // Always reachable: with many room pages the footer is tight, so it shrinks to its pencil.
        end = {
            if (pages.size <= 6) HButton(tr("Sửa phòng", "Edit rooms"), { shell.openRoomEditor() }, icon = "pencil", compact = true, style = ButtonStyle.GHOST)
            else IconButtonH("pencil", { shell.openRoomEditor() }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Sửa phòng", "Edit rooms"))
        },
    ) { p -> pages.getOrNull(p)?.let { (r, list) -> RoomPage(r, list) } }
}

@Composable
private fun RoomPage(room: Room, list: List<Device>) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Unreachable(tr("${room.name} chưa có thiết bị", "No devices in ${room.name} yet"), tr("Chọn từ những thứ Home Assistant đã biết.", "Pick from what Home Assistant already knows."), tr("Thêm thiết bị", "Add devices"), { shell.roomPage = room.id; shell.openRoomEditor() }, icon = room.icon, actionIcon = "plus")
        }
        return
    }
    var selected by remember(room.id) { mutableStateOf(list.first().id) }
    val device = list.firstOrNull { it.id == selected } ?: list.first()
    val ids = cfg.devicesIn(room.id).map { it.id }.toSet()
    val scenes = cfg.scenes.filter { s -> s.steps.deep().any { it is Step.DeviceSet && it.deviceId in ids } }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            RoomHeader(room)
            Spacer(Modifier.height(20.dp))
            FitGrid(list, Modifier.weight(1f).fillMaxWidth(), 150.dp, 104.dp, 140.dp, maxCols = if (list.size <= 6) 2 else 3, gap = HearthDims.TileGap, all = true) { d, tm ->
                DeviceCell(d, tm, selected = d.id == device.id, onSelect = { selected = d.id })
            }
            if (scenes.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(tr("Cảnh dùng phòng này", "Scenes using this room"), style = HearthType.Small)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    scenes.take(3).forEach { s -> HButton(s.name, { shell.runScene(g, s) }, Modifier.weight(1f, fill = false), icon = s.icon) }
                }
            }
        }
        HearthCard(Modifier.weight(1.12f).fillMaxHeight(), padding = PaddingValues(28.dp)) { DevicePanel(device, onClose = null) }
    }
}

@Composable
private fun RoomHeader(room: Room) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    val link by g.home.link.state()
    val usable = cfg.devicesIn(room.id).filter { isToggleable(it.type) && devices[it.id]?.available != false }
    val lights = usable.filter { it.type == DeviceType.LIGHT || it.type == DeviceType.STRIP }
    val on = usable.filter { isActive(it, devices[it.id]) }
    val lamps = usable.flatMap { d -> fanLamps(d, devices[d.id]).map { d to it } }
    /** Switches [list] and every fan's lamp. Undo puts back exactly what changed: of a wall switch, only the lamps that were lit. */
    fun switch(list: List<Device>, to: Boolean, text: String) {
        val change = list.filter { (devices[it.id]?.on == true) != to }
        val turn = lamps.filter { (_, c) -> c.on != to }
        fun lamp(d: Device, c: DeviceControl, v: Boolean) = d.id to DeviceCommand.Control(c.entityId, if (v) "on" else "off", c.name)
        val go = change.map { it.id to DeviceCommand.Power(to) } + turn.map { (d, c) -> lamp(d, c, to) }
        val back = change.flatMap { d ->
            val lit = devices[d.id]?.channels.orEmpty().filter { it.on }
            if (!to && lit.isNotEmpty()) lit.map { lamp(d, it, true) } else listOf(d.id to DeviceCommand.Power(!to))
        } + turn.map { (d, c) -> lamp(d, c, !to) }
        ui.run(text, undo = { sendAll(g.home, back) }) { sendAll(g.home, go) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(room.name, style = HearthType.Big, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val air = cfg.devicesIn(room.id).mapNotNull { devices[it.id] }.firstOrNull { it.available && it.currentTempC != null }
            Text(
                listOfNotNull(air?.currentTempC?.let { "${num(it, lang)}°" }, air?.humidity?.let { tr("ẩm $it%", "$it% humidity") }).joinToString("") { "$it, " } +
                if (link != Link.CONNECTED) "Home Assistant: ${link.label(lang).lowercase()}" else if (on.isEmpty()) tr("đang tắt hết", "everything is off") else tr("${on.size} đang bật", "${on.size} on"),
                style = HearthType.Small,
            )
        }
        if (lights.size + lamps.size > 1) {
            val lit = lights.any { devices[it.id]?.on == true } || lamps.any { (_, c) -> c.on }
            HButton(if (lit) tr("Tắt đèn", "Lights off") else tr("Bật đèn", "Lights on"), { switch(lights, !lit, if (lit) lang.t("Đã tắt đèn ${room.name}", "${room.name} lights off") else lang.t("Đã bật đèn ${room.name}", "${room.name} lights on")) }, icon = "lightbulb", compact = true)
        }
        if (on.isNotEmpty()) HButton(tr("Tắt hết", "All off"), { switch(on, false, lang.t("Đã tắt ${on.size} thiết bị", "${on.size} devices off")) }, icon = "power", compact = true)
    }
}

/** Sends several commands and reports the first failure, if any. One that fails doesn't stop the rest. */
private suspend fun sendAll(home: HomeRepository, list: List<Pair<String, DeviceCommand>>): Result<Unit> =
    list.map { (id, c) -> home.send(id, c) }.firstOrNull { it.isFailure } ?: Result.success(Unit)

/** Full controls for one device over any page, opened with a press and hold. */
@Composable
fun BoxScope.DeviceSheet(deviceId: String?, onClose: () -> Unit) {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    var last by remember { mutableStateOf<String?>(null) }
    if (deviceId != null) last = deviceId
    val d = last?.let { cfg.device(it) }
    Sheet(deviceId != null && d != null, onClose, maxWidth = 640.dp) {
        if (d != null) Column(Modifier.height(if (d.type == DeviceType.CAMERA) 480.dp else 600.dp)) { DevicePanel(d, onClose) }
    }
}

private val whites = listOf(2700, 4000, 5500)
private val swatches = listOf(
    Triple(0xFFB36B, "Cam ấm", "Warm orange"), Triple(0xFF7A59, "San hô", "Coral"), Triple(0xFF8F8F, "Hồng", "Rose"), Triple(0xC79BFF, "Tím", "Violet"),
    Triple(0x93B8FF, "Xanh dương", "Blue"), Triple(0x7FE3E0, "Xanh ngọc", "Teal"), Triple(0x8EE6B5, "Xanh lá", "Green"), Triple(0xF2C98A, "Vàng", "Yellow"),
)

/** Every control for one device. Beside the grid in Rooms, and in a sheet everywhere else. */
@Composable
fun ColumnScope.DevicePanel(d: Device, onClose: (() -> Unit)?) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    val s = devices[d.id]
    val gone = s?.available == false
    val on = s?.on == true && !gone
    val tint = deviceTint(d.type, s)
    fun send(c: DeviceCommand) { ui.run { g.home.send(d.id, c) } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconBadge(d.icon(), if (on) tint else null, 48.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(d.name, style = HearthType.Title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Text(if (onClose != null) listOfNotNull(cfg.room(d.roomId)?.name, deviceSub(d.type, s, lang)).joinToString(", ") else deviceSub(d.type, s, lang), style = HearthType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (isToggleable(d.type)) PowerDot(on, d.name, tint ?: HearthColors.Mint, enabled = !gone) { send(DeviceCommand.Power(it)) }
        // Rename it, change its kind or room, right where it is seen.
        val shell = LocalShell.current
        Spacer(Modifier.width(4.dp))
        IconButtonH("sliders-horizontal", { shell.deviceSheet = null; shell.sheet = SheetRequest(640.dp) { close -> DeviceSettings(d.id, close) } }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Sửa ${d.name}", "Edit ${d.name}"))
        if (onClose != null) { Spacer(Modifier.width(8.dp)); IconButtonH("x", onClose, bare = true, tint = HearthColors.Muted, contentDescription = tr("Đóng", "Close")) }
    }
    Spacer(Modifier.height(22.dp))
    if (gone && d.type != DeviceType.CAMERA) {
        Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Unreachable(tr("Không liên lạc được", "Can't reach it"), if (d.type == DeviceType.PHONE) tr("Mở app Home Assistant trên điện thoại một lần để nó gửi lại thông tin.", "Open the Home Assistant app on the phone once, so it reports again.")
                else tr("Kiểm tra nguồn điện, rồi mở app Smart Life hoặc Mi Home xem thiết bị còn online không.", "Check its power, then see whether it's online in the Smart Life or Mi Home app."), tr("Thử lại", "Retry"), { ui.run { g.home.refresh(); Result.success(Unit) } })
        }
        return
    }
    // A wall switch that HA lists as a light only turns on and off.
    val plain = d.channels.isNotEmpty() || d.type == DeviceType.PLUG || (d.type == DeviceType.LIGHT && s?.dimmable == false)
    // Whatever doesn't fit scrolls, so the line under it is never squeezed out.
    val scroll = remember(d.id) { ScrollState(0) }
    Column(Modifier.weight(1f).fillMaxWidth().fadeEnd(scroll).verticalScroll(scroll)) { when {
        plain -> {
            PowerPad(d, s, on, tint ?: HearthColors.Mint, ::send)
            s?.let { Channels(it, ::send) }
        }
        d.type == DeviceType.LIGHT || d.type == DeviceType.STRIP -> LightControls(d, s, ::send)
        (d.type == DeviceType.FAN || d.type == DeviceType.PURIFIER) && s != null -> FanControls(d, s, ::send)
        d.type == DeviceType.CLIMATE -> ClimateControls(d, s, ::send)
        d.type == DeviceType.SCENE_BUTTON -> IrButtons(d, s, ::send)
        d.type == DeviceType.CAMERA -> CameraView(d, s)
        d.type == DeviceType.PHONE -> PhoneView(s?.phone)
        else -> Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
            s?.currentTempC?.let { Stat("${num(it, lang)}°", tr("Nhiệt độ", "Temperature"), style = HearthType.Hero) }
            s?.humidity?.let { Stat("$it", tr("Độ ẩm", "Humidity"), unit = "%", style = HearthType.Hero) }
            s?.pm25?.let { Stat("$it", "PM2.5", unit = "µg/m³", style = HearthType.Hero) }
            val other = s?.mode.takeIf { s?.currentTempC == null && s?.humidity == null && s?.pm25 == null }
            if (other != null) Stat(other, d.name, style = HearthType.Hero)
            else if (s?.currentTempC == null && s?.humidity == null && s?.pm25 == null) Text(tr("Cảm biến chưa gửi số liệu nào.", "The sensor hasn't sent anything yet."), style = HearthType.Small)
        }
    } }
    Spacer(Modifier.height(14.dp))
    Divider()
    val saving by g.saves.state.state()
    var flipped by remember(d.id) { mutableStateOf(false) }
    Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr("Hiện ở trang chủ", "Show on Home"), style = HearthType.Label)
            Spacer(Modifier.height(2.dp))
            if (flipped) SaveMark(saving) else Text(tr("Tự động lưu", "Saves by itself"), style = HearthType.Tiny)
        }
        Toggle(d.favourite, { f -> flipped = true; g.scope.launchUpdate(g) { c -> c.copy(devices = c.devices.map { if (it.id == d.id) it.copy(favourite = f) else it }) } }, label = tr("Hiện ở trang chủ", "Show on Home"))
    }
}

/** What the phone told Home Assistant. Nothing here can be changed from the tablet. */
@Composable
private fun PhoneView(p: PhoneState?) {
    val lang = LocalLang.current
    if (p == null) { Text(tr("Điện thoại chưa gửi thông tin nào.", "The phone hasn't sent anything yet."), style = HearthType.Small); return }
    val low = (p.battery ?: 100) <= 20 && !p.charging
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
        p.battery?.let { Stat("$it", if (p.charging) tr("Pin, đang sạc", "Battery, charging") else tr("Pin", "Battery"), Modifier.weight(1f), color = if (low) HearthColors.Rose else HearthColors.Text, unit = "%", style = HearthType.Hero) }
        placeText(p.place, lang)?.let { Stat(it, tr("Vị trí", "Where"), Modifier.weight(1f), style = HearthType.Hero) }
    }
    Spacer(Modifier.height(24.dp))
    val walkedToday = java.time.Instant.ofEpochMilli(p.walkedAtMs).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == java.time.LocalDate.now()
    val rows = listOfNotNull(
        p.steps?.let { Triple("activity", tr("Bước chân hôm nay", "Steps today"), if (walkedToday) "%,d".format(if (lang == Language.VI) java.util.Locale("vi") else java.util.Locale.ENGLISH, it) else tr("Chưa có", "None yet")) },
        p.distanceM?.takeIf { walkedToday }?.let { Triple("map-pin", tr("Quãng đường hôm nay", "Distance today"), if (it < 1000) "$it m" else "${num(it / 1000.0, lang)} km") },
        p.focus?.let { Triple("moon", tr("Chế độ tập trung", "Focus"), if (it) tr("Đang bật", "On") else tr("Tắt", "Off")) },
        p.storageFreePercent?.let { Triple("hard-drive", tr("Bộ nhớ còn trống", "Free storage"), "$it%") },
    )
    rows.forEach { (icon, label, value) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, null, 40.dp)
            Spacer(Modifier.width(14.dp))
            Text(label, style = HearthType.Body, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(12.dp))
            Text(value, style = HearthType.Label, maxLines = 1)
        }
    }
    if (p.heardAtMs > 0) { Spacer(Modifier.height(12.dp)); Text(tr("Điện thoại báo lần cuối ${ago(p.heardAtMs, lang)}", "Last heard from ${ago(p.heardAtMs, lang)}"), style = HearthType.Tiny) }
}

/** A big target for things that only turn on and off. */
@Composable
private fun PowerPad(d: Device, s: DeviceState?, on: Boolean, tint: Color, send: (DeviceCommand) -> Unit) {
    val many = s?.channels.orEmpty().isNotEmpty()
    Column(
        Modifier.fillMaxWidth().height(if (many) 190.dp else 220.dp).pressable({ send(DeviceCommand.Power(!on)) }, shape = HearthShapeTile).clip(HearthShapeTile)
            .background(HearthColors.Card2).border(1.dp, if (on) tint.copy(alpha = 0.35f) else HearthColors.Border2, HearthShapeTile),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        IconBadge("power", if (on) tint else null, 76.dp, active = on)
        Spacer(Modifier.height(16.dp))
        Text(if (many) deviceSub(DeviceType.LIGHT, s, LocalLang.current) else if (on) tr("Đang bật", "On") else tr("Đang tắt", "Off"), style = HearthType.Title)
        Text(
            if (many) (if (on) tr("Chạm để tắt hết", "Tap to turn all off") else tr("Chạm để bật hết", "Tap to turn all on")) else if (on) tr("Chạm để tắt", "Tap to turn off") else tr("Chạm để bật", "Tap to turn on"),
            style = HearthType.Small,
        )
    }
    if (d.type == DeviceType.PLUG && s?.powerW != null) {
        Spacer(Modifier.height(20.dp))
        Stat("${s.powerW!!.toInt()}", tr("Điện đang dùng", "Power draw"), unit = "W")
    }
}

/** A switch for each lamp of a wall switch that has several. */
@Composable
private fun Channels(s: DeviceState, send: (DeviceCommand) -> Unit) {
    if (s.channels.isEmpty()) return
    Group(tr("Từng đèn", "Each lamp"))
    s.channels.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { c -> SwitchCell("lightbulb", c.name, c.on, HearthColors.Amber, Modifier.weight(1f), c.available) { send(DeviceCommand.Control(c.entityId, if (it) "on" else "off", c.name)) } }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/** A small heading over a group of controls. */
@Composable
private fun Group(text: String) = Text(text, style = HearthType.Small, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))

@Composable
private fun LightControls(d: Device, s: DeviceState?, send: (DeviceCommand) -> Unit) {
    LevelPad(s?.brightness ?: 100, s?.on == true, tr("Độ sáng, kéo ngang để chỉnh", "Brightness, drag to change"), tr("Đang tắt", "Off"), deviceTint(d.type, s) ?: HearthColors.Amber, { send(DeviceCommand.Brightness(it)) })
    if (s?.hasWhite != false) Spacer(Modifier.height(14.dp))
    var k by remember(d.id, s?.colorTempK) { mutableStateOf((s?.colorTempK ?: 4000).toFloat()) }
    if (s?.hasWhite != false) HSlider(k, { k = it }, label = tr("Ánh sáng trắng", "White light"), icon = "thermometer", range = 2700f..6500f, track = listOf(Color(0xFFFFB56B), Color(0xFFFFF1DC), Color(0xFFC9DDFF)),
        format = { "${it.toInt()} K" }, onDone = { send(DeviceCommand.ColorTemp(it.toInt())) })
    if (s?.hasColor != false) Group(tr("Màu", "Colour"))
    if (s?.hasColor != false) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        swatches.forEach { (rgb, vi, en) -> Swatch(Color(0xFF000000.toInt() or rgb), s?.colorRgb == rgb, { send(DeviceCommand.Color(rgb)) }, tr(vi, en)) }
    }
    if (d.type == DeviceType.STRIP && s != null && s.effects.isNotEmpty()) {
        Group(tr("Hiệu ứng", "Effect"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            s.effects.take(9).forEach { e -> Chip(e, s.effect == e, { send(DeviceCommand.Effect(e)) }) }
        }
    } else if (s?.hasWhite != false) {
        Group(tr("Chọn nhanh", "Quick picks"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(tr("Ấm", "Warm"), tr("Tự nhiên", "Neutral"), tr("Tập trung", "Focus")).forEachIndexed { i, n ->
                Chip(n, s?.on == true && s.colorRgb == null && s.colorTempK == whites[i], { send(DeviceCommand.ColorTemp(whites[i])) })
            }
        }
    }
}

@Composable
private fun ColumnScope.FanControls(d: Device, s: DeviceState, send: (DeviceCommand) -> Unit) {
    val air = d.type == DeviceType.PURIFIER
    // A purifier has more settings than fit under its readings, so they get a page of their own.
    val split = s.controls.size > 4
    var more by remember(d.id) { mutableStateOf(false) }
    if (split) {
        Segmented(listOf(false to tr("Điều khiển", "Controls"), true to tr("Cài đặt máy", "Settings")), more, { more = it }, Modifier.fillMaxWidth(), fill = true)
        Spacer(Modifier.height(22.dp))
    }
    if (split && more) {
        ExtraControls(s, send)
        return
    }
    if (air && (s.pm25 != null || s.readings.isNotEmpty())) {
        AirSummary(s, 112.dp)
        Spacer(Modifier.height(14.dp))
    }
    FanSpeed(s, if (air) 44.dp else 84.dp, send)
    ModeChips(s, send)
    if (s.oscillating != null || (!split && s.controls.isNotEmpty())) {
        Spacer(Modifier.height(18.dp))
        ExtraControls(if (split) s.copy(controls = emptyList()) else s, send)
    }
    FilterLife(s)
    Fault(s)
}

/** Everything else on the device: swing, lamp, lock, screen. Switches are tiles, choices and amounts get a full line. */
@Composable
private fun ExtraControls(s: DeviceState, send: (DeviceCommand) -> Unit) {
    val lang = LocalLang.current
    val gates = s.controls.mapNotNull { it.gate }.toSet()
    val switches = s.controls.filter { it.entityId !in gates }.filter { it.kind == ControlKind.SWITCH || it.kind == ControlKind.LIGHT || it.kind == ControlKind.BUTTON }
    val cells: List<@Composable (Modifier) -> Unit> = buildList {
        s.oscillating?.let { sw -> add { m -> SwitchCell("move-horizontal", tr("Đảo gió ngang", "Swing"), sw, HearthColors.Sky, m) { send(DeviceCommand.Oscillate(it)) } } }
        switches.forEach { c ->
            val light = c.kind == ControlKind.LIGHT
            add { m ->
                SwitchCell(DeviceWords.controlIcon(c.name, light), DeviceWords.control(c.name, lang, light), if (c.kind == ControlKind.BUTTON) null else c.on, if (light) HearthColors.Amber else HearthColors.Sky, m, c.available) {
                    send(DeviceCommand.Control(c.entityId, if (c.kind == ControlKind.BUTTON) "press" else if (it) "on" else "off", c.name))
                }
            }
        }
    }
    cells.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { it(Modifier.weight(1f)) }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    s.controls.filter { it.kind == ControlKind.SELECT && it.options.isNotEmpty() }.forEach { c ->
        val gate = c.gate?.let { id -> s.controls.firstOrNull { it.entityId == id } }
        if (gate != null) { GatedChoice(s.id, gate, c); return@forEach }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(DeviceWords.control(c.name, lang), Modifier.weight(1f), style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(12.dp))
            if (c.options.size <= 4) Segmented(c.options.map { it to DeviceWords.option(it, lang) }, c.value.orEmpty(), { send(DeviceCommand.Control(c.entityId, it, c.name)) })
            else HButton(c.value?.let { DeviceWords.option(it, lang) } ?: "–", { send(DeviceCommand.Control(c.entityId, c.options[(c.options.indexOf(c.value) + 1) % c.options.size], c.name)) }, icon = "refresh-cw", compact = true)
        }
    }
    s.controls.filter { it.kind == ControlKind.NUMBER }.forEach { c ->
        val now = c.value?.toDoubleOrNull()?.toFloat() ?: c.min.toFloat()
        var v by remember(c.entityId, now) { mutableStateOf(now) }
        // If the device never takes the new value, go back to the one it has.
        LaunchedEffect(v, now) { if (v != now) { delay(5_000); v = now } }
        fun snap(x: Float): Double = (c.min + Math.round((x - c.min) / c.step) * c.step).coerceIn(c.min, c.max)
        Spacer(Modifier.height(14.dp))
        HSlider(v, { v = it }, label = DeviceWords.control(c.name, lang), icon = DeviceWords.acIcon(c.name) ?: DeviceWords.controlIcon(c.name), color = HearthColors.Sky, range = c.min.toFloat()..c.max.toFloat(), enabled = c.available,
            format = { num(snap(it), lang) + (c.unit?.let { u -> " $u" } ?: " / ${num(c.max, lang)}") }, onDone = { x -> send(DeviceCommand.Control(c.entityId, snap(x).let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }, c.name)) })
    }
}

/** A switch and the choice that only counts while it is on, as one line: off, or on with one of the choices. */
@Composable
private fun GatedChoice(deviceId: String, gate: DeviceControl, c: DeviceControl) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val choices = c.options.mapIndexed { i, o -> o to (c.labels.getOrNull(i) ?: DeviceWords.option(o, lang)) }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        HIcon(DeviceWords.controlIcon(gate.name), tint = if (gate.on) HearthColors.Sky else HearthColors.Muted, size = 20.dp)
        Spacer(Modifier.width(14.dp))
        Text(DeviceWords.control(gate.name, lang), Modifier.weight(1f), style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(12.dp))
        if (!gate.available || !c.available) { Text(tr("Không phản hồi", "Unavailable"), Modifier.padding(vertical = 11.dp), style = HearthType.Small); return@Row }
        // Swinging at an angle nobody reported selects nothing, rather than "Off".
        Segmented(listOf<Pair<String?, String>>(null to tr("Tắt", "Off")) + choices, if (gate.on) c.value.orEmpty() else null, { pick ->
            val steps = listOfNotNull(
                pick?.takeIf { it != c.value }?.let { DeviceCommand.Control(c.entityId, it, c.name) },
                DeviceCommand.Control(gate.entityId, if (pick != null) "on" else "off", gate.name).takeIf { (pick != null) != gate.on },
            )
            // One after the other, so the fan starts swinging with the new angle already set.
            if (steps.isNotEmpty()) ui.run { steps.fold(Result.success(Unit)) { r, step -> if (r.isSuccess) g.home.send(deviceId, step) else r } }
        })
    }
}

/**
 * A switch as a tile with its name. [on] is null for a plain button. [brief] is for small buttons: the name goes under
 * the icon, and on, off or unavailable is left to the colour.
 */
@Composable
internal fun SwitchCell(icon: String, name: String, on: Boolean?, tint: Color, modifier: Modifier, enabled: Boolean = true, brief: Boolean = false, onChange: (Boolean) -> Unit) {
    val lit = on == true && enabled
    val gone = tr("Không phản hồi", "Unavailable")
    val box = modifier.height(60.dp)
        .semantics(mergeDescendants = true) { if (on != null) { role = Role.Switch; toggleableState = ToggleableState(lit); if (!enabled) stateDescription = gone } else role = Role.Button }
        .pressable({ onChange(!lit) }, enabled = enabled, shape = HearthShapeTile).clip(HearthShapeTile)
        .background(if (lit) tint.copy(alpha = 0.14f) else HearthColors.Card2)
    if (brief) {
        Column(box.padding(horizontal = 6.dp).alpha(if (enabled) 1f else 0.45f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            HIcon(icon, tint = if (lit) tint else HearthColors.Muted, size = 16.dp)
            Text(name, style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    Row(box.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        HIcon(icon, tint = if (lit) tint else HearthColors.Muted, size = 20.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (on != null) Text(if (!enabled) gone else if (on) tr("Bật", "On") else tr("Tắt", "Off"), style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The filter at a glance: how much is left, how long it has run, and a plain word on whether it needs changing.
 * Purifiers report it as separate sensors; any of them is enough to show the card.
 */
@Composable
private fun FilterLife(s: DeviceState) {
    val lang = LocalLang.current
    val life = s.reading(ReadingKind.FILTER_LIFE)?.number
    val days = s.reading(ReadingKind.FILTER_DAYS)?.number?.toInt()
    val used = s.reading(ReadingKind.FILTER_USED)?.number?.toInt()
    if (life == null && days == null && used == null) return
    val tint = life?.let { filterColor(it) } ?: if (days != null && days <= 14) HearthColors.Amber else HearthColors.Mint
    val word = when {
        (life != null && life <= 5) || days == 0 -> tr("Cần thay ngay", "Replace now")
        (life != null && life <= 15) || (days != null && days <= 14) -> tr("Sắp phải thay", "Replace soon")
        else -> tr("Còn tốt", "Good")
    }
    val facts = listOfNotNull(
        word,
        days?.let { tr("còn khoảng $it ngày", "about $it days left") },
        used?.let { h -> if (h >= 48) tr("đã chạy ${h / 24} ngày", "run ${h / 24} days") else tr("đã chạy $h giờ", "run $h hours") },
    ).joinToString(" · ")
    Spacer(Modifier.height(14.dp))
    Column(Modifier.fillMaxWidth().glass(HearthShapeTile, HearthColors.Card2, rim = false).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge("layers", tint, 34.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(tr("Lõi lọc", "Filter"), style = HearthType.Label, maxLines = 1)
                Text(facts, style = HearthType.Small.copy(color = tint), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            life?.let { Text("${num(it, lang)}%", style = HearthType.Title.copy(color = HearthColors.Text), maxLines = 1) }
        }
        if (life != null) { Spacer(Modifier.height(10.dp)); Meter((life / 100).toFloat(), color = tint, height = 4.dp) }
    }
}

@Composable
private fun Fault(s: DeviceState) {
    val fault = s.reading(ReadingKind.FAULT)?.value?.takeIf { it.trim().lowercase() !in setOf("no faults", "no fault", "none", "normal", "ok", "0") }
    if (fault != null) {
        Spacer(Modifier.height(14.dp))
        StatusPill(tr("Máy báo lỗi: $fault", "Fault: $fault"), Tone.BAD, icon = "triangle-alert")
    }
}

@Composable
private fun ModeChips(s: DeviceState?, send: (DeviceCommand) -> Unit) {
    if (s == null || s.modes.isEmpty()) return
    val lang = LocalLang.current
    Group(tr("Chế độ", "Mode"))
    if (s.modes.size <= 4) ModeBar(s, send, Modifier.fillMaxWidth())
    else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        s.modes.take(12).forEach { m -> Chip(DeviceWords.mode(m, lang), s.on && s.mode == m, { send(DeviceCommand.Mode(m)) }) }
    }
}

@Composable
private fun ClimateControls(d: Device, s: DeviceState?, send: (DeviceCommand) -> Unit) {
    // What is set once and then left alone gets a page of its own, as on a purifier.
    var more by remember(d.id) { mutableStateOf(false) }
    val extra = s != null && s.controls.isNotEmpty()
    if (extra) {
        Segmented(listOf(false to tr("Điều khiển", "Controls"), true to tr("Cài đặt máy", "Settings")), more, { more = it }, Modifier.fillMaxWidth(), fill = true)
        Spacer(Modifier.height(12.dp))
    }
    if (extra && more) {
        val (temps, rest) = s!!.controls.partition { it.kind == ControlKind.NUMBER && DeviceWords.isAcMode(it.name) }
        if (temps.isNotEmpty()) {
            Text(tr("Nhiệt độ mặc định của từng mode", "Default temperature for each mode"), style = HearthType.Label)
            ExtraControls(s.copy(controls = temps), send)
        }
        if (rest.isNotEmpty()) { Spacer(Modifier.height(18.dp)); ExtraControls(s.copy(controls = rest), send) }
        return
    }
    val target = s?.targetTempC ?: 26.0
    Row(Modifier.fillMaxWidth().clip(HearthShapeTile).background(HearthColors.Card2).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButtonH("minus", { send(DeviceCommand.Temperature((target - 1).coerceAtLeast(16.0))) }, size = 60.dp, contentDescription = tr("Giảm 1 độ", "1 degree cooler"))
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${num(target, LocalLang.current)}°", style = HearthType.Hero.copy(fontSize = HearthType.Hero.fontSize * 1.3f, lineHeight = HearthType.Hero.lineHeight * 1.3f))
            Text(when {
                s?.on != true -> tr("Sẽ đặt khi bật", "Set when it turns on")
                s.mode == "cool" -> tr("Đang làm mát tới", "Cooling to")
                s.mode == "heat" -> tr("Đang sưởi tới", "Heating to")
                else -> tr("Nhiệt độ đặt", "Set to")
            }, style = HearthType.Small)
            val lang = LocalLang.current
            val room = listOfNotNull(s?.currentTempC?.let { tr("phòng ${num(it, lang)}°", "room ${num(it, lang)}°") }, s?.humidity?.let { tr("độ ẩm $it%", "humidity $it%") })
            if (room.isNotEmpty()) { Spacer(Modifier.height(4.dp)); Text(room.joinToString(", ").replaceFirstChar { it.uppercase() }, style = HearthType.Small) }
        }
        IconButtonH("plus", { send(DeviceCommand.Temperature((target + 1).coerceAtMost(30.0))) }, size = 60.dp, contentDescription = tr("Tăng 1 độ", "1 degree warmer"))
    }
    Spacer(Modifier.height(4.dp))
    if (s != null) {
        AcChips("Mode", s.modes, s.mode.takeIf { s.on }) { send(DeviceCommand.Mode(it)) }
        AcChips("Preset", s.presets, s.preset.takeIf { s.on }) { send(DeviceCommand.Preset(it)) }
        if (s.fanModes.isNotEmpty()) {
            Group("Fan speed")
            if (s.fanModes.size <= 5) Segmented(s.fanModes.map { it to DeviceWords.ac(it) }, if (s.on) s.fanMode.orEmpty() else "", { send(DeviceCommand.FanMode(it)) }, Modifier.fillMaxWidth(), fill = true)
            else AcChips(null, s.fanModes, s.fanMode) { send(DeviceCommand.FanMode(it)) }
        }
    }
    if (d.timers.isNotEmpty()) {
        Group(tr("Hẹn giờ", "Timer"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            d.timers.forEach { b -> Chip(b.label.removePrefix("Hẹn ").replaceFirstChar { it.uppercase() }, false, { send(DeviceCommand.Press(b.label)) }, icon = if (b.label.startsWith("Hủy")) "x" else "timer") }
        }
        Spacer(Modifier.height(8.dp))
        // The remote's timers go one way: nothing says how long is left, so only what was sent is shown.
        val last = s?.lastPress
        Text(
            if (last == null) tr("Gửi qua remote hồng ngoại, máy không báo lại còn bao lâu.", "Sent by infrared. The AC doesn't report the time left.")
            else Instant.ofEpochMilli(last.atMs).atZone(ZoneId.systemDefault()).let { tr("Đã gửi “${last.label}” lúc %02d:%02d.", "Sent “${last.label}” at %02d:%02d.").format(it.hour, it.minute) },
            style = HearthType.Tiny,
        )
    }
}

/** The modes or presets of an AC, each with its icon. */
@Composable
private fun AcChips(title: String?, names: List<String>, now: String?, onPick: (String) -> Unit) {
    if (names.isEmpty()) return
    if (title != null) Group(title)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEach { m -> Chip(DeviceWords.ac(m), now == m, { onPick(m) }, icon = DeviceWords.acIcon(m)) }
    }
}

private fun buttonIcon(label: String): String = label.lowercase().let { if ("hẹn" in it || "timer" in it) "timer" else if (it == "bật" || it == "tắt" || it == "on" || it == "off") "power" else "radio" }

@Composable
private fun IrButtons(d: Device, s: DeviceState?, send: (DeviceCommand) -> Unit) {
    if (d.buttons.isEmpty()) { Text(tr("Chưa có nút nào. Tạo cảnh hồng ngoại trong Home Assistant rồi gán vào thiết bị này.", "No buttons yet. Create infrared scenes in Home Assistant and attach them here."), style = HearthType.Small); return }
    Text(tr("Mỗi nút phát một lệnh hồng ngoại. Thiết bị không báo lại trạng thái. ", "Each button sends an infrared command. The device doesn't report back. ") + (s?.mode?.let { tr("Lệnh gần nhất: $it.", "Last sent: $it.") } ?: tr("Chưa gửi lệnh nào.", "Nothing sent yet.")), style = HearthType.Small)
    Spacer(Modifier.height(16.dp))
    d.buttons.chunked(2).forEach { row ->
        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { b -> RowTile(buttonIcon(b.label), b.label, Modifier.weight(1f).height(64.dp), selected = s?.mode == b.label, tint = if (s?.mode == b.label) HearthColors.Sky else null) { send(DeviceCommand.Press(b.label)) } }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun CameraView(d: Device, s: DeviceState?) {
    val img = rememberSnapshot(d.id, 3_000)
    Box(Modifier.fillMaxWidth().height(260.dp).clip(HearthShapeTile).background(HearthColors.Card2), contentAlignment = Alignment.Center) {
        if (img != null) Image(img, d.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HIcon("cctv", tint = HearthColors.Faint, size = 36.dp)
            Spacer(Modifier.height(10.dp))
            Text(cameraHint(s?.available != false), style = HearthType.Small, textAlign = TextAlign.Center)
        }
        if (s?.personDetected == true) StatusPill(tr("Có người", "Person"), Tone.WARN, Modifier.align(Alignment.TopStart).padding(12.dp), icon = "scan-face")
    }
}
