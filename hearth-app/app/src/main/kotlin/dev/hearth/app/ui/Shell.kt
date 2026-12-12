package dev.hearth.app.ui

import android.app.Activity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.hearth.app.AppGraph
import dev.hearth.domain.run
import dev.hearth.model.AlertLevel
import dev.hearth.model.DeviceCommand
import dev.hearth.model.Health
import dev.hearth.model.Link
import dev.hearth.model.PcPower
import dev.hearth.model.PcPowerAction
import dev.hearth.model.StepStatus
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.ConfirmSheet
import dev.hearth.ui.components.Dot
import dev.hearth.ui.components.Eyebrow
import dev.hearth.ui.components.HButton
import dev.hearth.ui.components.IconBadge
import dev.hearth.ui.components.IconButtonH
import dev.hearth.ui.components.Meter
import dev.hearth.ui.components.Scrim
import dev.hearth.ui.components.Segmented
import dev.hearth.ui.components.StatusPill
import dev.hearth.ui.components.ToastHost
import dev.hearth.ui.components.Tone
import dev.hearth.ui.components.color
import dev.hearth.ui.components.pressable
import dev.hearth.ui.components.rememberToastState
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthMotion
import dev.hearth.ui.theme.HearthShape
import dev.hearth.ui.theme.HearthTheme
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay
import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class Section(val icon: String, val vi: String, val en: String) {
    HOME("house", "Trang chủ", "Home"),
    PC("monitor", "PC", "PC"),
    ROOMS("sofa", "Phòng", "Rooms"),
    SCENES("wand-sparkles", "Cảnh", "Scenes"),
    NETWORK("network", "Mạng", "Network"),
    ACTIONS("zap", "Nút", "Actions"),
    TABLET("tablet-smartphone", "Tablet", "Tablet"),
}

data class ConfirmRequest(val title: String, val body: String, val label: String, val hold: Boolean, val danger: Boolean = true, val action: () -> Unit)

/** What's open on top of the page. One place, so any screen can open a sheet or ask to confirm. */
@Stable
class ShellState {
    var section by mutableStateOf(Section.HOME)
    var alertsOpen by mutableStateOf(false)
    var paletteOpen by mutableStateOf(false)
    var deviceSheet by mutableStateOf<String?>(null)
    var confirm by mutableStateOf<ConfirmRequest?>(null)
    var roomPage by mutableStateOf<String?>(null)
    /** Which page of Tablet settings is open, so other screens can jump to Rooms & devices. */
    var tabletPage by mutableStateOf(0)

    fun openRoomEditor() { tabletPage = TABLET_ROOMS_PAGE; section = Section.TABLET }
}

const val TABLET_ROOMS_PAGE = 2

val LocalShell = staticCompositionLocalOf<ShellState> { error("No shell") }

@Composable
fun rememberNow(periodMs: Long = 1000): Long {
    val v by produceState(System.currentTimeMillis()) { while (true) { delay(periodMs); value = System.currentTimeMillis() } }
    return v
}

@Composable
fun HearthRoot(g: AppGraph, systemReduceMotion: Boolean, onRestart: () -> Unit, activity: Activity?, initialSection: Section = Section.HOME) {
    val cfg by g.config.config.state()
    val toast = rememberToastState()
    val scope = rememberCoroutineScope()
    val shell = remember { ShellState().also { it.section = initialSection } }
    val ui = remember { Ui(scope, toast) { g.config.config.value.tablet.language } }
    CompositionLocalProvider(LocalGraph provides g, LocalLang provides cfg.tablet.language, LocalUi provides ui, LocalShell provides shell) {
        HearthTheme(reduceMotion = cfg.tablet.reduceMotion || systemReduceMotion) {
            Box(Modifier.fillMaxSize().background(HearthColors.Bg)) {
                Row(Modifier.fillMaxSize()) {
                    Rail(shell.section) { shell.section = it }
                    Column(Modifier.weight(1f).fillMaxHeight().padding(end = HearthDims.Pad)) {
                        TopBar()
                        Banner()
                        val reduce = LocalReduceMotion.current
                        AnimatedContent(
                            shell.section,
                            Modifier.weight(1f).fillMaxWidth().padding(bottom = HearthDims.Pad),
                            transitionSpec = { if (reduce) fadeIn(snap()) togetherWith fadeOut(snap()) else fadeIn(HearthMotion.normal()) togetherWith fadeOut(HearthMotion.fast()) },
                            label = "section",
                        ) { s ->
                            when (s) {
                                Section.HOME -> HomeScreen()
                                Section.PC -> PcScreen()
                                Section.ROOMS -> RoomsScreen()
                                Section.SCENES -> ScenesScreen()
                                Section.NETWORK -> NetworkScreen()
                                Section.ACTIONS -> ActionsScreen()
                                Section.TABLET -> TabletScreen(onRestart, activity)
                            }
                        }
                    }
                }
                AlertsDrawer(shell.alertsOpen) { shell.alertsOpen = false }
                CommandPalette(shell.paletteOpen) { shell.paletteOpen = false }
                DeviceSheet(shell.deviceSheet) { shell.deviceSheet = null }
                val c = shell.confirm
                ConfirmSheet(
                    visible = c != null, title = c?.title.orEmpty(), body = c?.body.orEmpty(), confirmLabel = c?.label.orEmpty(),
                    cancelLabel = tr("Hủy", "Cancel"), onConfirm = { c?.action?.invoke() }, onDismiss = { shell.confirm = null },
                    hold = c?.hold == true, holdHint = tr("Giữ để xác nhận…", "Keep holding…"), danger = c?.danger != false,
                )
                SceneRunPanel()
                Screensaver()
                ToastHost(toast)
            }
        }
    }
}

@Composable
private fun Rail(selected: Section, onSelect: (Section) -> Unit) {
    val alerts by LocalGraph.current.alerts.alerts.state()
    Column(
        Modifier.width(HearthDims.Rail).fillMaxHeight().padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(HearthColors.Mint), contentAlignment = Alignment.Center) {
            HIcon("house", tint = HearthColors.OnMint, size = 22.dp)
        }
        Spacer(Modifier.height(14.dp))
        Section.entries.forEach { s ->
            val on = s == selected
            Column(
                Modifier.width(76.dp).pressable({ onSelect(s) }, shape = RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp))
                    .background(if (on) HearthColors.Card2 else androidx.compose.ui.graphics.Color.Transparent).padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    HIcon(s.icon, tint = if (on) HearthColors.Mint else HearthColors.Muted, size = 22.dp)
                    if (s == Section.NETWORK && alerts.any { !it.read && it.level != AlertLevel.INFO }) Box(Modifier.align(Alignment.TopEnd).padding(start = 18.dp)) { Dot(HearthColors.Rose, 7.dp) }
                }
                Spacer(Modifier.height(5.dp))
                Text(tr(s.vi, s.en), style = HearthType.Tiny.copy(fontSize = 11.sp, color = if (on) HearthColors.Text else HearthColors.Muted, fontWeight = FontWeight.SemiBold), maxLines = 1)
            }
        }
    }
}

@Composable
private fun TopBar() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val alerts by g.alerts.alerts.state()
    val weather by g.weather.weather.state()
    val home by g.home.link.state()
    val net by g.network.state.state()
    val now = rememberNow(10_000)
    Row(Modifier.fillMaxWidth().height(76.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.weight(1f).height(46.dp).pressable({ shell.paletteOpen = true }, shape = RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                .background(HearthColors.Card).border(1.dp, HearthColors.Border, RoundedCornerShape(14.dp)).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HIcon("search", tint = HearthColors.Muted, size = 18.dp)
            Spacer(Modifier.width(10.dp))
            Text(tr("Tìm thiết bị, cảnh, lệnh…", "Search devices, scenes, commands…"), style = HearthType.Small, modifier = Modifier.weight(1f), maxLines = 1)
            HIcon("command", tint = HearthColors.Faint, size = 16.dp)
        }
        val (text, tone) = when {
            g.demo -> tr("Chế độ demo", "Demo mode") to Tone.INFO
            net.internet == Health.DOWN -> tr("Mất Internet", "Internet down") to Tone.BAD
            home == Link.OFFLINE -> tr("Home Assistant mất kết nối", "Home Assistant offline") to Tone.WARN
            home == Link.NOT_SET_UP -> tr("Chưa thiết lập", "Not set up") to Tone.NEUTRAL
            else -> tr("Mọi thứ ổn", "All good") to Tone.GOOD
        }
        StatusPill(text, tone, onClick = { shell.section = if (home == Link.NOT_SET_UP) Section.TABLET else Section.NETWORK })
        IconButtonH("bell", { shell.alertsOpen = true }, badge = alerts.count { !it.read }, contentDescription = tr("Cảnh báo", "Alerts"))
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 4.dp)) {
            Text(clock(now, cfg.tablet.use24h), style = HearthType.Title.copy(fontSize = 20.sp))
            Text(weather?.let { "${it.tempC}° · ${it.label}" } ?: LocalDate.now().format(DateTimeFormatter.ofPattern("EEE d/M", if (lang == dev.hearth.model.Language.VI) Locale("vi") else Locale.ENGLISH)), style = HearthType.Tiny, maxLines = 1)
        }
    }
}

/** Says plainly when the cloud side is unreachable, and what still works. */
@Composable
private fun Banner() {
    val g = LocalGraph.current
    if (g.demo) return
    val home by g.home.link.state()
    val net by g.network.state.state()
    val (text, retry) = when {
        net.internet == Health.DOWN -> tr(
            "Mất Internet. Thiết bị Tuya, Xiaomi và Blynk tạm không điều khiển được; PC trong mạng nhà vẫn dùng được.",
            "Internet is down. Tuya, Xiaomi and Blynk devices are paused; the PC on your home network still works.",
        ) to false
        home == Link.OFFLINE -> tr(
            "Không tới được Home Assistant trên Oracle Cloud. Kiểm tra Tailscale trên tablet đang bật.",
            "Can't reach Home Assistant on Oracle Cloud. Check that Tailscale is on for this tablet.",
        ) to true
        else -> return
    }
    val ui = LocalUi.current
    Row(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(14.dp)).background(HearthColors.Amber.copy(alpha = 0.12f))
            .border(1.dp, HearthColors.Amber.copy(alpha = 0.3f), RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HIcon("cloud-off", tint = HearthColors.Amber, size = 18.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, style = HearthType.Small.copy(color = HearthColors.Text), modifier = Modifier.weight(1f))
        if (retry) HButton(tr("Thử lại", "Retry"), { ui.run { g.home.refresh(); Result.success(Unit) } }, icon = "refresh-cw", compact = true, style = ButtonStyle.GHOST)
    }
}

@Composable
private fun BoxScope.AlertsDrawer(open: Boolean, onClose: () -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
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
        if (open) androidx.activity.compose.BackHandler(onBack = onClose)
        Column(
            Modifier.width(440.dp).fillMaxHeight().background(HearthColors.Card).border(1.dp, HearthColors.Border2, RoundedCornerShape(0.dp))
                .clickable(remember { MutableInteractionSource() }, indication = null) {}.padding(HearthDims.Pad),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow(tr("Thông báo", "Notifications"))
                    Text(tr("Cảnh báo & hoạt động", "Alerts & activity"), style = HearthType.Title)
                }
                IconButtonH("x", onClose, size = 42.dp)
            }
            Spacer(Modifier.height(16.dp))
            Segmented(listOf(0 to tr("Cảnh báo", "Alerts"), 1 to tr("Hoạt động", "Activity")), tab, { tab = it })
            Spacer(Modifier.height(14.dp))
            if (tab == 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HButton(tr("Đánh dấu đã đọc", "Mark all read"), { g.alerts.markAllRead() }, compact = true, style = ButtonStyle.GHOST)
                    HButton(tr("Xóa hết", "Clear"), { g.alerts.clear() }, compact = true, style = ButtonStyle.GHOST)
                }
                Spacer(Modifier.height(12.dp))
                if (alerts.isEmpty()) Text(tr("Không có cảnh báo nào.", "No alerts."), style = HearthType.Small)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(alerts, key = { it.id }) { a ->
                        val c = when (a.level) { AlertLevel.ERROR -> HearthColors.Rose; AlertLevel.WARN -> HearthColors.Amber; AlertLevel.INFO -> HearthColors.Sky }
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (a.read) HearthColors.Card else HearthColors.Card2)
                                .border(1.dp, HearthColors.Border, RoundedCornerShape(14.dp)).padding(14.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            IconBadge(if (a.level == AlertLevel.INFO) "info" else "triangle-alert", c, 34.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.title, style = HearthType.Label)
                                if (a.detail != null) Text(a.detail!!, style = HearthType.Tiny)
                                Text(ago(a.atMs, lang), style = HearthType.Tiny.copy(color = HearthColors.Faint))
                            }
                            IconButtonH("x", { g.alerts.dismiss(a.id) }, size = 36.dp, tint = HearthColors.Muted)
                        }
                    }
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(activity) { e ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(e.icon, HearthColors.Sky, 32.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(e.text, style = HearthType.Body, modifier = Modifier.weight(1f))
                            Text(clock(e.atMs), style = HearthType.Tiny)
                        }
                    }
                }
            }
        }
    }
}

private data class Command(val icon: String, val title: String, val group: String, val run: () -> Unit)

private fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace('đ', 'd')

@Composable
private fun BoxScope.CommandPalette(open: Boolean, onClose: () -> Unit) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val ui = LocalUi.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    var q by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val commands = buildList {
        val gSec = tr("Đi tới", "Go to")
        Section.entries.forEach { s -> add(Command(s.icon, tr(s.vi, s.en), gSec) { shell.section = s }) }
        val gScene = tr("Chạy cảnh", "Run scene")
        cfg.scenes.forEach { s -> add(Command(s.icon, s.name, gScene) { g.scenes.run(s) }) }
        val gDev = tr("Thiết bị", "Devices")
        cfg.devices.filter { isToggleable(it.type) }.forEach { d ->
            val on = devices[d.id]?.on == true
            add(Command(d.type.icon(), (if (on) tr("Tắt ", "Turn off ") else tr("Bật ", "Turn on ")) + d.name, gDev) { ui.run { g.home.send(d.id, DeviceCommand.Power(!on)) } })
        }
        val gAct = tr("Nút", "Actions")
        cfg.actions.forEach { a -> add(Command(a.icon, a.name, gAct) { ui.run { g.actions.run(a).let { r -> if (r.ok) Result.success(ui.say(r.message, Tone.GOOD)) else Result.failure(Exception(r.message)) } } }) }
        val gPc = "PC"
        add(Command("power", tr("Bật PC", "Turn PC on"), gPc) { ui.run { g.pc.run(PcPowerAction.ON) } })
        add(Command("lock", tr("Khóa PC", "Lock PC"), gPc) { ui.run { g.pc.run(PcPowerAction.LOCK) } })
        add(Command("moon", tr("Cho PC ngủ", "Sleep PC"), gPc) { ui.run { g.pc.run(PcPowerAction.SLEEP) } })
        cfg.launch.forEach { l -> add(Command(l.icon, tr("Mở ", "Open ") + l.name, gPc) { ui.run { g.pc.launch(l.id) } }) }
    }
    val shown = if (q.isBlank()) commands.take(12) else commands.filter { fold(it.title).contains(fold(q)) || fold(it.group).contains(fold(q)) }.take(30)
    Scrim(open, onClose)
    AnimatedVisibility(open, Modifier.align(Alignment.TopCenter).padding(top = 70.dp), enter = fadeIn(HearthMotion.normal()), exit = fadeOut(HearthMotion.fast())) {
        if (open) androidx.activity.compose.BackHandler(onBack = onClose)
        LaunchedEffect(Unit) { q = ""; runCatching { focus.requestFocus() } }
        Column(
            Modifier.width(620.dp).clip(HearthShape).background(HearthColors.Card).border(1.dp, HearthColors.Border2, HearthShape)
                .clickable(remember { MutableInteractionSource() }, indication = null) {}.padding(16.dp),
        ) {
            Row(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(14.dp)).background(HearthColors.Card2).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                HIcon("search", tint = HearthColors.Muted, size = 18.dp)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (q.isEmpty()) Text(tr("Gõ để tìm…", "Type to search…"), style = HearthType.Body.copy(color = HearthColors.Faint))
                    BasicTextField(q, { q = it }, Modifier.fillMaxWidth().focusRequester(focus), textStyle = HearthType.Body, singleLine = true, cursorBrush = SolidColor(HearthColors.Mint))
                }
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(Modifier.height(420.dp)) {
                items(shown) { c ->
                    Row(
                        Modifier.fillMaxWidth().height(52.dp).pressable({ c.run(); onClose() }, shape = RoundedCornerShape(12.dp)).padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HIcon(c.icon, tint = HearthColors.Sky, size = 18.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(c.title, style = HearthType.Body, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(c.group, style = HearthType.Tiny)
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.SceneRunPanel() {
    val g = LocalGraph.current
    val run by g.scenes.current.state()
    val r = run
    AnimatedVisibility(r != null, Modifier.align(Alignment.BottomEnd).padding(end = HearthDims.Pad, bottom = HearthDims.Pad), enter = fadeIn(HearthMotion.normal()), exit = fadeOut(HearthMotion.fast())) {
        if (r == null) return@AnimatedVisibility
        Column(
            Modifier.width(360.dp).clip(HearthShape).background(HearthColors.Card2).border(1.dp, HearthColors.Border2, HearthShape).padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge("wand-sparkles", if (r.failed) HearthColors.Rose else HearthColors.Mint, 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.sceneName, style = HearthType.Label)
                    Text(
                        when {
                            r.cancelled -> tr("Đã hủy", "Cancelled")
                            r.finished && r.failed -> tr("Xong, có bước lỗi", "Finished with errors")
                            r.finished -> tr("Hoàn tất", "Done")
                            else -> tr("Đang chạy ${r.doneCount}/${r.steps.size}", "Running ${r.doneCount}/${r.steps.size}")
                        },
                        style = HearthType.Tiny,
                    )
                }
                if (r.finished) IconButtonH("x", { g.scenes.dismiss() }, size = 38.dp)
                else HButton(tr("Hủy", "Cancel"), { g.scenes.cancel() }, compact = true, style = ButtonStyle.GHOST)
            }
            Spacer(Modifier.height(12.dp))
            Meter(if (r.steps.isEmpty()) 1f else r.doneCount / r.steps.size.toFloat(), color = if (r.failed) HearthColors.Rose else HearthColors.Mint)
            Spacer(Modifier.height(12.dp))
            r.steps.take(8).forEach { s ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val (icon, tint) = when (s.status) {
                        StepStatus.DONE -> "circle-check" to HearthColors.Mint
                        StepStatus.RUNNING -> "loader-circle" to HearthColors.Sky
                        StepStatus.FAILED -> "circle-x" to HearthColors.Rose
                        StepStatus.SKIPPED -> "arrow-right" to HearthColors.Muted
                        StepStatus.CANCELLED -> "circle-x" to HearthColors.Muted
                        StepStatus.PENDING -> "circle-dot" to HearthColors.Faint
                    }
                    HIcon(icon, tint = tint, size = 16.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(s.label, style = HearthType.Small.copy(color = if (s.status == StepStatus.PENDING) HearthColors.Muted else HearthColors.Text), maxLines = 1)
                        if (s.detail != null) Text(s.detail!!, style = HearthType.Tiny, maxLines = 1)
                    }
                }
            }
        }
    }
    LaunchedEffect(r?.finished, r?.failed) { if (r?.finished == true && !r.failed) { delay(4000); g.scenes.dismiss() } }
}

/** After a few idle minutes: a dim clock with weather and PC state. Any tap wakes it. */
@Composable
private fun BoxScope.Screensaver() {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    val last by g.env.lastInteractionMs.state()
    val run by g.scenes.current.state()
    val shell = LocalShell.current
    val now = rememberNow(5_000)
    val idle = now - last > cfg.tablet.screensaverAfterMin * 60_000L
    val show = cfg.tablet.screensaverAfterMin > 0 && idle && run == null && !shell.paletteOpen && shell.deviceSheet == null
    val weather by g.weather.weather.state()
    val pc by g.pc.state.state()
    val lang = LocalLang.current
    AnimatedVisibility(show, enter = fadeIn(HearthMotion.slow()), exit = fadeOut(HearthMotion.fast())) {
        Box(
            Modifier.fillMaxSize().background(HearthColors.Bg)
                .clickable(remember { MutableInteractionSource() }, indication = null) { g.env.touched() },
            contentAlignment = Alignment.Center,
        ) {
            val alpha = (cfg.tablet.screensaverDimPercent.coerceIn(10, 100)) / 100f + 0.2f
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(40.dp)) {
                Text(clock(now, cfg.tablet.use24h), style = HearthType.Clock.copy(color = HearthColors.Text.copy(alpha = alpha.coerceAtMost(1f))))
                Text(
                    LocalDate.now().format(DateTimeFormatter.ofPattern(if (lang == dev.hearth.model.Language.VI) "EEEE, d MMMM" else "EEEE, MMMM d", if (lang == dev.hearth.model.Language.VI) Locale("vi") else Locale.ENGLISH))
                        .replaceFirstChar { it.uppercase() },
                    style = HearthType.Title.copy(color = HearthColors.Muted),
                )
                Spacer(Modifier.height(28.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (weather != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        HIcon("cloud-sun", tint = HearthColors.Amber, size = 22.dp); Spacer(Modifier.width(8.dp))
                        Text("${weather!!.tempC}° ${weather!!.label}", style = HearthType.Body.copy(color = HearthColors.Muted))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot(pc.power.tone().color(), 8.dp); Spacer(Modifier.width(8.dp))
                        Text("PC · ${pc.power.label(lang)}", style = HearthType.Body.copy(color = HearthColors.Muted))
                    }
                }
            }
        }
    }
}

/** Ask before doing something risky. */
fun ShellState.ask(title: String, body: String, label: String, hold: Boolean, danger: Boolean = true, action: () -> Unit) {
    confirm = ConfirmRequest(title, body, label, hold, danger, action)
}

/** Opens the sheet for a PC power action with the right confirmation. */
fun ShellState.pcPower(ui: Ui, g: AppGraph, lang: dev.hearth.model.Language, action: PcPowerAction) {
    val power = g.pc.state.value.power
    when (action) {
        PcPowerAction.ON -> ui.run(lang.t("Đã gửi lệnh bật PC", "Power-on sent")) { g.pc.run(action) }
        PcPowerAction.LOCK -> ui.run(lang.t("Đã khóa PC", "PC locked")) { g.pc.run(action) }
        else -> {
            val (t, b) = when (action) {
                PcPowerAction.SHUTDOWN -> lang.t("Tắt PC?", "Shut down the PC?") to lang.t("Việc chưa lưu trên PC sẽ mất.", "Unsaved work on the PC will be lost.")
                PcPowerAction.RESTART -> lang.t("Khởi động lại PC?", "Restart the PC?") to lang.t("Việc chưa lưu trên PC sẽ mất.", "Unsaved work on the PC will be lost.")
                else -> lang.t("Cho PC ngủ?", "Put the PC to sleep?") to lang.t("Bật lại bằng nút nguồn hoặc Wake-on-LAN.", "Wake it with the power button or Wake-on-LAN.")
            }
            if (power == PcPower.OFF) { ui.say(lang.t("PC đang tắt", "The PC is off")); return }
            val hold = action != PcPowerAction.SLEEP
            ask(t, b, if (hold) lang.t("Giữ để xác nhận", "Hold to confirm") else lang.t("Cho ngủ", "Sleep"), hold = hold, danger = hold) {
                ui.run { g.pc.run(action) }
            }
        }
    }
}
