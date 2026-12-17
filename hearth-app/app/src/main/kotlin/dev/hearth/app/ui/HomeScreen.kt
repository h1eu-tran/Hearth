package dev.hearth.app.ui

import dev.hearth.ui.components.LocalCardExpanded
import dev.hearth.ui.components.CardExpand
import dev.hearth.ui.components.ReportClipped
import dev.hearth.ui.components.cardScroll
import androidx.compose.foundation.rememberScrollState
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.hearth.domain.MediaCmd
import dev.hearth.model.StepStatus
import dev.hearth.model.CustomAction
import dev.hearth.model.Device
import dev.hearth.model.DeviceCommand
import dev.hearth.model.DeviceType
import dev.hearth.model.Health
import dev.hearth.model.HomeLayout
import dev.hearth.model.Language
import dev.hearth.model.MediaState
import dev.hearth.model.PcDisk
import dev.hearth.model.PcPower
import dev.hearth.model.PcPowerAction
import dev.hearth.model.PcState
import dev.hearth.model.Scene
import dev.hearth.model.WidgetKind
import dev.hearth.model.WidgetSlot
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.Logos
import dev.hearth.ui.theme.HearthShapeTile
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthShape
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.color
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.math.ceil

private val small = PaddingValues(HearthDims.PadSmall)

@Composable
fun HomeScreen() {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    var editing by remember { mutableStateOf(false) }
    val slots = cfg.home.shown
    val cell: @Composable (Int, Modifier) -> Unit = { i, m ->
        Box(m) {
            Widget(i, slots[i])
            if (editing) EditCover(kindName(slots[i].kind)) {
                shell.sheet = SheetRequest(620.dp) { close ->
                    WidgetPicker(slots[i].kind) { k ->
                        close()
                        val old = g.config.config.value.home.shown[i]
                        if (k != old.kind) ui.change(g, lang.t("Đã đổi thẻ", "Card changed"), undo = { c -> c.copy(home = c.home.with(i, old)) }) { c -> c.copy(home = c.home.with(i, WidgetSlot(k))) }
                    }
                }
            }
        }
    }
    HearthPager(
        listOf(tr("Tổng quan", "Overview"), tr("Thẻ của bạn", "Your cards")),
        state = rememberSectionPager(Section.HOME, 2),
        prevLabel = tr("Trang trước", "Previous page"), nextLabel = tr("Trang sau", "Next page"),
        start = {
            // The overview shows starred devices, so that is where it is customized.
            if (editing) HButton(tr("Chọn thiết bị ở Tổng quan", "Choose overview devices"), { editing = false; shell.openRoomEditor() }, icon = "star", style = ButtonStyle.GHOST, compact = true)
            if (editing) HButton(tr("Về mặc định", "Reset"), { val old = g.config.config.value.home; ui.change(g, lang.t("Đã về bố cục mặc định", "Default layout restored"), undo = { it.copy(home = old) }) { it.copy(home = it.home.reset()) } }, icon = "rotate-ccw", style = ButtonStyle.GHOST, compact = true)
        },
        end = {
            if (editing) SaveBadge()
            if (editing) HButton(tr("Xong", "Done"), { editing = false }, icon = "check", style = ButtonStyle.PRIMARY, compact = true)
            else HButton(tr("Tùy chỉnh", "Customize"), { editing = true; shell.pages[Section.HOME] = 1 }, icon = "layout-grid", style = ButtonStyle.GHOST, compact = true)
        },
    ) { p ->
        val gap = Arrangement.spacedBy(HearthDims.Gap)
        if (p == 0) Overview()
        else Row(Modifier.fillMaxSize(), horizontalArrangement = gap) {
            cell(8, Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = gap) {
                cell(9, Modifier.weight(1.4f).fillMaxWidth())
                cell(10, Modifier.weight(1f).fillMaxWidth())
            }
            cell(11, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/** The first page: the time and what's next on the left, the things you touch every day on the right. */
@Composable
private fun Overview() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    val list = cfg.devices.filter { it.favourite }.ifEmpty { cfg.devices.filter { isToggleable(it.type) } }
    val rich = list.filter { it.type in richTypes }.sortedBy { richTypes.indexOf(it.type) }.take(2)
    val remote = list.firstOrNull { it.type == DeviceType.SCENE_BUTTON && it.buttons.size > 1 }
    val others = list.filter { it !in rich && it != remote }
    // A wall switch with several lamps gets the full width, so each lamp has its own button. That leaves one row for the
    // rest, so with more than three others it stays a plain tile: no starred device may drop off the page.
    val lamps = others.filter { it.channels.isNotEmpty() }.let { l -> if (l.size == others.size && l.size <= 2) l else if (others.size <= 4) l.take(1) else emptyList() }
    val cells = others - lamps.toSet()
    val gap = Arrangement.spacedBy(HearthDims.Gap)
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // With the large interface size the cards need the room more than the margins do.
    val tight = maxWidth < 1080.dp
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (tight) 22.dp else 40.dp)) {
        Ambient(Modifier.width(if (tight) 232.dp else 248.dp).fillMaxHeight())
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = gap) {
            SceneStrip()
            if (rich.isNotEmpty()) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = gap) { rich.forEach { RichTile(it, Modifier.weight(1f).fillMaxHeight()) } }
            Row(Modifier.weight(1.12f).fillMaxWidth(), horizontalArrangement = gap) {
                if (list.isEmpty()) HearthCard(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Unreachable(tr("Chưa có thiết bị nào", "No devices yet"), tr("Thêm đèn, quạt, máy lọc và điều hòa từ Home Assistant. Thiết bị có sao sẽ hiện ở đây.", "Add lights, fans, purifiers and ACs from Home Assistant. Starred ones show up here."), tr("Thêm thiết bị", "Add devices"), { shell.openRoomEditor() }, icon = "house", actionIcon = "plus", primary = true)
                    }
                } else if (others.isNotEmpty() || remote != null) Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = gap) {
                    lamps.forEach { LampsTile(it, Modifier.weight(1.25f).fillMaxWidth()) }
                    if (cells.isNotEmpty()) FitGrid(cells, Modifier.weight(1f).fillMaxWidth(), if (cells.size > 4) 110.dp else if (lamps.isNotEmpty() && cells.size == 3) 96.dp else 150.dp, 92.dp, maxCols = if (cells.size > 4 || lamps.isNotEmpty() && cells.size == 3) 3 else 2, gap = HearthDims.Gap, stretchLast = true, more = { n, m -> MoreCell(n, m) { shell.open(Section.ROOMS) } }) { d, m -> DeviceCell(d, m) }
                    if (remote != null) RemoteStrip(remote, Modifier.fillMaxWidth().height(76.dp))
                }
                PcWidget(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
    }
}

/** Stands in for the starred devices that don't fit, and leads to all of them. */
@Composable
private fun MoreCell(hidden: Int, m: Modifier, onClick: () -> Unit) {
    Column(
        m.pressable(onClick, shape = HearthShapeTile).glass(HearthShapeTile, HearthColors.Card2).padding(16.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("+$hidden", style = HearthType.Big)
        Text(tr("thiết bị · Xem ở Phòng", "more · See in Rooms"), style = HearthType.Tiny, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Scenes as one quiet row of pills. Tap runs, and the running one says so. */
@Composable
private fun SceneStrip() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    val run by g.scenes.current.state()
    Row(Modifier.fillMaxWidth().height(HearthDims.Touch), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (cfg.scenes.isEmpty()) {
            ScenePill("wand-sparkles", tr("Tạo cảnh đầu tiên", "Create your first scene"), HearthColors.Mint, false) { shell.open(Section.SCENES, 0) }
            return@Row
        }
        cfg.scenes.take(6).forEach { s ->
            val running = run?.sceneId == s.id && run?.finished == false
            ScenePill(s.icon, s.name, s.tint.color(), running, Modifier.weight(1f)) { if (!running) shell.runScene(g, s) }
        }
    }
}

@Composable
private fun ScenePill(icon: String, name: String, tint: androidx.compose.ui.graphics.Color, running: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(HearthDims.Touch).pressable(onClick, shape = CircleShape).clip(CircleShape).background(if (running) tint.copy(alpha = 0.2f) else HearthColors.Card).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        HIcon(if (running) "loader-circle" else icon, tint = tint, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(name, style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** No cards here on purpose: the clock and what's coming sit straight on the wall. */
@Composable
private fun Ambient(m: Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val w by g.weather.weather.state()
    val pc by g.pc.state.state()
    val alerts by g.alerts.alerts.state()
    val now = rememberNow(5_000)
    Column(m) {
        Text(greeting(), style = HearthType.Small)
        Text(clock(now, cfg.tablet.use24h), style = if (cfg.tablet.use24h) HearthType.Clock else HearthType.Clock.copy(fontSize = HearthType.Clock.fontSize * 0.66f), maxLines = 1, softWrap = false)
        Text(longDate(lang), style = HearthType.Label.copy(color = HearthColors.Text.copy(alpha = 0.85f)), maxLines = 1)
        w?.let { x ->
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                HIcon(weatherIcon(x.code), tint = HearthColors.Amber, size = 24.dp)
                Spacer(Modifier.width(12.dp))
                Text("${x.tempC}°", style = HearthType.Big)
                Spacer(Modifier.width(10.dp))
                Text(listOfNotNull(x.label, if (x.highC != null && x.lowC != null) "${x.lowC}–${x.highC}°" else null).joinToString(", "), style = HearthType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.weight(1f))
        val next = upcoming(cfg).take(3)
        if (next.isNotEmpty()) {
            Text(tr("Sắp tới", "Coming up"), style = HearthType.Small)
            Spacer(Modifier.height(6.dp))
            next.forEach { u ->
                Row(Modifier.fillMaxWidth().heightIn(min = HearthDims.Touch).pressable({ shell.open(Section.SCENES, 0) }, shape = dev.hearth.ui.theme.HearthShapeSmall), verticalAlignment = Alignment.CenterVertically) {
                    HIcon(u.icon, tint = u.tint?.color() ?: HearthColors.Muted, size = 18.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(u.name, Modifier.weight(1f), style = HearthType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(8.dp))
                    Text(minuteLabel(u.minute), style = HearthType.Small)
                }
            }
        }
        pc.media?.takeIf { pc.isOn }?.let { x ->
            Spacer(Modifier.height(24.dp))
            Text(tr("Đang phát trên PC", "Playing on the PC"), style = HearthType.Small)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(x.title, style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(x.artist ?: x.app ?: "", style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButtonH(if (x.playing) "pause" else "play", { ui.run { g.pc.media(MediaCmd.PLAY_PAUSE) } }, bare = true, contentDescription = if (x.playing) tr("Tạm dừng", "Pause") else tr("Phát", "Play"))
                IconButtonH("skip-forward", { ui.run { g.pc.media(MediaCmd.NEXT) } }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Bài sau", "Next"))
            }
        }
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButtonH("search", { shell.paletteOpen = true }, contentDescription = tr("Tìm hoặc ra lệnh", "Search or run"), tint = HearthColors.Muted)
            IconButtonH("bell", { shell.alertsOpen = true }, badge = alerts.count { !it.read }, contentDescription = tr("Cảnh báo", "Alerts"), tint = HearthColors.Muted)
            StatusChip(Modifier.weight(1f, fill = false))
        }
    }
}

/** Covers a card while customizing, so a tap changes the card instead of using it. */
@Composable
private fun EditCover(name: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().pressable(onClick).clip(HearthShape).background(HearthColors.Bg.copy(alpha = 0.94f)).border(1.5.dp, HearthColors.Mint.copy(alpha = 0.5f), HearthShape),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        IconBadge("refresh-cw", HearthColors.Mint, 44.dp)
        Spacer(Modifier.height(10.dp))
        Text(name, style = HearthType.Title)
        Text(tr("Chạm để đổi thẻ", "Tap to change"), style = HearthType.Tiny)
    }
}

@Composable
private fun WidgetPicker(current: WidgetKind, onPick: (WidgetKind) -> Unit) {
    Text(tr("Chọn thẻ cho vị trí này", "Pick a card for this spot"), style = HearthType.Title)
    Spacer(Modifier.height(16.dp))
    Column(verticalArrangement = Arrangement.spacedBy(HearthDims.TileGap)) {
        WidgetKind.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(HearthDims.TileGap)) {
                row.forEach { k -> RowTile(kindIcon(k), kindName(k), Modifier.weight(1f).height(60.dp), selected = k == current, tint = if (k == current) HearthColors.Mint else null) { onPick(k) } }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * Fits as many items as the space allows, in even columns and rows. Nothing is ever cut in half.
 * [all] is for complete lists: on a short screen it scrolls rather than leaving items out.
 */
@Composable
fun <T> FitGrid(
    items: List<T>, modifier: Modifier, minWidth: Dp, minHeight: Dp, maxHeight: Dp = Dp.Infinity, maxCols: Int = 6, gap: Dp = HearthDims.TileGap, stretchLast: Boolean = false, all: Boolean = false,
    /** When not everything fits, the last cell says how many more there are instead, so nothing drops off unseen. */
    more: (@Composable (hidden: Int, Modifier) -> Unit)? = null,
    tile: @Composable (T, Modifier) -> Unit,
) {
    BoxWithConstraints(modifier) {
        if (items.isEmpty()) return@BoxWithConstraints
        val cols = ((maxWidth + gap) / (minWidth + gap)).toInt().coerceIn(1, maxCols)
        val fit = ((this.maxHeight + gap) / (minHeight + gap)).toInt().coerceAtLeast(1)
        val overflow = all && items.size > cols * fit
        val cut = !overflow && more != null && items.size > cols * fit
        val shown = if (overflow) items else items.take(if (cut) cols * fit - 1 else cols * fit)
        val rows = ceil((shown.size + if (cut) 1 else 0) / cols.toFloat()).toInt()
        val h = if (overflow) minHeight else minOf((this.maxHeight - gap * (rows - 1)) / rows, maxHeight)
        ReportClipped(shown.size < items.size)
        Column(if (overflow) Modifier.cardScroll() else Modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
            val cells: List<T?> = if (cut) shown + null else shown
            cells.chunked(cols).forEach { row ->
                Row(Modifier.fillMaxWidth().height(h), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { if (it == null) more?.invoke(items.size - shown.size, Modifier.weight(1f).fillMaxHeight()) else tile(it, Modifier.weight(1f).fillMaxHeight()) }
                    if (!stretchLast) repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Widget(index: Int, s: WidgetSlot) {
    val m = Modifier.fillMaxSize()
    when (s.kind) {
        WidgetKind.PC -> PcWidget(m)
        WidgetKind.SCENES -> ScenesWidget(m)
        WidgetKind.CLOCK -> WeatherWidget(m)
        WidgetKind.DEVICES -> DevicesWidget(m)
        WidgetKind.ROOMS -> RoomsWidget(m)
        WidgetKind.MEDIA -> MediaWidget(m)
        WidgetKind.NETWORK -> NetworkWidget(m)
        WidgetKind.ACTIONS -> ActionsWidget(m)
        WidgetKind.CAMERA -> CameraWidget(m, s.arg)
        WidgetKind.CALENDAR -> UpcomingWidget(m)
        WidgetKind.CLIMATE -> ClimateWidget(m)
        WidgetKind.NOTE -> NoteWidget(m, index, s)
        WidgetKind.ACTIVITY -> ActivityWidget(m)
    }
}

/** An empty card says what belongs in it and where to add it. */
@Composable
private fun ColumnScope.WidgetEmpty(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center) {
        Text(text, style = HearthType.Small)
        if (action != null) { Spacer(Modifier.height(10.dp)); HButton(action, onAction, compact = true) }
    }
}

// ---------- PC ----------

/** "SSD", "HDD", or a plain word when the PC can't tell which it is. */
@Composable
fun PcDisk.label() = when (kind) { "ssd" -> "SSD"; "hdd" -> "HDD"; else -> tr("Ổ khác", "Other disk") }

/** CPU, GPU, RAM and each kind of disk as equal readings. Where they don't all fit, only the fullest disk shows. */
@Composable
fun PcMetrics(pc: PcState, modifier: Modifier = Modifier, count: Int = 4) {
    val st = pc.stats
    BoxWithConstraints(modifier.fillMaxWidth()) {
    val all = st?.disks.orEmpty()
    val disks = if (all.size <= 2 && maxWidth >= 330.dp) all else listOfNotNull(all.maxByOrNull { it.percent })
    val crowded = disks.size > 1
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (crowded) 12.dp else 14.dp)) {
        (listOf(
            Triple("CPU" + (st?.cpuTempC?.let { " ${it.toInt()}°" } ?: ""), st?.cpuPercent, true),
            Triple("GPU" + (st?.gpuTempC?.let { " ${it.toInt()}°" } ?: ""), st?.gpuPercent, true),
            Triple("RAM" + (st?.takeIf { !crowded }?.let { " %.0f GB".format(it.ramUsedGb) } ?: ""), st?.let { it.ramUsedGb / it.ramTotalGb.coerceAtLeast(1f) * 100f }, true),
        ) + disks.map { Triple(it.label(), it.percent, true) }.ifEmpty { listOf(Triple(tr("Ổ đĩa", "Disk"), st?.diskPercent, true)) })
            .take(if (count < 4) count else Int.MAX_VALUE).forEach { (label, v, _) ->
            Column(Modifier.weight(1f)) {
                Stat(v?.let { "${it.toInt()}" } ?: "–", label, unit = if (v != null) "%" else null)
                Spacer(Modifier.height(6.dp))
                Meter((v ?: 0f) / 100f, color = loadColor(v ?: 0f), height = 4.dp)
            }
        }
    }
    }
}

@Composable
fun BootSteps(pc: PcState) {
    pc.bootSteps.forEach { b ->
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            StepIcon(b.status)
            Spacer(Modifier.width(10.dp))
            Text(b.label, style = HearthType.Small.copy(color = if (b.status == StepStatus.PENDING) HearthColors.Muted else HearthColors.Text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            b.detail?.let { Text(it, style = HearthType.Tiny) }
        }
    }
}

@Composable
private fun PcWidget(m: Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val pc by g.pc.state.state()
    // With no way to reach the PC yet, a power button would send a command to nothing: offer setup instead.
    val reachable = remember(cfg.connections, cfg.pc, shell.sheet == null) { g.demo || cfg.connections.agentCertSha256.isNotBlank() || cfg.pc.wolMac != null || g.vault.get(cfg.connections.blynkToken.name) != null }
    if (!reachable) {
        HearthCard(m, padding = small) {
            CardHeader("monitor", cfg.pc.name)
            WidgetEmpty(tr("Nối PC để bật, tắt và xem máy ngay từ đây.", "Connect your PC to turn it on and off and see it here."), tr("Thiết lập PC", "Set up the PC")) { shell.openPcSetup() }
        }
        return
    }
    BoxWithConstraints(m) {
        val tall = maxHeight > 285.dp
        val wide = maxWidth > 280.dp
        HearthCard(Modifier.fillMaxSize(), onClick = { shell.open(Section.PC, 0) }, padding = small) {
            CardHeader("monitor", pc.hostname ?: cfg.pc.name) { 
                val at = pc.shutdownAtMs
                if (wide) { if (at != null && pc.isOn) StatusPill(tr("Tắt lúc ${clock(at, cfg.tablet.use24h)}", "Off at ${clock(at, cfg.tablet.use24h)}"), Tone.WARN, icon = "timer") else StatusPill(pc.power.label(lang), pc.power.tone()) }
            }
            if (tall) LivePc(Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp)) else Spacer(Modifier.weight(1f))
            when {
                pc.isOn -> {
                    PcMetrics(pc, count = if (wide) 4 else 2)
                    Spacer(Modifier.height(if (tall) 18.dp else 12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (wide) {
                            HButton(tr("Khóa", "Lock"), { shell.pcPower(ui, g, lang, PcPowerAction.LOCK) }, Modifier.weight(1.15f), icon = "lock")
                            HButton(tr("Ngủ", "Sleep"), { shell.pcPower(ui, g, lang, PcPowerAction.SLEEP) }, Modifier.weight(0.95f), icon = "moon")
                        }
                        HoldButton(tr("Giữ để tắt", "Hold: off"), { shell.pcPower(ui, g, lang, PcPowerAction.SHUTDOWN, confirmed = true) }, Modifier.weight(1.4f), icon = "power",
                            hint = tr("Giữ tiếp…", "Hold…"), onShortPress = { ui.say(lang.t("Giữ 1 giây để tắt máy", "Hold for 1 second to shut down")) }, onAccessibilityClick = { shell.pcPower(ui, g, lang, PcPowerAction.SHUTDOWN) })
                    }
                }
                pc.power == PcPower.BOOTING && tall && pc.bootSteps.isNotEmpty() -> BootSteps(pc)
                else -> {
                    Text(pc.sentence(lang), style = HearthType.Small, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(14.dp))
                    PcOnButton(pc, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Turns the PC on, or says why it can't be pressed right now. */
@Composable
fun PcOnButton(pc: PcState, modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val busy = pc.power == PcPower.BOOTING || pc.power == PcPower.SHUTTING_DOWN
    HButton(
        if (busy) pc.power.label(lang) + "…" else if (pc.power == PcPower.SLEEPING) tr("Đánh thức PC", "Wake the PC") else tr("Bật PC", "Turn on the PC"),
        { shell.pcPower(ui, g, lang, PcPowerAction.ON) }, modifier, icon = "power", style = ButtonStyle.PRIMARY, enabled = !busy,
    )
}

// ---------- Scenes, devices, rooms, actions ----------

@Composable
fun SceneTile(s: Scene, modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val shell = LocalShell.current
    val run by g.scenes.current.state()
    val running = run?.sceneId == s.id && run?.finished == false
    RowTile(
        s.icon, s.name, modifier, tint = s.tint.color(), on = running,
        sub = if (running) tr("Đang chạy…", "Running…") else scheduleText(s.schedule, lang)?.substringBefore(',') ?: tr("${s.steps.size} bước", "${s.steps.size} steps"),
    ) { if (!running) shell.runScene(g, s) }
}

@Composable
private fun ScenesWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    HearthCard(m, padding = small) {
        CardHeader("wand-sparkles", tr("Cảnh", "Scenes")) { if (cfg.scenes.isNotEmpty()) TextLink(tr("Tất cả ${cfg.scenes.size}", "All ${cfg.scenes.size}"), { shell.open(Section.SCENES, 0) }) }
        Spacer(Modifier.height(10.dp))
        if (cfg.scenes.isEmpty()) WidgetEmpty(tr("Gộp nhiều việc vào một nút, như “Đi ngủ”.", "Put many steps behind one button, like “Good night”."), tr("Tạo cảnh", "Create a scene")) { shell.open(Section.SCENES, 0) }
        else FitGrid(cfg.scenes, Modifier.weight(1f).fillMaxWidth(), 150.dp, 54.dp, 72.dp) { s, tm -> SceneTile(s, tm) }
    }
}

/** A device as a wide tile: tap switches it, press and hold opens all its controls. */
@Composable
fun DeviceRowTile(d: Device, modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val devices by g.home.devices.state()
    val s = devices[d.id]
    val gone = s?.available == false
    val on = s?.on == true && !gone && d.type != DeviceType.CAMERA
    RowTile(
        d.icon(), d.name, modifier, sub = deviceSub(d.type, s, lang).takeIf { d.type != DeviceType.SCENE_BUTTON || gone }, tint = if (on) deviceTint(d.type, s) else null, on = on, dimmed = gone,
        onClick = { if (isToggleable(d.type) && !gone) ui.run { g.home.send(d.id, DeviceCommand.Power(s?.on != true)) } else shell.deviceSheet = d.id },
        onLongClick = { shell.deviceSheet = d.id },
    )
}

@Composable
private fun DevicesWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    val list = cfg.devices.filter { it.favourite }.ifEmpty { cfg.devices.filter { isToggleable(it.type) } }
    HearthCard(m, padding = small) {
        CardHeader("star", tr("Thiết bị hay dùng", "Favourite devices")) { if (list.isNotEmpty()) TextLink(tr("Tất cả ${cfg.devices.size}", "All ${cfg.devices.size}"), { shell.open(Section.ROOMS) }) }
        Spacer(Modifier.height(10.dp))
        if (list.isEmpty()) WidgetEmpty(tr("Thêm đèn, quạt, ổ cắm từ Home Assistant.", "Add lights, fans and plugs from Home Assistant."), tr("Thêm thiết bị", "Add devices")) { shell.openRoomEditor() }
        else FitGrid(list, Modifier.weight(1f).fillMaxWidth(), 150.dp, 54.dp, 72.dp) { d, tm -> DeviceRowTile(d, tm) }
    }
}

@Composable
private fun RoomsWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    HearthCard(m, padding = small) {
        CardHeader("sofa", tr("Phòng", "Rooms"))
        Spacer(Modifier.height(10.dp))
        if (cfg.rooms.isEmpty()) WidgetEmpty(tr("Chưa có phòng nào.", "No rooms yet."), tr("Tạo phòng", "Create a room")) { shell.openRoomEditor() }
        else FitGrid(cfg.rooms, Modifier.weight(1f).fillMaxWidth(), 150.dp, 54.dp, 72.dp) { r, tm ->
            val on = cfg.devicesIn(r.id).count { isActive(it, devices[it.id]) }
            RowTile(r.icon, r.name, tm, sub = if (on > 0) tr("$on đang bật", "$on on") else tr("Tắt hết", "All off"), tint = if (on > 0) HearthColors.Mint else null) { shell.openRoom(cfg, r.id) }
        }
    }
}

/** A custom button as a wide tile. */
@Composable
fun ActionRowTile(a: CustomAction, modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    g.pc.state.state().value; g.network.state.state().value
    val blocked = missingRequirement(a, g, lang)
    var busy by remember(a.id) { mutableStateOf(false) }
    RowTile(if (busy) "loader-circle" else Logos.or(a.name, a.icon), a.name, modifier, sub = if (busy) tr("Đang gọi…", "Calling…") else blocked, tint = a.tint.color(), on = busy, dimmed = blocked != null) {
        if (!busy) shell.runAction(ui, g, lang, a) { busy = it }
    }
}

@Composable
private fun ActionsWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    HearthCard(m, padding = small) {
        CardHeader("zap", tr("Nút bấm", "Buttons")) { if (cfg.actions.isNotEmpty()) TextLink(tr("Tất cả ${cfg.actions.size}", "All ${cfg.actions.size}"), { shell.open(Section.ACTIONS, 0) }) }
        Spacer(Modifier.height(10.dp))
        if (cfg.actions.isEmpty()) WidgetEmpty(tr("Biến một webhook thành nút bấm.", "Turn a webhook into a button."), tr("Tạo nút", "Create a button")) { shell.open(Section.ACTIONS, 0) }
        else FitGrid(cfg.actions, Modifier.weight(1f).fillMaxWidth(), 180.dp, 54.dp, 72.dp) { a, tm -> ActionRowTile(a, tm) }
    }
}

// ---------- Weather, media, network ----------

fun weatherIcon(code: Int) = when (code) {
    0 -> "sun"; 1, 2 -> "cloud-sun"; 3 -> "cloud"
    in 51..67, in 80..82 -> "cloud-rain"
    in 95..99 -> "zap"
    else -> "cloud"
}

@Composable
private fun WeatherWidget(m: Modifier) {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    val w by g.weather.weather.state()
    rememberNow(60_000)
    HearthCard(m, padding = small) {
        CardHeader("sun-medium", tr("Thời tiết", "Weather"))
        Spacer(Modifier.height(8.dp))
        val x = w
        if (x == null) WidgetEmpty(tr("Chưa lấy được thời tiết. App sẽ thử lại khi có mạng.", "No weather yet. The app tries again once it's online."))
        else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${x.tempC}°", style = HearthType.Hero)
                Spacer(Modifier.weight(1f))
                HIcon(weatherIcon(x.code), tint = HearthColors.Amber, size = 40.dp)
            }
            Text(x.label + if (x.highC != null && x.lowC != null) tr(", ${x.lowC}° đến ${x.highC}°", ", ${x.lowC}° to ${x.highC}°") else "", style = HearthType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            upcoming(cfg).firstOrNull()?.let { u ->
                Divider(Modifier.padding(bottom = 10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HIcon(u.icon, tint = HearthColors.Muted, size = 16.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(u.name, style = HearthType.Small.copy(color = HearthColors.Text), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(minuteLabel(u.minute), style = HearthType.Small)
                }
            }
        }
    }
}

@Composable
fun MediaWidget(m: Modifier, sound: Boolean = false) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val pc by g.pc.state.state()
    val cfg by g.config.config.state()
    val shell = LocalShell.current
    val media = pc.media
    HearthCard(m, padding = small) {
        // Measured inside the card, so the same card opened bigger lays itself out for its own size.
        BoxWithConstraints(Modifier.fillMaxSize()) {
        // The PC page always has the volume; a small card on Home keeps just the mute button.
        val roomy = sound || (maxHeight >= 250.dp - HearthDims.PadSmall * 2 && maxWidth >= 230.dp - HearthDims.PadSmall * 2)
        ReportClipped(!roomy)
        Column(Modifier.fillMaxSize()) {
            CardHeader(Logos.or(media?.app.orEmpty(), "music"), tr("Đang phát", "Now playing")) {
                if (pc.isOn && pc.audio.devices.isNotEmpty()) IconButtonH("speaker", { shell.audioDevices() }, size = 40.dp, bare = true, tint = HearthColors.Muted, contentDescription = tr("Chọn thiết bị âm thanh", "Choose the sound device"))
                if (pc.isOn) IconButtonH(if (pc.audio.muted) "volume-x" else "volume-2", { ui.run { g.pc.setMuted(!pc.audio.muted) } }, size = 40.dp, bare = true, tint = if (pc.audio.muted) HearthColors.Amber else HearthColors.Muted,
                    contentDescription = if (pc.audio.muted) tr("Bật tiếng", "Unmute") else tr("Tắt tiếng", "Mute"))
            }
            Spacer(Modifier.height(6.dp))
            val why = pc.blocked(lang)
            if (why != null) { WidgetEmpty(tr("$why. Nhạc trên PC sẽ hiện ở đây.", "$why. Music on the PC shows up here.")); return@Column }
            Row(verticalAlignment = Alignment.CenterVertically) {
                rememberMediaArt(media?.artKey)?.let { art ->
                    Image(art, null, Modifier.size(if (LocalCardExpanded.current) 120.dp else if (roomy) 64.dp else 48.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(media?.title ?: tr("Không có gì đang phát", "Nothing playing"), style = HearthType.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(media?.artist ?: media?.app ?: tr("Mở nhạc trên PC rồi điều khiển từ đây.", "Start music on the PC, then control it here."), style = HearthType.Tiny, maxLines = if (media == null) 2 else 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (media != null) MediaProgress(media, roomy)
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, if (roomy) Alignment.CenterHorizontally else Alignment.Start), verticalAlignment = Alignment.CenterVertically) {
                IconButtonH("skip-back", { ui.run { g.pc.media(MediaCmd.PREV) } }, contentDescription = tr("Bài trước", "Previous"), enabled = media != null)
                IconButtonH(if (media?.playing == true) "pause" else "play", { ui.run { g.pc.media(MediaCmd.PLAY_PAUSE) } }, filled = true, contentDescription = if (media?.playing == true) tr("Tạm dừng", "Pause") else tr("Phát", "Play"))
                IconButtonH("skip-forward", { ui.run { g.pc.media(MediaCmd.NEXT) } }, contentDescription = tr("Bài sau", "Next"), enabled = media != null)
            }
            if (roomy) {
                Spacer(Modifier.height(10.dp))
                var vol by remember(pc.audio.volume) { mutableStateOf(pc.audio.volume.toFloat()) }
                HSlider(vol, { vol = it }, label = pc.audio.device?.let { cfg.pc.audioName(pc.audio.deviceId, it) } ?: tr("Âm lượng", "Volume"), color = HearthColors.Sky, onDone = { v -> ui.run { g.pc.setVolume(v.toInt()) } })
            }
        }
        }
    }
}

/** The cover of what the PC plays, fetched again only when [key] changes. Scaled down on decode: the card shows it small. */
@Composable
private fun rememberMediaArt(key: String?): ImageBitmap? {
    val g = LocalGraph.current
    var img by remember(key) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(key) {
        if (key == null) return@LaunchedEffect
        val b = runCatching { g.pc.mediaArt() }.getOrNull() ?: return@LaunchedEffect
        img = withContext(Dispatchers.Default) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(b, 0, b.size, bounds)
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 192) sample *= 2
            BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }
    }
    return img
}

/** How far into the track the PC is. Its own composable, so the once-a-second tick redraws only the bar. */
@Composable
private fun MediaProgress(media: MediaState, roomy: Boolean) {
    val len = media.durationSec ?: return
    if (len <= 0) return
    val now = if (media.playing && media.positionAtMs != null) rememberNow(1000) else System.currentTimeMillis()
    val pos = media.positionAt(now) ?: return
    Spacer(Modifier.height(10.dp)); Meter(pos / len.toFloat(), color = HearthColors.Text.copy(alpha = 0.7f), height = 4.dp)
    if (roomy) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text(mmss(pos), style = HearthType.Tiny); Text(mmss(len), style = HearthType.Tiny) }
}

@Composable
private fun NetworkWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val net by g.network.state.state()
    BoxWithConstraints(m) {
        val wide = maxWidth > 270.dp
        HearthCard(Modifier.fillMaxSize(), onClick = { shell.open(Section.NETWORK, 0) }, padding = small) {
            CardHeader("network", tr("Mạng", "Network")) { if (wide) StatusPill(healthLabel(net.internet, lang), healthTone(net.internet)) }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Stat(net.latencyMs?.toString() ?: "–", tr("Độ trễ", "Latency"), unit = if (net.latencyMs != null) "ms" else null)
                Spacer(Modifier.width(18.dp))
                Sparkline(net.latencyHistory.map { it.toFloat() }, Modifier.weight(1f).heightIn(max = 64.dp).fillMaxHeight(), color = HearthColors.Sky, min = 0f)
            }
            Divider(Modifier.padding(vertical = 10.dp))
            val total = net.services.size
            val down = net.services.values.count { it.health == Health.DOWN }
            NetLine(net.tailscale.tone(), "Tailscale", net.tailscale.label(lang))
            Spacer(Modifier.height(6.dp))
            NetLine(if (total == 0) Tone.NEUTRAL else if (down == 0) Tone.GOOD else Tone.BAD, tr("Dịch vụ", "Services"), if (total == 0) tr("Chưa thêm", "None yet") else tr("${total - down}/$total chạy", "${total - down}/$total up"))
        }
    }
}

@Composable
private fun NetLine(tone: Tone, name: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Dot(tone.color(), 7.dp); Spacer(Modifier.width(9.dp))
        Text(name, style = HearthType.Small, modifier = Modifier.weight(1f), maxLines = 1)
        Text(value, style = HearthType.Small.copy(color = HearthColors.Text), maxLines = 1)
    }
}

fun healthLabel(h: Health, lang: Language) = when (h) {
    Health.UP -> lang.t("Ổn định", "Up")
    Health.DEGRADED -> lang.t("Chập chờn", "Degraded")
    Health.DOWN -> lang.t("Mất kết nối", "Down")
    Health.UNKNOWN -> lang.t("Đang kiểm tra", "Checking")
}

fun healthTone(h: Health) = when (h) {
    Health.UP -> Tone.GOOD
    Health.DEGRADED -> Tone.WARN
    Health.DOWN -> Tone.BAD
    Health.UNKNOWN -> Tone.NEUTRAL
}

// ---------- Camera ----------

/** The latest picture from a camera, refreshed every [everyMs]. Null until the first one arrives. */
@Composable
fun rememberSnapshot(id: String?, everyMs: Long): ImageBitmap? {
    val g = LocalGraph.current
    val snap by g.snapshot.state()
    var img by remember(id) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(id, snap) {
        val fetch = snap ?: return@LaunchedEffect
        if (id == null) return@LaunchedEffect
        while (true) {
            runCatching { fetch(id) }.getOrNull()?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }?.let { img = it }
            delay(everyMs)
        }
    }
    return img
}

@Composable
private fun CameraWidget(m: Modifier, arg: String?) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    val cam = cfg.devices.firstOrNull { it.id == arg } ?: cfg.devices.firstOrNull { it.type == DeviceType.CAMERA }
    val st = cam?.let { devices[it.id] }
    val img = rememberSnapshot(cam?.id, 10_000)
    if (cam == null) {
        HearthCard(m, padding = small) {
            CardHeader("cctv", "Camera")
            WidgetEmpty(tr("Thêm camera từ Home Assistant để xem ở đây.", "Add a camera from Home Assistant to see it here."), tr("Thêm camera", "Add a camera")) { shell.openRoomEditor() }
        }
        return
    }
    // A tap shows the picture over the whole screen; press and hold opens the camera's controls.
    HearthCard(m, onLongClick = { shell.deviceSheet = cam.id }, padding = PaddingValues(0.dp), expand = CardExpand.FULL) {
        Box(Modifier.fillMaxSize()) {
            if (img != null) Image(img, cam.name, Modifier.fillMaxSize(), contentScale = if (LocalCardExpanded.current) ContentScale.Fit else ContentScale.Crop)
            else Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Spacer(Modifier.height(24.dp))
                IconBadge("cctv", null, 44.dp)
                Spacer(Modifier.height(10.dp))
                Text(cameraHint(st?.available != false), style = HearthType.Tiny, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            StatusPill(cam.name, if (st?.available == false) Tone.BAD else if (img != null) Tone.GOOD else Tone.NEUTRAL, Modifier.align(Alignment.TopStart).padding(12.dp))
            if (st?.personDetected == true) StatusPill(lang.t("Có người", "Person"), Tone.WARN, Modifier.align(Alignment.BottomStart).padding(12.dp), icon = "scan-face")
        }
    }
}

@Composable
fun cameraHint(available: Boolean) = when {
    !available -> tr("Camera không phản hồi. Kiểm tra nguồn và Wi-Fi của camera.", "The camera isn't responding. Check its power and Wi-Fi.")
    LocalGraph.current.demo -> tr("Dữ liệu mẫu không có hình. Hình hiện khi nối Home Assistant.", "Demo data has no picture. It shows once Home Assistant is connected.")
    else -> tr("Đang tải hình…", "Loading the picture…")
}

// ---------- Second page ----------

@Composable
private fun UpcomingWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    rememberNow(60_000)
    HearthCard(m, padding = small) {
        CardHeader("calendar", tr("Sắp tới", "Coming up")) { TextLink(tr("Lịch chạy", "Schedules"), { shell.open(Section.SCENES, 0) }) }
        Spacer(Modifier.height(6.dp))
        val all = upcoming(cfg)
        if (all.isEmpty()) WidgetEmpty(tr("Chưa có gì hẹn giờ. Đặt lịch cho một cảnh để nó tự chạy.", "Nothing scheduled. Give a scene a time and it runs by itself."), tr("Đặt lịch", "Set a schedule")) { shell.open(Section.SCENES, 0) }
        else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            var left = maxHeight
            var shown = 0
            Column {
                for ((day, items) in all.groupBy { it.at.toLocalDate() }) {
                    if (left < 84.dp) break
                    left -= 36.dp
                    Text(dayName(day, lang), style = HearthType.Small.copy(color = HearthColors.Faint), modifier = Modifier.height(36.dp).padding(top = 12.dp))
                    for (u in items) {
                        if (left < 48.dp) break
                        left -= 48.dp
                        shown++
                        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(u.icon, u.tint?.color(), 34.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(u.name, style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            Text(minuteLabel(u.minute), style = HearthType.Small)
                        }
                    }
                }
            }
            ReportClipped(shown < all.size)
        }
    }
}

private fun dayName(d: LocalDate, lang: Language): String {
    val n = d.toEpochDay() - LocalDate.now().toEpochDay()
    return when (n) {
        0L -> lang.t("Hôm nay", "Today")
        1L -> lang.t("Ngày mai", "Tomorrow")
        else -> d.format(java.time.format.DateTimeFormatter.ofPattern(if (lang == Language.VI) "EEEE d/M" else "EEEE, MMM d", if (lang == Language.VI) java.util.Locale("vi") else java.util.Locale.ENGLISH)).replaceFirstChar { it.uppercase() }
    }
}

private val climateTypes = setOf(DeviceType.CLIMATE, DeviceType.FAN, DeviceType.PURIFIER, DeviceType.SCENE_BUTTON, DeviceType.SENSOR)

@Composable
private fun ClimateWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    val list = cfg.devices.filter { it.type in climateTypes }
    HearthCard(m, padding = small) {
        CardHeader("thermometer", tr("Không khí trong nhà", "Air at home"))
        Spacer(Modifier.height(10.dp))
        if (list.isEmpty()) WidgetEmpty(tr("Thêm điều hòa, quạt hoặc cảm biến để xem ở đây.", "Add an AC, a fan or a sensor to see it here."), tr("Thêm thiết bị", "Add devices")) { shell.openRoomEditor() }
        else FitGrid(list, Modifier.weight(1f).fillMaxWidth(), 220.dp, 46.dp, 56.dp, gap = 2.dp) { d, tm ->
            val s = devices[d.id]
            val on = s?.on == true && d.type != DeviceType.SENSOR
            Row(tm.pressable({ shell.deviceSheet = d.id }, shape = dev.hearth.ui.theme.HearthShapeSmall), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(d.icon(), if (on) HearthColors.Sky else null, 34.dp, active = on)
                Spacer(Modifier.width(12.dp))
                Text(d.name, style = HearthType.Label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp))
                Text(deviceSub(d.type, s, lang), style = HearthType.Small, maxLines = 1)
            }
        }
    }
}

@Composable
private fun NoteWidget(m: Modifier, index: Int, slot: WidgetSlot) {
    val g = LocalGraph.current
    // The box owns its text while it's on screen, so a slow save never moves the cursor.
    var text by remember(index) { mutableStateOf(slot.arg.orEmpty()) }
    val now by rememberUpdatedState(text)
    // What was last saved from here. Anything else in the config came from Undo, Reset or an import, and wins.
    var saved by remember(index) { mutableStateOf(slot.arg.orEmpty()) }
    fun save(v: String) {
        if (v == saved) return
        saved = v
        g.scope.launchUpdate(g) { c ->
            val s = c.home.shown[index]
            if (s.kind == WidgetKind.NOTE && s.arg.orEmpty() != v) c.copy(home = c.home.with(index, s.copy(arg = v))) else c
        }
    }
    LaunchedEffect(slot.arg) { if (slot.arg.orEmpty() != saved) { saved = slot.arg.orEmpty(); text = saved } }
    LaunchedEffect(text) { if (text != saved) { delay(500); save(text) } }
    DisposableEffect(index) { onDispose { save(now) } }
    HearthCard(m, padding = small) {
        CardHeader("sticky-note", tr("Ghi chú", "Note"))
        Spacer(Modifier.height(10.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (text.isEmpty()) Text(tr("Chạm để viết. Ghi chú chỉ lưu trên tablet này.", "Tap to write. Notes stay on this tablet."), style = HearthType.Body.copy(color = HearthColors.Faint))
            BasicTextField(text, { text = it }, Modifier.fillMaxSize(), textStyle = HearthType.Body, cursorBrush = SolidColor(HearthColors.Mint))
        }
    }
}

@Composable
private fun ActivityWidget(m: Modifier) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val shell = LocalShell.current
    val activity by g.alerts.activity.state()
    HearthCard(m, onClick = { shell.alertsOpen = true }, padding = small) {
        CardHeader("activity", tr("Hoạt động", "Activity"))
        Spacer(Modifier.height(10.dp))
        if (activity.isEmpty()) WidgetEmpty(tr("Cảnh đã chạy, thiết bị và cảnh báo sẽ hiện ở đây.", "Scenes, devices and alerts show up here."))
        else FitGrid(activity, Modifier.weight(1f).fillMaxWidth(), 220.dp, 46.dp, 52.dp, maxCols = 1, gap = 2.dp) { e, tm ->
            Row(tm, verticalAlignment = Alignment.CenterVertically) {
                IconBadge(e.icon, null, 34.dp)
                Spacer(Modifier.width(12.dp))
                Text(e.text, style = HearthType.Small.copy(color = HearthColors.Text), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(pastClock(e.atMs, lang), style = HearthType.Tiny)
            }
        }
    }
}

private fun kindIcon(k: WidgetKind) = when (k) {
    WidgetKind.PC -> "monitor"; WidgetKind.SCENES -> "wand-sparkles"; WidgetKind.CLOCK -> "sun-medium"; WidgetKind.DEVICES -> "star"
    WidgetKind.ROOMS -> "sofa"; WidgetKind.MEDIA -> "music"; WidgetKind.NETWORK -> "network"; WidgetKind.ACTIONS -> "zap"
    WidgetKind.CAMERA -> "cctv"; WidgetKind.CALENDAR -> "calendar"; WidgetKind.CLIMATE -> "thermometer"; WidgetKind.NOTE -> "sticky-note"
    WidgetKind.ACTIVITY -> "activity"
}

@Composable
private fun kindName(k: WidgetKind) = when (k) {
    WidgetKind.PC -> "PC"
    WidgetKind.SCENES -> tr("Cảnh", "Scenes")
    WidgetKind.CLOCK -> tr("Thời tiết", "Weather")
    WidgetKind.DEVICES -> tr("Thiết bị hay dùng", "Favourites")
    WidgetKind.ROOMS -> tr("Phòng", "Rooms")
    WidgetKind.MEDIA -> tr("Đang phát", "Now playing")
    WidgetKind.NETWORK -> tr("Mạng", "Network")
    WidgetKind.ACTIONS -> tr("Nút bấm", "Buttons")
    WidgetKind.CAMERA -> "Camera"
    WidgetKind.CALENDAR -> tr("Sắp tới", "Coming up")
    WidgetKind.CLIMATE -> tr("Không khí", "Air")
    WidgetKind.NOTE -> tr("Ghi chú", "Note")
    WidgetKind.ACTIVITY -> tr("Hoạt động", "Activity")
}
