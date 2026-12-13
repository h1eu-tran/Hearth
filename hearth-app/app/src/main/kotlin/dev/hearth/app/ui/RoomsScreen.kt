package dev.hearth.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hearth.domain.HomeRepository
import dev.hearth.model.Device
import dev.hearth.model.DeviceCommand
import dev.hearth.model.DeviceSource
import dev.hearth.model.DeviceState
import dev.hearth.model.DeviceType
import dev.hearth.model.HearthConfig
import dev.hearth.model.Link
import dev.hearth.model.Room
import dev.hearth.model.Scene
import dev.hearth.model.Step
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
        end = { if (pages.size <= 6) HButton(tr("Sửa phòng", "Edit rooms"), { shell.openRoomEditor() }, icon = "pencil", compact = true, style = ButtonStyle.GHOST) },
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
    val scenes = cfg.scenes.filter { s -> s.steps.any { it is Step.DeviceSet && it.deviceId in ids } }
    val cols = if (list.size <= 4) 2 else 3
    val rows = (list.size + cols - 1) / cols
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        Column(Modifier.weight(1.5f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
            HearthCard(Modifier.weight(1f).fillMaxWidth()) {
                RoomHeader(room)
                Spacer(Modifier.height(16.dp))
                FitGrid(list, Modifier.weight(1f).fillMaxWidth(), if (cols == 2) 230.dp else 150.dp, 110.dp, maxCols = cols, stretchLast = true, all = true) { d, tm ->
                    DeviceTile(d, tm, big = cols == 2 && d.type != DeviceType.SCENE_BUTTON, selected = d.id == device.id) { selected = d.id }
                }
            }
            if (rows <= 2 && scenes.isNotEmpty()) HearthCard(Modifier.fillMaxWidth(), padding = PaddingValues(HearthDims.PadSmall)) {
                CardHeader("wand-sparkles", tr("Cảnh dùng phòng này", "Scenes using this room"))
                Spacer(Modifier.height(10.dp))
                FitGrid(scenes, Modifier.fillMaxWidth().height(58.dp), 160.dp, 58.dp, maxCols = 3) { s, tm -> SceneTile(s, tm) }
            }
        }
        HearthCard(Modifier.weight(1f).fillMaxHeight()) { DevicePanel(device, onClose = null) }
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
    val on = usable.filter { devices[it.id]?.on == true }
    fun switch(list: List<Device>, to: Boolean, text: String) {
        val change = list.filter { (devices[it.id]?.on == true) != to }
        ui.run(text, undo = { setAll(g.home, change, !to) }) { setAll(g.home, change, to) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(room.name, style = HearthType.Big, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (link != Link.CONNECTED) "Home Assistant: ${link.label(lang).lowercase()}" else if (on.isEmpty()) tr("Đang tắt hết", "Everything is off") else tr("${on.size} đang bật", "${on.size} on"),
                style = HearthType.Small,
            )
        }
        if (lights.size > 1) {
            val lit = lights.any { devices[it.id]?.on == true }
            HButton(if (lit) tr("Tắt đèn", "Lights off") else tr("Bật đèn", "Lights on"), { switch(lights, !lit, if (lit) lang.t("Đã tắt đèn ${room.name}", "${room.name} lights off") else lang.t("Đã bật đèn ${room.name}", "${room.name} lights on")) }, icon = "lightbulb", compact = true)
        }
        if (on.isNotEmpty()) HButton(tr("Tắt hết", "All off"), { switch(on, false, lang.t("Đã tắt ${on.size} thiết bị", "${on.size} devices off")) }, icon = "power", compact = true)
    }
}

/** Switches several devices and reports the first failure, if any. */
private suspend fun setAll(home: HomeRepository, list: List<Device>, on: Boolean): Result<Unit> =
    list.map { home.send(it.id, DeviceCommand.Power(on)) }.firstOrNull { it.isFailure } ?: Result.success(Unit)

@Composable
private fun DeviceTile(d: Device, modifier: Modifier, big: Boolean, selected: Boolean, onSelect: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val devices by g.home.devices.state()
    val s = devices[d.id]
    val gone = s?.available == false
    val on = s?.on == true && isToggleable(d.type)
    Tile(
        d.type.icon(), d.name, deviceSub(d.type, s, lang), modifier, on = on, tint = if (on) deviceTint(d.type, s) else null,
        unavailable = gone, selected = selected, onClick = onSelect, onLongClick = { shell.deviceSheet = d.id }, labelLines = if (big) 1 else 2, big = big,
        level = when (d.type) { DeviceType.LIGHT, DeviceType.STRIP -> if (on) (s?.brightness ?: 100) / 100f else 0f; DeviceType.FAN, DeviceType.PURIFIER -> if (on) (s?.speed ?: 0) / 100f else 0f; else -> null },
        trailing = if (isToggleable(d.type)) ({ Toggle(s?.on == true, { ui.run { g.home.send(d.id, DeviceCommand.Power(it)) } }, enabled = !gone, label = d.name) }) else null,
    )
}

/** Full controls for one device over any page, opened with a press and hold. */
@Composable
fun BoxScope.DeviceSheet(deviceId: String?, onClose: () -> Unit) {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    var last by remember { mutableStateOf<String?>(null) }
    if (deviceId != null) last = deviceId
    val d = last?.let { cfg.device(it) }
    Sheet(deviceId != null && d != null, onClose, maxWidth = 620.dp) {
        if (d != null) Column(Modifier.height(if (d.type == DeviceType.CAMERA) 480.dp else 540.dp)) { DevicePanel(d, onClose) }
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
        IconBadge(d.type.icon(), if (on) tint else null, 48.dp, active = on && isToggleable(d.type))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(d.name, style = HearthType.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (onClose != null) listOfNotNull(cfg.room(d.roomId)?.name, deviceSub(d.type, s, lang)).joinToString(", ") else deviceSub(d.type, s, lang), style = HearthType.Small, maxLines = 1)
        }
        if (isToggleable(d.type)) Toggle(s?.on == true, { send(DeviceCommand.Power(it)) }, enabled = !gone, label = d.name)
        if (onClose != null) { Spacer(Modifier.width(8.dp)); IconButtonH("x", onClose, bare = true, tint = HearthColors.Muted, contentDescription = tr("Đóng", "Close")) }
    }
    Spacer(Modifier.height(20.dp))
    if (gone && d.type != DeviceType.CAMERA) {
        Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Unreachable(tr("Không liên lạc được", "Can't reach it"), tr("Kiểm tra nguồn điện, rồi mở app Smart Life hoặc Mi Home xem thiết bị còn online không.", "Check its power, then see whether it's online in the Smart Life or Mi Home app."), tr("Thử lại", "Retry"), { ui.run { g.home.refresh(); Result.success(Unit) } })
        }
        return
    }
    // A wall switch that HA lists as a light only turns on and off.
    val plain = d.type == DeviceType.PLUG || (d.source as? DeviceSource.Ha)?.entityId?.startsWith("switch.") == true
    when {
        plain -> PowerPad(d, s, on, tint ?: HearthColors.Mint, ::send)
        d.type == DeviceType.LIGHT || d.type == DeviceType.STRIP -> LightControls(d, s, ::send)
        d.type == DeviceType.FAN || d.type == DeviceType.PURIFIER -> FanControls(s, ::send)
        d.type == DeviceType.CLIMATE -> ClimateControls(s, ::send)
        d.type == DeviceType.SCENE_BUTTON -> IrButtons(d, s, ::send)
        d.type == DeviceType.CAMERA -> CameraView(d, s)
        else -> Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
            s?.currentTempC?.let { Stat("%.1f°".format(it), tr("Nhiệt độ", "Temperature"), style = HearthType.Hero) }
            s?.humidity?.let { Stat("$it", tr("Độ ẩm", "Humidity"), unit = "%", style = HearthType.Hero) }
            if (s?.currentTempC == null && s?.humidity == null) Text(tr("Cảm biến chưa gửi số liệu nào.", "The sensor hasn't sent anything yet."), style = HearthType.Small)
        }
    }
    Spacer(Modifier.weight(1f))
    Divider()
    Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr("Hiện ở trang chủ", "Show on Home"), style = HearthType.Label)
            if (s != null && s.lastChangedMs > 0) Text(tr("Thay đổi ${ago(s.lastChangedMs, lang)}", "Changed ${ago(s.lastChangedMs, lang)}"), style = HearthType.Tiny)
        }
        Toggle(d.favourite, { f -> g.scope.launchUpdate(g) { c -> c.copy(devices = c.devices.map { if (it.id == d.id) it.copy(favourite = f) else it }) } }, label = tr("Hiện ở trang chủ", "Show on Home"))
    }
}

/** A big target for things that only turn on and off. */
@Composable
private fun PowerPad(d: Device, s: DeviceState?, on: Boolean, tint: Color, send: (DeviceCommand) -> Unit) {
    Column(
        Modifier.fillMaxWidth().height(220.dp).pressable({ send(DeviceCommand.Power(!on)) }, shape = HearthShapeTile).clip(HearthShapeTile)
            .background(HearthColors.Card2).border(1.dp, if (on) tint.copy(alpha = 0.35f) else HearthColors.Border2, HearthShapeTile),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        IconBadge("power", if (on) tint else null, 76.dp, active = on)
        Spacer(Modifier.height(16.dp))
        Text(if (on) tr("Đang bật", "On") else tr("Đang tắt", "Off"), style = HearthType.Title)
        Text(if (on) tr("Chạm để tắt", "Tap to turn off") else tr("Chạm để bật", "Tap to turn on"), style = HearthType.Small)
    }
    if (d.type == DeviceType.PLUG && s?.powerW != null) {
        Spacer(Modifier.height(20.dp))
        Stat("${s.powerW!!.toInt()}", tr("Điện đang dùng", "Power draw"), unit = "W")
    }
}

/** A small heading over a group of controls. */
@Composable
private fun Group(text: String) = Text(text, style = HearthType.Small, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))

@Composable
private fun LightControls(d: Device, s: DeviceState?, send: (DeviceCommand) -> Unit) {
    LevelPad(s?.brightness ?: 100, s?.on == true, tr("Độ sáng, kéo ngang để chỉnh", "Brightness, drag to change"), tr("Đang tắt", "Off"), deviceTint(d.type, s) ?: HearthColors.Amber, { send(DeviceCommand.Brightness(it)) })
    Spacer(Modifier.height(14.dp))
    var k by remember(d.id, s?.colorTempK) { mutableStateOf((s?.colorTempK ?: 4000).toFloat()) }
    HSlider(k, { k = it }, label = tr("Ánh sáng trắng", "White light"), icon = "thermometer", range = 2700f..6500f, track = listOf(Color(0xFFFFB56B), Color(0xFFFFF1DC), Color(0xFFC9DDFF)),
        format = { "${it.toInt()} K" }, onDone = { send(DeviceCommand.ColorTemp(it.toInt())) })
    Group(tr("Màu", "Colour"))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        swatches.forEach { (rgb, vi, en) -> Swatch(Color(0xFF000000.toInt() or rgb), s?.colorRgb == rgb, { send(DeviceCommand.Color(rgb)) }, tr(vi, en)) }
    }
    if (d.type == DeviceType.STRIP && s != null && s.effects.isNotEmpty()) {
        Group(tr("Hiệu ứng", "Effect"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            s.effects.take(9).forEach { e -> Chip(e, s.effect == e, { send(DeviceCommand.Effect(e)) }) }
        }
    } else {
        Group(tr("Chọn nhanh", "Quick picks"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(tr("Ấm", "Warm"), tr("Tự nhiên", "Neutral"), tr("Tập trung", "Focus")).forEachIndexed { i, n ->
                Chip(n, s?.on == true && s.colorRgb == null && s.colorTempK == whites[i], { send(DeviceCommand.ColorTemp(whites[i])) })
            }
        }
    }
}

@Composable
private fun FanControls(s: DeviceState?, send: (DeviceCommand) -> Unit) {
    if (s?.pm25 != null || s?.humidity != null || s?.currentTempC != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            s.pm25?.let { Stat("$it", tr("Bụi mịn PM2.5", "PM2.5 dust"), unit = "µg/m³", color = if (it > 35) HearthColors.Amber else HearthColors.Text, style = HearthType.Hero) }
            s.humidity?.let { Stat("$it", tr("Độ ẩm", "Humidity"), unit = "%", style = HearthType.Hero) }
            s.currentTempC?.let { Stat("%.0f°".format(it), tr("Nhiệt độ", "Temperature"), style = HearthType.Hero) }
        }
        Spacer(Modifier.height(18.dp))
    }
    LevelPad(s?.speed ?: 50, s?.on == true, tr("Tốc độ gió, kéo ngang để chỉnh", "Fan speed, drag to change"), tr("Đang tắt", "Off"), HearthColors.Sky, { send(DeviceCommand.Speed(it)) })
    Spacer(Modifier.height(12.dp))
    Segmented(listOf(25 to tr("Nhẹ", "Low"), 50 to tr("Vừa", "Medium"), 75 to tr("Mạnh", "High"), 100 to tr("Tối đa", "Max")), if (s?.on == true) s.speed ?: 0 else 0, { send(DeviceCommand.Speed(it)) }, Modifier.fillMaxWidth(), fill = true)
    ModeChips(s, send)
}

@Composable
private fun ModeChips(s: DeviceState?, send: (DeviceCommand) -> Unit) {
    if (s == null || s.modes.isEmpty()) return
    Group(tr("Chế độ", "Mode"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        s.modes.take(9).forEach { m -> Chip(m, s.on && s.mode == m, { send(DeviceCommand.Mode(m)) }) }
    }
}

@Composable
private fun ClimateControls(s: DeviceState?, send: (DeviceCommand) -> Unit) {
    val target = s?.targetTempC ?: 26.0
    Row(Modifier.fillMaxWidth().clip(HearthShapeTile).background(HearthColors.Card2).border(1.dp, HearthColors.Border, HearthShapeTile).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButtonH("minus", { send(DeviceCommand.Temperature((target - 1).coerceAtLeast(16.0))) }, size = 60.dp, contentDescription = tr("Giảm 1 độ", "1 degree cooler"))
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("%.0f°".format(target), style = HearthType.Hero.copy(fontSize = HearthType.Hero.fontSize * 1.3f, lineHeight = HearthType.Hero.lineHeight * 1.3f))
            Text(if (s?.on == true) tr("Đang làm mát tới", "Cooling to") else tr("Sẽ đặt khi bật", "Set when it turns on"), style = HearthType.Small)
        }
        IconButtonH("plus", { send(DeviceCommand.Temperature((target + 1).coerceAtMost(30.0))) }, size = 60.dp, contentDescription = tr("Tăng 1 độ", "1 degree warmer"))
    }
    Spacer(Modifier.height(18.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        s?.currentTempC?.let { Stat("%.1f°".format(it), tr("Trong phòng", "In the room")) }
        s?.humidity?.let { Stat("$it", tr("Độ ẩm", "Humidity"), unit = "%") }
    }
    ModeChips(s, send)
}

@Composable
private fun IrButtons(d: Device, s: DeviceState?, send: (DeviceCommand) -> Unit) {
    if (d.buttons.isEmpty()) { Text(tr("Chưa có nút nào. Tạo cảnh hồng ngoại trong Home Assistant rồi gán vào thiết bị này.", "No buttons yet. Create infrared scenes in Home Assistant and attach them here."), style = HearthType.Small); return }
    Text(tr("Mỗi nút phát một lệnh hồng ngoại. Máy lạnh không báo lại trạng thái, nên đây là lệnh gần nhất đã gửi.", "Each button sends an infrared command. The AC doesn't report back, so this shows the last command sent."), style = HearthType.Small)
    Spacer(Modifier.height(16.dp))
    d.buttons.chunked(2).forEach { row ->
        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { b -> RowTile("radio", b.label, Modifier.weight(1f).height(64.dp), selected = s?.mode == b.label, tint = if (s?.mode == b.label) HearthColors.Sky else null) { send(DeviceCommand.Press(b.label)) } }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun CameraView(d: Device, s: DeviceState?) {
    val img = rememberSnapshot(d.id, 3_000)
    Box(Modifier.fillMaxWidth().height(260.dp).clip(HearthShapeTile).background(HearthColors.Card2).border(1.dp, HearthColors.Border, HearthShapeTile), contentAlignment = Alignment.Center) {
        if (img != null) Image(img, d.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HIcon("cctv", tint = HearthColors.Faint, size = 36.dp)
            Spacer(Modifier.height(10.dp))
            Text(cameraHint(s?.available != false), style = HearthType.Small, textAlign = TextAlign.Center)
        }
        if (s?.personDetected == true) StatusPill(tr("Có người", "Person"), Tone.WARN, Modifier.align(Alignment.TopStart).padding(12.dp), icon = "scan-face")
    }
}
