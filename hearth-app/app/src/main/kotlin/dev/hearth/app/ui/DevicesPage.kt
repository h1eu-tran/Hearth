package dev.hearth.app.ui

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

/** Rooms and the Home Assistant devices in them. Real mode starts empty, so this is where a room gets its tiles. */
@Composable
internal fun DevicesPage() {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    val cfg by g.config.config.state()
    var roomId by remember { mutableStateOf<String?>(null) }
    val room = cfg.rooms.firstOrNull { it.id == roomId } ?: cfg.rooms.firstOrNull()
    var newRoom by remember { mutableStateOf("") }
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

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("house", tr("Phòng", "Rooms"), HearthColors.Mint)
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(cfg.rooms, key = { it.id }) { r -> Chip(r.name, r.id == room?.id, { roomId = r.id }) }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(tr("Phòng mới", "New room"), newRoom, { newRoom = it }, Modifier.weight(1f), hint = lang.t("Phòng khách", "Living room"))
                Spacer(Modifier.width(8.dp))
                HButton(tr("Thêm", "Add"), {
                    val name = newRoom.trim()
                    if (name.isNotEmpty()) {
                        val id = slug(name).ifEmpty { "room" }.let { base -> var n = 2; var x = base; while (cfg.rooms.any { it.id == x }) x = "${base}_${n++}"; x }
                        g.scope.launchUpdate(g) { it.copy(rooms = it.rooms + Room(id, name, "sofa")) }
                        roomId = id; newRoom = ""
                    }
                }, icon = "plus", enabled = newRoom.isNotBlank())
            }
            Spacer(Modifier.height(12.dp))
            if (room == null) {
                Text(tr("Thêm một phòng trước, rồi chọn thiết bị từ Home Assistant ở bên phải.", "Add a room first, then pick devices from Home Assistant on the right."), style = HearthType.Small)
            } else {
                val devices = cfg.devicesIn(room.id)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("${devices.size} thiết bị trong ${room.name}", "${devices.size} devices in ${room.name}"), style = HearthType.Label, modifier = Modifier.weight(1f))
                    HButton(tr("Xóa phòng", "Delete room"), {
                        shell.ask(lang.t("Xóa phòng “${room.name}”?", "Delete “${room.name}”?"), lang.t("Các ô thiết bị trong phòng cũng bị gỡ khỏi tablet. Thiết bị thật trong Home Assistant không bị ảnh hưởng.", "Its tiles are removed from the tablet too. The devices stay in Home Assistant."), lang.t("Xóa", "Delete"), hold = false) {
                            g.scope.launchUpdate(g) { c -> c.copy(rooms = c.rooms.filter { it.id != room.id }, devices = c.devices.filter { it.roomId != room.id }) }
                            roomId = null
                        }
                    }, icon = "trash", style = ButtonStyle.DANGER, compact = true)
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(devices, key = { it.id }) { d ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            HIcon(d.type.icon(), tint = HearthColors.Sky)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(d.name, style = HearthType.Body, maxLines = 1)
                                Text("${d.type.label()} · ${(d.source as? dev.hearth.model.DeviceSource.Ha)?.entityId ?: ""}", style = HearthType.Tiny, maxLines = 1)
                            }
                            IconButtonH("star", {
                                g.scope.launchUpdate(g) { c -> c.copy(devices = c.devices.map { if (it.id == d.id) it.copy(favourite = !it.favourite) else it }) }
                            }, tint = if (d.favourite) HearthColors.Amber else HearthColors.Muted, contentDescription = lang.t("Hiện ở trang chủ", "Show on home"))
                            IconButtonH("x", {
                                g.scope.launchUpdate(g) { c -> c.copy(devices = c.devices.filter { it.id != d.id }) }
                            }, tint = HearthColors.Muted, contentDescription = lang.t("Gỡ khỏi phòng", "Remove from room"))
                        }
                    }
                }
            }
        }
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("download", tr("Thêm từ Home Assistant", "Add from Home Assistant"), HearthColors.Sky) {
                HButton(if (candidates == null) tr("Tải danh sách", "Load list") else tr("Tải lại", "Reload"), { load() }, icon = "refresh-cw", compact = true, enabled = !loading)
            }
            Spacer(Modifier.height(10.dp))
            when {
                loading -> Text(tr("Đang đọc danh sách thiết bị…", "Reading devices…"), style = HearthType.Small)
                error != null -> Text(error!!, style = HearthType.Small.copy(color = HearthColors.Rose))
                candidates == null -> Text(tr("Bấm “Tải danh sách” để xem đèn, quạt, điều hòa, công tắc… mà Home Assistant đang có (Tuya, Xiaomi Home).", "Tap Load list to see the lights, fans, ACs and switches Home Assistant has (Tuya, Xiaomi Home)."), style = HearthType.Small)
                candidates!!.isEmpty() -> Text(tr("Không còn thiết bị nào chưa thêm.", "Every device is already added."), style = HearthType.Small)
                else -> LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(candidates!!, key = { it.entityId }) { e ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            HIcon(e.type.icon(), tint = HearthColors.Muted)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.name, style = HearthType.Body, maxLines = 1)
                                Text("${e.type.label()} · ${e.entityId}", style = HearthType.Tiny, maxLines = 1)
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

private fun slug(name: String): String {
    val plain = java.text.Normalizer.normalize(name.lowercase().replace('đ', 'd'), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
    return plain.replace(Regex("[^a-z0-9]+"), "_").trim('_')
}
