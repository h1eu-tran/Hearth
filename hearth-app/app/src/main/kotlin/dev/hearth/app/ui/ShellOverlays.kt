package dev.hearth.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hearth.domain.calendarNow
import dev.hearth.model.AlertLevel
import dev.hearth.model.DeviceCommand
import dev.hearth.model.PcPowerAction
import dev.hearth.model.StepStatus
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthMotion
import dev.hearth.ui.theme.HearthShape
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthShapeTile
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay
import java.text.Normalizer
import java.time.YearMonth

@Composable
private fun Modifier.swallowTaps() = clickable(remember { MutableInteractionSource() }, indication = null) {}

@Composable
internal fun BoxScope.AlertsDrawer(open: Boolean, onClose: () -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val ui = LocalUi.current
    val alerts by g.alerts.alerts.state()
    val activity by g.alerts.activity.state()
    var tab by remember { mutableStateOf(0) }
    Scrim(open, onClose)
    val reduce = LocalReduceMotion.current
    AnimatedVisibility(
        open, Modifier.align(Alignment.CenterEnd),
        enter = if (reduce) fadeIn(snap()) else slideInHorizontally(HearthMotion.slow()) { it },
        exit = if (reduce) fadeOut(snap()) else slideOutHorizontally(HearthMotion.normal()) { it },
    ) {
        if (open) BackHandler(onBack = onClose)
        val edge = RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp)
        Column(Modifier.width(440.dp).fillMaxHeight().clip(edge).background(HearthColors.Card).border(1.dp, HearthColors.Border2, edge).swallowTaps().padding(HearthDims.Page)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Cảnh báo và hoạt động", "Alerts and activity"), Modifier.weight(1f), style = HearthType.Title)
                IconButtonH("x", onClose, contentDescription = tr("Đóng", "Close"), bare = true, tint = HearthColors.Muted)
            }
            Spacer(Modifier.height(12.dp))
            val unread = alerts.count { !it.read }
            Segmented(listOf(0 to tr("Cảnh báo", "Alerts") + if (unread > 0) " ($unread)" else "", 1 to tr("Hoạt động", "Activity")), tab, { tab = it }, Modifier.fillMaxWidth(), fill = true)
            Spacer(Modifier.height(14.dp))
            if (tab == 0) {
                if (alerts.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Unreachable(tr("Không có cảnh báo nào", "No alerts"), tr("Khi có gì cần để ý, nó sẽ hiện ở đây.", "Anything that needs you will show up here."), null, {}, icon = "bell")
                } else {
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(alerts, key = { it.id }) { a ->
                            val c = when (a.level) { AlertLevel.ERROR -> HearthColors.Rose; AlertLevel.WARN -> HearthColors.Amber; AlertLevel.INFO -> HearthColors.Sky }
                            Row(
                                Modifier.fillMaxWidth().clip(HearthShapeTile).background(if (a.read) HearthColors.Card else HearthColors.Card2).border(1.dp, HearthColors.Border, HearthShapeTile).padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconBadge(if (a.level == AlertLevel.INFO) "info" else "triangle-alert", c)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(a.title, style = HearthType.Label.copy(color = if (a.read) HearthColors.Muted else HearthColors.Text))
                                    if (a.detail != null) Text(a.detail!!, style = HearthType.Tiny)
                                    Text(ago(a.atMs, lang), style = HearthType.Tiny.copy(color = HearthColors.Faint))
                                }
                                IconButtonH("x", { g.alerts.dismiss(a.id) }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Bỏ cảnh báo", "Dismiss"))
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HButton(tr("Đánh dấu đã đọc", "Mark all read"), { g.alerts.markAllRead() }, Modifier.weight(1f), enabled = unread > 0)
                        HButton(tr("Xóa hết", "Clear all"), { g.alerts.clear(); ui.say(lang.t("Đã xóa cảnh báo", "Alerts cleared")) }, Modifier.weight(1f), style = ButtonStyle.GHOST)
                    }
                }
            } else if (activity.isEmpty()) Text(tr("Chưa có hoạt động nào.", "No activity yet."), style = HearthType.Small)
            else LazyColumn(Modifier.weight(1f)) {
                items(activity) { e -> ListRow(e.text, null, icon = e.icon) { Text(pastClock(e.atMs, lang), style = HearthType.Tiny) } }
            }
        }
    }
}

private data class Command(val icon: String, val title: String, val group: String, val run: () -> Unit)

private fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace('đ', 'd')

@Composable
internal fun BoxScope.CommandPalette(open: Boolean, onClose: () -> Unit) {
    val reduce = LocalReduceMotion.current
    Scrim(open, onClose)
    AnimatedVisibility(open, Modifier.align(Alignment.TopCenter).padding(top = 64.dp), enter = fadeIn(if (reduce) snap() else HearthMotion.normal()), exit = fadeOut(if (reduce) snap() else HearthMotion.fast())) {
        if (open) BackHandler(onBack = onClose)
        PaletteBody(onClose)
    }
}

@Composable
private fun PaletteBody(onClose: () -> Unit) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    val pc by g.pc.state.state()
    var q by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val commands = buildList {
        val gScene = tr("Chạy cảnh", "Run scene")
        cfg.scenes.forEach { s -> add(Command(s.icon, s.name, gScene) { g.scenes.run(s) }) }
        if (!pc.isOn) add(Command("power", tr("Bật PC", "Turn PC on"), "PC") { shell.pcPower(ui, g, lang, PcPowerAction.ON) })
        else {
            add(Command("lock", tr("Khóa PC", "Lock PC"), "PC") { shell.pcPower(ui, g, lang, PcPowerAction.LOCK) })
            add(Command("moon", tr("Cho PC ngủ", "Sleep PC"), "PC") { shell.pcPower(ui, g, lang, PcPowerAction.SLEEP) })
            add(Command("power", tr("Tắt PC", "Shut down PC"), "PC") { shell.pcPower(ui, g, lang, PcPowerAction.SHUTDOWN) })
        }
        val gDev = tr("Thiết bị", "Device")
        cfg.devices.filter { isToggleable(it.type) }.sortedByDescending { it.favourite }.forEach { d ->
            val on = devices[d.id]?.on == true
            add(Command(d.icon(), (if (on) tr("Tắt ", "Turn off ") else tr("Bật ", "Turn on ")) + d.name, gDev) { ui.run { g.home.send(d.id, DeviceCommand.Power(!on)) } })
        }
        val gAct = tr("Nút bấm", "Button")
        cfg.actions.forEach { a -> add(Command(a.icon, a.name, gAct) { shell.runAction(ui, g, lang, a) }) }
        val gOpen = tr("Mở trên PC", "Open on PC")
        cfg.launch.forEach { l -> add(Command(l.icon, l.name, gOpen) { shell.launchOnPc(ui, g, lang, l) }) }
        val gSec = tr("Đi tới", "Go to")
        Section.entries.forEach { s -> add(Command(s.icon, tr(s.vi, s.en), gSec) { shell.section = s }) }
    }
    val words = fold(q.trim()).split(' ').filter { it.isNotEmpty() }
    val shown = if (words.isEmpty()) commands else commands.filter { c -> val t = fold(c.title + " " + c.group); words.all { it in t } }
    Column(Modifier.width(600.dp).clip(HearthShape).background(HearthColors.Card).border(1.dp, HearthColors.Border2, HearthShape).swallowTaps().padding(16.dp)) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(HearthShapeSmall).background(HearthColors.Bg).border(1.dp, HearthColors.Border2, HearthShapeSmall).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HIcon("search", tint = HearthColors.Muted, size = 18.dp)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (q.isEmpty()) Text(tr("Cảnh, thiết bị, ứng dụng…", "Scenes, devices, apps…"), style = HearthType.Body.copy(color = HearthColors.Faint))
                BasicTextField(q, { q = it }, Modifier.fillMaxWidth().focusRequester(focus), textStyle = HearthType.Body, singleLine = true, cursorBrush = SolidColor(HearthColors.Mint))
            }
            IconButtonH("x", onClose, size = 44.dp, bare = true, tint = HearthColors.Muted, contentDescription = tr("Đóng", "Close"))
        }
        Spacer(Modifier.height(10.dp))
        if (shown.isEmpty()) Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
            Unreachable(tr("Không tìm thấy “$q”", "Nothing matches “$q”"), tr("Thử tên phòng, cảnh hoặc ứng dụng.", "Try a room, scene or app name."), null, {}, icon = "search")
        } else LazyColumn(Modifier.heightIn(max = 416.dp)) {
            items(shown) { c ->
                Row(Modifier.fillMaxWidth().height(52.dp).pressable({ onClose(); c.run() }, shape = HearthShapeSmall).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(c.icon)
                    Spacer(Modifier.width(14.dp))
                    Text(c.title, style = HearthType.Label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(c.group, style = HearthType.Tiny)
                }
            }
        }
    }
}

@Composable
fun StepIcon(status: StepStatus) {
    val (icon, tint) = when (status) {
        StepStatus.DONE -> "circle-check" to HearthColors.Mint
        StepStatus.RUNNING -> "loader-circle" to HearthColors.Sky
        StepStatus.FAILED -> "circle-x" to HearthColors.Rose
        StepStatus.SKIPPED -> "arrow-right" to HearthColors.Muted
        StepStatus.CANCELLED -> "circle-x" to HearthColors.Muted
        StepStatus.PENDING -> "circle-dot" to HearthColors.Faint
    }
    HIcon(icon, tint = tint, size = 18.dp)
}

@Composable
internal fun BoxScope.SceneRunPanel() {
    val g = LocalGraph.current
    val run by g.scenes.current.state()
    val r = run
    // One-step runs, mostly automations, stay a small pill so they never cover a control.
    var open by remember(r?.runId) { mutableStateOf((r?.steps?.size ?: 0) > 1) }
    val small = r != null && !open && !(r.finished && r.failed)
    AnimatedVisibility(small, Modifier.align(Alignment.BottomStart).padding(start = HearthDims.Rail + HearthDims.Page, bottom = 4.dp), enter = fadeIn(HearthMotion.normal()), exit = fadeOut(HearthMotion.fast())) {
        if (r == null) return@AnimatedVisibility
        Row(
            Modifier.height(HearthDims.Touch).widthIn(max = 280.dp).pressable({ open = true }, shape = HearthShapeSmall).clip(HearthShapeSmall).background(HearthColors.Card2).border(1.dp, HearthColors.Border2, HearthShapeSmall).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepIcon(when { r.cancelled -> StepStatus.CANCELLED; r.finished -> StepStatus.DONE; else -> StepStatus.RUNNING })
            Spacer(Modifier.width(10.dp))
            Text(r.sceneName, style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    AnimatedVisibility(r != null && !small, Modifier.align(Alignment.BottomEnd).padding(end = HearthDims.Page, bottom = HearthDims.Footer), enter = fadeIn(HearthMotion.normal()), exit = fadeOut(HearthMotion.fast())) {
        if (r == null) return@AnimatedVisibility
        Column(Modifier.width(360.dp).clip(HearthShape).background(HearthColors.Card2).border(1.dp, HearthColors.Border2, HearthShape).swallowTaps().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.sceneName, style = HearthType.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            r.cancelled -> tr("Đã dừng", "Stopped")
                            r.finished && r.failed -> tr("Xong, có bước lỗi", "Finished, some steps failed")
                            r.finished -> tr("Đã xong", "Done")
                            r.steps.size <= 1 -> tr("Đang chạy", "Running")
                            else -> tr("Đang chạy bước ${(r.doneCount + 1).coerceAtMost(r.steps.size)} trên ${r.steps.size}", "Running step ${(r.doneCount + 1).coerceAtMost(r.steps.size)} of ${r.steps.size}")
                        },
                        style = HearthType.Small,
                    )
                }
                if (!r.finished) IconButtonH("chevron-down", { open = false }, contentDescription = tr("Thu nhỏ", "Minimize"), bare = true, tint = HearthColors.Muted)
                if (r.finished) IconButtonH("x", { g.scenes.dismiss() }, contentDescription = tr("Đóng", "Close"), bare = true, tint = HearthColors.Muted)
                else HButton(tr("Dừng", "Stop"), { g.scenes.cancel() }, icon = "square", style = ButtonStyle.DANGER)
            }
            Spacer(Modifier.height(12.dp))
            Meter(if (r.steps.isEmpty()) 1f else r.doneCount / r.steps.size.toFloat(), color = if (r.failed) HearthColors.Rose else HearthColors.Mint)
            Spacer(Modifier.height(10.dp))
            // Long scenes show the part that's happening now.
            val from = (r.doneCount - 3).coerceIn(0, (r.steps.size - 8).coerceAtLeast(0))
            r.steps.drop(from).take(8).forEach { s ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    StepIcon(s.status)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(s.label, style = HearthType.Small.copy(color = if (s.status == StepStatus.PENDING) HearthColors.Muted else HearthColors.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (s.detail != null && s.status == StepStatus.FAILED) Text(s.detail!!, style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    LaunchedEffect(r?.finished, r?.failed) { if (r?.finished == true && !r.failed) { delay(4000); g.scenes.dismiss() } }
}

/** When nobody's around: the month, the time and what's next, dim on black. The PC glows underneath while it's on. Any tap wakes it. */
@Composable
internal fun BoxScope.Screensaver() {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    val last by g.env.lastInteractionMs.state()
    val run by g.scenes.current.state()
    val shell = LocalShell.current
    val now = rememberNow(5_000)
    val idle = cfg.tablet.screensaverAfterMin > 0 && now - last > cfg.tablet.screensaverAfterMin * 60_000L
    val show = shell.resting || (idle && run == null && !shell.paletteOpen && shell.deviceSheet == null)
    LaunchedEffect(show) { shell.covered = show }
    val weather by g.weather.weather.state()
    val pc by g.pc.state.state()
    val alerts by g.alerts.alerts.state()
    val lang = LocalLang.current
    AnimatedVisibility(show, enter = fadeIn(HearthMotion.slow()), exit = fadeOut(HearthMotion.fast())) {
        if (show) BackHandler { shell.resting = false; g.env.touched() }
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .clickable(remember { MutableInteractionSource() }, indication = null) { shell.resting = false; g.env.touched() },
            contentAlignment = Alignment.Center,
        ) {
            val bright = (cfg.tablet.screensaverDimPercent.coerceIn(10, 100) / 100f + 0.35f).coerceAtMost(1f)
            val glow = heatColor(pc.stats?.let { s -> listOfNotNull(s.cpuTempC, s.gpuTempC).maxOrNull() })
            if (pc.isOn) Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = bright }) {
                val c = Offset(size.width / 2, size.height)
                scale(1f, 0.4f, c) { drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.2f), Color.Transparent), c, size.width * 0.5f), size.width * 0.5f, c) }
            }
            // Drifts a little every minute so the wall panel doesn't burn in.
            val step = (now / 60_000L % 8).toInt()
            val allCalendars by g.calendar.state.state()
            val cal = remember(allCalendars, cfg.calendar.hidden) { allCalendars.shown(cfg.calendar.hidden) }
            val events = cal.events
            val today = calendarNow(now).toLocalDate()
            Column(
                Modifier.offset(x = ((step % 4) * 10 - 15).dp, y = ((step / 2) * 8 - 12).dp).graphicsLayer { alpha = bright }.padding(horizontal = 64.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(72.dp), verticalAlignment = Alignment.CenterVertically) {
                    MonthGrid(YearMonth.from(today), today, events, cal, cell = 76.dp, number = HearthType.Display.copy(fontWeight = FontWeight.Medium), title = HearthType.Display, modifier = Modifier.weight(1.1f))
                    Column(Modifier.weight(1f)) {
                        Text(clock(now, cfg.tablet.use24h), style = if (cfg.tablet.use24h) HearthType.Clock.copy(fontSize = HearthType.Clock.fontSize * 1.3f, lineHeight = HearthType.Clock.lineHeight * 1.25f) else HearthType.Clock, maxLines = 1, softWrap = false)
                        Text(longDate(lang), style = HearthType.Display.copy(color = HearthColors.Muted, fontWeight = FontWeight.Medium))
                        Spacer(Modifier.height(32.dp))
                        RestEvents(events, cal, cfg.tablet.use24h)
                    }
                }
                Spacer(Modifier.height(28.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    weather?.let { RestFact(weatherIcon(it.code), "${it.tempC}° ${it.label.lowercase()}") }
                    RestFact("monitor", "PC " + pc.power.label(lang).lowercase())
                    upcoming(cfg).firstOrNull()?.let { RestFact(it.icon, "${it.name} ${minuteLabel(it.minute)}") }
                    val unread = alerts.count { !it.read }
                    if (unread > 0) RestFact("bell", tr("$unread cảnh báo mới", "$unread new alerts"), HearthColors.Amber)
                }
            }
        }
    }
}

@Composable
private fun RestFact(icon: String, text: String, tint: Color = HearthColors.Muted) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        HIcon(icon, tint = tint, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, style = HearthType.Title.copy(fontSize = HearthType.Title.fontSize * 1.15f, lineHeight = HearthType.Title.lineHeight * 1.15f, color = if (tint == HearthColors.Muted) HearthColors.Text.copy(alpha = 0.8f) else tint))
    }
}
