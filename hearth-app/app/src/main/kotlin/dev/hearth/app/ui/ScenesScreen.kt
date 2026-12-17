package dev.hearth.app.ui

import dev.hearth.ui.components.rememberCardListState
import dev.hearth.ui.components.cardScroll
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import dev.hearth.model.Condition
import dev.hearth.model.Device
import dev.hearth.domain.ConditionWords
import dev.hearth.model.Measure
import dev.hearth.model.measure
import dev.hearth.domain.DeviceWords
import dev.hearth.model.ControlKind
import dev.hearth.model.DeviceCommand
import dev.hearth.model.FanLevels
import dev.hearth.model.DeviceState
import dev.hearth.model.DeviceType
import dev.hearth.model.HearthConfig
import dev.hearth.model.Language
import dev.hearth.domain.MediaCmd
import dev.hearth.model.HomeThing
import dev.hearth.model.Link
import dev.hearth.model.PcApp
import dev.hearth.model.PcPowerAction
import dev.hearth.model.Scene
import dev.hearth.model.Schedule
import dev.hearth.model.Step
import dev.hearth.model.SunEvent
import dev.hearth.model.Tint
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.icons.Logos
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.color

private const val AUTOMATIONS_PAGE = 1

@Composable
fun ScenesScreen() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val state = rememberSectionPager(Section.SCENES, 2)
    HearthPager(
        listOf(tr("Cảnh", "Scenes"), tr("Tự động hóa", "Automations")), state = state,
        prevLabel = tr("Trang trước", "Previous page"), nextLabel = tr("Trang sau", "Next page"),
        end = {
            if (state.currentPage == AUTOMATIONS_PAGE) HButton(tr("Tự động hóa mới", "New automation"), { shell.editAutomation(null) }, icon = "plus", compact = true)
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
                else -> SceneSteps(scene, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

private fun ShellState.newScene(g: AppGraph, lang: Language) {
    val id = "scene_" + System.currentTimeMillis()
    val scene = Scene(id, lang.t("Cảnh mới", "New scene"))
    g.scope.launchUpdate(g) { it.copy(scenes = it.scenes + scene) }
    sceneId = id
    pages[Section.SCENES] = 0
    // Its steps are on the page behind; first give it a name and a look.
    editSceneLook(id)
}

/** Name, look and schedule of a scene, in a sheet over its steps. Changes save as they are made. */
internal fun ShellState.editSceneLook(id: String) { sheet = SheetRequest(1080.dp) { close -> SceneLookSheet(id, close) } }

@Composable
private fun ColumnScope.SceneLookSheet(id: String, close: () -> Unit) {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    // A new scene may not be saved yet when its sheet first draws; close only if it goes away after being seen.
    var seen by remember(id) { mutableStateOf(false) }
    val scene = cfg.scene(id)
    if (scene == null) { if (seen) LaunchedEffect(Unit) { close() }; return }
    if (!seen) SideEffect { seen = true }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Tên, giao diện và lịch", "Name, look and schedule"), style = HearthType.Title, modifier = Modifier.weight(1f))
        SaveBadge()
        Spacer(Modifier.width(10.dp))
        HButton(tr("Xong", "Done"), close, compact = true, style = ButtonStyle.TONAL)
    }
    Spacer(Modifier.height(14.dp))
    SceneSettings(scene, Modifier.fillMaxWidth().weight(1f, fill = false).height(620.dp))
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
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), state = rememberCardListState()) {
            items(cfg.scenes, key = { it.id }) { s ->
                val running = run?.sceneId == s.id && run?.finished == false
                RowTile(
                    s.icon, s.name, Modifier.fillMaxWidth().height(68.dp), sub = if (running) tr("Đang chạy…", "Running…") else scheduleText(s.schedule, lang) ?: tr("${s.steps.size} bước", "${s.steps.size} steps"),
                    tint = s.tint.color(), selected = s.id == selected, on = running, onClick = { shell.sceneId = s.id },
                    trailing = { IconButtonH("play", { if (!running) shell.runScene(g, s) }, size = 40.dp, bare = true, tint = HearthColors.Muted, contentDescription = tr("Chạy ${s.name}", "Run ${s.name}")) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        HButton(tr("Cảnh mới", "New scene"), { shell.newScene(g, lang) }, Modifier.fillMaxWidth(), icon = "plus")
    }
}

// ---------- Steps ----------

internal fun stepIcon(s: Step, cfg: HearthConfig) = when (s) {
    is Step.PcPower -> when (s.action) { PcPowerAction.SLEEP -> "moon"; PcPowerAction.LOCK -> "lock"; PcPowerAction.SCREEN_OFF -> "monitor-off"; else -> "power" }
    is Step.DeviceSet -> cfg.device(s.deviceId)?.type?.icon() ?: "circle-alert"
    is Step.OpenOnPc -> cfg.launch.firstOrNull { it.id == s.launchId }?.let { Logos.or(it.name, it.icon) } ?: "app-window"
    is Step.OpenApp -> Logos.or(s.name, "app-window")
    is Step.CloseApp -> "x"
    is Step.OpenLink -> "link"
    is Step.PcKeys, is Step.PcText -> "keyboard"
    is Step.PcMedia -> "music"
    is Step.HaRun -> thingIcon(s.entityId)
    is Step.Notice -> "bell-ring"
    is Step.RunAction -> cfg.action(s.actionId)?.let { Logos.or(it.name, it.icon) } ?: "zap"
    is Step.Delay -> "timer"
    is Step.PcVolume -> "volume-2"
    is Step.TabletBrightness -> "sun-medium"
    is Step.If -> "git-branch"
}

/** One step of a list: tap to change it, arrows to move it. An "if" says underneath what each of its sides does. */
@Composable
internal fun StepRow(i: Int, st: Step, last: Boolean, edit: () -> Unit, up: () -> Unit, down: () -> Unit, remove: () -> Unit, modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    val labeler = remember { ViStepLabeler { g.config.config.value } }
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).pressable(edit, shape = HearthShapeSmall).clip(HearthShapeSmall).background(HearthColors.Card2).border(1.dp, HearthColors.Border, HearthShapeSmall).padding(start = 14.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${i + 1}", style = HearthType.Small, modifier = Modifier.width(24.dp))
        HIcon(stepIcon(st, cfg), tint = HearthColors.Muted, size = 18.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = if (st is Step.If) 8.dp else 0.dp)) {
            Text(labeler.label(st), style = HearthType.Label, maxLines = if (st is Step.If) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (st is Step.If) {
                if (st.then.isNotEmpty()) Text(tr("Thì: ", "Then: ") + st.then.joinToString { labeler.label(it) }, style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (st.otherwise.isNotEmpty()) Text(tr("Không thì: ", "Otherwise: ") + st.otherwise.joinToString { labeler.label(it) }, style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButtonH("chevron-up", up, enabled = i > 0, bare = true, tint = HearthColors.Muted, contentDescription = tr("Đưa lên", "Move up"))
        IconButtonH("chevron-down", down, enabled = !last, bare = true, tint = HearthColors.Muted, contentDescription = tr("Đưa xuống", "Move down"))
        IconButtonH("x", remove, bare = true, tint = HearthColors.Muted, contentDescription = tr("Bỏ bước", "Remove step"))
    }
}

/** The steps of something that isn't saved yet: one side of an "if", or what an automation does itself. [edit] gets null for a new one. */
@Composable
internal fun StepDraft(steps: List<Step>, set: (List<Step>) -> Unit, edit: (Int?) -> Unit) {
    fun swap(i: Int, j: Int) = set(steps.toMutableList().also { it.add(j, it.removeAt(i)) })
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEachIndexed { i, st -> StepRow(i, st, i == steps.lastIndex, { edit(i) }, { swap(i, i - 1) }, { swap(i, i + 1) }, { set(steps.filterIndexed { j, _ -> j != i }) }) }
        HButton(tr("Thêm bước", "Add a step"), { edit(null) }, icon = "plus", compact = true)
    }
}

/** Puts [st] at [at], or at the end when there is nothing there yet. */
internal fun List<Step>.put(at: Int?, st: Step): List<Step> = if (at == null || at !in indices) this + st else mapIndexed { i, old -> if (i == at) st else old }

/** More than this and a scene that can't work keeps the tablet busy for too long. */
private const val MAX_RETRIES = 5

@Composable
private fun SceneSteps(scene: Scene, m: Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val run by g.scenes.current.state()
    val running = run?.sceneId == scene.id && run?.finished == false
    fun steps(f: (MutableList<Step>) -> Unit) = g.editScene(scene.id) { it.copy(steps = it.steps.toMutableList().also(f)) }
    /** Moves the step that was tapped. A second tap that lands after it has moved does nothing. */
    fun move(i: Int, st: Step, to: Int) = steps { if (it.getOrNull(i) == st && to in it.indices) it.add(to, it.removeAt(i)) }
    val list = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val labeler = remember { ViStepLabeler { g.config.config.value } }
    // While a step is dragged the list follows the finger here; the saved order changes once, when it is let go.
    var order by remember(scene.id) { mutableStateOf(scene.steps) }
    var dragged by remember(scene.id) { mutableStateOf<Int?>(null) }
    var from by remember(scene.id) { mutableIntStateOf(-1) }
    var dragY by remember(scene.id) { mutableFloatStateOf(0f) }
    val shown = if (dragged != null) order else scene.steps
    // The gesture below lives as long as the scene is shown, so it reads the steps as they are now, not as they were when it began.
    val steps by rememberUpdatedState(scene.steps)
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
            Spacer(Modifier.width(4.dp))
            // Padded inside the pressable, whose rounded clip would otherwise shave the first letters.
            Column(Modifier.weight(1f).pressable({ shell.editSceneLook(scene.id) }, shape = HearthShapeSmall).padding(horizontal = 10.dp, vertical = 4.dp)) {
                Text(scene.name, style = HearthType.Big, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // The schedule is shown, and changed, where the scene is.
                val when_ = scene.schedule?.takeIf { it.enabled }?.let { scheduleText(it, lang) }
                Text(
                    tr("${scene.steps.size} bước", "${scene.steps.size} steps") + " · " + (when_?.let { tr("tự chạy $it", "runs $it") } ?: tr("chỉ chạy khi bấm", "runs when tapped")),
                    style = HearthType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButtonH("palette", { shell.editSceneLook(scene.id) }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Tên, giao diện và lịch", "Name, look and schedule"))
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
        else LazyColumn(
            Modifier.weight(1f).fillMaxWidth().pointerInput(scene.id) {
                // Hold a step, then drag it to its new place. The arrows still do the same one place at a time.
                detectDragGesturesAfterLongPress(
                    onDragStart = { at ->
                        list.layoutInfo.visibleItemsInfo.firstOrNull { at.y.toInt() in it.offset until it.offset + it.size }?.let {
                            order = steps; from = it.index; dragged = it.index; dragY = 0f
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                    onDrag = { change, by ->
                        val d = dragged ?: return@detectDragGesturesAfterLongPress
                        change.consume()
                        dragY += by.y
                        val items = list.layoutInfo.visibleItemsInfo
                        val cur = items.firstOrNull { it.index == d } ?: return@detectDragGesturesAfterLongPress
                        val middle = (cur.offset + dragY + cur.size / 2f).toInt()
                        val over = items.firstOrNull { it.index != d && middle in it.offset until it.offset + it.size } ?: return@detectDragGesturesAfterLongPress
                        // It now sits where the one it passed was, so the finger's offset is counted from there.
                        val lands = if (over.index > d) over.offset + over.size - cur.size else over.offset
                        order = order.toMutableList().also { it.add(over.index, it.removeAt(d)) }
                        dragY -= lands - cur.offset
                        dragged = over.index
                    },
                    onDragEnd = {
                        val to = dragged
                        if (to != null && to != from && from >= 0) {
                            val st = steps.getOrNull(from)
                            val was = from
                            if (st != null) ui.change(g, lang.t("Đã chuyển “${labeler.label(st)}” lên bước ${to + 1}", "Moved “${labeler.label(st)}” to step ${to + 1}"),
                                undo = { c -> c.editScene(scene.id) { s -> if (s.steps.getOrNull(to) == st) s.copy(steps = s.steps.toMutableList().also { it.add(was, it.removeAt(to)) }) else s } },
                            ) { c -> c.editScene(scene.id) { s -> if (s.steps.getOrNull(was) == st) s.copy(steps = s.steps.toMutableList().also { it.add(to, it.removeAt(was)) }) else s } }
                        }
                        dragged = null; dragY = 0f; from = -1
                    },
                    onDragCancel = { dragged = null; dragY = 0f; from = -1 },
                )
            },
            // The list holds still while a step is carried, or it would take the finger's movement as a scroll.
            state = list, userScrollEnabled = dragged == null, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(shown) { i, st ->
                val lifted = dragged == i
                // Letting go of a held step isn't a tap on it: the release reaches the row before the list ends the drag.
                StepRow(i, st, i == shown.lastIndex, { if (dragged == null) edit(i) }, { move(i, st, i - 1) }, { move(i, st, i + 1) }, modifier = Modifier.zIndex(if (lifted) 1f else 0f).graphicsLayer {
                    if (lifted) { translationY = dragY; scaleX = 1.02f; scaleY = 1.02f; shadowElevation = 16f; alpha = 0.95f }
                }, remove = {
                    // Nothing to remove when a second quick tap lands on a step that has already gone.
                    if (g.config.config.value.scene(scene.id)?.steps?.getOrNull(i) == st) ui.change(
                        g, lang.t("Đã bỏ một bước", "Step removed"),
                        undo = { c -> c.editScene(scene.id) { s -> s.copy(steps = s.steps.toMutableList().also { it.add(i.coerceAtMost(it.size), st) }) } },
                    ) { c -> c.editScene(scene.id) { s -> if (s.steps.getOrNull(i) == st) s.copy(steps = s.steps.filterIndexed { j, _ -> j != i }) else s } }
                })
            }
        }
        Spacer(Modifier.height(14.dp))
        // The settings go to a line of their own when large text leaves no room beside the buttons.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            HButton(if (running) tr("Đang chạy…", "Running…") else tr("Chạy ngay", "Run now"), { shell.runScene(g, scene) }, icon = "play", style = ButtonStyle.PRIMARY, enabled = !running && scene.steps.isNotEmpty())
            HButton(tr("Thêm bước", "Add a step"), { edit(null) }, icon = "plus")
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Short, so both settings fit beside the buttons; the stepper says the rest to a screen reader.
                Text(tr("Thử lại", "Retry"), style = HearthType.Small)
                Stepper(
                    if (scene.retries == 0) tr("Không", "Off") else tr("${scene.retries} lần", "${scene.retries}×"),
                    { g.editScene(scene.id) { s -> s.copy(retries = (s.retries - 1).coerceAtLeast(0)) } },
                    { g.editScene(scene.id) { s -> s.copy(retries = (s.retries + 1).coerceAtMost(MAX_RETRIES)) } },
                    label = tr("Thử lại khi lỗi", "Retry on errors"),
                )
                Spacer(Modifier.width(8.dp))
                Text(tr("Lỗi thì chạy tiếp", "Keep going on errors"), style = HearthType.Small)
                Toggle(scene.skipOnFail, { g.editScene(scene.id) { s -> s.copy(skipOnFail = it) } }, label = tr("Lỗi thì chạy tiếp", "Keep going on errors"))
            }
        }
    }
}

private enum class StepKind(val icon: String, val vi: String, val en: String) {
    DEVICE("lightbulb", "Thiết bị", "Device"), PC("power", "Nguồn PC", "PC power"), OPEN("app-window", "Mở trên PC", "Open on PC"),
    CLOSE("x", "Đóng trên PC", "Close on PC"),
    VOLUME("volume-2", "Âm lượng PC", "PC volume"), ACTION("zap", "Nút bấm", "Button"), DELAY("timer", "Chờ", "Wait"), BRIGHTNESS("sun-medium", "Độ sáng tablet", "Tablet brightness"),
    IF("git-branch", "Nếu", "If"), CUSTOM("sparkles", "Tùy chỉnh", "Custom"),
}

private fun kindOf(s: Step?) = when (s) {
    is Step.PcPower -> StepKind.PC
    is Step.OpenOnPc, is Step.OpenApp -> StepKind.OPEN
    is Step.CloseApp -> StepKind.CLOSE
    is Step.PcVolume -> StepKind.VOLUME
    is Step.RunAction -> StepKind.ACTION
    is Step.Delay -> StepKind.DELAY
    is Step.TabletBrightness -> StepKind.BRIGHTNESS
    is Step.If -> StepKind.IF
    is Step.OpenLink, is Step.PcKeys, is Step.PcText, is Step.PcMedia, is Step.HaRun, is Step.Notice -> StepKind.CUSTOM
    is Step.DeviceSet, null -> StepKind.DEVICE
}

/**
 * What to do, with what, and how much: three choices, then save.
 * [inForm] is for one opened from another form in the same sheet: leaving it goes back there, and [keep] says that form has changes too.
 * An "if" inside an "if" can't be added here, only changed when it came from a backup, because the levels would be hard to follow.
 */
@Composable
internal fun ColumnScope.StepEditor(
    initial: Step?, close: () -> Unit, inForm: Boolean = false, keep: Boolean = false, insideIf: Boolean = false,
    /** Where this step goes, such as "New automation › If › Then", so three forms deep still says where. */
    place: String? = null,
    /** The save button of a new step, when "Add this step" doesn't say enough. */
    addLabel: String? = null,
    onSave: (Step) -> Unit,
) {
    val shell = LocalShell.current
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val states by g.home.devices.state()
    var kind by remember { mutableStateOf(kindOf(initial)) }
    var step by remember { mutableStateOf(initial) }
    // What was filled in for the other kinds, so a look at one of them costs nothing.
    val others = remember { mutableMapOf<StepKind, Step?>() }
    val scroll = rememberScrollState()
    val emptyIf = Step.If(emptyList())
    val dirty = step != null && step != initial && !(initial == null && step == emptyIf)
    if (inForm) BackHandler {
        if (dirty) shell.ask(lang.t("Bỏ bước này?", "Discard this step?"), lang.t("Bước đang sửa chưa được lưu.", "The step you're editing isn't saved."), lang.t("Bỏ thay đổi", "Discard"), hold = false) { close() } else close()
    }
    // A step of the "if" takes over the sheet while it's being edited. First: is it on the otherwise side, second: which one.
    var inner by remember { mutableStateOf<Pair<Boolean, Int?>?>(null) }
    val open = inner
    val iff = step as? Step.If
    if (open != null && iff != null) {
        val (otherwise, at) = open
        val side = if (otherwise) iff.otherwise else iff.then
        val sideName = if (otherwise) lang.t("Không thì", "Otherwise") else lang.t("Thì", "Then")
        StepEditor(
            at?.let { side.getOrNull(it) }, { inner = null }, inForm = true, keep = dirty || keep, insideIf = true,
            place = listOfNotNull(place, lang.t("Nếu", "If"), sideName).joinToString(" › "), addLabel = lang.t("Thêm vào $sideName", "Add to $sideName"),
        ) { st ->
            step = if (otherwise) iff.copy(otherwise = side.put(at, st)) else iff.copy(then = side.put(at, st))
        }
        return
    }
    if (place != null) Text(place, style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
    Text(when { initial != null -> tr("Sửa bước", "Edit step"); kind == StepKind.IF -> tr("Thêm bước Nếu", "Add an if"); else -> tr("Thêm bước", "Add a step") }, style = HearthType.Title)
    Spacer(Modifier.height(14.dp))
    ChipFlow { StepKind.entries.filter { it != StepKind.IF || !insideIf || initial is Step.If }.forEach { k ->
        Chip(lang.t(k.vi, k.en), kind == k, { if (kind != k) { others[kind] = step; kind = k; step = others[k] ?: emptyIf.takeIf { k == StepKind.IF } } }, icon = k.icon)
    } }
    Spacer(Modifier.height(18.dp))
    Column(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 220.dp, max = 420.dp).fadeEnd(scroll).cardScroll(scroll)) {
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
                    ChipFlow { cfg.launch.forEach { l -> Chip(l.name, (step as? Step.OpenOnPc)?.launchId == l.id, { step = Step.OpenOnPc(l.id) }, icon = Logos.or(l.name, l.icon)) } }
                    Spacer(Modifier.height(18.dp))
                }
                PcAppPicker(tr("Mọi app trên PC", "Every app on the PC"), (step as? Step.OpenApp)?.let { PcApp(it.appId, it.name) }) { step = Step.OpenApp(it.id, it.name) }
            }
            StepKind.CLOSE -> {
                Text(tr("Tắt hẳn app, như End task trong Task Manager, kể cả phần còn chạy dưới khay hệ thống. Việc chưa lưu trong app sẽ mất.", "Ends the app like Task Manager's End task, also what is left in the tray. Work it hasn't saved is lost."), style = HearthType.Small)
                Spacer(Modifier.height(12.dp))
                PcAppPicker(tr("Tìm app", "Find an app"), (step as? Step.CloseApp)?.let { PcApp(it.appId, it.name) }) { step = Step.CloseApp(it.id, it.name) }
            }
            StepKind.ACTION -> if (cfg.actions.isEmpty()) Text(tr("Chưa có nút nào. Tạo ở mục Nút bấm.", "No buttons yet. Create one in Actions."), style = HearthType.Small)
                else ChipFlow { cfg.actions.forEach { a -> Chip(a.name, (step as? Step.RunAction)?.actionId == a.id, { step = Step.RunAction(a.id) }, icon = Logos.or(a.name, a.icon)) } }
            StepKind.DELAY -> Pick(listOf(1, 2, 3, 5, 10, 30, 60, 120), (step as? Step.Delay)?.seconds, { lang.t("$it giây", "$it s") }) { step = Step.Delay(it) }
            StepKind.VOLUME -> Amount((step as? Step.PcVolume)?.level, tr("Âm lượng", "Volume")) { step = Step.PcVolume(it) }
            StepKind.BRIGHTNESS -> Amount((step as? Step.TabletBrightness)?.percent, tr("Độ sáng", "Brightness")) { step = Step.TabletBrightness(it) }
            StepKind.CUSTOM -> CustomStep(step) { step = it }
            StepKind.IF -> iff?.let { x ->
                Text(tr("Nếu tất cả điều này đúng", "If all of this is true"), style = HearthType.Small, modifier = Modifier.padding(bottom = 8.dp))
                ConditionChips(cfg, x.conditions, more = true) { step = x.copy(conditions = it) }
                Heading(tr("Thì", "Then"))
                StepDraft(x.then, { step = x.copy(then = it) }) { inner = false to it }
                Heading(tr("Không thì (không bắt buộc)", "Otherwise (optional)"))
                StepDraft(x.otherwise, { step = x.copy(otherwise = it) }) { inner = true to it }
            }
        }
    }
    Spacer(Modifier.height(18.dp))
    val problem = when {
        step == null -> tr("Chọn một việc để làm", "Pick something to do")
        iff != null && iff.conditions.isEmpty() -> tr("Chọn điều kiện cho Nếu", "Pick a condition for the if")
        iff != null && iff.then.isEmpty() && iff.otherwise.isEmpty() -> tr("Thêm việc để làm ở Thì hoặc Không thì", "Add something to do under Then or Otherwise")
        else -> null
    }
    SaveBar(
        dirty, problem == null, when { initial != null -> tr("Lưu bước", "Save step"); addLabel != null -> addLabel; inForm -> tr("Thêm bước này", "Add this step"); else -> tr("Thêm vào cảnh", "Add to scene") },
        { step?.let { onSave(it) }; close() }, close, isNew = initial == null, problem = problem, keep = keep,
    )
    Spacer(Modifier.height(8.dp))
}

private enum class CustomKind(val icon: String, val vi: String, val en: String) {
    LINK("link", "Mở link trên PC", "Open a link on the PC"), KEYS("keyboard", "Nhấn phím trên PC", "Press keys on the PC"), TEXT("file-text", "Gõ chữ trên PC", "Type on the PC"),
    MEDIA("music", "Điều khiển nhạc", "Control music"), HA("logo:home assistant", "Home Assistant", "Home Assistant"), NOTICE("bell-ring", "Báo trên tablet", "Notify on the tablet"),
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

internal fun thingIcon(id: String) = when (id.substringBefore('.')) {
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
internal fun ThingPicker(label: String, selected: HomeThing?, keep: (HomeThing) -> Boolean, onPick: (HomeThing) -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val link by g.home.link.state()
    var things by remember { mutableStateOf<List<HomeThing>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val up = link == Link.CONNECTED
    LaunchedEffect(up) {
        if (!up) return@LaunchedEffect
        problem = null
        g.home.things().onSuccess { l -> things = l.filter(keep) }.onFailure { problem = friendlyError(it, lang) }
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
internal fun PcAppPicker(label: String, selected: PcApp?, onPick: (PcApp) -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val pc by g.pc.state.state()
    var apps by remember { mutableStateOf<List<PcApp>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val blocked = pc.blocked(lang)
    LaunchedEffect(blocked == null) {
        if (blocked != null) return@LaunchedEffect
        problem = null
        g.pc.apps().onSuccess { apps = it }.onFailure { problem = friendlyError(it, lang) }
    }
    val list = apps
    // By name only when the id is gone: a web app can have the name of a real one.
    val known = list?.any { it.id == selected?.id } == true
    fun same(a: PcApp) = selected != null && (a.id == selected.id || (!known && a.name.equals(selected.name, ignoreCase = true)))
    if (list == null) {
        // The app picked before still shows while the PC is off.
        if (selected != null) { ChipFlow { Chip(selected.name, true, {}, icon = Logos.or(selected.name, "app-window")) }; Spacer(Modifier.height(10.dp)) }
        Text(blocked?.let { tr("$it. Danh sách app hiện ra khi PC đã nối.", "$it. The apps show once it is connected.") } ?: problem ?: tr("Đang đọc app trên PC…", "Reading the PC's apps…"), style = HearthType.Small)
        return
    }
    SearchChips(
        label, tr("Gõ vài chữ, ví dụ: chrome", "Type a few letters, such as: chrome"), list.sortedByDescending { if (same(it)) 2 else if (it.running) 1 else 0 },
        { (if (it.web) "${it.name} (web)" else it.name) + if (it.running) " •" else "" }, ::same, { Logos.or(it.name, "").ifEmpty { null } }, tr("Dấu •: đang mở. (web): app cài từ trình duyệt.", "A dot means open. (web) means installed from a browser."), onPick,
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
internal fun ChipFlow(content: @Composable () -> Unit) =
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
internal fun <T> Pick(options: List<T>, value: T?, label: (T) -> String, onPick: (T) -> Unit) = ChipFlow { options.forEach { o -> Chip(label(o), o == value, { onPick(o) }) } }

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
internal fun Heading(text: String) = Text(text, style = HearthType.Small, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))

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
                Stepper("%02d".format(sch.minuteOfDay / 60), { by(-60) }, { by(60) })
                Text(":", style = HearthType.Big)
                Stepper("%02d".format(sch.minuteOfDay % 60), { by(-5) }, { by(5) })
            } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Sớm hoặc muộn hơn", "Earlier or later"), style = HearthType.Small, modifier = Modifier.weight(1f))
                Stepper("${if (sch.sunOffsetMin > 0) "+" else ""}${sch.sunOffsetMin}′", { set { it.copy(sunOffsetMin = (it.sunOffsetMin - 15).coerceAtLeast(-180), enabled = true) } }, { set { it.copy(sunOffsetMin = (it.sunOffsetMin + 15).coerceAtMost(180), enabled = true) } })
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

/** Whether two conditions are about the same thing, so that picking one has to drop the other. */
private fun Condition.clashes(o: Condition) = when (this) {
    is Condition.PcIs -> o is Condition.PcIs
    is Condition.TimeBetween -> o is Condition.TimeBetween
    is Condition.DeviceIs -> o is Condition.DeviceIs && o.deviceId == deviceId
    is Condition.InternetUp -> o is Condition.InternetUp
    is Condition.AtHome -> o is Condition.AtHome
    // Above and below the same reading can stand together, to make a range.
    is Condition.ReadingIs -> o is Condition.ReadingIs && o.deviceId == deviceId && o.measure == measure && o.above == above
}

/** Where the number starts, and how far one tap moves it. */
private fun Measure.start() = when (this) { Measure.TEMPERATURE -> 28.0; Measure.HUMIDITY -> 70.0; Measure.PM25 -> 50.0 }
private fun Measure.step() = when (this) { Measure.TEMPERATURE -> 0.5; Measure.HUMIDITY -> 5.0; Measure.PM25 -> 5.0 }

/** [more] adds choosing a device and other hours, which need room to unfold. */
@Composable
internal fun ConditionChips(cfg: HearthConfig, list: List<Condition>, more: Boolean = false, set: (List<Condition>) -> Unit) {
    val lang = LocalLang.current
    val g = LocalGraph.current
    val states by g.home.devices.state()
    // Which measures some device reports, and which devices report each.
    val measured = Measure.entries.associateWith { m -> cfg.devices.filter { states[it.id]?.measure(m) != null } }.filterValues { it.isNotEmpty() }
    var unfolded by remember { mutableStateOf<String?>(null) }
    val common = listOf(Condition.PcIs(true), Condition.PcIs(false), Condition.AtHome(true), Condition.InternetUp(true), Condition.TimeBetween(17 * 60, 2 * 60))
    fun add(c: Condition) = set(list.filterNot { it.clashes(c) } + c)
    ChipFlow {
        (common + list.filter { it !in common }).forEach { c ->
            Chip(ConditionWords.text(c, cfg, lang).replaceFirstChar { it.uppercase() }, c in list, { if (c in list) set(list - c) else add(c) })
        }
        if (more) {
            if (cfg.devices.any { isToggleable(it.type) }) Chip(tr("Thiết bị…", "A device…"), false, { unfolded = if (unfolded == "device") null else "device" }, icon = if (unfolded == "device") "chevron-up" else "chevron-down")
            if (measured.isNotEmpty()) Chip(tr("Cảm biến…", "A sensor…"), false, { unfolded = if (unfolded == "reading") null else "reading" }, icon = if (unfolded == "reading") "chevron-up" else "chevron-down")
            Chip(tr("Giờ khác…", "Other hours…"), false, { unfolded = if (unfolded == "time") null else "time" }, icon = if (unfolded == "time") "chevron-up" else "chevron-down")
        }
    }
    when (unfolded) {
        "device" -> {
            var on by remember { mutableStateOf(true) }
            Text(tr("Thêm điều kiện: thiết bị nào, đang bật hay đang tắt", "Add a condition: which device, on or off"), style = HearthType.Small, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
            Pick(listOf(true, false), on, { if (it) lang.t("Đang bật", "Is on") else lang.t("Đang tắt", "Is off") }) { on = it }
            Spacer(Modifier.height(10.dp))
            Pick(cfg.devices.filter { isToggleable(it.type) }, null, { it.name }) { add(Condition.DeviceIs(it.id, on)); unfolded = null }
        }
        "reading" -> {
            var m by remember { mutableStateOf(measured.keys.first()) }
            var above by remember { mutableStateOf(true) }
            var v by remember(m) { mutableDoubleStateOf(m.start()) }
            Text(tr("Thêm điều kiện: số đo của một thiết bị trên hay dưới mức nào", "Add a condition: a device's reading above or below a level"), style = HearthType.Small, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
            Pick(measured.keys.toList(), m, { ConditionWords.word(it, lang).replaceFirstChar { c -> c.uppercase() } }) { m = it }
            Spacer(Modifier.height(10.dp))
            // The chips take the whole row, so the level goes on its own.
            Pick(listOf(true, false), above, { if (it) lang.t("Trên", "Above") else lang.t("Dưới", "Below") }) { above = it }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Mức", "Level"), style = HearthType.Small)
                Stepper(ConditionWords.amount(m, v, lang), { v = (v - m.step()).coerceAtLeast(0.0) }, { v += m.step() }, label = ConditionWords.word(m, lang))
            }
            Spacer(Modifier.height(10.dp))
            Text(tr("Thiết bị đo", "Which device"), style = HearthType.Small, modifier = Modifier.padding(bottom = 8.dp))
            // Each shows what it reads now, so the level can be set against it.
            Pick(measured[m].orEmpty(), null, { d -> d.name + " · " + (states[d.id]?.measure(m)?.let { ConditionWords.amount(m, it, lang) } ?: "–") }) {
                add(Condition.ReadingIs(it.id, m, above, v)); unfolded = null
            }
        }
        "time" -> {
            val now = list.firstNotNullOfOrNull { it as? Condition.TimeBetween }
            var from by remember { mutableIntStateOf(now?.fromMinute ?: (22 * 60)) }
            var to by remember { mutableIntStateOf(now?.toMinute ?: (6 * 60)) }
            Text(tr("Thêm điều kiện: chỉ trong khung giờ này", "Add a condition: only between these hours"), style = HearthType.Small, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Từ", "From"), style = HearthType.Small)
                Stepper(minuteLabel(from), { from = (from - 30).mod(1440) }, { from = (from + 30).mod(1440) }, label = tr("Từ", "From"))
                Text(tr("đến", "to"), style = HearthType.Small)
                Stepper(minuteLabel(to), { to = (to - 30).mod(1440) }, { to = (to + 30).mod(1440) }, label = tr("Đến", "To"))
                HButton(tr("Dùng giờ này", "Use these hours"), { add(Condition.TimeBetween(from, to)); unfolded = null }, icon = "check", compact = true, enabled = from != to)
            }
        }
    }
}
