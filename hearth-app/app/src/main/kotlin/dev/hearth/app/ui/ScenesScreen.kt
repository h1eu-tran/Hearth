package dev.hearth.app.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import dev.hearth.app.ViStepLabeler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import dev.hearth.model.AutomationAction
import dev.hearth.model.DeviceCommand
import dev.hearth.model.Language
import dev.hearth.model.PcPowerAction
import dev.hearth.model.Scene
import dev.hearth.model.Schedule
import dev.hearth.model.Step
import dev.hearth.model.SunEvent
import dev.hearth.model.Tint
import dev.hearth.model.Trigger
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.CardHeader
import dev.hearth.ui.components.Chip
import dev.hearth.ui.components.HButton
import dev.hearth.ui.components.HearthCard
import dev.hearth.ui.components.HearthPager
import dev.hearth.ui.components.IconBadge
import dev.hearth.ui.components.IconButtonH
import dev.hearth.ui.components.PageHeader
import dev.hearth.ui.components.Sheet
import dev.hearth.ui.components.Toggle
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.color

/** Holds which scene the editor sheet shows. Kept outside the pager so the sheet covers the whole screen. */
private class SceneEditState { var editing by mutableStateOf<String?>(null) }

@Composable
fun ScenesScreen() {
    val edit = remember { SceneEditState() }
    Box(Modifier.fillMaxSize()) {
        HearthPager(
            listOf(tr("Cảnh", "Scenes"), tr("Lịch", "Schedules"), tr("Tự động", "Automations")),
            header = { ind -> PageHeader(tr("Một chạm, nhiều việc", "One tap, many things"), tr("Cảnh & tự động", "Scenes & automations"), Modifier.padding(bottom = 18.dp)) { ind() } },
        ) { p ->
            when (p) {
                0 -> SceneGrid { edit.editing = it }
                1 -> ScheduleList()
                else -> AutomationList()
            }
        }
        SceneEditor(edit.editing) { edit.editing = null }
    }
}

@Composable
private fun SceneGrid(onEdit: (String) -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val labeler = remember { ViStepLabeler { g.config.config.value } }
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        items(cfg.scenes, key = { it.id }) { s ->
            HearthCard(Modifier.height(232.dp), onLongClick = { onEdit(s.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(s.icon, s.tint.color(), 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.name, style = HearthType.Title)
                        Text(scheduleText(s.schedule, lang) ?: tr("${s.steps.size} bước", "${s.steps.size} steps"), style = HearthType.Small)
                    }
                    IconButtonH("pencil", { onEdit(s.id) }, size = 40.dp, tint = HearthColors.Muted)
                }
                Spacer(Modifier.height(10.dp))
                Column(Modifier.weight(1f)) {
                    s.steps.take(3).forEach { st -> Text("· " + labeler.label(st), style = HearthType.Small, maxLines = 1) }
                    if (s.steps.size > 3) Text(tr("và ${s.steps.size - 3} bước nữa", "and ${s.steps.size - 3} more"), style = HearthType.Tiny)
                }
                SceneButton(s, Modifier.fillMaxWidth())
            }
        }
        item {
            HearthCard(Modifier.height(232.dp), onClick = {
                val id = "scene_" + System.currentTimeMillis()
                g.scope.launchUpdate(g) { it.copy(scenes = it.scenes + Scene(id, lang.t("Cảnh mới", "New scene"))) }
                onEdit(id)
            }, background = HearthColors.Bg, borderColor = HearthColors.Border2) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        HIcon("plus", tint = HearthColors.Mint, size = 30.dp)
                        Spacer(Modifier.height(8.dp))
                        Text(tr("Thêm cảnh", "Add scene"), style = HearthType.Title)
                    }
                }
            }
        }
    }
}

/** Runs a config change on the graph scope. */
fun CoroutineScope.launchUpdate(g: dev.hearth.app.AppGraph, change: (dev.hearth.model.HearthConfig) -> dev.hearth.model.HearthConfig) {
    launch { g.config.update(change) }
}

private fun scheduleText(s: Schedule?, lang: Language): String? {
    if (s == null || !s.enabled) return null
    val time = when (s.sun) {
        SunEvent.SUNRISE -> lang.t("bình minh", "sunrise")
        SunEvent.SUNSET -> lang.t("hoàng hôn", "sunset")
        null -> minuteLabel(s.minuteOfDay)
    } + if (s.sun != null && s.sunOffsetMin != 0) " ${if (s.sunOffsetMin > 0) "+" else ""}${s.sunOffsetMin}′" else ""
    val days = if (s.days.size == 7) lang.t("mỗi ngày", "every day") else if (s.days == setOf(1, 2, 3, 4, 5)) lang.t("ngày thường", "weekdays") else s.days.sorted().joinToString(" ") { dayShort(it, lang) }
    return "$time · $days"
}

private fun dayShort(d: Int, lang: Language) = if (lang == Language.VI) listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")[d - 1] else listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")[d - 1]

@Composable
private fun ScheduleList() {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(cfg.scenes, key = { it.id }) { s ->
            val sch = s.schedule ?: Schedule(enabled = false)
            HearthCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(s.icon, s.tint.color())
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.name, style = HearthType.Title)
                        Text(scheduleText(sch, lang) ?: tr("Không hẹn giờ", "Not scheduled"), style = HearthType.Small)
                    }
                    Toggle(sch.enabled, { on -> g.scope.launchUpdate(g) { c -> c.copy(scenes = c.scenes.map { if (it.id == s.id) it.copy(schedule = sch.copy(enabled = on)) else it }) } })
                }
                if (sch.enabled) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        fun set(n: Schedule) = g.scope.launchUpdate(g) { c -> c.copy(scenes = c.scenes.map { if (it.id == s.id) it.copy(schedule = n) else it }) }
                        IconButtonH("minus", { set(sch.copy(sun = null, minuteOfDay = (sch.minuteOfDay - 15).mod(1440))) }, size = 40.dp)
                        Text(if (sch.sun == null) minuteLabel(sch.minuteOfDay) else "—", style = HearthType.Title)
                        IconButtonH("plus", { set(sch.copy(sun = null, minuteOfDay = (sch.minuteOfDay + 15).mod(1440))) }, size = 40.dp)
                        Chip(lang.t("Bình minh", "Sunrise"), sch.sun == SunEvent.SUNRISE, { set(sch.copy(sun = if (sch.sun == SunEvent.SUNRISE) null else SunEvent.SUNRISE)) }, icon = "sunrise")
                        Chip(lang.t("Hoàng hôn", "Sunset"), sch.sun == SunEvent.SUNSET, { set(sch.copy(sun = if (sch.sun == SunEvent.SUNSET) null else SunEvent.SUNSET)) }, icon = "sunset")
                        Spacer(Modifier.width(8.dp))
                        (1..7).forEach { d ->
                            Chip(dayShort(d, lang), d in sch.days, { set(sch.copy(days = if (d in sch.days) sch.days - d else sch.days + d)) })
                        }
                    }
                }
            }
        }
    }
}

private fun triggerText(t: Trigger, lang: Language, name: (String) -> String): String = when (t) {
    is Trigger.Time -> lang.t("Lúc ${minuteLabel(t.minuteOfDay)}", "At ${minuteLabel(t.minuteOfDay)}")
    is Trigger.Sun -> if (t.event == SunEvent.SUNSET) lang.t("Khi hoàng hôn", "At sunset") else lang.t("Khi bình minh", "At sunrise")
    is Trigger.DeviceOffline -> lang.t("${name(t.deviceId)} mất kết nối ${t.forMin} phút", "${name(t.deviceId)} offline for ${t.forMin} min")
    is Trigger.ServiceDown -> lang.t("Dịch vụ ${t.serviceId} ngừng", "Service ${t.serviceId} down")
    is Trigger.PcPowerChanged -> if (t.on) lang.t("Khi PC bật", "When the PC turns on") else lang.t("Khi PC tắt", "When the PC turns off")
    is Trigger.PersonDetected -> lang.t("Camera ${name(t.cameraDeviceId)} thấy người", "${name(t.cameraDeviceId)} sees a person")
    is Trigger.TabletIdle -> lang.t("Tablet không dùng ${t.minutes} phút", "Tablet idle ${t.minutes} min")
    is Trigger.InternetDown -> lang.t("Mất mạng ${t.forMin} phút", "Internet down ${t.forMin} min")
}

@Composable
private fun AutomationList() {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    if (cfg.automations.isEmpty()) {
        Text(tr("Chưa có tự động hóa nào.", "No automations yet."), style = HearthType.Body)
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(cfg.automations, key = { it.id }) { a ->
            val then = when (val act = a.action) {
                is AutomationAction.RunScene -> lang.t("chạy cảnh ", "run scene ") + (cfg.scene(act.sceneId)?.name ?: act.sceneId)
                is AutomationAction.RunSteps -> lang.t("chạy ${act.steps.size} bước", "run ${act.steps.size} steps")
                is AutomationAction.Alert -> lang.t("báo: ", "alert: ") + act.title
            }
            HearthCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge("workflow", if (a.enabled) HearthColors.Mint else HearthColors.Faint)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.name, style = HearthType.Title)
                        Text("${triggerText(a.trigger, lang) { cfg.device(it)?.name ?: it }} → $then", style = HearthType.Small)
                        if (a.conditions.isNotEmpty()) Text(tr("${a.conditions.size} điều kiện · nghỉ ${a.cooldownMin} phút giữa hai lần", "${a.conditions.size} conditions · ${a.cooldownMin} min cooldown"), style = HearthType.Tiny)
                    }
                    Toggle(a.enabled, { on -> g.scope.launchUpdate(g) { c -> c.copy(automations = c.automations.map { if (it.id == a.id) it.copy(enabled = on) else it }) } })
                }
            }
        }
    }
}

// ---------- Scene editor ----------

private enum class NewStep { DEVICE_ON, DEVICE_OFF, PC_ON, PC_OFF, OPEN, DELAY, VOLUME, BRIGHTNESS }

@Composable
private fun BoxScope.SceneEditor(sceneId: String?, onClose: () -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    val scene = sceneId?.let { cfg.scene(it) }
    val labeler = remember { ViStepLabeler { g.config.config.value } }
    var adding by remember { mutableStateOf<NewStep?>(null) }
    Sheet(scene != null, onClose, maxWidth = 820.dp) {
        if (scene == null) return@Sheet
        fun save(s: Scene) = g.scope.launchUpdate(g) { c -> c.copy(scenes = c.scenes.map { if (it.id == s.id) s else it }) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(scene.icon, scene.tint.color(), 48.dp)
            Spacer(Modifier.width(14.dp))
            var name by remember(scene.id) { mutableStateOf(scene.name) }
            BasicTextField(name, { name = it; save(scene.copy(name = it)) }, Modifier.weight(1f), textStyle = HearthType.Big.copy(color = HearthColors.Text), singleLine = true, cursorBrush = SolidColor(HearthColors.Mint))
            IconButtonH("trash", {
                shell.ask(lang.t("Xóa cảnh “${scene.name}”?", "Delete “${scene.name}”?"), lang.t("Lịch hẹn của cảnh này cũng mất.", "Its schedule goes too."), lang.t("Xóa", "Delete"), hold = false) {
                    g.scope.launchUpdate(g) { c -> c.copy(scenes = c.scenes.filterNot { it.id == scene.id }) }
                    onClose()
                }
            }, tint = HearthColors.Rose, size = 42.dp)
            IconButtonH("x", onClose, size = 42.dp)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("sparkles", "sunrise", "moon", "film", "gamepad-2", "briefcase", "bed", "music").forEach { ic ->
                Chip("", scene.icon == ic, { save(scene.copy(icon = ic)) }, icon = ic)
            }
            Spacer(Modifier.width(10.dp))
            Tint.entries.forEach { t -> Chip("", scene.tint == t, { save(scene.copy(tint = t)) }, icon = "circle-dot", color = t.color()) }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Bỏ qua bước lỗi và chạy tiếp", "Skip failed steps and keep going"), style = HearthType.Body, modifier = Modifier.weight(1f))
            Toggle(scene.skipOnFail, { save(scene.copy(skipOnFail = it)) })
        }
        Spacer(Modifier.height(12.dp))
        CardHeader("list-checks", tr("Các bước", "Steps"))
        LazyColumn(Modifier.fillMaxWidth().height(260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(scene.steps) { i, st ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = HearthType.Mono, modifier = Modifier.width(28.dp))
                    Text(labeler.label(st), style = HearthType.Body, modifier = Modifier.weight(1f))
                    IconButtonH("chevron-up", { if (i > 0) save(scene.copy(steps = scene.steps.toMutableList().apply { add(i - 1, removeAt(i)) })) }, size = 38.dp, tint = HearthColors.Muted)
                    IconButtonH("trash", { save(scene.copy(steps = scene.steps.filterIndexed { j, _ -> j != i })) }, size = 38.dp, tint = HearthColors.Muted)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val kinds = listOf(
            NewStep.DEVICE_ON to lang.t("Bật thiết bị", "Turn on"), NewStep.DEVICE_OFF to lang.t("Tắt thiết bị", "Turn off"),
            NewStep.PC_ON to lang.t("Bật PC", "PC on"), NewStep.PC_OFF to lang.t("Tắt PC", "PC off"),
            NewStep.OPEN to lang.t("Mở trên PC", "Open on PC"), NewStep.DELAY to lang.t("Chờ", "Wait"),
            NewStep.VOLUME to lang.t("Âm lượng", "Volume"), NewStep.BRIGHTNESS to lang.t("Độ sáng tablet", "Tablet light"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            kinds.forEach { (k, label) -> Chip(label, adding == k, { adding = if (adding == k) null else k }, icon = "plus") }
        }
        val pick = adding
        if (pick != null) {
            Spacer(Modifier.height(10.dp))
            fun add(st: Step) { save(scene.copy(steps = scene.steps + st)); adding = null }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (pick) {
                    NewStep.DEVICE_ON, NewStep.DEVICE_OFF -> cfg.devices.filter { isToggleable(it.type) }.take(10).forEach { d ->
                        Chip(d.name, false, { add(Step.DeviceSet(d.id, DeviceCommand.Power(pick == NewStep.DEVICE_ON))) })
                    }
                    NewStep.PC_ON -> HButton(lang.t("Thêm: bật PC", "Add: PC on"), { add(Step.PcPower(PcPowerAction.ON)) }, compact = true)
                    NewStep.PC_OFF -> listOf(PcPowerAction.SHUTDOWN, PcPowerAction.SLEEP, PcPowerAction.LOCK).forEach { a ->
                        Chip(a.name.lowercase(), false, { add(Step.PcPower(a)) })
                    }
                    NewStep.OPEN -> cfg.launch.take(10).forEach { l -> Chip(l.name, false, { add(Step.OpenOnPc(l.id)) }, icon = l.icon) }
                    NewStep.DELAY -> listOf(5, 10, 30, 60).forEach { s -> Chip("$s s", false, { add(Step.Delay(s)) }) }
                    NewStep.VOLUME -> listOf(0, 20, 40, 60, 80).forEach { v -> Chip("$v%", false, { add(Step.PcVolume(v)) }) }
                    NewStep.BRIGHTNESS -> listOf(10, 30, 60, 100).forEach { v -> Chip("$v%", false, { add(Step.TabletBrightness(v)) }) }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HButton(tr("Chạy thử", "Try it"), { g.scenes.run(scene); onClose() }, icon = "play")
            HButton(tr("Xong", "Done"), onClose, style = ButtonStyle.GHOST)
        }
    }
}
