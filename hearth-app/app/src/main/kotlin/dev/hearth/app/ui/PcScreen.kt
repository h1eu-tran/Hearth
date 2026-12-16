package dev.hearth.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hearth.app.AppGraph
import dev.hearth.domain.MouseButton
import dev.hearth.model.Language
import dev.hearth.model.LaunchItem
import dev.hearth.model.LaunchKind
import dev.hearth.model.Link
import dev.hearth.model.PcDisk
import dev.hearth.model.PcPower
import dev.hearth.model.PcPowerAction
import dev.hearth.model.Route
import dev.hearth.model.Step
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.icons.Logos
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthShapeTile
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.color

@Composable
fun PcScreen() {
    HearthPager(
        listOf(tr("Tổng quan", "Overview"), tr("Điều khiển", "Remote"), tr("Phím tắt", "Shortcuts"), tr("Mở nhanh", "Launcher")),
        state = rememberSectionPager(Section.PC, 4),
        prevLabel = tr("Trang trước", "Previous page"), nextLabel = tr("Trang sau", "Next page"),
    ) { p ->
        when (p) {
            0 -> PcOverview()
            1 -> PcRemote()
            2 -> PcShortcuts()
            else -> PcLauncher()
        }
    }
}

/** Opens something on the PC. If the PC is off, offers to turn it on first. */
fun ShellState.launchOnPc(ui: Ui, g: AppGraph, lang: Language, item: LaunchItem) {
    val pc = g.pc.state.value
    when {
        pc.blocked(lang) == null -> ui.run(lang.t("Đang mở ${item.name} trên PC", "Opening ${item.name} on the PC")) { g.pc.launch(item.id) }
        pc.power == PcPower.OFF || pc.power == PcPower.SLEEPING -> ask(
            lang.t("Bật PC rồi mở ${item.name}?", "Turn the PC on and open ${item.name}?"),
            pc.blocked(lang) + lang.t(". Bật máy thường mất dưới 1 phút.", ". Starting up usually takes under a minute."),
            lang.t("Bật và mở", "Turn on and open"), hold = false, danger = false,
        ) { g.scenes.runSteps(lang.t("Mở ${item.name}", "Open ${item.name}"), listOf(Step.PcPower(PcPowerAction.ON), Step.OpenOnPc(item.id))) }
        else -> ui.say(pc.blocked(lang)!!, Tone.WARN)
    }
}

// ---------- Overview ----------

@Composable
private fun PcOverview() {
    val gap = Arrangement.spacedBy(HearthDims.Gap)
    Row(Modifier.fillMaxSize(), horizontalArrangement = gap) {
        PcPowerCard(Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = gap) {
            PcPerformance(Modifier.weight(1.12f).fillMaxWidth())
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = gap) {
                MediaWidget(Modifier.weight(1.15f).fillMaxHeight(), sound = true)
                PinnedCard(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun PcPowerCard(m: Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val pc by g.pc.state.state()
    val cfg by g.config.config.state()
    HearthCard(m) {
        LivePc(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp))
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(pc.power.label(lang), style = HearthType.Big)
                Text(pc.stats?.let { tr("Đã chạy ${duration(it.uptimeSec, lang)}", "Up for ${duration(it.uptimeSec, lang)}") } ?: if (pc.bootSteps.isNotEmpty()) tr("Thường mất dưới 1 phút.", "Usually under a minute.") else pc.sentence(lang), style = HearthType.Small, maxLines = 2)
            }
            pc.powerDrawW?.let { Stat("$it", tr("Điện đang dùng", "Power draw"), unit = "W") }
        }
        Spacer(Modifier.height(16.dp))
        if (pc.isOn) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HButton(tr("Khóa", "Lock"), { shell.pcPower(ui, g, lang, PcPowerAction.LOCK) }, Modifier.weight(1f), icon = "lock")
                HButton(tr("Ngủ", "Sleep"), { shell.pcPower(ui, g, lang, PcPowerAction.SLEEP) }, Modifier.weight(1f), icon = "moon")
                HButton(tr("Tắt màn hình", "Screen off"), { shell.pcPower(ui, g, lang, PcPowerAction.SCREEN_OFF) }, Modifier.weight(1.5f), icon = "monitor-off")
            }
            Spacer(Modifier.height(10.dp))
            val tip = { ui.say(lang.t("Giữ 1 giây để chạy lệnh này", "Hold for 1 second to run this")) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HoldButton(tr("Giữ để khởi động lại", "Hold to restart"), { shell.pcPower(ui, g, lang, PcPowerAction.RESTART, confirmed = true) }, Modifier.weight(1f), icon = "rotate-ccw", color = HearthColors.Amber, hint = tr("Giữ tiếp…", "Keep holding…"), onShortPress = tip, onAccessibilityClick = { shell.pcPower(ui, g, lang, PcPowerAction.RESTART) })
                HoldButton(tr("Giữ để tắt máy", "Hold to shut down"), { shell.pcPower(ui, g, lang, PcPowerAction.SHUTDOWN, confirmed = true) }, Modifier.weight(1f), icon = "power", hint = tr("Giữ tiếp…", "Keep holding…"), onShortPress = tip, onAccessibilityClick = { shell.pcPower(ui, g, lang, PcPowerAction.SHUTDOWN) })
            }
            Spacer(Modifier.height(10.dp))
            ShutdownTimerRow(pc.shutdownAtMs)
        } else {
            if (pc.bootSteps.isNotEmpty()) { BootSteps(pc); Spacer(Modifier.height(12.dp)) }
            PcOnButton(pc, Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(16.dp))
        Divider()
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val route = when (pc.route) { Route.LAN -> tr("qua mạng nhà", "at home"); Route.TAILSCALE -> tr("qua Tailscale", "over Tailscale"); Route.NONE -> "" }
            // With the PC off, a silent agent is expected, not a fault.
            val waiting = pc.agent == Link.OFFLINE && !pc.isOn
            Dot((if (waiting) Tone.NEUTRAL else pc.agent.tone()).color(), 7.dp); Spacer(Modifier.width(9.dp))
            Text(if (waiting) tr("Agent nối lại khi PC bật", "The agent reconnects when the PC is on") else tr("Agent ${pc.agent.label(lang).lowercase()}", "Agent ${pc.agent.label(lang).lowercase()}") + if (pc.agent == Link.CONNECTED && route.isNotEmpty()) " $route" else "", style = HearthType.Small, maxLines = 1, modifier = Modifier.weight(1f), overflow = TextOverflow.Ellipsis)
            // Says how the PC is turned on only once that is set up; otherwise it is the way to set it up.
            val ha = remember(cfg.connections.haToken, shell.sheet == null) { g.demo || g.vault.get(cfg.connections.haToken.name) != null }
            val blynk = remember(cfg.connections.blynkToken, shell.sheet == null) { g.vault.get(cfg.connections.blynkToken.name) != null }
            val way = when {
                ha && (g.demo || cfg.pc.wolMac != null) -> tr("Bật qua Home Assistant", "Turns on through Home Assistant")
                cfg.pc.wolMac != null -> tr("Bật bằng Wake-on-LAN", "Turns on with Wake-on-LAN")
                blynk -> tr("Bật bằng Blynk ${cfg.pc.blynkPowerPin}", "Turns on with Blynk ${cfg.pc.blynkPowerPin}")
                else -> null
            }
            if (way != null) Text(way, style = HearthType.Small, maxLines = 1)
            else TextLink(tr("Cài cách bật PC", "Set up power-on"), { shell.openPcSetup() })
            IconButtonH("settings", { shell.openPcSetup() }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Thiết lập PC", "PC setup"))
        }
    }
}

/** Turns the PC off later: a button, or the time left and a way out once it is set. */
@Composable
private fun ShutdownTimerRow(atMs: Long?) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    if (atMs == null) { HButton(tr("Hẹn giờ tắt máy", "Shut down later"), { shell.pcTimer() }, Modifier.fillMaxWidth(), icon = "timer"); return }
    val cfg by g.config.config.state()
    val left = ((atMs - rememberNow(1_000)) / 1000).coerceAtLeast(0)
    Row(
        Modifier.fillMaxWidth().height(HearthDims.Touch).clip(HearthShapeSmall).background(HearthColors.Amber.copy(alpha = 0.10f)).border(1.dp, HearthColors.Amber.copy(alpha = 0.4f), HearthShapeSmall).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HIcon("timer", tint = HearthColors.Amber, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            tr("Tắt lúc ${clock(atMs, cfg.tablet.use24h)}, còn ", "Off at ${clock(atMs, cfg.tablet.use24h)}, in ") + if (left < 60) tr("$left giây", "$left s") else duration(left, lang),
            style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        HButton(tr("Đổi", "Change"), { shell.pcTimer() }, style = ButtonStyle.GHOST, compact = true)
        Spacer(Modifier.width(12.dp))
        HButton(tr("Hủy", "Cancel"), { ui.run(lang.t("Đã hủy hẹn giờ tắt máy", "Shutdown timer cancelled")) { g.pc.cancelShutdown() } }, style = ButtonStyle.GHOST, compact = true)
    }
}

fun ShellState.pcTimer() { sheet = SheetRequest(560.dp) { close -> ShutdownTimerSheet(close) } }

/** "After 1 h 30" or "at 23:30", whichever is easier to think in. */
@Composable
private fun ColumnScope.ShutdownTimerSheet(close: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val pc by g.pc.state.state()
    val now = rememberNow(5_000)
    val today = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault())
    var after by remember { mutableStateOf(true) }
    var minutes by remember { mutableStateOf(60) }
    // The next round quarter hour that is at least half an hour away.
    var at by remember { mutableStateOf(((today.hour * 60 + today.minute + 44) / 15 * 15) % 1440) }
    val end = if (after) today.plusMinutes(minutes.toLong()) else today.withHour(at / 60).withMinute(at % 60).withSecond(0).withNano(0).let { if (it <= today.plusMinutes(1)) it.plusDays(1) else it }
    val sec = java.time.Duration.between(today, end).seconds.toInt().coerceAtMost(24 * 3600)
    Text(tr("Hẹn giờ tắt PC", "Shut the PC down later"), style = HearthType.Title)
    Spacer(Modifier.height(16.dp))
    Segmented(listOf(true to tr("Sau một lúc", "After"), false to tr("Đúng giờ", "At a time")), after, { after = it }, Modifier.fillMaxWidth(), fill = true)
    Spacer(Modifier.height(20.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        @Composable fun unit(name: String, value: Int, pad: Boolean, by: (Int) -> Unit, step: Int) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Stepper(if (pad) "%02d".format(value) else "$value", { by(-step) }, { by(step) }, label = name)
            Text(name, style = HearthType.Small)
        }
        if (after) {
            fun by(n: Int) { minutes = (minutes + n).coerceIn(5, 23 * 60 + 55) }
            unit(tr("giờ", "hours"), minutes / 60, false, { by(it * 60) }, 1)
            unit(tr("phút", "minutes"), minutes % 60, false, { by(it) }, 5)
        } else {
            fun by(n: Int) { at = (at + n).mod(1440) }
            unit(tr("giờ", "hour"), at / 60, true, { by(it * 60) }, 1)
            unit(tr("phút", "minute"), at % 60, true, { by(it) }, 5)
        }
    }
    if (after) {
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            listOf(15, 30, 60, 90, 120, 180).forEach { m -> Chip(if (m < 60) tr("$m phút", "$m min") else if (m % 60 == 0) tr("${m / 60} giờ", "${m / 60} h") else "${m / 60}h${m % 60}", minutes == m, { minutes = m }) }
        }
    }
    Spacer(Modifier.height(20.dp))
    val time = clock(end.toInstant().toEpochMilli(), cfg.tablet.use24h)
    Text(
        pc.blocked(lang) ?: (tr("PC tắt lúc $time", "The PC turns off at $time") + (if (end.toLocalDate() != today.toLocalDate()) tr(" ngày mai", " tomorrow") else "") + tr(", sau ${duration(sec + 30L, lang)}. Việc chưa lưu trên PC sẽ mất.", ", in ${duration(sec + 30L, lang)}. Unsaved work on the PC will be lost.")),
        style = HearthType.Small,
    )
    Spacer(Modifier.height(18.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
        HButton(tr("Đóng", "Close"), close, style = ButtonStyle.GHOST)
        HButton(tr("Hẹn giờ", "Set timer"), {
            ui.run(lang.t("PC sẽ tắt lúc $time", "The PC turns off at $time")) { g.pc.shutdownIn(sec) }
            close()
        }, icon = "timer", style = ButtonStyle.PRIMARY, enabled = pc.blocked(lang) == null)
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun PcPerformance(m: Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val pc by g.pc.state.state()
    val st = pc.stats
    HearthCard(m) {
        CardHeader("gauge", tr("Hiệu năng", "Performance")) {
            if (pc.power == PcPower.ON && st == null) TextLink(tr("Thử lại", "Retry"), { ui.run { g.pc.refresh(); Result.success(Unit) } }, icon = "refresh-cw")
            if (pc.agent == Link.NOT_SET_UP) TextLink(tr("Ghép nối agent", "Pair the agent"), { shell.openPcSetup() })
        }
        if (st == null) {
            Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                IconBadge("gauge", null, 48.dp)
                Spacer(Modifier.height(12.dp))
                Text(pc.blocked(lang) ?: tr("Đang chờ số liệu", "Waiting for readings"), style = HearthType.Title)
                Text(tr("CPU, GPU, RAM và ổ đĩa hiện ở đây khi PC chạy.", "CPU, GPU, RAM and disk show here while the PC runs."), style = HearthType.Small)
            }
            return@HearthCard
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            LoadGraph("CPU", st.cpuPercent, st.cpuTempC, pc.cpuHistory, Modifier.weight(1f))
            LoadGraph("GPU", st.gpuPercent, st.gpuTempC, pc.gpuHistory, Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(if (st.disks.size > 1) 20.dp else 28.dp)) {
            MeterRow("RAM", st?.let { "%.1f / %.0f GB".format(it.ramUsedGb, it.ramTotalGb) }, st?.let { it.ramUsedGb / it.ramTotalGb.coerceAtLeast(1f) }, Modifier.weight(1f))
            if (st.disks.isEmpty()) MeterRow(tr("Ổ đĩa", "Disk"), st.diskPercent?.let { "${it.toInt()}%" }, st.diskPercent?.div(100f), Modifier.weight(1f))
            st.disks.forEach { d -> MeterRow(d.label(), if (st.disks.size > 2) "${d.percent.toInt()}%" else d.size(), d.percent / 100f, Modifier.weight(1f)) }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            HIcon("download", tint = HearthColors.Muted, size = 16.dp); Spacer(Modifier.width(8.dp))
            Text(st?.let { speed(it.netDownKbps) } ?: "–", style = HearthType.Label)
            Spacer(Modifier.width(24.dp))
            HIcon("upload", tint = HearthColors.Muted, size = 16.dp); Spacer(Modifier.width(8.dp))
            Text(st?.let { speed(it.netUpKbps) } ?: "–", style = HearthType.Label)
        }
    }
}

private fun PcDisk.size() = if (totalGb >= 1000f) "%.1f / %.1f TB".format(usedGb / 1024f, totalGb / 1024f) else "%.0f / %.0f GB".format(usedGb, totalGb)

/** The agent reports kilobits per second. */
private fun speed(kbps: Float) = if (kbps >= 1000f) "%.1f Mbps".format(kbps / 1000f) else "%.0f Kbps".format(kbps)

@Composable
private fun LoadGraph(name: String, percent: Float?, tempC: Float?, history: List<Float>, m: Modifier) {
    Column(m) {
        Row(verticalAlignment = Alignment.Bottom) {
            Stat(percent?.let { "${it.toInt()}" } ?: "–", name, Modifier.weight(1f), unit = if (percent != null) "%" else null)
            tempC?.let { Text("${it.toInt()}°C", style = HearthType.Label.copy(color = if (it >= 85f) HearthColors.Rose else if (it >= 75f) HearthColors.Amber else HearthColors.Muted)) }
        }
        Spacer(Modifier.height(8.dp))
        // The scale steps up with the load, and says so, so a quiet PC still shows its shape.
        val top = (history.maxOrNull() ?: 0f).let { if (it <= 25f) 25 else if (it <= 50f) 50 else 100 }
        Text(tr("Thang $top%", "Scale $top%"), style = HearthType.Tiny.copy(color = HearthColors.Faint))
        Sparkline(if (percent == null) emptyList() else history, Modifier.fillMaxWidth().weight(1f), color = loadColor(percent ?: 0f), min = 0f, max = top.toFloat())
        Box(Modifier.fillMaxWidth().height(1.dp).background(HearthColors.Border))
    }
}

@Composable
private fun MeterRow(name: String, value: String?, fraction: Float?, m: Modifier) {
    Column(m) {
        Row { Text(name, style = HearthType.Small, modifier = Modifier.weight(1f)); Text(value ?: "–", style = HearthType.Small.copy(color = HearthColors.Text)) }
        Spacer(Modifier.height(8.dp))
        Meter(fraction ?: 0f, color = loadColor((fraction ?: 0f) * 100f))
    }
}

@Composable
private fun PinnedCard(m: Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val pins = cfg.launch.filter { it.pinned }.ifEmpty { cfg.launch.take(4) }
    HearthCard(m, padding = PaddingValues(HearthDims.PadSmall)) {
        CardHeader("star", tr("Mở nhanh", "Pinned")) { if (cfg.launch.size > 4) TextLink(tr("Tất cả", "All"), { shell.open(Section.PC, 3) }) }
        Spacer(Modifier.height(10.dp))
        if (pins.isEmpty()) Text(tr("Danh sách lấy từ Hearth Agent. Ghép nối PC để thấy ứng dụng.", "The list comes from Hearth Agent. Pair the PC to see its apps."), style = HearthType.Small)
        else FitGrid(pins, Modifier.weight(1f).fillMaxWidth(), 84.dp, 76.dp, maxCols = 2) { l, tm ->
            Column(
                tm.pressable({ shell.launchOnPc(ui, g, lang, l) }, shape = HearthShapeTile).clip(HearthShapeTile).background(HearthColors.Card2).border(1.dp, HearthColors.Border, HearthShapeTile).padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                IconBadge(Logos.or(l.name, l.icon), l.tint.color(), 40.dp)
                Spacer(Modifier.height(7.dp))
                Text(l.name, style = HearthType.TileLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ---------- Remote ----------

private val combos = listOf(
    "Esc", "Tab", "Enter", "Win",
    "Ctrl+C", "Ctrl+V", "Ctrl+Z", "Space",
    "Alt+Tab", "Alt+F4", "Win+D", "F11",
)

@Composable
private fun PcRemote() {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val pc by g.pc.state.state()
    val cfg by g.config.config.state()
    val why = pc.blocked(lang)
    val ready = why == null
    val gap = Arrangement.spacedBy(HearthDims.Gap)
    Row(Modifier.fillMaxSize(), horizontalArrangement = gap) {
        HearthCard(Modifier.weight(1.35f).fillMaxHeight()) {
            val live = cfg.tablet.screenPreviewEnabled && ready
            val frame = rememberScreenFrame(live)
            CardHeader("mouse-pointer-2", tr("Bàn di chuột", "Trackpad")) {
                Text(tr("Xem màn hình PC", "Show PC screen"), style = HearthType.Small)
                Toggle(cfg.tablet.screenPreviewEnabled, { on ->
                    ui.run {
                        // It may have been allowed on the PC after the tablet connected, so ask before saying no.
                        if (on && !g.pc.state.value.screenPreviewAllowed) g.pc.refresh()
                        if (on && !g.pc.state.value.screenPreviewAllowed) ui.say(lang.t("Trên PC, bấm chuột phải vào biểu tượng Hearth Agent cạnh đồng hồ và chọn \"Cho xem trước màn hình\" trước", "On the PC, right-click the Hearth Agent icon by the clock and turn on \"Cho xem trước màn hình\" first"), Tone.WARN)
                        else g.scope.launchUpdate(g) { it.copy(tablet = it.tablet.copy(screenPreviewEnabled = on)) }
                        Result.success(Unit)
                    }
                }, label = tr("Xem màn hình PC", "Show PC screen"), enabled = ready)
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = if (ready) 1f else 0.5f }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(HearthShapeTile).background(HearthColors.Bg).border(1.dp, HearthColors.Border2, HearthShapeTile)
                        .pointerInput(ready) { if (ready) detectDragGestures { ch, d -> ch.consume(); g.pc.mouseMove(d.x * 1.6f, d.y * 1.6f) } }
                        .pointerInput(ready) { if (ready) detectTapGestures(onTap = { g.pc.click(MouseButton.LEFT) }, onDoubleTap = { g.pc.click(MouseButton.LEFT, true) }, onLongPress = { g.pc.click(MouseButton.RIGHT) }) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (frame != null) Image(frame, tr("Màn hình PC", "PC screen"), Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        HIcon(if (ready) "hand" else "monitor-off", tint = HearthColors.Faint, size = 30.dp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            why ?: if (live) (if (g.demo) tr("Dữ liệu mẫu không có hình màn hình", "Demo data has no screen picture") else tr("Đang chờ hình từ PC…", "Waiting for the PC's picture…"))
                            else tr("Kéo để di chuột\nChạm để bấm, giữ để bấm chuột phải", "Drag to move\nTap to click, hold to right-click"),
                            style = HearthType.Small, textAlign = TextAlign.Center,
                        )
                    }
                }
                Column(
                    Modifier.width(56.dp).fillMaxHeight().clip(HearthShapeTile).background(HearthColors.Card2).border(1.dp, HearthColors.Border, HearthShapeTile)
                        .pointerInput(ready) { if (ready) detectVerticalDragGestures { ch, d -> ch.consume(); g.pc.scroll(-d / 8f) } }.padding(vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    HIcon("chevron-up", tint = HearthColors.Muted)
                    Text(tr("Cuộn", "Scroll"), style = HearthType.Tiny)
                    HIcon("chevron-down", tint = HearthColors.Muted)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HButton(tr("Chuột trái", "Left click"), { g.pc.click(MouseButton.LEFT) }, Modifier.weight(1f), enabled = ready)
                HButton(tr("Chuột phải", "Right click"), { g.pc.click(MouseButton.RIGHT) }, Modifier.weight(1f), enabled = ready)
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = gap) {
            TypeCard(ready)
            HearthCard(Modifier.weight(1f).fillMaxWidth()) {
                CardHeader("command", tr("Phím thường dùng", "Everyday keys"))
                Spacer(Modifier.height(14.dp))
                FitGrid(combos, Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = if (ready) 1f else 0.5f }, 80.dp, 48.dp, maxCols = 3) { combo, tm ->
                    Box(
                        tm.pressable({ if (ready) ui.run { g.pc.sendKeys(combo) } else ui.say(why ?: "", Tone.WARN) }, shape = HearthShapeSmall).clip(HearthShapeSmall)
                            .background(HearthColors.Card2).border(1.dp, HearthColors.Border2, HearthShapeSmall),
                        contentAlignment = Alignment.Center,
                    ) { Text(combo, style = HearthType.Label, maxLines = 1) }
                }
            }
        }
    }
}

@Composable
private fun TypeCard(ready: Boolean) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    var text by remember { mutableStateOf("") }
    fun send() { if (ready && text.isNotEmpty()) { val sent = text; ui.run { g.pc.sendText(sent).onSuccess { if (text == sent) text = "" } } } }
    HearthCard(Modifier.fillMaxWidth()) {
        CardHeader("keyboard", tr("Gõ chữ lên PC", "Type on the PC"))
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(HearthDims.Touch).clip(HearthShapeSmall).background(HearthColors.Bg).border(1.dp, HearthColors.Border2, HearthShapeSmall).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) Text(tr("Chữ gõ ở đây hiện trên PC", "Text typed here appears on the PC"), style = HearthType.Small.copy(color = HearthColors.Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), textStyle = HearthType.Body, singleLine = true, cursorBrush = SolidColor(HearthColors.Mint),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                )
            }
            Spacer(Modifier.width(10.dp))
            HButton(tr("Gửi", "Send"), { send() }, icon = "send", style = ButtonStyle.PRIMARY, enabled = ready && text.isNotEmpty())
        }
    }
}

/** Live screen preview at about one frame a second, only while it's turned on. */
@Composable
private fun rememberScreenFrame(enabled: Boolean): ImageBitmap? {
    val g = LocalGraph.current
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(enabled) {
        if (!enabled) { img = null; return@LaunchedEffect }
        runCatching { g.pc.screenFrames(1).collect { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()?.let { img = it } } }
    }
    return img
}

// ---------- Launcher ----------

@Composable
private fun PcLauncher() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    if (cfg.launch.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Unreachable(tr("Chưa có gì để mở", "Nothing to open yet"), tr("Danh sách ứng dụng, trang web và script nằm trong Hearth Agent trên PC. Ghép nối để thấy chúng ở đây.", "Apps, websites and scripts are listed in Hearth Agent on the PC. Pair it to see them here."), tr("Ghép nối PC", "Pair the PC"), { shell.openPcSetup() }, icon = "rocket", actionIcon = "link")
        }
        return
    }
    val groups = listOf(LaunchKind.APP to tr("Ứng dụng", "Apps"), LaunchKind.URL to tr("Trang web", "Websites"), LaunchKind.SCRIPT to tr("Script trên PC", "Scripts on the PC"))
        .map { (k, name) -> name to cfg.launch.filter { it.kind == k } }.filter { it.second.isNotEmpty() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val rows = groups.sumOf { (it.second.size + 3) / 4 }
        // Tiles grow to fill the page; only an unusually long list scrolls.
        val h = ((maxHeight - 36.dp * groups.size - 18.dp * (groups.size - 1) - 10.dp * (rows - groups.size)) / rows).coerceIn(64.dp, 118.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            groups.forEach { (name, list) ->
                Column {
                    Text(name, style = HearthType.Title, modifier = Modifier.height(36.dp))
                    list.chunked(4).forEachIndexed { i, row ->
                        Row(Modifier.padding(top = if (i == 0) 0.dp else 10.dp).height(h), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { LaunchTile(it, Modifier.weight(1f).fillMaxHeight()) }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LaunchTile(item: LaunchItem, m: Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    fun pin() = ui.change(g, if (item.pinned) lang.t("Đã bỏ ghim ${item.name}", "${item.name} unpinned") else lang.t("Đã ghim ${item.name} ở trang tổng quan", "${item.name} pinned to the overview"), undo = { c -> c.copy(launch = c.launch.map { if (it.id == item.id) it.copy(pinned = item.pinned) else it }) }) { c -> c.copy(launch = c.launch.map { if (it.id == item.id) it.copy(pinned = !item.pinned) else it }) }
    Row(
        m.pressable({ shell.launchOnPc(ui, g, lang, item) }, { pin() }, shape = HearthShapeTile).clip(HearthShapeTile).background(HearthColors.Card).border(1.dp, HearthColors.Border, HearthShapeTile).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(Logos.or(item.name, item.icon), if (item.kind == LaunchKind.SCRIPT) null else item.tint.color(), 44.dp)
        Spacer(Modifier.width(12.dp))
        Text(if (item.kind == LaunchKind.SCRIPT) item.name.substringBeforeLast('.') else item.name, style = HearthType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconButtonH("star", { pin() }, bare = true, solid = item.pinned, tint = if (item.pinned) HearthColors.Amber else HearthColors.Faint, contentDescription = if (item.pinned) tr("Bỏ ghim", "Unpin") else tr("Ghim", "Pin"))
    }
}
