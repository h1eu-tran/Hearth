package dev.hearth.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.hearth.model.Device
import dev.hearth.model.DeviceCommand
import dev.hearth.model.DeviceState
import dev.hearth.model.DeviceType
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.Chip
import dev.hearth.ui.components.HButton
import dev.hearth.ui.components.HSlider
import dev.hearth.ui.components.HearthPager
import dev.hearth.ui.components.IconBadge
import dev.hearth.ui.components.IconButtonH
import dev.hearth.ui.components.PageHeader
import dev.hearth.ui.components.Sheet
import dev.hearth.ui.components.Stat
import dev.hearth.ui.components.StatusPill
import dev.hearth.ui.components.Tile
import dev.hearth.ui.components.Toggle
import dev.hearth.ui.components.Tone
import dev.hearth.ui.components.Unreachable
import dev.hearth.ui.components.pressable
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthType
import kotlinx.coroutines.delay

@Composable
fun RoomsScreen() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val link by g.home.link.state()
    val rooms = cfg.rooms
    if (rooms.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Unreachable(tr("Chưa có phòng nào", "No rooms yet"), tr("Thêm phòng và thiết bị ở Tablet → Phòng & thiết bị.", "Add rooms and devices in Tablet → Rooms & devices."), tr("Tạo phòng", "Create a room"), { shell.openRoomEditor() }, icon = "sofa")
        }
        return
    }
    val start = rooms.indexOfFirst { it.id == shell.roomPage }.coerceAtLeast(0)
    val state = rememberPagerState(start) { rooms.size }
    LaunchedEffect(state.currentPage) { shell.roomPage = rooms.getOrNull(state.currentPage)?.id }
    HearthPager(
        rooms.map { it.name }, state = state,
        header = { ind ->
            PageHeader(tr("Phòng · Home Assistant ${link.label(lang).lowercase()}", "Rooms · Home Assistant ${link.label(lang).lowercase()}"), rooms.getOrNull(state.currentPage)?.name.orEmpty(), Modifier.padding(bottom = 18.dp)) {
                if (rooms.size > 1) ind()
                RoomAllOff(rooms.getOrNull(state.currentPage)?.id)
                HButton(tr("Sửa phòng", "Edit rooms"), { shell.roomPage = rooms.getOrNull(state.currentPage)?.id; shell.openRoomEditor() }, icon = "pencil", compact = true, style = ButtonStyle.GHOST)
            }
        },
    ) { p -> RoomPage(rooms[p].id) }
}

@Composable
private fun RoomAllOff(roomId: String?) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    val onDevices = cfg.devicesIn(roomId ?: return).filter { isToggleable(it.type) && devices[it.id]?.on == true }
    if (onDevices.isNotEmpty()) HButton(tr("Tắt hết", "All off"), {
        ui.run(lang.t("Đã tắt ${onDevices.size} thiết bị", "Turned off ${onDevices.size}")) {
            onDevices.map { g.home.send(it.id, DeviceCommand.Power(false)) }.firstOrNull { it.isFailure } ?: Result.success(Unit)
        }
    }, icon = "power", compact = true, style = ButtonStyle.GHOST)
}

@Composable
private fun RoomPage(roomId: String) {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    val shell = LocalShell.current
    val list = cfg.devicesIn(roomId)
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Unreachable(tr("Phòng này chưa có thiết bị", "No devices in this room yet"), tr("Thêm đèn, quạt, điều hòa… từ Home Assistant.", "Add lights, fans, ACs and more from Home Assistant."), tr("Thêm thiết bị", "Add devices"), { shell.roomPage = roomId; shell.openRoomEditor() }, icon = "layout-grid")
        }
        return
    }
    LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        items(list, key = { it.id }) { d -> DeviceTile(d, Modifier.height(168.dp)) }
    }
}

@Composable
fun DeviceTile(d: Device, modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val devices by g.home.devices.state()
    val s = devices[d.id]
    val toggle = isToggleable(d.type)
    Tile(
        d.type.icon(), d.name, deviceSub(d.type, s, lang), modifier,
        on = s?.on == true || (d.type == DeviceType.CAMERA && s?.available == true),
        glow = glowFor(s), unavailable = s?.available == false,
        onClick = {
            if (toggle && s?.available != false) ui.run { g.home.send(d.id, DeviceCommand.Toggle) } else shell.deviceSheet = d.id
        },
        onLongClick = { shell.deviceSheet = d.id },
        trailing = if (toggle) ({ IconButtonH("sliders-horizontal", { shell.deviceSheet = d.id }, size = 36.dp, tint = HearthColors.Muted) }) else null,
    )
}

private val swatches = listOf(0xFFB36B, 0xFFE4B5, 0xFFFFFF, 0x93B8FF, 0x8EE6B5, 0xC79BFF, 0xFF8F8F, 0xF2C98A)

/** Full controls for one device, chosen by its type. */
@Composable
fun BoxScope.DeviceSheet(deviceId: String?, onClose: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    val d = deviceId?.let { cfg.device(it) }
    val s = d?.let { devices[it.id] }
    Sheet(d != null, onClose, maxWidth = 760.dp) {
        if (d == null) return@Sheet
        fun send(c: DeviceCommand) = ui.run { g.home.send(d.id, c) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(d.type.icon(), if (s?.on == true) glowFor(s) else HearthColors.Sky, 48.dp, filled = s?.on == true)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(d.name, style = HearthType.Title)
                Text(listOfNotNull(cfg.room(d.roomId)?.name, deviceSub(d.type, s, lang)).joinToString(" · "), style = HearthType.Small)
            }
            if (isToggleable(d.type)) Toggle(s?.on == true, { send(DeviceCommand.Power(it)) }, enabled = s?.available != false)
            Spacer(Modifier.width(10.dp))
            IconButtonH("x", onClose, size = 42.dp)
        }
        Spacer(Modifier.height(18.dp))
        if (s?.available == false) {
            StatusPill(tr("Thiết bị không phản hồi. Kiểm tra nguồn điện và app Smart Life/Mi Home.", "The device isn't responding. Check its power and the Smart Life or Mi Home app."), Tone.BAD, icon = "wifi-off")
            Spacer(Modifier.height(12.dp))
        }
        when (d.type) {
            DeviceType.LIGHT, DeviceType.STRIP -> LightControls(s, ::send)
            DeviceType.FAN, DeviceType.PURIFIER -> FanControls(d, s, ::send)
            DeviceType.CLIMATE -> ClimateControls(s, ::send)
            DeviceType.SCENE_BUTTON -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (d.buttons.isEmpty()) Text(tr("Chưa có nút nào. Thêm cảnh IR trong Home Assistant rồi gán vào thiết bị này.", "No buttons yet. Add IR scenes in Home Assistant and attach them here."), style = HearthType.Small)
                d.buttons.forEach { b -> HButton(b.label, { send(DeviceCommand.Press(b.label)) }, Modifier.weight(1f), icon = "radio") }
            }
            DeviceType.PLUG -> Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Stat(s?.powerW?.let { "${it.toInt()} W" } ?: "—", tr("Công suất", "Power"))
                Stat(if (s?.on == true) tr("Bật", "On") else tr("Tắt", "Off"), tr("Trạng thái", "State"))
            }
            DeviceType.CAMERA -> CameraView(d, s)
            DeviceType.SENSOR -> Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Stat(s?.currentTempC?.let { "%.1f°".format(it) } ?: "—", tr("Nhiệt độ", "Temperature"))
                Stat(s?.humidity?.let { "$it%" } ?: "—", tr("Độ ẩm", "Humidity"))
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun LightControls(s: DeviceState?, send: (DeviceCommand) -> Unit) {
    var b by remember(s?.brightness) { mutableStateOf((s?.brightness ?: 0).toFloat()) }
    HSlider(b, { b = it }, icon = "sun-medium", label = tr("Độ sáng", "Brightness"), color = HearthColors.Amber, range = 1f..100f, onDone = { send(DeviceCommand.Brightness(it.toInt())) })
    Spacer(Modifier.height(12.dp))
    var k by remember(s?.colorTempK) { mutableStateOf((s?.colorTempK ?: 4000).toFloat()) }
    HSlider(k, { k = it }, icon = "thermometer", label = tr("Nhiệt độ màu", "Colour temperature"), color = Color(0xFFF4E3C3), range = 2700f..6500f, format = { "${it.toInt()}K" }, onDone = { send(DeviceCommand.ColorTemp(it.toInt())) })
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        swatches.forEach { rgb ->
            val sel = s?.colorRgb == rgb
            Box(
                Modifier.size(44.dp).pressable({ send(DeviceCommand.Color(rgb)) }, shape = CircleShape).clip(CircleShape)
                    .background(Color(0xFF000000.toInt() or rgb)).border(if (sel) 3.dp else 1.dp, if (sel) HearthColors.Text else HearthColors.Border2, CircleShape),
            )
        }
    }
    if (s != null && s.effects.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            s.effects.take(6).forEach { e -> Chip(e, s.effect == e, { send(DeviceCommand.Effect(e)) }, icon = "sparkles") }
        }
    }
}

@Composable
private fun FanControls(d: Device, s: DeviceState?, send: (DeviceCommand) -> Unit) {
    var sp by remember(s?.speed) { mutableStateOf((s?.speed ?: 0).toFloat()) }
    HSlider(sp, { sp = it }, icon = "fan", label = tr("Tốc độ", "Speed"), color = HearthColors.Sky, onDone = { send(DeviceCommand.Speed(it.toInt())) })
    if (s != null && s.modes.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { s.modes.take(6).forEach { m -> Chip(m, s.mode == m, { send(DeviceCommand.Mode(m)) }) } }
    }
    if (d.type == DeviceType.PURIFIER || s?.pm25 != null || s?.humidity != null) {
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            s?.pm25?.let { Stat("$it", "PM2.5 µg/m³", color = if (it > 35) HearthColors.Amber else HearthColors.Mint) }
            s?.humidity?.let { Stat("$it%", tr("Độ ẩm", "Humidity")) }
            s?.currentTempC?.let { Stat("%.0f°".format(it), tr("Nhiệt độ", "Temperature")) }
        }
    }
}

@Composable
private fun ClimateControls(s: DeviceState?, send: (DeviceCommand) -> Unit) {
    val target = s?.targetTempC ?: 26.0
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        IconButtonH("minus", { send(DeviceCommand.Temperature(target - 1)) }, size = 56.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("%.0f°".format(target), style = HearthType.Display)
            Text(tr("Mục tiêu", "Target"), style = HearthType.Tiny)
        }
        IconButtonH("plus", { send(DeviceCommand.Temperature(target + 1)) }, size = 56.dp)
        Spacer(Modifier.width(18.dp))
        s?.currentTempC?.let { Stat("%.0f°".format(it), tr("Trong phòng", "Room")) }
        s?.humidity?.let { Stat("$it%", tr("Độ ẩm", "Humidity")) }
    }
    if (s != null && s.modes.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { s.modes.take(6).forEach { m -> Chip(m, s.mode == m, { send(DeviceCommand.Mode(m)) }) } }
    }
}

@Composable
private fun CameraView(d: Device, s: DeviceState?) {
    val g = LocalGraph.current
    val snap by g.snapshot.state()
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(d.id, snap) {
        val f = snap ?: return@LaunchedEffect
        while (true) { f(d.id)?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }?.let { img = it }; delay(3_000) }
    }
    Box(Modifier.fillMaxWidth().height(340.dp).clip(RoundedCornerShape(16.dp)).background(HearthColors.Card2), contentAlignment = Alignment.Center) {
        val bm = img
        if (bm != null) Image(bm, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            HIcon("cctv", tint = HearthColors.Faint, size = 40.dp)
            Text(if (g.demo) tr("Ảnh camera hiện ở chế độ thật", "The live image shows in real mode") else tr("Đang tải ảnh…", "Loading…"), style = HearthType.Small)
        }
        if (s?.personDetected == true) Box(Modifier.align(Alignment.TopStart).padding(14.dp)) { StatusPill(tr("Phát hiện người", "Person detected"), Tone.WARN, icon = "scan-face") }
    }
}
