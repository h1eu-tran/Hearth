package dev.hearth.app.ui

import dev.hearth.ui.theme.HearthShapeTile
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import dev.hearth.domain.RoomOps
import dev.hearth.ui.components.pressable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hearth.integrations.ha.HaEntity
import dev.hearth.integrations.ha.HaImport
import dev.hearth.model.DeviceType
import dev.hearth.model.Room
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.CardHeader
import dev.hearth.ui.components.Chip
import dev.hearth.ui.components.HButton
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.components.HearthCard
import dev.hearth.ui.components.IconButtonH
import dev.hearth.ui.components.Tone
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthType
import kotlinx.coroutines.launch

/** Vietnamese and English names for a tile type. */
@Composable
fun DeviceType.label(): String = when (this) {
    DeviceType.LIGHT -> tr("Đèn", "Light")
    DeviceType.STRIP -> tr("Dây LED", "LED strip")
    DeviceType.PLUG -> tr("Công tắc / ổ cắm", "Switch / plug")
    DeviceType.FAN -> tr("Quạt", "Fan")
    DeviceType.PURIFIER -> tr("Máy lọc khí", "Purifier")
    DeviceType.CLIMATE -> tr("Điều hòa", "Air conditioner")
    DeviceType.CAMERA -> tr("Camera", "Camera")
    DeviceType.SENSOR -> tr("Cảm biến", "Sensor")
    DeviceType.SCENE_BUTTON -> tr("Nút / cảnh", "Button / scene")
}

/** What the room editor is doing: nothing, making a new room, or changing one. */
private sealed interface RoomEdit {
    data object New : RoomEdit
    data class Change(val id: String) : RoomEdit
}

/** Rooms and the Home Assistant devices in them. Real mode starts empty, so this is where a room gets its tiles. */
@Composable
internal fun DevicesPage() {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    val cfg by g.config.config.state()
    var roomId by remember { mutableStateOf(shell.roomPage) }
    val room = cfg.rooms.firstOrNull { it.id == roomId } ?: cfg.rooms.firstOrNull()
    var edit by remember { mutableStateOf<RoomEdit?>(null) }
    var editName by remember { mutableStateOf("") }
    var editIcon by remember { mutableStateOf("sofa") }
    var moving by remember { mutableStateOf<String?>(null) }
    var candidates by remember { mutableStateOf<List<HaEntity>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun load() {
        loading = true; error = null
        scope.launch {
            runCatching { g.haCandidates() }
                .onSuccess { candidates = it }
                .onFailure { error = it.message ?: lang.t("Không đọc được Home Assistant", "Couldn't read Home Assistant") }
            loading = false
        }
    }
    fun startNew() { edit = RoomEdit.New; editName = ""; editIcon = "sofa" }
    fun startChange(r: Room) { edit = RoomEdit.Change(r.id); editName = r.name; editIcon = r.icon }
    fun saveEdit() {
        when (val e = edit) {
            RoomEdit.New -> {
                val n = editName; val i = editIcon
                val id = RoomOps.add(cfg, n, i).second
                if (id != null) { g.scope.launchUpdate(g) { RoomOps.add(it, n, i).first }; roomId = id; edit = null }
            }
            is RoomEdit.Change -> { val n = editName; val i = editIcon; g.scope.launchUpdate(g) { RoomOps.edit(it, e.id, n, i) }; edit = null }
            null -> Unit
        }
    }
    fun askDelete(r: Room) {
        val heir = RoomOps.heirOf(cfg, r.id)
        val count = cfg.devicesIn(r.id).size
        val body = when {
            count == 0 -> lang.t("Phòng này chưa có thiết bị nào.", "This room has no devices.")
            heir != null -> lang.t("$count thiết bị sẽ chuyển sang “${heir.name}”.", "$count devices move to “${heir.name}”.")
            else -> lang.t("Đây là phòng cuối cùng, nên $count ô thiết bị cũng bị gỡ khỏi tablet. Thiết bị thật trong Home Assistant không bị ảnh hưởng.", "It's the last room, so its $count tiles are removed from the tablet too. The devices stay in Home Assistant.")
        }
        shell.ask(lang.t("Xóa phòng “${r.name}”?", "Delete “${r.name}”?"), body, lang.t("Xóa", "Delete"), hold = false) {
            g.scope.launchUpdate(g) { RoomOps.delete(it, r.id) }
            if (roomId == r.id) roomId = heir?.id
            if ((edit as? RoomEdit.Change)?.id == r.id) edit = null
        }
    }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        // Rooms: list, order, rename, icon, delete.
        HearthCard(Modifier.weight(0.9f)) {
            CardHeader("house", tr("Phòng (${cfg.rooms.size})", "Rooms (${cfg.rooms.size})")) {
                HButton(tr("Phòng mới", "New room"), { startNew() }, icon = "plus", compact = true)
            }
            Spacer(Modifier.height(10.dp))
            if (edit != null) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HearthColors.Card2).padding(12.dp)) {
                    Text(if (edit == RoomEdit.New) tr("Phòng mới", "New room") else tr("Sửa phòng", "Edit room"), style = HearthType.Label)
                    Spacer(Modifier.height(8.dp))
                    Field(tr("Tên phòng", "Room name"), editName, { editName = it }, Modifier.fillMaxWidth(), hint = lang.t("Phòng khách", "Living room"))
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(RoomOps.icons) { ic -> IconButtonH(ic, { editIcon = ic }, bare = true, tint = if (ic == editIcon) HearthColors.Mint else HearthColors.Muted, contentDescription = ic) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HButton(tr("Lưu", "Save"), { saveEdit() }, icon = "check", enabled = editName.isNotBlank(), compact = true, style = ButtonStyle.PRIMARY)
                        HButton(tr("Hủy", "Cancel"), { edit = null }, compact = true, style = ButtonStyle.GHOST)
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            if (cfg.rooms.isEmpty()) {
                Text(tr("Chưa có phòng nào. Bấm “Phòng mới” để tạo, rồi thêm thiết bị từ Home Assistant.", "No rooms yet. Tap New room, then add devices from Home Assistant."), style = HearthType.Small)
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(cfg.rooms, key = { _, r -> r.id }) { i, r ->
                    val sel = r.id == room?.id
                    Column(
                        Modifier.fillMaxWidth().pressable({ roomId = r.id; moving = null }, shape = HearthShapeTile).clip(HearthShapeTile).background(if (sel) HearthColors.Card3 else HearthColors.Card2)
                            .border(1.dp, if (sel) HearthColors.Border2 else HearthColors.Border, HearthShapeTile).padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                            HIcon(r.icon, tint = if (sel) HearthColors.Text else HearthColors.Muted)
                            Spacer(Modifier.width(12.dp))
                            Text(r.name, Modifier.weight(1f), style = HearthType.Label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(tr("${cfg.devicesIn(r.id).size} thiết bị", "${cfg.devicesIn(r.id).size} devices"), style = HearthType.Tiny)
                        }
                        // Only the selected room shows its tools, so names keep the full width.
                        if (sel) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            IconButtonH("chevron-up", { g.scope.launchUpdate(g) { RoomOps.move(it, r.id, -1) } }, bare = true, enabled = i > 0, tint = HearthColors.Muted, contentDescription = lang.t("Đưa lên", "Move up"))
                            IconButtonH("chevron-down", { g.scope.launchUpdate(g) { RoomOps.move(it, r.id, 1) } }, bare = true, enabled = i < cfg.rooms.lastIndex, tint = HearthColors.Muted, contentDescription = lang.t("Đưa xuống", "Move down"))
                            IconButtonH("pencil", { startChange(r) }, bare = true, tint = HearthColors.Muted, contentDescription = lang.t("Sửa", "Edit"))
                            IconButtonH("trash", { askDelete(r) }, bare = true, tint = HearthColors.Muted, contentDescription = lang.t("Xóa", "Delete"))
                        }
                    }
                }
            }
        }
        // Devices in the selected room.
        HearthCard(Modifier.weight(1f)) {
            CardHeader(room?.icon ?: "layout-grid", room?.let { tr("Thiết bị trong ${it.name}", "Devices in ${it.name}") } ?: tr("Thiết bị", "Devices"))
            Spacer(Modifier.height(10.dp))
            val devices = room?.let { cfg.devicesIn(it.id) }.orEmpty()
            when {
                room == null -> Text(tr("Tạo một phòng trước.", "Create a room first."), style = HearthType.Small)
                devices.isEmpty() -> Text(tr("Phòng này chưa có thiết bị. Thêm từ danh sách Home Assistant bên phải.", "No devices here yet. Add some from the Home Assistant list on the right."), style = HearthType.Small)
                else -> LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(devices, key = { it.id }) { d ->
                        Column(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                HIcon(d.type.icon(), tint = HearthColors.Muted)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(d.name, style = HearthType.Label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    Text((d.source as? dev.hearth.model.DeviceSource.Ha)?.entityId ?: d.type.label(), style = HearthType.Tiny, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                }
                                IconButtonH("star", {
                                    g.scope.launchUpdate(g) { c -> c.copy(devices = c.devices.map { if (it.id == d.id) it.copy(favourite = !it.favourite) else it }) }
                                }, bare = true, tint = if (d.favourite) HearthColors.Amber else HearthColors.Muted, contentDescription = lang.t("Hiện ở trang chủ", "Show on home"))
                                if (cfg.rooms.size > 1) {
                                            IconButtonH("arrow-right", { moving = if (moving == d.id) null else d.id }, bare = true, tint = if (moving == d.id) HearthColors.Mint else HearthColors.Muted, contentDescription = lang.t("Chuyển phòng", "Move to room"))
                                }
                                    IconButtonH("x", {
                                    g.scope.launchUpdate(g) { c -> c.copy(devices = c.devices.filter { it.id != d.id }) }
                                }, bare = true, tint = HearthColors.Muted, contentDescription = lang.t("Gỡ khỏi phòng", "Remove from room"))
                            }
                            if (moving == d.id) {
                                Spacer(Modifier.height(6.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(cfg.rooms.filter { it.id != room.id }, key = { it.id }) { r ->
                                        Chip(r.name, false, {
                                            g.scope.launchUpdate(g) { RoomOps.moveDevice(it, d.id, r.id) }
                                            moving = null
                                            ui.say(lang.t("Đã chuyển ${d.name} sang ${r.name}", "Moved ${d.name} to ${r.name}"), Tone.GOOD)
                                        }, icon = r.icon)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        HearthCard(Modifier.weight(1f)) {
            CardHeader("house", "Home Assistant") {
                HButton(if (candidates == null) tr("Tải", "Load") else tr("Tải lại", "Reload"), { load() }, icon = "refresh-cw", compact = true, enabled = !loading)
            }
            Spacer(Modifier.height(10.dp))
            when {
                loading -> Text(tr("Đang đọc danh sách thiết bị…", "Reading devices…"), style = HearthType.Small)
                error != null -> Text(error!!, style = HearthType.Small.copy(color = HearthColors.Rose))
                candidates == null -> Text(tr("Bấm Tải để thêm đèn, quạt, điều hòa và công tắc mà Home Assistant đang có, gồm cả Tuya và Xiaomi Home.", "Tap Load to see the lights, fans, ACs and switches Home Assistant has (Tuya, Xiaomi Home)."), style = HearthType.Small)
                candidates!!.isEmpty() -> Text(tr("Không còn thiết bị nào chưa thêm.", "Every device is already added."), style = HearthType.Small)
                else -> LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(candidates!!, key = { it.entityId }) { e ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            HIcon(e.type.icon(), tint = HearthColors.Muted)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.name, style = HearthType.Label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text("${e.type.label()}, ${e.entityId}", style = HearthType.Tiny, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                            HButton(tr("Thêm", "Add"), {
                                val r = room
                                if (r == null) ui.say(lang.t("Thêm một phòng trước", "Add a room first"), Tone.WARN)
                                else {
                                    g.scope.launchUpdate(g) { c -> c.copy(devices = c.devices + HaImport.toDevice(e, r.id, c.devices.map { it.id }.toSet())) }
                                    candidates = candidates?.filter { it.entityId != e.entityId }
                                    ui.say(lang.t("Đã thêm ${e.name} vào ${r.name}", "Added ${e.name} to ${r.name}"), Tone.GOOD)
                                }
                            }, icon = "plus", compact = true, enabled = room != null)
                        }
                    }
                }
            }
        }
    }
}
