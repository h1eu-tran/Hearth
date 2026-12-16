package dev.hearth.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hearth.app.ViStepLabeler
import dev.hearth.model.AlertLevel
import dev.hearth.model.Automation
import dev.hearth.model.AutomationAction
import dev.hearth.model.DeviceType
import dev.hearth.model.HaAutomation
import dev.hearth.model.HearthConfig
import dev.hearth.model.HomeThing
import dev.hearth.model.Language
import dev.hearth.model.Link
import dev.hearth.model.PcApp
import dev.hearth.model.Schedule
import dev.hearth.model.StateOp
import dev.hearth.model.Step
import dev.hearth.model.SunEvent
import dev.hearth.model.Trigger
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.Logos
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.color

private fun triggerIcon(t: Trigger) = when (t) {
    is Trigger.Time -> "clock"
    is Trigger.Sun -> if (t.event == SunEvent.SUNSET) "sunset" else "sunrise"
    is Trigger.DeviceOffline -> "wifi-off"
    is Trigger.ServiceDown -> "server"
    is Trigger.PcPowerChanged -> "monitor"
    is Trigger.PersonDetected -> "scan-face"
    is Trigger.TabletIdle -> "tablet-smartphone"
    is Trigger.InternetDown, is Trigger.InternetBack -> "globe"
    is Trigger.PcAppChanged -> if (t.opened) Logos.or(t.name, "app-window") else "x"
    is Trigger.DeviceSwitched -> "power"
    is Trigger.TabletBattery -> if (t.below) "battery-low" else "battery-full"
    is Trigger.TabletCharging -> "battery-charging"
    is Trigger.HaState -> thingIcon(t.entityId)
}

/** Home Assistant's raw states in plain words. Unknown ones stay as they are. */
private fun stateWord(entityId: String, state: String, lang: Language): String {
    val who = entityId.substringBefore('.') in setOf("person", "device_tracker")
    return when (state.lowercase()) {
        "home" -> if (who) lang.t("ở nhà", "home") else state
        "not_home" -> if (who) lang.t("đi vắng", "away") else state
        "on" -> lang.t("bật", "on")
        "off" -> lang.t("tắt", "off")
        else -> state
    }
}

private fun triggerText(t: Trigger, lang: Language, cfg: HearthConfig): String {
    fun name(id: String) = cfg.device(id)?.name ?: id
    return when (t) {
        is Trigger.Time -> scheduleText(Schedule(true, t.minuteOfDay, t.days), lang)!!
        is Trigger.Sun -> scheduleText(Schedule(true, sun = t.event, sunOffsetMin = t.offsetMin), lang)!!.substringBefore(',')
        is Trigger.DeviceOffline -> lang.t("${name(t.deviceId)} mất kết nối ${t.forMin} phút", "${name(t.deviceId)} offline for ${t.forMin} min")
        is Trigger.ServiceDown -> (cfg.services.firstOrNull { it.id == t.serviceId }?.name ?: t.serviceId) + lang.t(" ngừng chạy", " goes down")
        is Trigger.PcPowerChanged -> if (t.on) lang.t("PC vừa bật", "The PC turns on") else lang.t("PC vừa tắt", "The PC turns off")
        is Trigger.PersonDetected -> lang.t("${name(t.cameraDeviceId)} thấy người", "${name(t.cameraDeviceId)} sees a person")
        is Trigger.TabletIdle -> lang.t("Không ai chạm tablet ${t.minutes} phút", "Nobody touches the tablet for ${t.minutes} min")
        is Trigger.InternetDown -> lang.t("Mất Internet ${t.forMin} phút", "Internet down for ${t.forMin} min")
        is Trigger.InternetBack -> lang.t("Có Internet trở lại", "The internet is back")
        is Trigger.PcAppChanged -> if (t.opened) lang.t("PC vừa mở ${t.name}", "${t.name} opens on the PC") else lang.t("PC vừa đóng ${t.name}", "${t.name} closes on the PC")
        is Trigger.DeviceSwitched -> if (t.on) lang.t("${name(t.deviceId)} vừa bật", "${name(t.deviceId)} turns on") else lang.t("${name(t.deviceId)} vừa tắt", "${name(t.deviceId)} turns off")
        is Trigger.TabletBattery -> if (t.below) lang.t("Pin tablet xuống ${t.percent}%", "Tablet battery falls to ${t.percent}%") else lang.t("Pin tablet lên ${t.percent}%", "Tablet battery reaches ${t.percent}%")
        is Trigger.TabletCharging -> if (t.charging) lang.t("Tablet vừa cắm sạc", "The tablet starts charging") else lang.t("Tablet ngừng sạc", "The tablet stops charging")
        is Trigger.HaState -> when {
            t.entityId.startsWith("person.") && t.value == "home" && t.op == StateOp.IS -> lang.t("${t.name} về nhà", "${t.name} gets home")
            t.entityId.startsWith("person.") && t.value == "home" && t.op == StateOp.IS_NOT -> lang.t("${t.name} rời nhà", "${t.name} leaves home")
            t.op == StateOp.ABOVE -> lang.t("${t.name} trên ${t.value}", "${t.name} above ${t.value}")
            t.op == StateOp.BELOW -> lang.t("${t.name} dưới ${t.value}", "${t.name} below ${t.value}")
            else -> "${t.name} ${if (t.op == StateOp.IS) lang.t("chuyển thành", "becomes") else lang.t("không còn", "is no longer")} ${stateWord(t.entityId, t.value, lang)}"
        }
    }
}

@Composable
internal fun AutomationsPage() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val ha by g.home.automations.state()
    if (cfg.automations.isEmpty() && ha.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Unreachable(tr("Chưa có tự động hóa nào", "No automations yet"), tr("Chọn một sự kiện và một việc để làm, ví dụ bật đèn cổng khi hoàng hôn.", "Pick an event and something to do, such as turning on the porch light at sunset."), tr("Tạo tự động hóa", "Create one"), { shell.editAutomation(null) }, icon = "workflow", actionIcon = "plus")
        }
        return
    }
    val labeler = remember { ViStepLabeler { g.config.config.value } }
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        items(cfg.automations, key = { it.id }) { a ->
            HearthCard(onClick = { shell.editAutomation(a) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(a.name, style = HearthType.Title.copy(color = if (a.enabled) HearthColors.Text else HearthColors.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Toggle(a.enabled, { on -> g.scope.launchUpdate(g) { c -> c.copy(automations = c.automations.map { if (it.id == a.id) it.copy(enabled = on) else it }) } }, label = a.name)
                }
                Spacer(Modifier.height(14.dp))
                RuleLine(tr("Khi", "When"), triggerIcon(a.trigger), triggerText(a.trigger, lang, cfg), if (a.enabled) HearthColors.Sky else null)
                Box(Modifier.padding(start = 17.dp).width(1.dp).height(10.dp).background(HearthColors.Border2))
                val (icon, text) = doing(a.action, cfg, labeler, lang)
                RuleLine(tr("Thì", "Then"), icon, text, if (a.enabled) HearthColors.Mint else null)
            }
        }
        if (ha.isNotEmpty()) {
            item(key = "ha", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(start = 4.dp, top = if (cfg.automations.isEmpty()) 0.dp else 10.dp)) {
                    Text(tr("Từ Home Assistant", "From Home Assistant"), style = HearthType.Title)
                    Text(tr("Chạy trong Home Assistant, kể cả khi tablet tắt. Muốn sửa thì sửa trong Home Assistant.", "These run in Home Assistant, even with the tablet off. Edit them there."), style = HearthType.Small)
                }
            }
            items(ha, key = { "ha:" + it.id }) { HaAutomationCard(it) }
        }
    }
}

/** One of Home Assistant's own, marked as such. It is turned on and off there, for everyone. */
@Composable
private fun HaAutomationCard(a: HaAutomation) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    HearthCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(a.name, style = HearthType.Title.copy(color = if (a.enabled && a.available) HearthColors.Text else HearthColors.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Toggle(a.enabled, { on -> ui.run { g.home.setAutomation(a.id, on) } }, enabled = a.available, label = a.name)
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill("Home Assistant", Tone.INFO, icon = Logos.or("Home Assistant", "house"))
            Spacer(Modifier.width(12.dp))
            Text(
                when {
                    !a.available -> tr("Không phản hồi", "Unavailable")
                    a.lastRunMs == null -> tr("Chưa chạy lần nào", "Never run")
                    else -> tr("Chạy ${ago(a.lastRunMs!!, lang)}", "Ran ${ago(a.lastRunMs!!, lang)}")
                },
                Modifier.weight(1f), style = HearthType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            HButton(tr("Chạy ngay", "Run now"), { ui.run(lang.t("Đã chạy “${a.name}”", "Ran “${a.name}”")) { g.home.runThing(a.id) } }, enabled = a.available, compact = true)
        }
    }
}

/** What an automation does, as an icon and a line. */
private fun doing(act: AutomationAction, cfg: HearthConfig, labeler: ViStepLabeler, lang: Language): Pair<String, String> = when (act) {
    is AutomationAction.RunScene -> cfg.scene(act.sceneId).let { s -> (s?.icon ?: "circle-alert") to if (s == null) lang.t("Cảnh này đã bị xóa", "That scene was deleted") else lang.t("Chạy cảnh ${s.name}", "Run ${s.name}") }
    is AutomationAction.RunSteps -> (act.steps.firstOrNull()?.let { stepIcon(it, cfg) } ?: "list-checks") to
        (act.steps.firstOrNull()?.let { s -> labeler.label(s) + ((s as? Step.If)?.then?.firstOrNull()?.let { lang.t(" thì ", " then ") + labeler.label(it) } ?: "") } ?: lang.t("Chưa có bước nào", "No steps yet")) + if (act.steps.size > 1) lang.t(" và ${act.steps.size - 1} bước nữa", " and ${act.steps.size - 1} more") else ""
    is AutomationAction.Alert -> "bell-ring" to lang.t("Báo “${act.title}”", "Alert “${act.title}”")
}

@Composable
private fun RuleLine(word: String, icon: String, text: String, tint: Color?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, tint, 36.dp)
        Spacer(Modifier.width(12.dp))
        Text(word, style = HearthType.Small, modifier = Modifier.width(40.dp))
        Text(text, style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal fun ShellState.editAutomation(a: Automation?) {
    sheet = SheetRequest(760.dp) { close -> AutomationEditor(a ?: Automation("auto_" + System.currentTimeMillis(), "", trigger = Trigger.Sun(SunEvent.SUNSET), action = AutomationAction.RunSteps(emptyList())), a == null, close) }
}

/** What can set an automation off, in the order people look for it. */
@Composable
private fun TriggerChips(cfg: HearthConfig, t: Trigger?, set: (Trigger) -> Unit) {
    val lang = LocalLang.current
    val g = LocalGraph.current
    val link by g.home.link.state()
    val people by produceState(emptyList<HomeThing>(), link) { if (link == Link.CONNECTED) g.home.things().onSuccess { l -> value = l.filter { it.domain == "person" && it.state != "unknown" } } }
    val ha = t as? Trigger.HaState
    ChipGroup(tr("Thời gian", "Time")) {
        Chip(tr("Đến giờ", "At a time"), t is Trigger.Time, { set(Trigger.Time(18 * 60)) }, icon = "clock")
        Chip(tr("Hoàng hôn", "Sunset"), (t as? Trigger.Sun)?.event == SunEvent.SUNSET, { set(Trigger.Sun(SunEvent.SUNSET)) }, icon = "sunset")
        Chip(tr("Bình minh", "Sunrise"), (t as? Trigger.Sun)?.event == SunEvent.SUNRISE, { set(Trigger.Sun(SunEvent.SUNRISE)) }, icon = "sunrise")
    }
    ChipGroup(tr("Người và nhà", "People and home")) {
        people.forEach { p ->
            listOf(StateOp.IS, StateOp.IS_NOT).forEach { op ->
                val x = Trigger.HaState(p.id, p.name, op, "home")
                Chip(triggerText(x, lang, cfg), ha?.entityId == p.id && ha.op == op && ha.value == "home", { set(x) }, icon = if (op == StateOp.IS) "house" else "log-out")
            }
        }
        cfg.devices.firstOrNull { isToggleable(it.type) }?.let { d -> Chip(tr("Thiết bị bật, tắt", "Device turns on or off"), t is Trigger.DeviceSwitched, { set(Trigger.DeviceSwitched(d.id)) }, icon = "power") }
        if (cfg.devices.isNotEmpty()) Chip(tr("Thiết bị mất kết nối", "Device offline"), t is Trigger.DeviceOffline, { set(Trigger.DeviceOffline(cfg.devices.first().id)) }, icon = "wifi-off")
        cfg.devices.firstOrNull { it.type == DeviceType.CAMERA }?.let { c -> Chip(tr("Camera thấy người", "Camera sees a person"), t is Trigger.PersonDetected, { set(Trigger.PersonDetected(c.id)) }, icon = "scan-face") }
        Chip(tr("Cảm biến hoặc trạng thái khác", "Another sensor or state"), ha != null && !(ha.value == "home" && people.any { it.id == ha.entityId }), { set(Trigger.HaState("", "", StateOp.IS, "")) }, icon = "activity")
    }
    ChipGroup("PC") {
        Chip(tr("PC bật", "PC turns on"), t == Trigger.PcPowerChanged(true), { set(Trigger.PcPowerChanged(true)) }, icon = "monitor")
        Chip(tr("PC tắt", "PC turns off"), t == Trigger.PcPowerChanged(false), { set(Trigger.PcPowerChanged(false)) }, icon = "monitor-off")
        Chip(tr("Mở, đóng app", "App opens or closes"), t is Trigger.PcAppChanged, { set(Trigger.PcAppChanged("", "")) }, icon = "app-window")
    }
    ChipGroup(tr("Tablet và mạng", "Tablet and network")) {
        Chip(tr("Pin tablet", "Tablet battery"), t is Trigger.TabletBattery, { set(Trigger.TabletBattery()) }, icon = "battery-medium")
        Chip(tr("Cắm, rút sạc", "Charger"), t is Trigger.TabletCharging, { set(Trigger.TabletCharging()) }, icon = "battery-charging")
        Chip(tr("Không ai chạm tablet", "Tablet untouched"), t is Trigger.TabletIdle, { set(Trigger.TabletIdle(30)) }, icon = "tablet-smartphone")
        Chip(tr("Mất Internet", "Internet down"), t is Trigger.InternetDown, { set(Trigger.InternetDown(2)) }, icon = "globe")
        Chip(tr("Có Internet lại", "Internet back"), t is Trigger.InternetBack, { set(Trigger.InternetBack) }, icon = "globe")
        if (cfg.services.isNotEmpty()) Chip(tr("Dịch vụ ngừng", "Service down"), t is Trigger.ServiceDown, { set(Trigger.ServiceDown(cfg.services.first().id)) }, icon = "server")
    }
}

@Composable
private fun ChipGroup(title: String, chips: @Composable () -> Unit) {
    Text(title, style = HearthType.Tiny, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
    ChipFlow(chips)
}

/** Which entity, and what it has to become. Numbers get above and below, everything else its usual states. */
@Composable
private fun HaTriggerEditor(t: Trigger.HaState, set: (Trigger) -> Unit) {
    val lang = LocalLang.current
    val domain = t.entityId.substringBefore('.')
    if (t.entityId.isNotEmpty()) {
        if (t.op == StateOp.ABOVE || t.op == StateOp.BELOW) {
            Pick(listOf(StateOp.ABOVE, StateOp.BELOW), t.op, { if (it == StateOp.ABOVE) lang.t("Lên trên", "Rises above") else lang.t("Xuống dưới", "Falls below") }) { set(t.copy(op = it)) }
            Spacer(Modifier.height(12.dp))
            Field(tr("Mức của ${t.name}", "Level of ${t.name}"), t.value, { set(t.copy(value = it)) }, number = true, key = t.entityId, autosave = false)
        } else {
            Pick(listOf(StateOp.IS, StateOp.IS_NOT), t.op, { if (it == StateOp.IS) lang.t("Chuyển thành", "Becomes") else lang.t("Không còn là", "Is no longer") }) { set(t.copy(op = it)) }
            Spacer(Modifier.height(12.dp))
            val usual = if (domain == "person" || domain == "device_tracker") listOf("home", "not_home") else if (domain in onOff) listOf("on", "off") else emptyList()
            if (usual.isNotEmpty()) Pick(usual, t.value, { stateWord(t.entityId, it, lang).replaceFirstChar { c -> c.uppercase() } }) { set(t.copy(value = it)) }
            else Field(tr("Trạng thái của ${t.name}", "State of ${t.name}"), t.value, { set(t.copy(value = it)) }, key = t.entityId, autosave = false)
        }
        Spacer(Modifier.height(16.dp))
    }
    ThingPicker(tr("Chọn từ Home Assistant", "Pick from Home Assistant"), HomeThing(t.entityId, t.name, "").takeIf { t.entityId.isNotEmpty() }, { it.domain !in pointless }) { x ->
        // Tapping the one already picked must not put its level back to the start.
        if (x.id == t.entityId) return@ThingPicker
        val start = when (x.domain) { "person", "device_tracker" -> "home"; in onOff -> "on"; else -> x.state.takeUnless { it == "unknown" || it == "unavailable" }.orEmpty() }
        set(Trigger.HaState(x.id, x.name, if (x.number != null || x.unit != null) StateOp.ABOVE else StateOp.IS, start))
    }
}

private val onOff = setOf("binary_sensor", "switch", "light", "fan", "input_boolean", "automation", "script", "humidifier", "siren")
/** Their state is only the time they were last used, or nothing at all. */
private val pointless = setOf("scene", "button", "input_button", "notify", "update", "event", "stt", "tts", "conversation", "image", "ai_task")

/** A trigger that still needs an app, an entity or a value can't be saved. */
private fun ready(t: Trigger) = when (t) {
    is Trigger.PcAppChanged -> t.appId.isNotEmpty()
    is Trigger.HaState -> t.entityId.isNotEmpty() && t.value.isNotBlank() && (t.op == StateOp.IS || t.op == StateOp.IS_NOT || t.value.trim().replace(',', '.').toDoubleOrNull() != null)
    else -> true
}

/** The details of the trigger that was picked: which time, which device, how long. */
@Composable
private fun TriggerSettings(cfg: HearthConfig, t: Trigger, set: (Trigger) -> Unit) {
    val lang = LocalLang.current
    when (t) {
        is Trigger.Time -> {
            fun by(n: Int) = set(t.copy(minuteOfDay = (t.minuteOfDay + n).mod(1440)))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) { Stepper("%02d".format(t.minuteOfDay / 60), { by(-60) }, { by(60) }, label = tr("Giờ", "Hour")); Stepper("%02d".format(t.minuteOfDay % 60), { by(-5) }, { by(5) }, label = tr("Phút", "Minute")) }
            Spacer(Modifier.height(12.dp))
            DayPicker(t.days, true) { set(t.copy(days = it)) }
        }
        is Trigger.Sun -> Stepper(when {
            t.offsetMin == 0 -> if (t.event == SunEvent.SUNSET) tr("Đúng lúc hoàng hôn", "Right at sunset") else tr("Đúng lúc bình minh", "Right at sunrise")
            t.offsetMin < 0 -> tr("Trước ${-t.offsetMin} phút", "${-t.offsetMin} min before")
            else -> tr("Sau ${t.offsetMin} phút", "${t.offsetMin} min after")
        }, { set(t.copy(offsetMin = (t.offsetMin - 15).coerceAtLeast(-180))) }, { set(t.copy(offsetMin = (t.offsetMin + 15).coerceAtMost(180))) }, label = tr("Sớm hoặc muộn hơn", "Earlier or later"))
        is Trigger.InternetDown -> Pick(listOf(1, 2, 5, 10), t.forMin, { lang.t("$it phút", "$it min") }) { set(t.copy(forMin = it)) }
        is Trigger.TabletIdle -> Pick(listOf(10, 30, 60, 120), t.minutes, { lang.t("$it phút", "$it min") }) { set(t.copy(minutes = it)) }
        is Trigger.DeviceOffline -> Pick(cfg.devices, cfg.device(t.deviceId), { it.name }) { set(t.copy(deviceId = it.id)) }
        is Trigger.PersonDetected -> Pick(cfg.devices.filter { it.type == DeviceType.CAMERA }, cfg.device(t.cameraDeviceId), { it.name }) { set(t.copy(cameraDeviceId = it.id)) }
        is Trigger.ServiceDown -> Pick(cfg.services, cfg.services.firstOrNull { it.id == t.serviceId }, { it.name }) { set(t.copy(serviceId = it.id)) }
        is Trigger.PcAppChanged -> {
            Pick(listOf(true, false), t.opened, { if (it) lang.t("Vừa mở", "Opens") else lang.t("Vừa đóng", "Closes") }) { set(t.copy(opened = it)) }
            Spacer(Modifier.height(14.dp))
            PcAppPicker(tr("App trên PC", "App on the PC"), PcApp(t.appId, t.name).takeIf { t.appId.isNotEmpty() }) { set(t.copy(appId = it.id, name = it.name)) }
        }
        is Trigger.DeviceSwitched -> {
            Pick(listOf(true, false), t.on, { if (it) lang.t("Vừa bật", "Turns on") else lang.t("Vừa tắt", "Turns off") }) { set(t.copy(on = it)) }
            Spacer(Modifier.height(12.dp))
            Pick(cfg.devices.filter { isToggleable(it.type) }, cfg.device(t.deviceId), { it.name }) { set(t.copy(deviceId = it.id)) }
        }
        is Trigger.TabletBattery -> {
            Pick(listOf(true, false), t.below, { if (it) lang.t("Xuống tới", "Falls to") else lang.t("Lên tới", "Reaches") }) { set(Trigger.TabletBattery(if (it) 20 else 80, it)) }
            Spacer(Modifier.height(12.dp))
            Pick(if (t.below) listOf(10, 15, 20, 30, 40, 50) else listOf(60, 70, 80, 90, 95, 100), t.percent, { "$it%" }) { set(t.copy(percent = it)) }
        }
        is Trigger.TabletCharging -> Pick(listOf(true, false), t.charging, { if (it) lang.t("Vừa cắm sạc", "Starts charging") else lang.t("Ngừng sạc", "Stops charging") }) { set(Trigger.TabletCharging(it)) }
        is Trigger.HaState -> HaTriggerEditor(t) { set(it) }
        is Trigger.PcPowerChanged, is Trigger.InternetBack -> Unit
    }
}

private enum class AutomationPage { WHEN, DO }

/** One of the things an automation can do, on the second page. */
@Composable
private fun RowScope.Choice(icon: String, name: String, sub: String, tint: Color, selected: Boolean, onClick: () -> Unit) =
    RowTile(icon, name, Modifier.weight(1f).height(68.dp), sub = sub, tint = tint, on = selected, onClick = onClick)

/** What was chosen on a page, with a way back to the whole list. */
@Composable
private fun Picked(icon: String, text: String, tint: Color, change: () -> Unit) {
    Row(Modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, tint, 44.dp)
        Spacer(Modifier.width(14.dp))
        Text(text, style = HearthType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(14.dp))
        HButton(tr("Đổi", "Change"), change, icon = "pencil", compact = true)
    }
}

/** Two pages, like a phone's: first when it runs, then what it does. What was picked folds away to one line, so its details get the room. */
@Composable
private fun ColumnScope.AutomationEditor(initial: Automation, isNew: Boolean, close: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val labeler = remember { ViStepLabeler { g.config.config.value } }
    var a by remember { mutableStateOf(initial) }
    var page by remember { mutableStateOf(AutomationPage.WHEN) }
    var whenPicked by remember { mutableStateOf(!isNew) }
    var choosingWhen by remember { mutableStateOf(isNew) }
    var doPicked by remember { mutableStateOf(!isNew) }
    var choosingDo by remember { mutableStateOf(isNew) }
    // Its own steps stay here while a scene or an alert is tried instead.
    var own by remember { mutableStateOf((initial.action as? AutomationAction.RunSteps)?.steps.orEmpty()) }
    var ownAlert by remember { mutableStateOf(initial.action as? AutomationAction.Alert ?: AutomationAction.Alert("")) }
    // Kept while a step is edited in its place, so coming back finds the page where it was.
    val scrolls = AutomationPage.entries.associateWith { rememberScrollState() }
    // The step being edited, which takes over the sheet. The place after the last one is a new step.
    var editing by remember { mutableStateOf<Int?>(null) }
    val t = a.trigger
    val act = a.action
    val dirty = a != initial || (isNew && (whenPicked || doPicked))
    fun steps(l: List<Step>) { own = l; a = a.copy(action = AutomationAction.RunSteps(l)) }
    editing?.let { i ->
        StepEditor(own.getOrNull(i), { editing = null }, inForm = true, keep = dirty, place = a.name.ifBlank { if (isNew) lang.t("Tự động hóa mới", "New automation") else initial.name }) { st -> steps(own.put(i, st)) }
        return
    }
    val whenText = if (whenPicked && ready(t)) triggerText(t, lang, cfg) else ""
    val doText = if (!doPicked) "" else when (act) {
        is AutomationAction.RunScene -> cfg.scene(act.sceneId)?.let { lang.t("chạy ${it.name}", "run ${it.name}") }.orEmpty()
        is AutomationAction.Alert -> lang.t("báo cho tôi", "alert me")
        is AutomationAction.RunSteps -> act.steps.firstOrNull { it !is Step.If }?.let { labeler.label(it) } ?: act.steps.firstOrNull()?.let { labeler.label(it) }.orEmpty()
    }
    // Named after both pages, so two sunset rules don't get the same name.
    val autoName = listOf(whenText, doText).filter { it.isNotEmpty() }.joinToString(": ")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (isNew) tr("Tự động hóa mới", "New automation") else tr("Sửa tự động hóa", "Edit automation"), style = HearthType.Title, modifier = Modifier.weight(1f))
        if (!isNew) HButton(tr("Xóa", "Delete"), { close(); val old = g.config.config.value.automations; val at = old.indexOfFirst { it.id == a.id }; ui.change(g, lang.t("Đã xóa ${initial.name}", "${initial.name} deleted"), undo = { c -> old.getOrNull(at)?.let { c.copy(automations = c.automations.putBack(it, at)) } ?: c }) { c -> c.copy(automations = c.automations.filterNot { it.id == a.id }) } }, icon = "trash", style = ButtonStyle.DANGER, compact = true)
    }
    Spacer(Modifier.height(14.dp))
    Segmented(listOf(AutomationPage.WHEN to tr("1. Khi nào", "1. When"), AutomationPage.DO to tr("2. Làm gì", "2. Do what")), page, { page = it }, Modifier.fillMaxWidth(), fill = true)
    Spacer(Modifier.height(14.dp))
    key(page) {
        val scroll = scrolls.getValue(page)
        // The same height on both pages, so the buttons stay where they are.
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).height(430.dp).fadeEnd(scroll).verticalScroll(scroll)) {
            if (page == AutomationPage.WHEN) {
                if (choosingWhen) TriggerChips(cfg, t.takeIf { whenPicked }) {
                    // The one already picked keeps its time, device or level instead of starting over.
                    if (!(whenPicked && it::class == t::class)) a = a.copy(trigger = it)
                    whenPicked = true; choosingWhen = false
                }
                else {
                    Picked(triggerIcon(t), when {
                        ready(t) -> triggerText(t, lang, cfg)
                        t is Trigger.PcAppChanged -> tr("Mở, đóng app trên PC", "App opens or closes on the PC")
                        else -> tr("Cảm biến hoặc trạng thái khác", "Another sensor or state")
                    }, HearthColors.Sky) { choosingWhen = true }
                    TriggerSettings(cfg, t) { a = a.copy(trigger = it) }
                    Heading(tr("Chỉ khi (không bắt buộc)", "Only when (optional)"))
                    ConditionChips(cfg, a.conditions, more = true) { a = a.copy(conditions = it) }
                }
            } else {
                if (whenText.isNotEmpty()) { RuleLine(tr("Khi", "When"), triggerIcon(t), whenText, HearthColors.Sky); Spacer(Modifier.height(14.dp)) }
                if (choosingDo) {
                    fun pick(x: AutomationAction) { a = a.copy(action = x); doPicked = true; choosingDo = false }
                    val chosen = act.takeIf { doPicked }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Choice(
                            "list-checks", if (own.isEmpty()) tr("Nhóm hành động mới", "New group of actions") else tr("Nhóm hành động riêng", "Its own actions"),
                            if (own.isEmpty()) tr("Tự chọn từng bước, có cả Nếu", "Pick each step, ifs too") else tr("${own.size} bước", "${own.size} steps"), HearthColors.Mint, chosen is AutomationAction.RunSteps,
                        ) {
                            pick(AutomationAction.RunSteps(own))
                            if (own.isEmpty()) editing = 0
                        }
                        Choice("bell-ring", tr("Báo cho tôi", "Alert me"), tr("Hiện thông báo trên tablet", "Shows a notification on the tablet"), HearthColors.Amber, chosen is AutomationAction.Alert) {
                            pick(ownAlert)
                        }
                    }
                    if (cfg.scenes.isNotEmpty()) Heading(tr("Cảnh đã tạo", "Scenes you made"))
                    cfg.scenes.chunked(2).forEach { pair ->
                        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { s -> Choice(s.icon, s.name, tr("${s.steps.size} bước", "${s.steps.size} steps"), s.tint.color(), (chosen as? AutomationAction.RunScene)?.sceneId == s.id) { pick(AutomationAction.RunScene(s.id)) } }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else {
                    Picked(if (act is AutomationAction.RunSteps) "list-checks" else doing(act, cfg, labeler, lang).first, when (act) {
                        is AutomationAction.RunSteps -> tr("Nhóm hành động riêng", "Its own actions")
                        is AutomationAction.Alert -> tr("Báo cho tôi", "Alert me")
                        is AutomationAction.RunScene -> doing(act, cfg, labeler, lang).second
                    }, HearthColors.Mint) { choosingDo = true }
                    when (act) {
                        is AutomationAction.RunSteps -> StepDraft(act.steps, ::steps) { editing = it ?: own.size }
                        is AutomationAction.Alert -> Field(tr("Nội dung báo", "Alert text"), act.title, { ownAlert = act.copy(title = it); a = a.copy(action = ownAlert) }, hint = whenText, key = a.id, autosave = false)
                        is AutomationAction.RunScene -> cfg.scene(act.sceneId)?.let { s ->
                            Text(s.steps.joinToString(", ") { labeler.label(it) }.ifEmpty { tr("Cảnh này chưa có bước nào", "This scene has no steps yet") }, style = HearthType.Small, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(12.dp))
                            // There is no step that runs a scene, so adding one copies the scene's steps in to sit beside it.
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                HButton(tr("Thêm bước", "Add a step"), { steps(s.steps); editing = s.steps.size }, icon = "plus", compact = true)
                                Spacer(Modifier.width(14.dp))
                                Text(tr("Chép các bước của cảnh vào đây để thêm, bớt. Sửa cảnh về sau không đổi tự động hóa này.", "Copies the scene's steps here to add to. Later changes to the scene won't change this automation."), style = HearthType.Tiny, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Field(tr("Tên (để trống thì lấy theo trang Khi nào)", "Name (left empty, it's named after the When page)"), a.name, { a = a.copy(name = it) }, hint = autoName, key = a.id, autosave = false)
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    val noWhen = when {
        !whenPicked -> tr("Chọn khi nào thì chạy", "Pick when it runs")
        !ready(t) -> tr("Chọn cho xong trang Khi nào", "Finish the When page first")
        else -> null
    }
    if (isNew && page == AutomationPage.WHEN) SaveBar(dirty, noWhen == null, tr("Tiếp", "Next"), { page = AutomationPage.DO }, close, isNew = true, problem = noWhen, icon = "arrow-right")
    else {
        val problem = noWhen ?: when {
            !doPicked -> tr("Chọn việc để làm", "Pick something to do")
            act is AutomationAction.RunSteps && act.steps.isEmpty() -> if (page == AutomationPage.DO) tr("Thêm ít nhất một bước", "Add at least one step") else tr("Thêm ít nhất một bước ở trang Làm gì", "Add at least one step on the second page")
            act is AutomationAction.RunScene && cfg.scene(act.sceneId) == null -> tr("Cảnh này đã bị xóa, chọn việc khác ở trang Làm gì", "That scene was deleted, pick something else on the second page")
            else -> null
        }
        SaveBar(dirty, problem == null, if (isNew) tr("Tạo tự động hóa", "Create automation") else tr("Lưu", "Save"), {
            // What was left empty is named after the trigger.
            val done = a.copy(name = a.name.trim().ifEmpty { autoName }, action = if (act is AutomationAction.Alert && act.title.isBlank()) act.copy(title = whenText) else act)
            ui.save(g, lang.t("Đã lưu “${done.name}”", "“${done.name}” saved")) { c -> c.copy(automations = if (c.automations.any { it.id == a.id }) c.automations.map { if (it.id == a.id) done else it } else c.automations + done) }
            close()
        }, close, isNew = isNew, problem = problem)
    }
    Spacer(Modifier.height(8.dp))
}
