package dev.hearth.app.ui

import dev.hearth.ui.components.rememberCardListState
import dev.hearth.ui.components.cardScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import dev.hearth.ui.icons.Logos
import dev.hearth.ui.theme.HearthShapeTile
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
    DeviceType.PHONE -> tr("Điện thoại", "Phone")
}

/** What the room editor is doing: nothing, making a new room, or changing one. */
private sealed interface RoomEdit {
    data object New : RoomEdit
    data class Change(val id: String) : RoomEdit
}

/**
 * Rooms and devices, opened over the page that asked (Rooms, Home) instead of sending you to Tablet.
 * Editing one device takes over the sheet and comes back here when it is done.
 */
@Composable
internal fun ColumnScope.RoomEditorSheet(close: () -> Unit) {
    var device by remember { mutableStateOf<String?>(null) }
    // The rooms page stays composed under the device editor, so the room you were on and a loaded
    // Home Assistant list are still there when you come back.
    Box(Modifier.fillMaxWidth().weight(1f, fill = false).height(660.dp)) {
        val hidden = device != null
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = if (hidden) 0f else 1f }.then(if (hidden) Modifier.clearAndSetSemantics {} else Modifier)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Phòng và thiết bị", "Rooms and devices"), style = HearthType.Title, modifier = Modifier.weight(1f))
                SaveBadge()
                Spacer(Modifier.width(10.dp))
                HButton(tr("Xong", "Done"), close, compact = true, style = ButtonStyle.TONAL)
            }
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().weight(1f)) { DevicesPage { device = it } }
        }
        device?.let { id ->
            Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, indication = null) {}, contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 640.dp).cardScroll()) { DeviceSettings(id) { device = null } }
            }
        }
    }
}

/** Rooms and the Home Assistant devices in them. Real mode starts empty, so this is where a room gets its tiles. */
@Composable
private fun DevicesPage(onEditDevice: (String) -> Unit) {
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
    var candidates by remember { mutableStateOf<List<HaEntity>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun load() {
        loading = true; error = null
        scope.launch {
            runCatching { g.haCandidates() }
                .onSuccess { candidates = it }
                .onFailure { error = friendlyError(it, lang) }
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
                if (id != null) { ui.save(g, lang.t("Đã tạo phòng “${n.trim()}”", "“${n.trim()}” created")) { RoomOps.add(it, n, i).first }; roomId = id; edit = null }
            }
            is RoomEdit.Change -> { val n = editName; val i = editIcon; ui.save(g, lang.t("Đã lưu phòng “${n.trim()}”", "“${n.trim()}” saved")) { RoomOps.edit(it, e.id, n, i) }; edit = null }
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
            // Undo puts back only this room and what it held, so edits made since are kept.
            val before = g.config.config.value
            val at = before.rooms.indexOfFirst { it.id == r.id }
            val heirId = heir?.id
            val held = before.devices.withIndex().filter { it.value.roomId == r.id }
            val heldIds = held.map { it.value.id }.toSet()
            ui.change(g, lang.t("Đã xóa phòng “${r.name}”", "“${r.name}” deleted"), undo = { c ->
                if (c.room(r.id) != null) c else c.copy(
                    rooms = c.rooms.putBack(r, at),
                    devices = if (heirId != null) c.devices.map { if (it.id in heldIds && it.roomId == heirId) it.copy(roomId = r.id) else it }
                    else held.fold(c.devices) { acc, (i, d) -> if (acc.any { it.id == d.id }) acc else acc.putBack(d, i) },
                )
            }) { RoomOps.delete(it, r.id) }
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
                        val was = (edit as? RoomEdit.Change)?.let { e -> cfg.room(e.id) }
                        val changed = was == null || was.name != editName.trim() || was.icon != editIcon
                        HButton(tr("Lưu", "Save"), { saveEdit() }, icon = "check", enabled = editName.isNotBlank() && changed, compact = true, style = ButtonStyle.PRIMARY)
                        HButton(if (changed && was != null) tr("Bỏ", "Discard") else tr("Hủy", "Cancel"), { edit = null }, compact = true, style = ButtonStyle.GHOST)
                        if (changed) Text(tr("Chưa lưu", "Not saved"), Modifier.align(Alignment.CenterVertically), style = HearthType.Tiny.copy(color = HearthColors.Amber), maxLines = 1)
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            if (cfg.rooms.isEmpty()) {
                Text(tr("Chưa có phòng nào. Bấm “Phòng mới” để tạo, rồi thêm thiết bị từ Home Assistant.", "No rooms yet. Tap New room, then add devices from Home Assistant."), style = HearthType.Small)
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp), state = rememberCardListState()) {
                itemsIndexed(cfg.rooms, key = { _, r -> r.id }) { i, r ->
                    val sel = r.id == room?.id
                    Column(
                        Modifier.fillMaxWidth().pressable({ roomId = r.id }, shape = HearthShapeTile).clip(HearthShapeTile).background(if (sel) HearthColors.Card3 else HearthColors.Card2)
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
                else -> LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp), state = rememberCardListState()) {
                    items(devices, key = { it.id }) { d ->
                        Column(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                HIcon(d.icon(), tint = HearthColors.Muted)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(d.name, style = HearthType.Label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    Text(d.type.label(), style = HearthType.Tiny, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                }
                                IconButtonH("star", {
                                    g.scope.launchUpdate(g) { c -> c.copy(devices = c.devices.map { if (it.id == d.id) it.copy(favourite = !it.favourite) else it }) }
                                }, bare = true, solid = d.favourite, tint = if (d.favourite) HearthColors.Amber else HearthColors.Muted, contentDescription = lang.t("Hiện ở trang chủ", "Show on home"))
                                IconButtonH("sliders-horizontal", { onEditDevice(d.id) }, bare = true, tint = HearthColors.Muted, contentDescription = lang.t("Sửa thiết bị", "Edit device"))
                            }
                        }
                    }
                }
            }
        }
        HearthCard(Modifier.weight(1f)) {
            CardHeader(Logos.or("Home Assistant", "house"), "Home Assistant") {
                val real = candidates.orEmpty().filter { it.main }
                if (real.size > 1 && room != null) HButton(tr("Thêm cả ${real.size} theo phòng HA", "Add all ${real.size} to their HA rooms"), {
                    // Each device goes to the room it has in Home Assistant when there is one with that name, otherwise to the open one.
                    // Undo takes back exactly the devices this added, and offers them again.
                    var added = emptySet<String>()
                    val back = candidates
                    ui.change(g, lang.t("Đã thêm ${real.size} thiết bị", "Added ${real.size} devices"), undo = { c -> candidates = back; c.copy(devices = c.devices.filterNot { it.id in added }) }) { c ->
                        real.fold(c) { acc, e ->
                            val to = acc.rooms.firstOrNull { it.name.equals(e.area, true) }?.id ?: room.id
                            val d = HaImport.toDevice(e, to, acc.devices.map { it.id }.toSet())
                            added = added + d.id
                            acc.copy(devices = acc.devices + d)
                        }
                    }
                    candidates = candidates?.filter { it !in real }
                }, icon = "plus", compact = true, style = ButtonStyle.PRIMARY)
                HButton(if (candidates == null) tr("Tải", "Load") else tr("Tải lại", "Reload"), { load() }, icon = "refresh-cw", compact = true, enabled = !loading)
            }
            Spacer(Modifier.height(10.dp))
            when {
                loading -> Text(tr("Đang đọc danh sách thiết bị…", "Reading devices…"), style = HearthType.Small)
                error != null -> Text(error!!, style = HearthType.Small.copy(color = HearthColors.Rose))
                candidates == null -> Text(tr("Bấm Tải để thêm đèn, quạt, điều hòa và công tắc mà Home Assistant đang có, gồm cả Tuya và Xiaomi Home.", "Tap Load to see the lights, fans, ACs and switches Home Assistant has (Tuya, Xiaomi Home)."), style = HearthType.Small)
                candidates!!.isEmpty() -> Text(tr("Không còn thiết bị nào chưa thêm.", "Every device is already added."), style = HearthType.Small)
                else -> LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp), state = rememberCardListState()) {
                    items(candidates!!, key = { it.entityId }) { e ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            HIcon(e.type.icon(), tint = HearthColors.Muted)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.name, style = HearthType.Label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text(listOfNotNull(e.type.label(), e.area, if (e.buttons.size > 1) tr("${e.buttons.size} nút", "${e.buttons.size} buttons") else null).joinToString(", "), style = HearthType.Tiny, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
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

/** Name, kind and speeds of one device, for when Home Assistant names or counts them differently from the thing on the shelf. */
@Composable
internal fun DeviceSettings(id: String, close: () -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val states by g.home.devices.state()
    val d = cfg.device(id) ?: return
    val ui = LocalUi.current
    val initial = remember(id) { d }
    var draft by remember(id) { mutableStateOf(d) }
    fun set(f: (dev.hearth.model.Device) -> dev.hearth.model.Device) { draft = f(draft) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Sửa thiết bị", "Edit device"), Modifier.weight(1f), style = HearthType.Title)
        HButton(tr("Gỡ thiết bị", "Remove"), {
            val at = cfg.devices.indexOfFirst { it.id == id }
            close()
            ui.change(g, lang.t("Đã gỡ ${d.name}", "${d.name} removed"), undo = { c -> if (c.device(id) != null) c else c.copy(devices = c.devices.putBack(d, at)) }) { c -> c.copy(devices = c.devices.filter { it.id != id }) }
        }, icon = "trash", style = ButtonStyle.DANGER, compact = true)
    }
    Spacer(Modifier.height(16.dp))
    Field(tr("Tên", "Name"), draft.name, { v -> set { it.copy(name = v) } }, Modifier.fillMaxWidth(), hint = d.name)
    val kinds = if (d.channels.isNotEmpty()) emptyList() else when (d.type) {
        DeviceType.LIGHT, DeviceType.PLUG, DeviceType.STRIP -> listOf(DeviceType.LIGHT, DeviceType.STRIP, DeviceType.PLUG)
        DeviceType.FAN, DeviceType.PURIFIER -> listOf(DeviceType.FAN, DeviceType.PURIFIER)
        else -> emptyList()
    }
    if (kinds.isNotEmpty()) {
        Spacer(Modifier.height(18.dp))
        Text(tr("Loại", "Kind"), style = HearthType.Small)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { kinds.forEach { k -> Chip(k.label(), draft.type == k, { set { it.copy(type = k) } }, icon = k.icon()) } }
    }
    if (cfg.rooms.size > 1) {
        Spacer(Modifier.height(18.dp))
        Text(tr("Phòng", "Room"), style = HearthType.Small)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { cfg.rooms.forEach { r -> Chip(r.name, draft.roomId == r.id, { set { it.copy(roomId = r.id) } }, icon = r.icon) } }
    }
    if (d.type == DeviceType.FAN || d.type == DeviceType.PURIFIER) {
        val found = states[id]?.speedLevels
        Spacer(Modifier.height(18.dp))
        Text(tr("Số mức gió", "Number of speeds"), style = HearthType.Small)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(if (found != null && initial.speedLevels == null) tr("Tự nhận ($found)", "Automatic ($found)") else tr("Tự nhận", "Automatic"), draft.speedLevels == null, { set { it.copy(speedLevels = null) } })
            listOf(3, 4, 5, 6, 8, 10).forEach { n -> Chip("$n", draft.speedLevels == n, { set { it.copy(speedLevels = n) } }) }
        }
        Spacer(Modifier.height(8.dp))
        Text(tr("Chỉ đổi khi số mức trên app khác với số trên điều khiển của máy.", "Only change this if the app shows a different number of speeds than the fan's own remote."), style = HearthType.Tiny)
    }
    Spacer(Modifier.height(24.dp))
    SaveBar(draft != initial, draft.name.isNotBlank(), tr("Lưu", "Save"), {
        val x = draft
        ui.save(g, lang.t("Đã lưu “${x.name.trim()}”", "“${x.name.trim()}” saved")) { c ->
            if (c.device(id) == null) return@save null
            val edited = c.copy(devices = c.devices.map { if (it.id == id) it.copy(name = x.name.trim(), type = x.type, speedLevels = x.speedLevels) else it })
            if (x.roomId != initial.roomId) RoomOps.moveDevice(edited, id, x.roomId) else edited
        }
        close()
    }, close, problem = tr("Đặt tên trước khi lưu", "Give it a name first"))
    Spacer(Modifier.height(8.dp))
}
