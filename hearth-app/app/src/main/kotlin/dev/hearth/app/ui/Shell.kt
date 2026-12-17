package dev.hearth.app.ui

import androidx.compose.ui.draw.blur
import dev.hearth.ui.components.LocalCardExpander
import dev.hearth.ui.components.CardExpandHost
import dev.hearth.ui.components.CardExpander
import dev.hearth.ui.theme.LocalResting
import android.app.Activity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.scaleOut
import androidx.compose.ui.layout.onPlaced
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import dev.hearth.domain.SaveState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import dev.hearth.model.UiSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.hearth.app.AppGraph
import dev.hearth.domain.run
import dev.hearth.model.ActionResult
import dev.hearth.model.Confirm
import dev.hearth.model.CustomAction
import dev.hearth.model.Health
import dev.hearth.model.Language
import dev.hearth.model.Link
import dev.hearth.model.PcPower
import dev.hearth.model.PcPowerAction
import dev.hearth.model.Requirement
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthMotion
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthShapeTile
import dev.hearth.ui.theme.HearthTheme
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class Section(val icon: String, val vi: String, val en: String) {
    HOME("house", "Trang chủ", "Home"),
    PC("monitor", "PC", "PC"),
    CALENDAR("calendar", "Lịch", "Calendar"),
    ROOMS("sofa", "Phòng", "Rooms"),
    SCENES("wand-sparkles", "Cảnh", "Scenes"),
    NETWORK("network", "Mạng", "Network"),
    ACTIONS("zap", "Nút bấm", "Actions"),
    TABLET("tablet-smartphone", "Tablet", "Tablet"),
}

data class ConfirmRequest(val title: String, val body: String, val label: String, val hold: Boolean, val danger: Boolean = true, val action: () -> Unit)

/** A sheet any screen can open over the whole app. The content gets a function that closes it. */
class SheetRequest(val maxWidth: Dp, val content: @Composable ColumnScope.(close: () -> Unit) -> Unit)

/** What's open on top of the page. One place, so any screen can open a sheet or ask to confirm. */
@Stable
class ShellState {
    var section by mutableStateOf(Section.HOME)
    /** The page each section is on. */
    val pages = mutableStateMapOf<Section, Int>()
    var alertsOpen by mutableStateOf(false)
    var paletteOpen by mutableStateOf(false)
    var resting by mutableStateOf(false)
    /** The rest screen is showing, whether asked for or after a while without a touch. */
    var covered by mutableStateOf(false)
    var deviceSheet by mutableStateOf<String?>(null)
    /** A card opened bigger over the page. */
    val cards = CardExpander()
    var confirm by mutableStateOf<ConfirmRequest?>(null)
    var sheet by mutableStateOf<SheetRequest?>(null)
    /** The open sheet holds changes that only its Save button keeps. */
    var sheetDirty by mutableStateOf(false)
    /** Typed but not yet saved, such as a pasted token. Held in memory only, so changing page doesn't throw it away. */
    val drafts = mutableStateMapOf<String, String>()
    fun draft(key: String, text: String) { if (text.isEmpty()) drafts.remove(key) else drafts[key] = text }
    var roomPage by mutableStateOf<String?>(null)
    /** The scene and the button being edited, kept while moving between pages. */
    var sceneId by mutableStateOf<String?>(null)
    var actionId by mutableStateOf<String?>(null)

    fun open(s: Section, page: Int? = null) { if (page != null) pages[s] = page; section = s }
    /** Rooms and devices open in a sheet over whatever page asked. */
    fun openRoomEditor() { sheet = SheetRequest(1180.dp) { close -> RoomEditorSheet(close) } }
}

const val TABLET_CONNECTIONS_PAGE = 1
const val TABLET_SECURITY_PAGE = 2
const val TABLET_IDLE_PAGE = 3

val LocalShell = staticCompositionLocalOf<ShellState> { error("No shell") }

@Composable
fun rememberNow(periodMs: Long = 1000): Long {
    val v by produceState(System.currentTimeMillis()) { while (true) { delay(periodMs); value = System.currentTimeMillis() } }
    return v
}

@Composable
fun HearthRoot(g: AppGraph, systemReduceMotion: Boolean, onRestart: () -> Unit, activity: Activity?, shell: ShellState = remember { ShellState() }) {
    val cfg by g.config.config.state()
    val toast = rememberToastState()
    val scope = rememberCoroutineScope()
    val ui = remember { Ui(scope, toast) { g.config.config.value.tablet.language } }
    CompositionLocalProvider(LocalGraph provides g, LocalLang provides cfg.tablet.language, LocalUi provides ui, LocalShell provides shell, LocalResting provides shell.covered, LocalCardExpander provides shell.cards) {
        HearthTheme(reduceMotion = cfg.tablet.reduceMotion || systemReduceMotion) {
            FitToTablet(cfg.tablet.uiSize) {
                val touch = remember { TouchLight() }
                val weather by g.weather.weather.state()
                val reduce0 = LocalReduceMotion.current
                // The rest screen shares this background: the app fades out over it, and it darkens for the night.
                val rest by androidx.compose.animation.core.animateFloatAsState(if (shell.covered) 1f else 0f, if (reduce0) snap() else HearthMotion.slow(), label = "rest")
                // Everyday use sits on a still background. The moving one exists only while the rest screen shows,
                // fading in over it, so nothing animates behind the app the rest of the time.
                StaticBackground(cfg.tablet.background)
                if (rest > 0f) AmbientBackground(
                    Modifier.graphicsLayer { alpha = rest }, theme = cfg.tablet.idle.background, weatherCode = weather?.code,
                    speed = cfg.tablet.idle.motion, dim = restDim(cfg.tablet), style = cfg.tablet.idle.animation,
                )
                // Light swells under the glass wherever a finger lands.
                Box(Modifier.fillMaxSize().touchSource(touch, enabled = !reduce0).touchGlow(touch))
                // An opened card blurs the page behind it.
                val blur by androidx.compose.animation.core.animateDpAsState(if (shell.cards.open != null && !reduce0) 18.dp else 0.dp, HearthMotion.normal(), label = "blur")
                Row(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - rest }.then(if (blur > 0.dp) Modifier.blur(blur) else Modifier)) {
                    Rail(shell)
                    Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = HearthDims.Page)) {
                        // Home has its own clock and greeting, so it gets the whole height.
                        if (shell.section == Section.HOME) Spacer(Modifier.height(HearthDims.Page)) else TopBar()
                        Banner()
                        val reduce = LocalReduceMotion.current
                        AnimatedContent(
                            shell.section,
                            Modifier.weight(1f).fillMaxWidth(),
                            // The old page sinks back a touch as it goes; the new one's panes rise in on their own (see appear()).
                            transitionSpec = {
                                if (reduce) fadeIn(snap()) togetherWith fadeOut(snap())
                                else fadeIn(HearthMotion.normal()) togetherWith (fadeOut(HearthMotion.fast()) + scaleOut(HearthMotion.fast(), targetScale = 0.98f))
                            },
                            label = "section",
                        ) { s ->
                            // Panes rise in only as the section opens; pages swiped to and rows scrolled to later are just there.
                            val appearUntil = remember { android.os.SystemClock.uptimeMillis() + APPEAR_WINDOW_MS }
                            CompositionLocalProvider(LocalAppearUntil provides appearUntil) {
                            when (s) {
                                Section.HOME -> HomeScreen()
                                Section.PC -> PcScreen()
                                Section.CALENDAR -> CalendarScreen()
                                Section.ROOMS -> RoomsScreen()
                                Section.SCENES -> ScenesScreen()
                                Section.NETWORK -> NetworkScreen()
                                Section.ACTIONS -> ActionsScreen()
                                Section.TABLET -> TabletScreen(onRestart, activity)
                            }
                            }
                        }
                    }
                }
                CardExpandHost(shell.cards, tr("Đóng", "Close"))
                DeviceSheet(shell.deviceSheet) { shell.deviceSheet = null }
                AlertsDrawer(shell.alertsOpen) { shell.alertsOpen = false }
                CommandPalette(shell.paletteOpen) { shell.paletteOpen = false }
                val sheet = shell.sheet
                var lastSheet by remember { mutableStateOf<SheetRequest?>(null) }
                if (sheet != null) lastSheet = sheet
                val lang = LocalLang.current
                fun leaveSheet() {
                    if (!shell.sheetDirty) shell.sheet = null
                    else shell.ask(lang.t("Bỏ các thay đổi?", "Discard your changes?"), lang.t("Bạn chưa lưu. Đóng lại thì phần vừa sửa sẽ mất.", "They aren't saved. Closing loses what you just edited."), lang.t("Bỏ thay đổi", "Discard"), hold = false) { shell.sheet = null }
                }
                Sheet(sheet != null, ::leaveSheet, maxWidth = lastSheet?.maxWidth ?: 620.dp) { lastSheet?.let { x -> key(x) { x.content(this) { shell.sheet = null } } } }
                // Keep the last request while the sheet slides away, so its text doesn't blank out.
                val c = shell.confirm
                var last by remember { mutableStateOf<ConfirmRequest?>(null) }
                if (c != null) last = c
                ConfirmSheet(
                    visible = c != null, title = last?.title.orEmpty(), body = last?.body.orEmpty(), confirmLabel = last?.label.orEmpty(),
                    cancelLabel = tr("Hủy", "Cancel"), onConfirm = { c?.action?.invoke() }, onDismiss = { shell.confirm = null },
                    hold = last?.hold == true, holdHint = tr("Giữ tiếp…", "Keep holding…"), danger = last?.danger != false,
                )
                val saving by g.saves.state.state()
                LaunchedEffect(saving) {
                    if (saving is SaveState.Failed) toast.show(g.config.config.value.tablet.language.t("Chưa lưu được vào tablet. Kiểm tra bộ nhớ còn trống.", "Couldn't save to the tablet. Check its free storage."), Tone.BAD)
                }
                SceneRunPanel()
                Screensaver()
                ToastHost(toast)
            }
        }
    }
}

/** Draws every tablet as the same 1280 by 800 canvas, so a small one gets smaller type instead of a crowded page. */
@Composable
private fun FitToTablet(size: UiSize, content: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(HearthColors.Bg)) {
        val fit = minOf(maxWidth.value / HearthDims.CanvasWidth, maxHeight.value / HearthDims.CanvasHeight).coerceIn(0.7f, 1.6f)
        val base = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(base.density * fit * size.scale, base.fontScale)) { Box(Modifier.fillMaxSize(), content = content) }
    }
}

@Composable
private fun Rail(shell: ShellState) {
    val g = LocalGraph.current
    val pc by g.pc.state.state()
    val net by g.network.state.state()
    val netTrouble = net.internet == Health.DOWN || net.services.values.any { it.health == Health.DOWN }
    Column(Modifier.width(HearthDims.Rail).fillMaxHeight().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // The hearth mark is lit while the PC is on.
        val temp = pc.stats?.let { s -> listOfNotNull(s.cpuTempC, s.gpuTempC).maxOrNull() }
        IconBadge("flame", if (pc.isOn) heatColor(temp) else null, 44.dp, active = pc.isOn)
        Spacer(Modifier.weight(1f))
        // One glass drop marks the current section and flows to the next one when it changes.
        val spots = remember { androidx.compose.runtime.mutableStateMapOf<Section, androidx.compose.ui.geometry.Rect>() }
        Box(Modifier.glass(RoundedCornerShape(40.dp), HearthColors.Card).padding(vertical = 12.dp, horizontal = 4.dp)) {
            LiquidIndicator(spots[shell.section], vertical = true, shape = RoundedCornerShape(16.dp), tint = HearthColors.Mint.copy(alpha = 0.2f))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Section.entries.forEach { s ->
                    RailItem(s.icon, tr(s.vi, s.en), s == shell.section, if (s == Section.NETWORK && netTrouble) HearthColors.Rose else null, onSpot = { spots[s] = it }) { shell.section = s }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        IconButtonH("moon", { shell.resting = true }, bare = true, tint = HearthColors.Muted, contentDescription = tr("Màn hình chờ", "Rest screen"))
    }
}

@Composable
private fun RailItem(icon: String, label: String, on: Boolean, dot: Color?, onSpot: (androidx.compose.ui.geometry.Rect) -> Unit, onClick: () -> Unit) {
    val tint by androidx.compose.animation.animateColorAsState(if (on) HearthColors.Mint else HearthColors.Muted, HearthMotion.normal(), label = "railIcon")
    Column(
        Modifier.then(
        Modifier.width(80.dp).height(60.dp).semantics(mergeDescendants = true) { role = Role.Tab; selected = on }.pressable(onClick, shape = HearthShapeTile)),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(width = 56.dp, height = 32.dp).onPlaced { c -> c.parentLayoutCoordinates?.parentLayoutCoordinates?.let { list -> onSpot(list.localBoundingBoxOf(c, clipBounds = false)) } },
            contentAlignment = Alignment.Center,
        ) {
            HIcon(icon, tint = tint, size = 20.dp)
            if (dot != null) Box(Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = 4.dp)) { Dot(dot, 7.dp) }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = HearthType.Tiny.copy(fontSize = 12.sp, lineHeight = 16.sp, color = if (on) HearthColors.Text else HearthColors.Muted, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium), maxLines = 1)
    }
}

@Composable
internal fun greeting(): String {
    rememberNow(60_000)
    val h = LocalTime.now().hour
    return when {
        h in 4..10 -> tr("Chào buổi sáng", "Good morning")
        h in 11..13 -> tr("Chào buổi trưa", "Good afternoon")
        h in 14..17 -> tr("Chào buổi chiều", "Good afternoon")
        else -> tr("Chào buổi tối", "Good evening")
    }
}

fun longDate(lang: Language): String =
    LocalDate.now().format(DateTimeFormatter.ofPattern(if (lang == Language.VI) "EEEE, d MMMM" else "EEEE, MMMM d", if (lang == Language.VI) Locale("vi") else Locale.ENGLISH)).replaceFirstChar { it.uppercase() }

/** The page title and the line under it. The line says something true right now where it can. */
@Composable
private fun pageTitle(): Pair<String, String> {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val pc by g.pc.state.state()
    val devices by g.home.devices.state()
    val home by g.home.link.state()
    return when (shell.section) {
        Section.HOME -> greeting() to longDate(lang)
        Section.PC -> (pc.hostname ?: cfg.pc.name) to pc.sentence(lang)
        Section.CALENDAR -> tr("Lịch", "Calendar") to longDate(lang)
        Section.ROOMS -> {
            val on = cfg.devices.count { isActive(it, devices[it.id]) }
            tr("Phòng", "Rooms") to when {
                home != Link.CONNECTED -> "Home Assistant: " + home.label(lang).lowercase()
                cfg.devices.isEmpty() -> tr("Chưa có thiết bị nào", "No devices yet")
                on == 0 -> tr("Mọi thiết bị đang tắt", "Everything is off")
                else -> tr("$on thiết bị đang bật trong nhà", "$on devices on at home")
            }
        }
        Section.SCENES -> tr("Cảnh và tự động hóa", "Scenes and automations") to tr("Một chạm chạy nhiều việc theo thứ tự", "One tap runs many things in order")
        Section.NETWORK -> tr("Mạng và dịch vụ", "Network and services") to tr("Internet, Tailscale và các máy chủ nhà", "Internet, Tailscale and home servers")
        Section.ACTIONS -> tr("Nút bấm", "Buttons") to tr("Biến webhook hoặc API thành một nút bấm", "Turn any webhook or API into a button")
        Section.TABLET -> tr("Tablet", "Tablet") to tr("Cài đặt của máy này", "Settings for this tablet")
    }
}

@Composable
private fun TopBar() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    val alerts by g.alerts.alerts.state()
    val weather by g.weather.weather.state()
    val now = rememberNow(5_000)
    Row(Modifier.fillMaxWidth().height(HearthDims.TopBar), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val (title, sub) = pageTitle()
        Column(Modifier.weight(1f)) {
            Text(title, style = HearthType.Display, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Text(sub, style = HearthType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(
            Modifier.width(200.dp).height(HearthDims.Touch).pressable({ shell.paletteOpen = true }, shape = CircleShape)
                .glass(CircleShape, HearthColors.Card).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HIcon("search", tint = HearthColors.Muted, size = 18.dp)
            Spacer(Modifier.width(10.dp))
            Text(tr("Tìm hoặc ra lệnh", "Search or run"), style = HearthType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (shell.section in setOf(Section.SCENES, Section.ACTIONS, Section.TABLET)) SaveBadge()
        StatusChip()
        IconButtonH("bell", { shell.alertsOpen = true }, badge = alerts.count { !it.read }, contentDescription = tr("Cảnh báo", "Alerts"))
        Column(Modifier.padding(start = 10.dp), horizontalAlignment = Alignment.End) {
            Text(clock(now, cfg.tablet.use24h), style = HearthType.Big, maxLines = 1)
            weather?.let { w ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HIcon(weatherIcon(w.code), tint = HearthColors.Muted, size = 14.dp)
                    Spacer(Modifier.width(5.dp))
                    Text("${w.tempC}° ${w.label.lowercase()}", style = HearthType.Tiny, maxLines = 1)
                }
            }
        }
    }
}

/** One chip for everything the app depends on. It names the first thing that is wrong. */
@Composable
internal fun StatusChip(modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val home by g.home.link.state()
    val net by g.network.state.state()
    val down = net.services.values.count { it.health == Health.DOWN }
    val (text, tone) = when {
        g.demo -> tr("Dữ liệu mẫu", "Demo data") to Tone.INFO
        net.internet == Health.DOWN -> tr("Mất Internet", "Internet down") to Tone.BAD
        home == Link.OFFLINE -> tr("Mất kết nối Home Assistant", "Home Assistant offline") to Tone.WARN
        home == Link.NOT_SET_UP -> tr("Chưa nối Home Assistant", "Home Assistant not connected") to Tone.NEUTRAL
        down > 0 -> tr("$down dịch vụ lỗi", "$down services down") to Tone.WARN
        home == Link.CONNECTING || net.internet == Health.UNKNOWN -> tr("Đang kết nối…", "Connecting…") to Tone.NEUTRAL
        else -> tr("Mọi thứ ổn", "All good") to Tone.GOOD
    }
    Row(
        modifier.height(HearthDims.Touch).pressable({ if (g.demo || home == Link.NOT_SET_UP || home == Link.OFFLINE) shell.open(Section.TABLET, TABLET_CONNECTIONS_PAGE) else shell.open(Section.NETWORK, 0) }, shape = CircleShape)
            .glass(CircleShape, HearthColors.Card).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(tone.color())
        Spacer(Modifier.width(10.dp))
        Text(text, style = HearthType.Small.copy(color = HearthColors.Text, fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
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
            "Mất Internet. Thiết bị Tuya và Xiaomi tạm không điều khiển được; PC trong mạng nhà vẫn dùng được.",
            "Internet is down. Tuya and Xiaomi devices are paused; the PC on your home network still works.",
        ) to false
        home == Link.OFFLINE -> tr(
            "Không tới được Home Assistant. Kiểm tra Tailscale trên tablet đang bật.",
            "Can't reach Home Assistant. Check that Tailscale is on for this tablet.",
        ) to true
        else -> return
    }
    val ui = LocalUi.current
    Row(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).glass(HearthShapeTile, HearthColors.Card2, rim = false)
            .border(1.dp, HearthColors.Amber.copy(alpha = 0.4f), HearthShapeTile).heightIn(min = HearthDims.Touch).padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HIcon("cloud-off", tint = HearthColors.Amber, size = 18.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, style = HearthType.Small.copy(color = HearthColors.Text), modifier = Modifier.weight(1f))
        if (retry) HButton(tr("Thử lại", "Retry"), { ui.run { g.home.refresh(); Result.success(Unit) } }, icon = "refresh-cw", compact = true, style = ButtonStyle.GHOST)
    }
}

/** Ask before doing something risky. */
fun ShellState.ask(title: String, body: String, label: String, hold: Boolean, danger: Boolean = true, action: () -> Unit) {
    confirm = ConfirmRequest(title, body, label, hold, danger, action)
}

/** Runs a PC power action, asking first when it could lose work. [confirmed] skips that after a press and hold. */
fun ShellState.pcPower(ui: Ui, g: AppGraph, lang: Language, action: PcPowerAction, confirmed: Boolean = false) {
    val power = g.pc.state.value.power
    if (action == PcPowerAction.ON) {
        if (power == PcPower.ON) ui.say(lang.t("PC đang bật sẵn", "The PC is already on"))
        else ui.run(lang.t("Đã gửi lệnh bật PC", "Power-on sent")) { g.pc.run(action) }
        return
    }
    if (power != PcPower.ON) { ui.say(g.pc.state.value.blocked(lang) ?: "", Tone.WARN); return }
    if (action == PcPowerAction.SCREEN_OFF) { ui.run(lang.t("Đã tắt màn hình PC. Chạm chuột hoặc phím là sáng lại.", "PC screen off. Any key or mouse move wakes it.")) { g.pc.run(action) }; return }
    if (action == PcPowerAction.LOCK) { ui.run(lang.t("Đã khóa PC", "PC locked")) { g.pc.run(action) }; return }
    val sent = when (action) { PcPowerAction.SHUTDOWN -> lang.t("Đã gửi lệnh tắt PC", "Shutdown sent"); PcPowerAction.RESTART -> lang.t("Đã gửi lệnh khởi động lại", "Restart sent"); else -> lang.t("Đã cho PC ngủ", "PC put to sleep") }
    if (confirmed) { ui.run(sent) { g.pc.run(action) }; return }
    val unsaved = lang.t("Việc chưa lưu trên PC sẽ mất.", "Unsaved work on the PC will be lost.")
    when (action) {
        PcPowerAction.SHUTDOWN -> ask(lang.t("Tắt PC?", "Shut down the PC?"), unsaved, lang.t("Giữ để tắt máy", "Hold to shut down"), hold = true) { ui.run(sent) { g.pc.run(action) } }
        PcPowerAction.RESTART -> ask(lang.t("Khởi động lại PC?", "Restart the PC?"), unsaved, lang.t("Giữ để khởi động lại", "Hold to restart"), hold = true) { ui.run(sent) { g.pc.run(action) } }
        else -> ask(lang.t("Cho PC ngủ?", "Put the PC to sleep?"), lang.t("Việc đang mở được giữ nguyên. Bật lại bất cứ lúc nào từ đây.", "Open work is kept. Wake it any time from here."), lang.t("Cho ngủ", "Sleep"), hold = false, danger = false) { ui.run(sent) { g.pc.run(action) } }
    }
}

/** Steps that can lose work on the PC, looked for inside If steps too. */
private fun List<dev.hearth.model.Step>.losesPcWork(): Boolean = any { s ->
    when (s) {
        is dev.hearth.model.Step.PcPower -> s.action == PcPowerAction.SHUTDOWN || s.action == PcPowerAction.RESTART
        is dev.hearth.model.Step.If -> s.then.losesPcWork() || s.otherwise.losesPcWork()
        else -> false
    }
}

/**
 * The one way to run a scene from a tap, so a scene that shuts down or restarts the PC asks for the same hold
 * as the PC's own power button. A scene already running is left alone.
 */
fun ShellState.runScene(g: AppGraph, s: dev.hearth.model.Scene) {
    val lang = g.config.config.value.tablet.language
    g.scenes.current.value?.let { if (it.sceneId == s.id && !it.finished) return }
    if (s.steps.losesPcWork()) ask(lang.t("Chạy ${s.name}?", "Run ${s.name}?"), lang.t("Cảnh này tắt hoặc khởi động lại PC. Việc chưa lưu trên PC sẽ mất.", "This scene shuts down or restarts the PC. Unsaved work on the PC will be lost."), lang.t("Giữ để chạy", "Hold to run"), hold = true) { g.scenes.run(s) }
    else g.scenes.run(s)
}

/** What stops an action from running right now, or null when it can run. */
fun missingRequirement(a: CustomAction, g: AppGraph, lang: Language): String? {
    val net = g.network.state.value
    return when {
        Requirement.INTERNET in a.requires && net.internet == Health.DOWN -> lang.t("Cần Internet", "Needs internet")
        Requirement.TAILSCALE in a.requires && net.tailscale != Link.CONNECTED -> lang.t("Cần Tailscale", "Needs Tailscale")
        Requirement.PC_ON in a.requires && !g.pc.state.value.isOn -> lang.t("Cần bật PC", "Needs the PC on")
        else -> null
    }
}

/** The one way to run a custom action, so its requirement and confirmation always apply, from a tile or the palette. */
fun ShellState.runAction(ui: Ui, g: AppGraph, lang: Language, a: CustomAction, busy: (Boolean) -> Unit = {}) {
    missingRequirement(a, g, lang)?.let { ui.say(it, Tone.WARN); return }
    fun fire() {
        busy(true)
        ui.scope.launch {
            val r = runCatching { g.actions.run(a) }.getOrElse { ActionResult(false, null, 0, it.message ?: "error", null) }
            busy(false)
            ui.say(if (r.ok) a.successMessage else "${a.failMessage}${r.status?.let { " ($it)" } ?: ""}", if (r.ok) Tone.GOOD else Tone.BAD)
            g.alerts.log("${a.name}: ${if (r.ok) lang.t("thành công", "ok") else lang.t("lỗi", "failed")}", a.icon)
        }
    }
    when (a.confirm) {
        Confirm.NONE -> fire()
        Confirm.ASK -> ask("${a.name}?", lang.t("Nút này gọi ${a.host}.", "This calls ${a.host}."), lang.t("Chạy", "Run"), hold = false, danger = false) { fire() }
        Confirm.HOLD_1S -> ask("${a.name}?", lang.t("Nút này gọi ${a.host}.", "This calls ${a.host}."), lang.t("Giữ để chạy", "Hold to run"), hold = true, danger = false) { fire() }
    }
}

val CustomAction.host get() = url.substringAfter("://").substringBefore('/').ifBlank { "…" }
