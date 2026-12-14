package dev.hearth.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hearth.app.AppGraph
import dev.hearth.app.ViStepLabeler
import dev.hearth.model.AlertLevel
import dev.hearth.model.Automation
import dev.hearth.model.AutomationAction
import dev.hearth.model.Condition
import dev.hearth.model.Device
import dev.hearth.domain.DeviceWords
import dev.hearth.model.ControlKind
import dev.hearth.model.DeviceCommand
import dev.hearth.model.FanLevels
import dev.hearth.model.DeviceSource
import dev.hearth.model.DeviceState
import dev.hearth.model.DeviceType
import dev.hearth.model.HearthConfig
import dev.hearth.model.Language
import dev.hearth.domain.MediaCmd
import dev.hearth.model.HomeThing
import dev.hearth.model.Link
import dev.hearth.model.PcApp
import dev.hearth.model.StateOp
import dev.hearth.model.PcPowerAction
import dev.hearth.model.Scene
import dev.hearth.model.Schedule
import dev.hearth.model.Step
import dev.hearth.model.SunEvent
import dev.hearth.model.Tint
import dev.hearth.model.Trigger
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthShapeTile
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.color

private const val AUTOMATIONS_PAGE = 2

@Composable
fun ScenesScreen() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val state = rememberSectionPager(Section.SCENES, 3)
    HearthPager(
        listOf(tr("Các bước", "Steps"), tr("Lịch và giao diện", "Schedule and look"), tr("Tự động", "Automations")), state = state,
        prevLabel = tr("Trang trước", "Previous page"), nextLabel = tr("Trang sau", "Next page"),
        end = {
            if (state.currentPage == AUTOMATIONS_PAGE) HButton(tr("Tự động mới", "New automation"), { shell.editAutomation(g, lang, null) }, icon = "plus", compact = true)
        },
    ) { p ->
        if (p == AUTOMATIONS_PAGE) AutomationsPage()
        else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
            val cfg by g.config.config.state()
            val scene = cfg.scene(shell.sceneId.orEmpty()) ?: cfg.scenes.firstOrNull()
            if (cfg.scenes.isNotEmpty()) SceneList(scene?.id, Modifier.width(292.dp).fillMaxHeight())
            when {
                scene == null -> HearthCard(Modifier.weight(1f).fillMaxHeight()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Unreachable(tr("Chưa có cảnh nào", "No scenes yet"), tr("Một cảnh chạy nhiều việc theo thứ tự: bật PC, chỉnh đèn, mở ứng dụng.", "A scene runs several things in order: turn on the PC, set the lights, open apps."), tr("Tạo cảnh", "Create a scene"), { shell.newScene(g, lang) }, icon = "wand-sparkles", actionIcon = "plus", primary = true)
                    }
                }
                p == 0 -> SceneSteps(scene, Modifier.weight(1f).fillMaxHeight())
                else -> SceneSettings(scene, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

private fun ShellState.newScene(g: AppGraph, lang: Language) {
    val id = "scene_" + System.currentTimeMillis()
    g.scope.launchUpdate(g) { it.copy(scenes = it.scenes + Scene(id, lang.t("Cảnh mới", "New scene"))) }
    sceneId = id
    pages[Section.SCENES] = 1
}

/** Edits the newest copy of a scene, so quick taps never overwrite each other. */
private fun AppGraph.editScene(id: String, f: (Scene) -> Scene) = scope.launchUpdate(this) { c -> c.editScene(id, f) }
private fun HearthConfig.editScene(id: String, f: (Scene) -> Scene) = copy(scenes = scenes.map { if (it.id == id) f(it) else it })

@Composable
private fun SceneList(selected: String?, m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val run by g.scenes.current.state()
    HearthCard(m, padding = PaddingValues(HearthDims.PadSmall)) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(cfg.scenes, key = { it.id }) { s ->
                val running = run?.sceneId == s.id && run?.finished == false
                RowTile(
                    s.icon, s.name, Modifier.fillMaxWidth().height(68.dp), sub = if (running) tr("Đang chạy…", "Running…") else scheduleText(s.schedule, lang) ?: tr("${s.steps.size} bước", "${s.steps.size} steps"),
                    tint = s.tint.color(), selected = s.id == selected, on = running, onClick = { shell.sceneId = s.id },
                    trailing = { IconButtonH("play", { if (!running) g.scenes.run(s) }, size = 40.dp, bare = true, tint = HearthColors.Muted, contentDescription = tr("Chạy ${s.name}", "Run ${s.name}")) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        HButton(tr("Cảnh mới", "New scene"), { shell.newScene(g, lang) }, Modifier.fillMaxWidth(), icon = "plus")
    }
}

// ---------- Steps ----------

private fun stepIcon(s: Step, cfg: HearthConfig) = when (s) {
    is Step.PcPower -> when (s.action) { PcPowerAction.SLEEP -> "moon"; PcPowerAction.LOCK -> "lock"; PcPowerAction.SCREEN_OFF -> "monitor-off"; else -> "power" }
    is Step.DeviceSet -> cfg.device(s.deviceId)?.type?.icon() ?: "circle-alert"
    is Step.OpenOnPc -> cfg.launch.firstOrNull { it.id == s.launchId }?.icon ?: "app-window"
    is Step.OpenApp -> "app-window"
    is Step.CloseApp -> "x"
    is Step.OpenLink -> "link"
    is Step.PcKeys, is Step.PcText -> "keyboard"
    is Step.PcMedia -> "music"
    is Step.HaRun -> thingIcon(s.entityId)
    is Step.Notice -> "bell-ring"
    is Step.RunAction -> cfg.action(s.actionId)?.icon ?: "zap"
    is Step.Delay -> "timer"
    is Step.PcVolume -> "volume-2"
    is Step.TabletBrightness -> "sun-medium"
    is Step.If -> "git-branch"
}

@Composable
private fun SceneSteps(scene: Scene, m: Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val run by g.scenes.current.state()
    val running = run?.sceneId == scene.id && run?.finished == false
    val labeler = remember { ViStepLabeler { g.config.config.value } }
    fun steps(f: (MutableList<Step>) -> Unit) = g.editScene(scene.id) { it.copy(steps = it.steps.toMutableList().also(f)) }
    /** Moves the step that was tapped. A second tap that lands after it has moved does nothing. */
    fun move(i: Int, st: Step, to: Int) = steps { if (it.getOrNull(i) == st && to in it.indices) it.add(to, it.removeAt(i)) }
    fun edit(i: Int?) {
        shell.sheet = SheetRequest(720.dp) { close ->
            val old = i?.let { scene.steps.getOrNull(it) }
            StepEditor(old, close) { st ->
                ui.save(g, if (i == null) lang.t("Đã thêm bước vào “${scene.name}”", "Step added to “${scene.name}”") else lang.t("Đã lưu bước", "Step saved")) { c ->
                    val now = c.scene(scene.id)?.steps
                    // Undo may have moved the step since the form opened.
                    val at = if (i == null || now == null || now.getOrNull(i) == old) i else now.indexOf(old)
                    if (now == null || at == -1) null
                    else c.editScene(scene.id) { s -> s.copy(steps = s.steps.toMutableList().also { if (at == null) it.add(st) else it[at] = st }) }
                }
            }
        }
    }
    HearthCard(m) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(scene.icon, scene.tint.color(), 48.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(scene.name, style = HearthType.Big, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tr("${scene.steps.size} bước, chạy từ trên xuống", "${scene.steps.size} steps, top to bottom"), style = HearthType.Small)
            }
            IconButtonH("copy", {
                val id = "scene_" + System.currentTimeMillis()
                ui.change(g, lang.t("Đã nhân đôi cảnh", "Scene duplicated"), undo = { c -> c.copy(scenes = c.scenes.filterNot { it.id == id }) }) { c -> c.copy(scenes = c.scenes + scene.copy(id = id, name = lang.t("${scene.name} (bản sao)", "${scene.name} (copy)"), schedule = scene.schedule?.copy(enabled = false))) }
                shell.sceneId = id
            }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Nhân đôi cảnh", "Duplicate scene"))
            IconButtonH("trash", {
                shell.sceneId = null
                val at = g.config.config.value.scenes.indexOfFirst { it.id == scene.id }
                ui.change(g, lang.t("Đã xóa cảnh ${scene.name}", "${scene.name} deleted"), undo = { c -> c.copy(scenes = c.scenes.putBack(scene, at)) }) { c -> c.copy(scenes = c.scenes.filterNot { it.id == scene.id }) }
            }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Xóa cảnh", "Delete scene"))
        }
        Spacer(Modifier.height(16.dp))
        if (scene.steps.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Unreachable(tr("Cảnh này chưa làm gì", "This scene does nothing yet"), tr("Thêm bước đầu tiên, ví dụ bật đèn bàn.", "Add the first step, such as turning on the desk lamp."), tr("Thêm bước", "Add a step"), { edit(null) }, icon = "list-checks", actionIcon = "plus")
        }
        else LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(scene.steps) { i, st ->
                Row(
                    Modifier.fillMaxWidth().height(52.dp).pressable({ edit(i) }, shape = HearthShapeSmall).clip(HearthShapeSmall).background(HearthColors.Card2).border(1.dp, HearthColors.Border, HearthShapeSmall).padding(start = 14.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${i + 1}", style = HearthType.Small, modifier = Modifier.width(24.dp))
                    HIcon(stepIcon(st, cfg), tint = HearthColors.Muted, size = 18.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(labeler.label(st), style = HearthType.Label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButtonH("chevron-up", { move(i, st, i - 1) }, enabled = i > 0, bare = true, tint = HearthColors.Muted, contentDescription = tr("Đưa lên", "Move up"))
                    IconButtonH("chevron-down", { move(i, st, i + 1) }, enabled = i < scene.steps.lastIndex, bare = true, tint = HearthColors.Muted, contentDescription = tr("Đưa xuống", "Move down"))
                    IconButtonH("x", {
                        // Nothing to remove when a second quick tap lands on a step that has already gone.
                        if (g.config.config.value.scene(scene.id)?.steps?.getOrNull(i) == st) ui.change(
                            g, lang.t("Đã bỏ một bước", "Step removed"),
                            undo = { c -> c.editScene(scene.id) { s -> s.copy(steps = s.steps.toMutableList().also { it.add(i.coerceAtMost(it.size), st) }) } },
                        ) { c -> c.editScene(scene.id) { s -> if (s.steps.getOrNull(i) == st) s.copy(steps = s.steps.filterIndexed { j, _ -> j != i }) else s } }
                    }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Bỏ bước", "Remove step"))
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HButton(if (running) tr("Đang chạy…", "Running…") else tr("Chạy ngay", "Run now"), { g.scenes.run(scene) }, icon = "play", style = ButtonStyle.PRIMARY, enabled = !running && scene.steps.isNotEmpty())
            HButton(tr("Thêm bước", "Add a step"), { edit(null) }, icon = "plus")
            Spacer(Modifier.weight(1f))
            Text(tr("Lỗi thì chạy tiếp", "Keep going on errors"), style = HearthType.Small)
            Toggle(scene.skipOnFail, { g.editScene(scene.id) { s -> s.copy(skipOnFail = it) } }, label = tr("Lỗi thì chạy tiếp", "Keep going on errors"))
        }
    }
}

private enum class StepKind(val icon: String, val vi: String, val en: String) {
    DEVICE("lightbulb", "Thiết bị", "Device"), PC("power", "Nguồn PC", "PC power"), OPEN("app-window", "Mở trên PC", "Open on PC"),
    CLOSE("x", "Đóng trên PC", "Close on PC"),
    VOLUME("volume-2", "Âm lượng PC", "PC volume"), ACTION("zap", "Nút bấm", "Button"), DELAY("timer", "Chờ", "Wait"), BRIGHTNESS("sun-medium", "Độ sáng tablet", "Tablet brightness"),
    CUSTOM("sparkles", "Tùy chỉnh", "Custom"),
}

private fun kindOf(s: Step?) = when (s) {
    is Step.PcPower -> StepKind.PC
    is Step.OpenOnPc, is Step.OpenApp -> StepKind.OPEN
    is Step.CloseApp -> StepKind.CLOSE
    is Step.PcVolume -> StepKind.VOLUME
    is Step.RunAction -> StepKind.ACTION
    is Step.Delay -> StepKind.DELAY
    is Step.TabletBrightness -> StepKind.BRIGHTNESS
    is Step.OpenLink, is Step.PcKeys, is Step.PcText, is Step.PcMedia, is Step.HaRun, is Step.Notice, is Step.If -> StepKind.CUSTOM
    is Step.DeviceSet, null -> StepKind.DEVICE
}

/** What to do, with what, and how much: three choices, then save. */
@Composable
private fun ColumnScope.StepEditor(initial: Step?, close: () -> Unit, onSave: (Step) -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val states by g.home.devices.state()
    var kind by remember { mutableStateOf(kindOf(initial)) }
    var step by remember { mutableStateOf(initial) }
    Text(if (initial == null) tr("Thêm bước", "Add a step") else tr("Sửa bước", "Edit step"), style = HearthType.Title)
    Spacer(Modifier.height(14.dp))
    ChipFlow { StepKind.entries.forEach { k -> Chip(lang.t(k.vi, k.en), kind == k, { if (kind != k) { kind = k; step = null } }, icon = k.icon) } }
    Spacer(Modifier.height(18.dp))
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 420.dp).fadeEnd(scroll).verticalScroll(scroll)) {
        when (kind) {
            StepKind.DEVICE -> {
                val cur = step as? Step.DeviceSet
                val usable = cfg.devices.filter { it.type != DeviceType.SENSOR && it.type != DeviceType.CAMERA && it.type != DeviceType.PHONE }
                if (usable.isEmpty()) Text(tr("Chưa có thiết bị nào. Thêm ở Tablet, trang Phòng và thiết bị.", "No devices yet. Add them in Tablet, on the Rooms and devices page."), style = HearthType.Small)
                ChipFlow { usable.forEach { d -> Chip(d.name, cur?.deviceId == d.id, { step = Step.DeviceSet(d.id, defaultCommand(d)) }, icon = d.icon()) } }
                cur?.let { c -> cfg.device(c.deviceId)?.let { d ->
                    Spacer(Modifier.height(18.dp)); Divider(); Spacer(Modifier.height(14.dp))
                    CommandEditor(d, states[d.id], c.command) { step = c.copy(command = it) }
                } }
            }
            StepKind.PC -> {
                val names = mapOf(
                    PcPowerAction.ON to lang.t("Bật", "Turn on"), PcPowerAction.SLEEP to lang.t("Ngủ", "Sleep"), PcPowerAction.LOCK to lang.t("Khóa", "Lock"), PcPowerAction.SCREEN_OFF to lang.t("Tắt màn hình", "Screen off"),
                    PcPowerAction.SHUTDOWN to lang.t("Tắt máy", "Shut down"), PcPowerAction.RESTART to lang.t("Khởi động lại", "Restart"),
                )
                ChipFlow { names.forEach { (a, n) -> Chip(n, (step as? Step.PcPower)?.action == a, { step = Step.PcPower(a) }) } }
            }
            StepKind.OPEN -> {
                if (cfg.launch.isNotEmpty()) {
                    Text(tr("Trong Mở nhanh", "Quick launch"), style = HearthType.Small); Spacer(Modifier.height(8.dp))
                    ChipFlow { cfg.launch.forEach { l -> Chip(l.name, (step as? Step.OpenOnPc)?.launchId == l.id, { step = Step.OpenOnPc(l.id) }, icon = l.icon) } }
                    Spacer(Modifier.height(18.dp))
                }
                PcAppPicker(tr("Mọi app trên PC", "Every app on the PC"), (step as? Step.OpenApp)?.let { PcApp(it.appId, it.name) }) { step = Step.OpenApp(it.id, it.name) }
            }
            StepKind.CLOSE -> {
                Text(tr("Đóng như khi bấm nút X. App đang có việc chưa lưu sẽ hỏi trên PC, không bị tắt ngang.", "Closes it the way its X button does. An app with unsaved work asks on the PC first."), style = HearthType.Small)
                Spacer(Modifier.height(12.dp))
                PcAppPicker(tr("Tìm app", "Find an app"), (step as? Step.CloseApp)?.let { PcApp(it.appId, it.name) }) { step = Step.CloseApp(it.id, it.name) }
            }
            StepKind.ACTION -> if (cfg.actions.isEmpty()) Text(tr("Chưa có nút nào. Tạo ở mục Nút bấm.", "No buttons yet. Create one in Actions."), style = HearthType.Small)
                else ChipFlow { cfg.actions.forEach { a -> Chip(a.name, (step as? Step.RunAction)?.actionId == a.id, { step = Step.RunAction(a.id) }, icon = a.icon) } }
            StepKind.DELAY -> Pick(listOf(1, 2, 3, 5, 10, 30, 60, 120), (step as? Step.Delay)?.seconds, { lang.t("$it giây", "$it s") }) { step = Step.Delay(it) }
            StepKind.VOLUME -> Amount((step as? Step.PcVolume)?.level, tr("Âm lượng", "Volume")) { step = Step.PcVolume(it) }
            StepKind.BRIGHTNESS -> Amount((step as? Step.TabletBrightness)?.percent, tr("Độ sáng", "Brightness")) { step = Step.TabletBrightness(it) }
            StepKind.CUSTOM -> CustomStep(step) { step = it }
        }
    }
    Spacer(Modifier.height(18.dp))
    val dirty = step != null && step != initial
    SaveBar(dirty, step != null, if (initial == null) tr("Thêm vào cảnh", "Add to scene") else tr("Lưu bước", "Save step"), { step?.let { onSave(it) }; close() }, close, isNew = initial == null, problem = tr("Chọn một việc để làm", "Pick something to do"))
    Spacer(Modifier.height(8.dp))
}

private enum class CustomKind(val icon: String, val vi: String, val en: String) {
    LINK("link", "Mở link trên PC", "Open a link on the PC"), KEYS("keyboard", "Nhấn phím trên PC", "Press keys on the PC"), TEXT("file-text", "Gõ chữ trên PC", "Type on the PC"),
    MEDIA("music", "Điều khiển nhạc", "Control music"), HA("house", "Home Assistant", "Home Assistant"), NOTICE("bell-ring", "Báo trên tablet", "Notify on the tablet"),
}

private fun customOf(s: Step?) = when (s) {
    is Step.PcKeys -> CustomKind.KEYS
    is Step.PcText -> CustomKind.TEXT
    is Step.PcMedia -> CustomKind.MEDIA
    is Step.HaRun -> CustomKind.HA
    is Step.Notice -> CustomKind.NOTICE
    else -> CustomKind.LINK
}

private val keyCombos = listOf("Win+D", "Alt+Tab", "Alt+F4", "Ctrl+S", "Ctrl+W", "Ctrl+Shift+Esc", "F5", "F11", "Esc", "Enter", "Space")

/** The steps that take something written or picked by hand. [set] gets null while there is nothing to save yet. */
@Composable
private fun CustomStep(step: Step?, set: (Step?) -> Unit) {
    val lang = LocalLang.current
    var kind by remember { mutableStateOf(customOf(step)) }
    ChipFlow { CustomKind.entries.forEach { k -> Chip(lang.t(k.vi, k.en), kind == k, { if (kind != k) { kind = k; set(null) } }, icon = k.icon) } }
    Spacer(Modifier.height(16.dp)); Divider(); Spacer(Modifier.height(16.dp))
    when (kind) {
        CustomKind.LINK -> Field(tr("Địa chỉ web", "Web address"), (step as? Step.OpenLink)?.url.orEmpty(), { set(webAddress(it)?.let { u -> Step.OpenLink(u) }) }, hint = "youtube.com", key = kind, autosave = false,
            error = { if (it.isBlank() || webAddress(it) != null) null else lang.t("Không phải địa chỉ web", "Not a web address") })
        CustomKind.KEYS -> {
            val combo = (step as? Step.PcKeys)?.combo
            var picks by remember { mutableIntStateOf(0) }
            Pick(keyCombos, combo, { it }) { picks++; set(Step.PcKeys(it)) }
            Spacer(Modifier.height(14.dp))
            // The box keeps its own text while it's typed in, and starts empty again when a chip is picked instead.
            Field(tr("Hoặc tổ hợp khác", "Or another combination"), combo?.takeIf { it !in keyCombos }.orEmpty(), { set(it.trim().takeIf { c -> unknownKey(c) == null && c.isNotEmpty() }?.let { c -> Step.PcKeys(c) }) }, hint = "Ctrl+Shift+S", key = picks, autosave = false,
                error = { t -> unknownKey(t.trim())?.let { lang.t("Không biết phím “$it”", "Unknown key “$it”") } })
            Spacer(Modifier.height(10.dp))
            Text(tr("Phím đi tới cửa sổ đang ở trước trên PC.", "The keys go to the window in front on the PC."), style = HearthType.Small)
        }
        CustomKind.TEXT -> {
            Field(tr("Nội dung", "Text"), (step as? Step.PcText)?.text.orEmpty(), { set(it.takeIf { t -> t.isNotBlank() }?.let { t -> Step.PcText(t) }) }, key = kind, autosave = false, lines = 3)
            Spacer(Modifier.height(10.dp))
            Text(tr("Gõ vào cửa sổ đang ở trước trên PC. Đừng để mật khẩu ở đây: nội dung này nằm trong file sao lưu.", "Typed into the window in front on the PC. Keep passwords out: this text is part of the backup file."), style = HearthType.Small)
        }
        CustomKind.MEDIA -> {
            val names = mapOf(MediaCmd.PLAY_PAUSE to lang.t("Phát hoặc dừng", "Play or pause"), MediaCmd.NEXT to lang.t("Bài tiếp theo", "Next track"), MediaCmd.PREV to lang.t("Bài trước", "Previous track"), MediaCmd.STOP to lang.t("Dừng hẳn", "Stop"))
            Pick(names.keys.toList(), (step as? Step.PcMedia)?.cmd, { names.getValue(it) }) { set(Step.PcMedia(it)) }
        }
        CustomKind.HA -> {
            val cur = step as? Step.HaRun
            // A notification without text can't be saved, so the one that was picked is kept here.
            var picked by remember { mutableStateOf(cur?.let { HomeThing(it.entityId, it.name, "") }) }
            var message by remember { mutableStateOf(cur?.message.orEmpty()) }
            fun give() = set(picked?.let { p -> if (p.domain != "notify") Step.HaRun(p.id, p.name) else message.takeIf { it.isNotBlank() }?.let { Step.HaRun(p.id, p.name, it) } })
            picked?.takeIf { it.domain == "notify" }?.let { p ->
                Field(tr("Nội dung nhắn tới ${p.name}", "Message to ${p.name}"), message, { message = it; give() })
                Spacer(Modifier.height(14.dp))
            }
            ThingPicker(tr("Script, cảnh, nút hoặc nơi nhận thông báo", "Script, scene, button or notification target"), picked, { it.runnable }) { picked = it; give() }
        }
        CustomKind.NOTICE -> Field(tr("Nội dung báo", "Notification text"), (step as? Step.Notice)?.text.orEmpty(), { set(it.takeIf { t -> t.isNotBlank() }?.let { t -> Step.Notice(t) }) }, key = kind, autosave = false)
    }
}

private val keyNames = setOf(
    "ctrl", "control", "shift", "alt", "win", "esc", "escape", "enter", "tab", "space", "backspace", "delete", "del", "up", "down", "left", "right",
    "home", "end", "pageup", "pagedown", "printscreen", "volumeup", "volumedown", "mute",
)

/** The first part of a combination that the agent doesn't know, or null when it knows them all. */
internal fun unknownKey(combo: String): String? = combo.split('+').map { it.trim() }.filter { it.isNotEmpty() }.firstOrNull { k ->
    val low = k.lowercase()
    !(low in keyNames || (k.length == 1 && (low[0] in 'a'..'z' || k[0] in '0'..'9')) || (low[0] == 'f' && low.drop(1).toIntOrNull() in 1..24))
}

/** What was typed as a web address, with https added when it was left out. Null when it can't be one. */
internal fun webAddress(typed: String): String? {
    val t = typed.trim()
    val full = if ("://" in t) t else "https://$t"
    val uri = runCatching { java.net.URI(full) }.getOrNull() ?: return null
    val host = uri.host ?: return null
    return full.takeIf { (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) && ('.' in host || host == "localhost") }
}

private fun thingIcon(id: String) = when (id.substringBefore('.')) {
    "person", "device_tracker" -> "scan-face"
    "notify" -> "bell-ring"
    "script", "automation" -> "workflow"
    "scene" -> "sparkles"
    "button", "input_button" -> "zap"
    "binary_sensor", "input_boolean", "switch" -> "power"
    "light" -> "lightbulb"
    "fan" -> "fan"
    "climate" -> "snowflake"
    "sensor" -> "activity"
    else -> "house"
}

/** Something from Home Assistant, read from it right now. */
@Composable
private fun ThingPicker(label: String, selected: HomeThing?, keep: (HomeThing) -> Boolean, onPick: (HomeThing) -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val link by g.home.link.state()
    var things by remember { mutableStateOf<List<HomeThing>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val up = link == Link.CONNECTED
    LaunchedEffect(up) {
        if (!up) return@LaunchedEffect
        problem = null
        g.home.things().onSuccess { l -> things = l.filter(keep) }.onFailure { problem = it.message ?: lang.t("Không đọc được Home Assistant", "Couldn't read Home Assistant") }
    }
    val list = things
    if (list == null) {
        if (selected != null) { ChipFlow { Chip(selected.name, true, {}, icon = thingIcon(selected.id)) }; Spacer(Modifier.height(10.dp)) }
        Text(if (!up) tr("Home Assistant chưa kết nối. Danh sách hiện ra khi nối lại.", "Home Assistant isn't connected. The list shows once it is.") else problem ?: tr("Đang đọc Home Assistant…", "Reading Home Assistant…"), style = HearthType.Small)
        return
    }
    SearchChips(label, tr("Gõ vài chữ để tìm", "Type a few letters to search"), list.sortedByDescending { it.id == selected?.id }, { it.name }, { it.id == selected?.id }, { thingIcon(it.id) }, null, onPick)
}

/** The apps of the PC, read from it right now: the open ones first, the rest by typing a few letters. */
@Composable
private fun PcAppPicker(label: String, selected: PcApp?, onPick: (PcApp) -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val pc by g.pc.state.state()
    var apps by remember { mutableStateOf<List<PcApp>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val blocked = pc.blocked(lang)
    LaunchedEffect(blocked == null) {
        if (blocked != null) return@LaunchedEffect
        problem = null
        g.pc.apps().onSuccess { apps = it }.onFailure { problem = it.message ?: lang.t("Không đọc được danh sách app", "Couldn't read the app list") }
    }
    fun same(a: PcApp) = selected != null && (a.id == selected.id || a.name.equals(selected.name, ignoreCase = true))
    val list = apps
    if (list == null) {
        // The app picked before still shows while the PC is off.
        if (selected != null) { ChipFlow { Chip(selected.name, true, {}, icon = "app-window") }; Spacer(Modifier.height(10.dp)) }
        Text(blocked?.let { tr("$it. Danh sách app hiện ra khi PC đã nối.", "$it. The apps show once it is connected.") } ?: problem ?: tr("Đang đọc app trên PC…", "Reading the PC's apps…"), style = HearthType.Small)
        return
    }
    SearchChips(
        label, tr("Gõ vài chữ, ví dụ: chrome", "Type a few letters, such as: chrome"), list.sortedByDescending { if (same(it)) 2 else if (it.running) 1 else 0 },
        { it.name }, ::same, { if (it.running) "circle-dot" else null }, tr("Dấu tròn: đang mở.", "A dot means open."), onPick,
    )
}

/** A long list to pick one thing from: the first few as chips, the rest by typing part of a name. */
@Composable
private fun <T> SearchChips(label: String, hint: String, items: List<T>, name: (T) -> String, selected: (T) -> Boolean, icon: (T) -> String?, legend: String?, onPick: (T) -> Unit) {
    var typed by remember { mutableStateOf("") }
    Field(label, typed, { typed = it }, hint = hint)
    Spacer(Modifier.height(12.dp))
    val words = fold(typed.trim()).split(' ').filter { it.isNotEmpty() }
    val found = items.filter { i -> val n = fold(name(i)); words.all { it in n } }
    ChipFlow { found.take(CHIPS_SHOWN).forEach { i -> Chip(name(i), selected(i), { onPick(i) }, icon = icon(i)) } }
    Spacer(Modifier.height(10.dp))
    val more = found.size - CHIPS_SHOWN
    val rest = when {
        found.isEmpty() -> tr("Không thấy mục nào tên “${typed.trim()}”.", "Nothing called “${typed.trim()}”.")
        more > 0 -> tr("Còn $more mục nữa, gõ tên để tìm.", "$more more, type a name to find them.")
        else -> null
    }
    Text(listOfNotNull(legend, rest).joinToString(" "), style = HearthType.Small)
}

private const val CHIPS_SHOWN = 24

@Composable
private fun ChipFlow(content: @Composable () -> Unit) =
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun <T> Pick(options: List<T>, value: T?, label: (T) -> String, onPick: (T) -> Unit) = ChipFlow { options.forEach { o -> Chip(label(o), o == value, { onPick(o) }) } }

@Composable
private fun Amount(value: Int?, label: String, onPick: (Int) -> Unit) {
    var v by remember { mutableStateOf((value ?: 50).toFloat()) }
    if (value == null) onPick(v.toInt())
    HSlider(v, { v = it; onPick(it.toInt()) }, label = label, color = HearthColors.Sky, range = 1f..100f, onDone = { v = it; onPick(it.toInt()) })
}

private fun defaultCommand(d: Device): DeviceCommand =
    if (d.type == DeviceType.SCENE_BUTTON) DeviceCommand.Press(d.buttons.firstOrNull()?.label.orEmpty()) else DeviceCommand.Power(true)

@Composable
private fun CommandEditor(d: Device, s: DeviceState?, cmd: DeviceCommand, set: (DeviceCommand) -> Unit) {
    if (d.type == DeviceType.SCENE_BUTTON) {
        if (d.buttons.isEmpty()) Text(tr("Thiết bị này chưa có nút nào.", "This device has no buttons yet."), style = HearthType.Small)
        Pick(d.buttons.map { it.label }, (cmd as? DeviceCommand.Press)?.buttonLabel, { it }) { set(DeviceCommand.Press(it)) }
        return
    }
    val plain = d.type == DeviceType.PLUG || s?.dimmable == false
    val lang = LocalLang.current
    val light = !plain && (d.type == DeviceType.LIGHT || d.type == DeviceType.STRIP)
    ChipFlow {
        Chip(tr("Bật", "Turn on"), cmd == DeviceCommand.Power(true), { set(DeviceCommand.Power(true)) })
        Chip(tr("Tắt", "Turn off"), cmd == DeviceCommand.Power(false), { set(DeviceCommand.Power(false)) })
        if (light) {
            Chip(tr("Đặt độ sáng", "Set brightness"), cmd is DeviceCommand.Brightness, { set(DeviceCommand.Brightness(60)) })
            Chip(tr("Đặt màu trắng", "Set white"), cmd is DeviceCommand.ColorTemp, { set(DeviceCommand.ColorTemp(4000)) })
        }
        if (d.type == DeviceType.FAN || d.type == DeviceType.PURIFIER) Chip(tr("Đặt tốc độ", "Set speed"), cmd is DeviceCommand.Speed, { set(s?.speedLevels?.let { FanLevels.speed((it + 1) / 2, it) } ?: DeviceCommand.Speed(50)) })
        if (d.type == DeviceType.CLIMATE) Chip(tr("Đặt nhiệt độ", "Set temperature"), cmd is DeviceCommand.Temperature, { set(DeviceCommand.Temperature(26.0)) })
        if (light) s?.effects.orEmpty().forEach { e -> Chip(e, cmd == DeviceCommand.Effect(e), { set(DeviceCommand.Effect(e)) }, icon = "sparkles") }
        val ac = d.type == DeviceType.CLIMATE
        s?.modes.orEmpty().forEach { m -> Chip(if (ac) DeviceWords.ac(m) else DeviceWords.mode(m, lang), cmd == DeviceCommand.Mode(m), { set(DeviceCommand.Mode(m)) }, icon = if (ac) DeviceWords.acIcon(m) else null) }
        s?.presets.orEmpty().forEach { m -> Chip("Preset ${DeviceWords.ac(m)}", cmd == DeviceCommand.Preset(m), { set(DeviceCommand.Preset(m)) }, icon = DeviceWords.acIcon(m)) }
        s?.fanModes.orEmpty().forEach { m -> Chip("Fan ${DeviceWords.ac(m)}", cmd == DeviceCommand.FanMode(m), { set(DeviceCommand.FanMode(m)) }, icon = "wind") }
        d.timers.forEach { b -> Chip(b.label, cmd == DeviceCommand.Press(b.label), { set(DeviceCommand.Press(b.label)) }, icon = "timer") }
        if (s?.oscillating != null) listOf(true, false).forEach { on -> Chip(if (on) tr("Bật đảo gió", "Swing on") else tr("Tắt đảo gió", "Swing off"), cmd == DeviceCommand.Oscillate(on), { set(DeviceCommand.Oscillate(on)) }) }
        s?.controls.orEmpty().forEach { c ->
            val light = c.kind == ControlKind.LIGHT
            val values = when (c.kind) { ControlKind.SWITCH, ControlKind.LIGHT, ControlKind.CHANNEL -> listOf("on", "off"); ControlKind.SELECT -> c.options; else -> emptyList() }
            values.forEach { v ->
                Chip("${if (c.kind == ControlKind.CHANNEL) c.name else DeviceWords.control(c.name, lang, light)}: ${c.labels.getOrNull(c.options.indexOf(v)) ?: DeviceWords.option(v, lang).lowercase()}", cmd is DeviceCommand.Control && cmd.entityId == c.entityId && cmd.value == v, { set(DeviceCommand.Control(c.entityId, v, c.name, c.labels.getOrNull(c.options.indexOf(v)))) })
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    when (cmd) {
        is DeviceCommand.Brightness -> HSlider(cmd.percent.toFloat(), { set(DeviceCommand.Brightness(it.toInt())) }, label = tr("Độ sáng", "Brightness"), color = HearthColors.Amber, range = 1f..100f, onDone = { set(DeviceCommand.Brightness(it.toInt())) })
        is DeviceCommand.Speed -> if (s?.speedLevels != null) LevelBars(cmd.level ?: FanLevels.level(cmd.percent, s.speedLevels!!), s.speedLevels!!, true, tr("Tốc độ", "Speed"), { set(FanLevels.speed(it, s.speedLevels!!)) })
        else HSlider(cmd.percent.toFloat(), { set(DeviceCommand.Speed(it.toInt())) }, label = tr("Tốc độ", "Speed"), color = HearthColors.Sky, range = 1f..100f, onDone = { set(DeviceCommand.Speed(it.toInt())) })
        is DeviceCommand.ColorTemp -> HSlider(cmd.kelvin.toFloat(), { set(DeviceCommand.ColorTemp(it.toInt())) }, label = tr("Ánh sáng trắng", "White light"), range = 2700f..6500f, format = { "${it.toInt()} K" },
            track = listOf(Color(0xFFFFB56B), Color(0xFFFFF1DC), Color(0xFFC9DDFF)), onDone = { set(DeviceCommand.ColorTemp(it.toInt())) })
        is DeviceCommand.Temperature -> Stepper("%.0f°".format(cmd.celsius), { set(DeviceCommand.Temperature((cmd.celsius - 1).coerceAtLeast(16.0))) }, { set(DeviceCommand.Temperature((cmd.celsius + 1).coerceAtMost(30.0))) })
        else -> Unit
    }
}

/** A value with minus and plus, for times and temperatures. */
@Composable
fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, label: String? = null) {
    val of = label?.let { " $it" }.orEmpty()
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (value.length > 3) 12.dp else 2.dp)) {
        IconButtonH("minus", onMinus, enabled = enabled, contentDescription = tr("Giảm", "Less") + of)
        Text(value, style = HearthType.Big.copy(color = if (enabled) HearthColors.Text else HearthColors.Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center), modifier = Modifier.widthIn(min = 48.dp), maxLines = 1)
        IconButtonH("plus", onPlus, enabled = enabled, contentDescription = tr("Tăng", "More") + of)
    }
}

// ---------- Schedule and look ----------

private val sceneIcons = listOf("sparkles", "briefcase", "gamepad-2", "film", "moon", "bed", "sunrise", "sunset", "music", "door-open", "utensils", "leaf", "flame", "rocket")

/** A grid of icons to pick from. */
@Composable
fun IconPicker(icons: List<String>, selected: String, onPick: (String) -> Unit, perRow: Int = 5) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        icons.chunked(perRow).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { ic ->
                    val on = ic == selected
                    Box(
                        Modifier.weight(1f).height(HearthDims.Touch).semantics { this.selected = on }.pressable({ onPick(ic) }, shape = HearthShapeSmall).clip(HearthShapeSmall)
                            .background(if (on) HearthColors.Card3 else HearthColors.Card2).border(1.dp, if (on) HearthColors.Text.copy(alpha = 0.7f) else HearthColors.Border, HearthShapeSmall),
                        contentAlignment = Alignment.Center,
                    ) { HIcon(ic, tint = if (on) HearthColors.Text else HearthColors.Muted, size = 18.dp, contentDescription = ic) }
                }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun TintPicker(selected: Tint, onPick: (Tint) -> Unit) {
    val names = mapOf(Tint.MINT to tr("Xanh bạc hà", "Mint"), Tint.SKY to tr("Xanh trời", "Sky"), Tint.AMBER to tr("Hổ phách", "Amber"), Tint.ROSE to tr("Hồng", "Rose"))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Tint.entries.forEach { t -> Swatch(t.color(), t == selected, { onPick(t) }, names.getValue(t), size = 48.dp) } }
}

/** Seven equal day buttons. */
@Composable
fun DayPicker(days: Set<Int>, enabled: Boolean, onChange: (Set<Int>) -> Unit) {
    val lang = LocalLang.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (1..7).forEach { d ->
            val on = d in days
            Box(
                Modifier.weight(1f).height(HearthDims.Touch).semantics { selected = on }.pressable({ onChange(if (on) days - d else days + d) }, enabled = enabled, shape = HearthShapeSmall).clip(HearthShapeSmall)
                    .background(if (on && enabled) HearthColors.Mint.copy(alpha = 0.14f) else HearthColors.Card2).border(1.dp, if (on && enabled) HearthColors.Mint.copy(alpha = 0.5f) else HearthColors.Border2, HearthShapeSmall),
                contentAlignment = Alignment.Center,
            ) { Text(dayShort(d, lang), style = HearthType.Small.copy(color = if (on && enabled) HearthColors.Mint else HearthColors.Muted), maxLines = 1) }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = HearthType.Small, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))

@Composable
private fun SceneSettings(scene: Scene, m: Modifier) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val sch = scene.schedule ?: Schedule(enabled = false)
    // Always edits the newest copy, so typing a name and flipping a switch never undo each other.
    fun edit(f: (Scene) -> Scene) = g.scope.launchUpdate(g) { c -> c.copy(scenes = c.scenes.map { if (it.id == scene.id) f(it) else it }) }
    fun set(f: (Schedule) -> Schedule) = edit { it.copy(schedule = f(it.schedule ?: Schedule(enabled = false))) }
    Row(m, horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("palette", tr("Giao diện", "Look"))
            Spacer(Modifier.height(16.dp))
            SceneTile(scene, Modifier.fillMaxWidth().height(68.dp))
            Spacer(Modifier.height(18.dp))
            Field(tr("Tên cảnh", "Scene name"), scene.name, { v -> edit { it.copy(name = v) } }, key = scene.id)
            Heading(tr("Biểu tượng", "Icon"))
            IconPicker(sceneIcons, scene.icon.let { if (it == "gamepad") "gamepad-2" else if (it == "door") "door-open" else it }, { v -> edit { it.copy(icon = v) } })
            Heading(tr("Màu", "Colour"))
            TintPicker(scene.tint) { v -> edit { it.copy(tint = v) } }
        }
        HearthCard(Modifier.weight(1.15f).fillMaxHeight()) {
            CardHeader("clock", tr("Tự chạy theo giờ", "Run on a schedule")) { Toggle(sch.enabled, { on -> set { it.copy(enabled = on) } }, label = tr("Tự chạy theo giờ", "Run on a schedule")) }
            Spacer(Modifier.height(16.dp))
            Segmented(listOf(null to tr("Giờ", "Time"), SunEvent.SUNRISE to tr("Bình minh", "Sunrise"), SunEvent.SUNSET to tr("Hoàng hôn", "Sunset")), sch.sun, { v -> set { it.copy(sun = v, enabled = true) } }, Modifier.fillMaxWidth(), fill = true)
            Spacer(Modifier.height(16.dp))
            if (sch.sun == null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                fun by(n: Int) = set { it.copy(minuteOfDay = (it.minuteOfDay + n).mod(1440), enabled = true) }
                Stepper("%02d".format(sch.minuteOfDay / 60), { by(-60) }, { by(60) }, enabled = sch.enabled)
                Text(":", style = HearthType.Big)
                Stepper("%02d".format(sch.minuteOfDay % 60), { by(-5) }, { by(5) }, enabled = sch.enabled)
            } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Sớm hoặc muộn hơn", "Earlier or later"), style = HearthType.Small, modifier = Modifier.weight(1f))
                Stepper("${if (sch.sunOffsetMin > 0) "+" else ""}${sch.sunOffsetMin}′", { set { it.copy(sunOffsetMin = (it.sunOffsetMin - 15).coerceAtLeast(-180)) } }, { set { it.copy(sunOffsetMin = (it.sunOffsetMin + 15).coerceAtMost(180)) } }, enabled = sch.enabled)
            }
            Spacer(Modifier.height(16.dp))
            DayPicker(sch.days, sch.enabled) { d -> set { it.copy(days = d) } }
            Heading(tr("Chỉ tự chạy khi", "Only run on schedule when"))
            ConditionChips(cfg, scene.conditions) { c -> edit { it.copy(conditions = c) } }
            Spacer(Modifier.weight(1f))
            Text(
                if (sch.enabled) tr("Lịch: ${scheduleText(sch, lang)}. Bấm chạy tay thì bỏ qua điều kiện.", "Schedule: ${scheduleText(sch, lang)}. Running it by hand skips the conditions.")
                else tr("Cảnh này chỉ chạy khi bấm.", "This scene only runs when you tap it."),
                style = HearthType.Small,
            )
        }
    }
}

@Composable
private fun ConditionChips(cfg: HearthConfig, list: List<Condition>, set: (List<Condition>) -> Unit) {
    val evening = Condition.TimeBetween(17 * 60, 2 * 60)
    val common = listOf(
        Condition.PcIs(true) to tr("PC đang bật", "PC is on"), Condition.PcIs(false) to tr("PC đang tắt", "PC is off"),
        Condition.AtHome(true) to tr("Tablet ở nhà", "Tablet is home"), Condition.InternetUp(true) to tr("Có Internet", "Internet is up"),
        evening to tr("Từ 17:00 đến 02:00", "17:00 to 02:00"),
    )
    val others = list.filter { c -> common.none { it.first == c } }.map { c ->
        c to when (c) {
            is Condition.TimeBetween -> tr("Từ ${minuteLabel(c.fromMinute)} đến ${minuteLabel(c.toMinute)}", "${minuteLabel(c.fromMinute)} to ${minuteLabel(c.toMinute)}")
            is Condition.DeviceIs -> (cfg.device(c.deviceId)?.name ?: c.deviceId) + if (c.on) tr(" đang bật", " is on") else tr(" đang tắt", " is off")
            else -> c.toString()
        }
    }
    ChipFlow {
        (common + others).forEach { (c, name) ->
            Chip(name, c in list, {
                // "PC on" and "PC off" can't both hold, so picking one drops the other.
                set(if (c in list) list - c else list.filterNot { c is Condition.PcIs && it is Condition.PcIs } + c)
            })
        }
    }
}

// ---------- Automations ----------

private fun triggerIcon(t: Trigger) = when (t) {
    is Trigger.Time -> "clock"
    is Trigger.Sun -> if (t.event == SunEvent.SUNSET) "sunset" else "sunrise"
    is Trigger.DeviceOffline -> "wifi-off"
    is Trigger.ServiceDown -> "server"
    is Trigger.PcPowerChanged -> "monitor"
    is Trigger.PersonDetected -> "scan-face"
    is Trigger.TabletIdle -> "tablet-smartphone"
    is Trigger.InternetDown, is Trigger.InternetBack -> "globe"
    is Trigger.PcAppChanged -> if (t.opened) "app-window" else "x"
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
private fun AutomationsPage() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    if (cfg.automations.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Unreachable(tr("Chưa có tự động nào", "No automations yet"), tr("Chọn một sự kiện và một việc để làm, ví dụ bật đèn cổng khi hoàng hôn.", "Pick an event and something to do, such as turning on the porch light at sunset."), tr("Tạo tự động", "Create one"), { shell.editAutomation(g, lang, null) }, icon = "workflow", actionIcon = "plus")
        }
        return
    }
    val labeler = remember { ViStepLabeler { g.config.config.value } }
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        items(cfg.automations, key = { it.id }) { a ->
            HearthCard(onClick = { shell.editAutomation(g, lang, a) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(a.name, style = HearthType.Title.copy(color = if (a.enabled) HearthColors.Text else HearthColors.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Toggle(a.enabled, { on -> g.scope.launchUpdate(g) { c -> c.copy(automations = c.automations.map { if (it.id == a.id) it.copy(enabled = on) else it }) } }, label = a.name)
                }
                Spacer(Modifier.height(14.dp))
                RuleLine(tr("Khi", "When"), triggerIcon(a.trigger), triggerText(a.trigger, lang, cfg), if (a.enabled) HearthColors.Sky else null)
                Box(Modifier.padding(start = 17.dp).width(1.dp).height(10.dp).background(HearthColors.Border2))
                val (icon, text) = when (val act = a.action) {
                    is AutomationAction.RunScene -> (cfg.scene(act.sceneId)?.icon ?: "wand-sparkles") to tr("Chạy cảnh ", "Run ") + (cfg.scene(act.sceneId)?.name ?: act.sceneId)
                    is AutomationAction.RunSteps -> (act.steps.firstOrNull()?.let { stepIcon(it, cfg) } ?: "list-checks") to (act.steps.firstOrNull()?.let { labeler.label(it) }.orEmpty() + if (act.steps.size > 1) tr(" và ${act.steps.size - 1} bước nữa", " and ${act.steps.size - 1} more") else "")
                    is AutomationAction.Alert -> "bell-ring" to tr("Báo “${act.title}”", "Alert “${act.title}”")
                }
                RuleLine(tr("Thì", "Then"), icon, text, if (a.enabled) HearthColors.Mint else null)
            }
        }
    }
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

private fun ShellState.editAutomation(g: AppGraph, lang: Language, a: Automation?) {
    sheet = SheetRequest(760.dp) { close -> AutomationEditor(a ?: Automation("auto_" + System.currentTimeMillis(), lang.t("Tự động mới", "New automation"), trigger = Trigger.Sun(SunEvent.SUNSET), action = AutomationAction.Alert("", AlertLevel.INFO)), a == null, close) }
}

/** What can set an automation off, in the order people look for it. */
@Composable
private fun TriggerChips(cfg: HearthConfig, t: Trigger, set: (Trigger) -> Unit) {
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

@Composable
private fun ColumnScope.AutomationEditor(initial: Automation, isNew: Boolean, close: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    var a by remember { mutableStateOf(initial) }
    val t = a.trigger
    val act = a.action
    // The whole list is long, so it folds away once something is picked and its settings get the room.
    var choosing by remember { mutableStateOf(isNew) }
    fun trig(x: Trigger) { a = a.copy(trigger = x) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (isNew) tr("Tự động mới", "New automation") else tr("Sửa tự động", "Edit automation"), style = HearthType.Title, modifier = Modifier.weight(1f))
        if (!isNew) HButton(tr("Xóa", "Delete"), { close(); val old = g.config.config.value.automations; val at = old.indexOfFirst { it.id == a.id }; ui.change(g, lang.t("Đã xóa ${a.name}", "${a.name} deleted"), undo = { c -> old.getOrNull(at)?.let { c.copy(automations = c.automations.putBack(it, at)) } ?: c }) { c -> c.copy(automations = c.automations.filterNot { it.id == a.id }) } }, icon = "trash", style = ButtonStyle.DANGER, compact = true)
    }
    Spacer(Modifier.height(14.dp))
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth().heightIn(max = 500.dp).fadeEnd(scroll).verticalScroll(scroll)) {
        Field(tr("Tên", "Name"), a.name, { a = a.copy(name = it) }, key = a.id, autosave = false)
        Heading(tr("Khi", "When"))
        if (choosing) TriggerChips(cfg, t) { trig(it); choosing = false }
        else Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(triggerIcon(t), HearthColors.Sky, 44.dp)
            Spacer(Modifier.width(14.dp))
            Text(when {
                ready(t) -> triggerText(t, lang, cfg)
                t is Trigger.PcAppChanged -> tr("Mở, đóng app trên PC", "App opens or closes on the PC")
                else -> tr("Cảm biến hoặc trạng thái khác", "Another sensor or state")
            }, style = HearthType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(14.dp))
            HButton(tr("Đổi", "Change"), { choosing = true }, icon = "list-checks", compact = true)
        }
        Spacer(Modifier.height(12.dp))
        when (t) {
            is Trigger.Time -> {
                fun by(n: Int) = trig(t.copy(minuteOfDay = (t.minuteOfDay + n).mod(1440)))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) { Stepper("%02d".format(t.minuteOfDay / 60), { by(-60) }, { by(60) }); Stepper("%02d".format(t.minuteOfDay % 60), { by(-5) }, { by(5) }) }
                Spacer(Modifier.height(12.dp))
                DayPicker(t.days, true) { trig(t.copy(days = it)) }
            }
            is Trigger.Sun -> Stepper(when {
                t.offsetMin == 0 -> if (t.event == SunEvent.SUNSET) tr("Đúng lúc hoàng hôn", "Right at sunset") else tr("Đúng lúc bình minh", "Right at sunrise")
                t.offsetMin < 0 -> tr("Trước ${-t.offsetMin} phút", "${-t.offsetMin} min before")
                else -> tr("Sau ${t.offsetMin} phút", "${t.offsetMin} min after")
            }, { trig(t.copy(offsetMin = (t.offsetMin - 15).coerceAtLeast(-180))) }, { trig(t.copy(offsetMin = (t.offsetMin + 15).coerceAtMost(180))) })
            is Trigger.InternetDown -> Pick(listOf(1, 2, 5, 10), t.forMin, { lang.t("$it phút", "$it min") }) { trig(t.copy(forMin = it)) }
            is Trigger.TabletIdle -> Pick(listOf(10, 30, 60, 120), t.minutes, { lang.t("$it phút", "$it min") }) { trig(t.copy(minutes = it)) }
            is Trigger.DeviceOffline -> Pick(cfg.devices, cfg.device(t.deviceId), { it.name }) { trig(t.copy(deviceId = it.id)) }
            is Trigger.PersonDetected -> Pick(cfg.devices.filter { it.type == DeviceType.CAMERA }, cfg.device(t.cameraDeviceId), { it.name }) { trig(t.copy(cameraDeviceId = it.id)) }
            is Trigger.ServiceDown -> Pick(cfg.services, cfg.services.firstOrNull { it.id == t.serviceId }, { it.name }) { trig(t.copy(serviceId = it.id)) }
            is Trigger.PcAppChanged -> {
                Pick(listOf(true, false), t.opened, { if (it) lang.t("Vừa mở", "Opens") else lang.t("Vừa đóng", "Closes") }) { trig(t.copy(opened = it)) }
                Spacer(Modifier.height(14.dp))
                PcAppPicker(tr("App trên PC", "App on the PC"), PcApp(t.appId, t.name).takeIf { t.appId.isNotEmpty() }) { trig(t.copy(appId = it.id, name = it.name)) }
            }
            is Trigger.DeviceSwitched -> {
                Pick(listOf(true, false), t.on, { if (it) lang.t("Vừa bật", "Turns on") else lang.t("Vừa tắt", "Turns off") }) { trig(t.copy(on = it)) }
                Spacer(Modifier.height(12.dp))
                Pick(cfg.devices.filter { isToggleable(it.type) }, cfg.device(t.deviceId), { it.name }) { trig(t.copy(deviceId = it.id)) }
            }
            is Trigger.TabletBattery -> {
                Pick(listOf(true, false), t.below, { if (it) lang.t("Xuống tới", "Falls to") else lang.t("Lên tới", "Reaches") }) { trig(Trigger.TabletBattery(if (it) 20 else 80, it)) }
                Spacer(Modifier.height(12.dp))
                Pick(if (t.below) listOf(10, 15, 20, 30, 40, 50) else listOf(60, 70, 80, 90, 95, 100), t.percent, { "$it%" }) { trig(t.copy(percent = it)) }
            }
            is Trigger.TabletCharging -> Pick(listOf(true, false), t.charging, { if (it) lang.t("Vừa cắm sạc", "Starts charging") else lang.t("Ngừng sạc", "Stops charging") }) { trig(Trigger.TabletCharging(it)) }
            is Trigger.HaState -> HaTriggerEditor(t) { trig(it) }
            is Trigger.PcPowerChanged, is Trigger.InternetBack -> Unit
        }
        Heading(tr("Thì", "Then"))
        ChipFlow {
            (initial.action as? AutomationAction.RunSteps)?.let { steps -> Chip(tr("Không đổi ${steps.steps.size} bước", "Keep its ${steps.steps.size} steps"), act is AutomationAction.RunSteps, { a = a.copy(action = steps) }, icon = "list-checks") }
            Chip(tr("Báo cho tôi", "Alert me"), act is AutomationAction.Alert, { if (act !is AutomationAction.Alert) a = a.copy(action = AutomationAction.Alert(a.name)) }, icon = "bell-ring")
            cfg.scenes.forEach { s -> Chip(tr("Chạy ${s.name}", "Run ${s.name}"), (act as? AutomationAction.RunScene)?.sceneId == s.id, { a = a.copy(action = AutomationAction.RunScene(s.id)) }, icon = s.icon) }
        }
        if (act is AutomationAction.Alert) { Spacer(Modifier.height(12.dp)); Field(tr("Nội dung báo", "Alert text"), act.title, { a = a.copy(action = act.copy(title = it)) }, key = a.id, autosave = false) }
        Heading(tr("Chỉ khi", "Only when"))
        ConditionChips(cfg, a.conditions) { a = a.copy(conditions = it) }
    }
    Spacer(Modifier.height(16.dp))
    val problem = when {
        a.name.isBlank() -> tr("Đặt tên trước khi lưu", "Give it a name first")
        isNew && choosing -> tr("Chọn khi nào thì chạy", "Pick when it runs")
        !ready(t) -> tr("Chọn cho xong phần Khi", "Finish the When part first")
        (act as? AutomationAction.Alert)?.title?.isBlank() == true -> tr("Điền nội dung báo ở phần Thì", "Write the alert text under Then")
        else -> null
    }
    SaveBar(a != initial, problem == null, if (isNew) tr("Tạo tự động", "Create automation") else tr("Lưu", "Save"), {
        ui.save(g, lang.t("Đã lưu “${a.name}”", "“${a.name}” saved")) { c -> c.copy(automations = if (c.automations.any { it.id == a.id }) c.automations.map { if (it.id == a.id) a else it } else c.automations + a) }
        close()
    }, close, isNew = isNew, problem = problem.orEmpty())
    Spacer(Modifier.height(8.dp))
}
