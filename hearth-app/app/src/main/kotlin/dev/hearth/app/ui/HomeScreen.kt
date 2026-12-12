package dev.hearth.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.hearth.model.DeviceType
import dev.hearth.model.PcPower
import dev.hearth.model.PcPowerAction
import dev.hearth.model.Scene
import dev.hearth.model.Trigger
import dev.hearth.model.WidgetKind
import dev.hearth.model.WidgetSlot
import dev.hearth.domain.MediaCmd as DomainMediaCmd
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.CardHeader
import dev.hearth.ui.components.Chip
import dev.hearth.ui.components.Dot
import dev.hearth.ui.components.HButton
import dev.hearth.ui.components.HSlider
import dev.hearth.ui.components.HearthCard
import dev.hearth.ui.components.HearthPager
import dev.hearth.ui.components.IconBadge
import dev.hearth.ui.components.IconButtonH
import dev.hearth.ui.components.Meter
import dev.hearth.ui.components.PageHeader
import dev.hearth.ui.components.Sheet
import dev.hearth.ui.components.Sparkline
import dev.hearth.ui.components.Stat
import dev.hearth.ui.components.StatusPill
import dev.hearth.ui.components.Tone
import dev.hearth.ui.components.color
import dev.hearth.ui.components.loadColor
import dev.hearth.ui.components.pressable
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.color
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HomeScreen() {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    var customize by remember { mutableStateOf(false) }
    val pages = cfg.home.pages
    val labels = pages.indices.map { i -> if (i == 0) tr("Tổng quan", "Overview") else if (i == 1) tr("Thêm", "More") else tr("Trang ${i + 1}", "Page ${i + 1}") }
    Box(Modifier.fillMaxSize()) {
        HearthPager(
            labels,
            header = { indicator ->
                PageHeader(greeting(), tr("Nhà của Hiếu", "Hiếu's home"), Modifier.padding(bottom = 18.dp)) {
                    indicator()
                    HButton(tr("Tùy chỉnh", "Customize"), { customize = true }, icon = "layout-grid", compact = true, style = ButtonStyle.GHOST)
                }
            },
        ) { p -> WidgetGrid(pages[p]) }
        CustomizeSheet(customize) { customize = false }
    }
}

@Composable
private fun greeting(): String {
    val h = LocalTime.now().hour
    return when {
        h < 11 -> tr("Chào buổi sáng", "Good morning")
        h < 14 -> tr("Chào buổi trưa", "Good afternoon")
        h < 18 -> tr("Chào buổi chiều", "Good afternoon")
        else -> tr("Chào buổi tối", "Good evening")
    }
}

/** Three columns, two rows. A widget with span 2 takes two columns. */
@Composable
fun WidgetGrid(slots: List<WidgetSlot>) {
    val rows = mutableListOf<MutableList<WidgetSlot>>()
    var cur = mutableListOf<WidgetSlot>(); var used = 0
    for (s in slots) {
        val span = s.span.coerceIn(1, 3)
        if (used + span > 3) { rows += cur; cur = mutableListOf(); used = 0 }
        cur += s; used += span
    }
    if (cur.isNotEmpty()) rows += cur
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        rows.take(2).forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
                row.forEach { s -> Box(Modifier.weight(s.span.coerceIn(1, 3).toFloat()).fillMaxSize()) { Widget(s) } }
                val left = 3 - row.sumOf { it.span.coerceIn(1, 3) }
                if (left > 0) Spacer(Modifier.weight(left.toFloat()))
            }
        }
        if (rows.size < 2) Spacer(Modifier.weight((2 - rows.size).toFloat()))
    }
}

@Composable
private fun Widget(s: WidgetSlot) {
    val m = Modifier.fillMaxSize()
    when (s.kind) {
        WidgetKind.PC -> PcWidget(m)
        WidgetKind.SCENES -> ScenesWidget(m)
        WidgetKind.CLOCK -> ClockWidget(m)
        WidgetKind.ROOMS -> RoomsWidget(m)
        WidgetKind.MEDIA -> MediaWidget(m)
        WidgetKind.NETWORK -> NetworkWidget(m)
        WidgetKind.ACTIONS -> ActionsWidget(m)
        WidgetKind.CAMERA -> CameraWidget(m, s.arg)
        WidgetKind.CALENDAR -> UpcomingWidget(m)
        WidgetKind.CLIMATE -> ClimateWidget(m)
        WidgetKind.NOTE -> NoteWidget(m, s)
        WidgetKind.ACTIVITY -> ActivityWidget(m)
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
    HearthCard(m, hero = true, onClick = { shell.section = Section.PC }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge("monitor", HearthColors.Mint, 44.dp, filled = pc.isOn)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(pc.hostname ?: cfg.pc.name, style = HearthType.Title, maxLines = 1)
                Text(pc.foreground?.let { tr("Đang dùng: $it", "In use: $it") } ?: pc.route.name.let { if (it == "NONE") "—" else it }, style = HearthType.Tiny, maxLines = 1)
            }
            StatusPill(pc.power.label(lang), pc.power.tone())
        }
        Spacer(Modifier.weight(1f))
        val st = pc.stats
        if (pc.isOn && st != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.Bottom) {
                Stat("${st.cpuPercent.toInt()}%", "CPU" + (st.cpuTempC?.let { " · ${it.toInt()}°" } ?: ""), color = loadColor(st.cpuPercent))
                st.gpuPercent?.let { Stat("${it.toInt()}%", "GPU" + (st.gpuTempC?.let { t -> " · ${t.toInt()}°" } ?: ""), color = loadColor(it)) }
                Stat("%.1f".format(st.ramUsedGb), tr("GB RAM / %.0f".format(st.ramTotalGb), "GB RAM / %.0f".format(st.ramTotalGb)))
                Sparkline(pc.cpuHistory, Modifier.weight(1f).height(48.dp), color = HearthColors.Mint, min = 0f, max = 100f)
            }
        } else if (pc.power == PcPower.BOOTING) {
            pc.bootSteps.forEach { b ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                    Dot(when (b.status) { dev.hearth.model.StepStatus.DONE -> HearthColors.Mint; dev.hearth.model.StepStatus.RUNNING -> HearthColors.Amber; dev.hearth.model.StepStatus.FAILED -> HearthColors.Rose; else -> HearthColors.Faint }, 7.dp)
                    Spacer(Modifier.width(10.dp)); Text(b.label, style = HearthType.Small)
                }
            }
        } else Text(tr("PC đang tắt. Bật qua Blynk hoặc Wake-on-LAN.", "The PC is off. Turn it on through Blynk or Wake-on-LAN."), style = HearthType.Small)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!pc.isOn) HButton(tr("Bật PC", "Turn on"), { shell.pcPower(ui, g, lang, PcPowerAction.ON) }, icon = "power", style = ButtonStyle.PRIMARY, enabled = pc.power != PcPower.BOOTING)
            else {
                HButton(tr("Khóa", "Lock"), { shell.pcPower(ui, g, lang, PcPowerAction.LOCK) }, icon = "lock")
                HButton(tr("Ngủ", "Sleep"), { shell.pcPower(ui, g, lang, PcPowerAction.SLEEP) }, icon = "moon")
                HButton(tr("Tắt", "Shut down"), { shell.pcPower(ui, g, lang, PcPowerAction.SHUTDOWN) }, icon = "power", style = ButtonStyle.DANGER)
            }
        }
    }
}

@Composable
fun SceneButton(scene: Scene, modifier: Modifier = Modifier, big: Boolean = false) {
    val g = LocalGraph.current
    val run by g.scenes.current.state()
    val running = run?.sceneId == scene.id && run?.finished == false
    val c = scene.tint.color()
    Row(
        modifier.pressable({ g.scenes.run(scene) }, shape = RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp))
            .background(if (running) c.copy(alpha = 0.18f) else HearthColors.Card2).padding(if (big) 16.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(scene.icon, c, if (big) 42.dp else 34.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(scene.name, style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (running) tr("Đang chạy…", "Running…") else tr("${scene.steps.size} bước", "${scene.steps.size} steps"), style = HearthType.Tiny, maxLines = 1)
        }
    }
}

@Composable
private fun ScenesWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    HearthCard(m, padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        CardHeader("wand-sparkles", tr("Cảnh", "Scenes"), HearthColors.Amber) {
            IconButtonH("arrow-right", { shell.section = Section.SCENES }, size = 36.dp, tint = HearthColors.Muted)
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cfg.scenes.take(4).forEach { SceneButton(it, Modifier.fillMaxWidth().weight(1f)) }
        }
    }
}

@Composable
private fun ClockWidget(m: Modifier) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val w by g.weather.weather.state()
    val now = rememberNow(5_000)
    HearthCard(m) {
        Text(clock(now, cfg.tablet.use24h), style = HearthType.Clock.copy(fontSize = 64.sp))
        Text(
            LocalDate.now().format(DateTimeFormatter.ofPattern(if (lang == dev.hearth.model.Language.VI) "EEEE, d/M" else "EEEE, MMM d", if (lang == dev.hearth.model.Language.VI) Locale("vi") else Locale.ENGLISH)).replaceFirstChar { it.uppercase() },
            style = HearthType.Body.copy(color = HearthColors.Muted),
        )
        Spacer(Modifier.weight(1f))
        w?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HIcon(weatherIcon(it.code), tint = HearthColors.Amber, size = 28.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("${it.tempC}° · ${it.label}", style = HearthType.Label)
                    if (it.highC != null && it.lowC != null) Text(tr("Cao ${it.highC}° · Thấp ${it.lowC}°", "H ${it.highC}° · L ${it.lowC}°"), style = HearthType.Tiny)
                }
            }
        }
    }
}

fun weatherIcon(code: Int) = when (code) {
    0 -> "sun"; 1, 2 -> "cloud-sun"; 3 -> "cloud"
    in 51..67, in 80..82 -> "cloud-rain"
    in 95..99 -> "zap"
    else -> "cloud"
}

@Composable
private fun RoomsWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    HearthCard(m, padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        CardHeader("sofa", tr("Phòng", "Rooms"), HearthColors.Sky)
        Spacer(Modifier.height(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            cfg.rooms.take(4).forEach { r ->
                val ds = cfg.devicesIn(r.id)
                val on = ds.count { devices[it.id]?.on == true && isToggleable(it.type) }
                Row(
                    Modifier.fillMaxWidth().weight(1f).pressable({ shell.roomPage = r.id; shell.section = Section.ROOMS }, shape = RoundedCornerShape(12.dp)).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HIcon(r.icon, tint = if (on > 0) HearthColors.Mint else HearthColors.Muted, size = 18.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(r.name, style = HearthType.Body, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(if (on > 0) tr("$on đang bật", "$on on") else tr("Tắt hết", "All off"), style = HearthType.Tiny.copy(color = if (on > 0) HearthColors.Mint else HearthColors.Muted))
                }
            }
        }
    }
}

@Composable
fun MediaWidget(m: Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val pc by g.pc.state.state()
    val media = pc.media
    HearthCard(m, padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        CardHeader("music", tr("Đang phát", "Now playing"), HearthColors.Mint)
        Spacer(Modifier.weight(1f))
        if (media == null || !pc.isOn) Text(if (pc.isOn) tr("Không có gì đang phát", "Nothing playing") else tr("PC đang tắt", "PC is off"), style = HearthType.Small)
        else {
            Text(media.title, style = HearthType.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(media.artist, media.app).joinToString(" · "), style = HearthType.Tiny, maxLines = 1)
            if (media.durationSec != null && media.positionSec != null && media.durationSec!! > 0) {
                Spacer(Modifier.height(8.dp)); Meter(media.positionSec!! / media.durationSec!!.toFloat(), color = HearthColors.Mint)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButtonH("skip-back", { ui.run { g.pc.media(DomainMediaCmd.PREV) } }, size = 44.dp)
            IconButtonH(if (media?.playing == true) "pause" else "play", { ui.run { g.pc.media(DomainMediaCmd.PLAY_PAUSE) } }, size = 44.dp, tint = HearthColors.Mint)
            IconButtonH("skip-forward", { ui.run { g.pc.media(DomainMediaCmd.NEXT) } }, size = 44.dp)
            Spacer(Modifier.weight(1f))
            IconButtonH(if (pc.audio.muted) "volume-x" else "volume-2", { ui.run { g.pc.setMuted(!pc.audio.muted) } }, size = 44.dp)
        }
    }
}

@Composable
private fun NetworkWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val net by g.network.state.state()
    HearthCard(m, onClick = { shell.section = Section.NETWORK }, padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        CardHeader("network", tr("Mạng", "Network"), HearthColors.Sky) {
            StatusPill(healthLabel(net.internet, lang), healthTone(net.internet))
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.Bottom) {
            Stat(net.latencyMs?.let { "$it ms" } ?: "—", tr("Độ trễ", "Latency"))
            Spacer(Modifier.width(16.dp))
            Sparkline(net.latencyHistory.map { it.toFloat() }, Modifier.weight(1f).height(44.dp), color = HearthColors.Sky)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(net.tailscale.tone().color(), 7.dp); Spacer(Modifier.width(8.dp))
            Text("Tailscale · ${net.tailscale.label(lang)}", style = HearthType.Tiny)
            Spacer(Modifier.weight(1f))
            val down = net.services.values.count { it.health == dev.hearth.model.Health.DOWN }
            Text(if (down == 0) tr("Dịch vụ ổn", "Services up") else tr("$down dịch vụ lỗi", "$down down"), style = HearthType.Tiny.copy(color = if (down == 0) HearthColors.Mint else HearthColors.Rose))
        }
    }
}

fun healthLabel(h: dev.hearth.model.Health, lang: dev.hearth.model.Language) = when (h) {
    dev.hearth.model.Health.UP -> lang.t("Ổn định", "Up")
    dev.hearth.model.Health.DEGRADED -> lang.t("Chập chờn", "Degraded")
    dev.hearth.model.Health.DOWN -> lang.t("Mất kết nối", "Down")
    dev.hearth.model.Health.UNKNOWN -> lang.t("Đang kiểm tra", "Checking")
}

fun healthTone(h: dev.hearth.model.Health) = when (h) {
    dev.hearth.model.Health.UP -> Tone.GOOD
    dev.hearth.model.Health.DEGRADED -> Tone.WARN
    dev.hearth.model.Health.DOWN -> Tone.BAD
    dev.hearth.model.Health.UNKNOWN -> Tone.NEUTRAL
}

@Composable
private fun ActionsWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    HearthCard(m, padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        CardHeader("zap", tr("Nút nhanh", "Quick actions"), HearthColors.Sky) {
            IconButtonH("arrow-right", { shell.section = Section.ACTIONS }, size = 36.dp, tint = HearthColors.Muted)
        }
        Spacer(Modifier.height(10.dp))
        val list = cfg.actions.take(4)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            list.chunked(2).forEach { row ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { a -> ActionButton(a, Modifier.weight(1f).fillMaxSize(), compact = true) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CameraWidget(m: Modifier, arg: String?) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    val cam = cfg.devices.firstOrNull { it.id == arg } ?: cfg.devices.firstOrNull { it.type == DeviceType.CAMERA }
    val st = cam?.let { devices[it.id] }
    val snap by g.snapshot.state()
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(cam?.id, snap) {
        val fetch = snap ?: return@LaunchedEffect
        val id = cam?.id ?: return@LaunchedEffect
        while (true) {
            fetch(id)?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }?.let { img = it }
            delay(10_000)
        }
    }
    HearthCard(m, onClick = { cam?.let { shell.deviceSheet = it.id } }, padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        Box(Modifier.fillMaxSize()) {
            val bm = img
            if (bm != null) Image(bm, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Box(Modifier.fillMaxSize().background(HearthColors.Card2), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    HIcon("cctv", tint = HearthColors.Faint, size = 34.dp)
                    Spacer(Modifier.height(6.dp))
                    Text(if (cam == null) tr("Chưa có camera", "No camera") else if (g.demo) tr("Ảnh camera hiện ở chế độ thật", "Live image shows in real mode") else tr("Đang tải ảnh…", "Loading…"), style = HearthType.Tiny)
                }
            }
            Row(Modifier.align(Alignment.TopStart).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusPill(cam?.name ?: "Camera", if (st?.available == false) Tone.BAD else Tone.GOOD, icon = "cctv")
            }
            if (st?.personDetected == true) Box(Modifier.align(Alignment.BottomStart).padding(14.dp)) { StatusPill(tr("Có người", "Person"), Tone.WARN, icon = "scan-face") }
        }
    }
}

@Composable
private fun UpcomingWidget(m: Modifier) {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    val items = buildList {
        cfg.scenes.forEach { s -> s.schedule?.takeIf { it.enabled && it.sun == null }?.let { add(Triple(it.minuteOfDay, s.name, s.icon)) } }
        cfg.automations.filter { it.enabled }.forEach { a -> (a.trigger as? Trigger.Time)?.let { add(Triple(it.minuteOfDay, a.name, "timer")) } }
    }.sortedBy { (it.first - (LocalTime.now().hour * 60 + LocalTime.now().minute) + 1440) % 1440 }
    HearthCard(m, padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        CardHeader("calendar", tr("Sắp tới", "Coming up"), HearthColors.Amber)
        Spacer(Modifier.height(10.dp))
        if (items.isEmpty()) Text(tr("Chưa có lịch nào.", "Nothing scheduled."), style = HearthType.Small)
        items.take(4).forEach { (min, name, icon) ->
            Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(minuteLabel(min), style = HearthType.Label.copy(color = HearthColors.Amber), modifier = Modifier.width(56.dp))
                HIcon(icon, tint = HearthColors.Muted, size = 16.dp); Spacer(Modifier.width(8.dp))
                Text(name, style = HearthType.Body, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ClimateWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val devices by g.home.devices.state()
    val list = cfg.devices.filter { it.type in setOf(DeviceType.CLIMATE, DeviceType.FAN, DeviceType.PURIFIER, DeviceType.SCENE_BUTTON, DeviceType.SENSOR) }.take(4)
    HearthCard(m, padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        CardHeader("thermometer", tr("Khí hậu", "Climate"), HearthColors.Sky)
        Spacer(Modifier.height(8.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            list.forEach { d ->
                val s = devices[d.id]
                Row(Modifier.fillMaxWidth().weight(1f).pressable({ shell.deviceSheet = d.id }, shape = RoundedCornerShape(12.dp)).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    HIcon(d.type.icon(), tint = if (s?.on == true) HearthColors.Mint else HearthColors.Muted, size = 18.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(d.name, style = HearthType.Body, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(deviceSub(d.type, s, lang), style = HearthType.Tiny, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun NoteWidget(m: Modifier, slot: WidgetSlot) {
    val g = LocalGraph.current
    val scope = rememberCoroutineScope()
    var text by remember(slot.arg) { mutableStateOf(slot.arg.orEmpty()) }
    HearthCard(m, padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        CardHeader("sticky-note", tr("Ghi chú", "Note"), HearthColors.Amber)
        Spacer(Modifier.height(10.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (text.isEmpty()) Text(tr("Chạm để ghi chú…", "Tap to write…"), style = HearthType.Body.copy(color = HearthColors.Faint))
            BasicTextField(
                text,
                { v ->
                    text = v
                    scope.launch {
                        g.config.update { c ->
                            c.copy(home = c.home.copy(pages = c.home.pages.map { p -> p.map { if (it.kind == WidgetKind.NOTE) it.copy(arg = v) else it } }))
                        }
                    }
                },
                Modifier.fillMaxSize(), textStyle = HearthType.Body, cursorBrush = SolidColor(HearthColors.Mint),
            )
        }
    }
}

@Composable
private fun ActivityWidget(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val activity by g.alerts.activity.state()
    HearthCard(m, onClick = { shell.alertsOpen = true }, padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
        CardHeader("activity", tr("Hoạt động", "Activity"), HearthColors.Mint)
        Spacer(Modifier.height(10.dp))
        if (activity.isEmpty()) Text(tr("Chưa có hoạt động.", "No activity yet."), style = HearthType.Small)
        activity.take(4).forEach { e ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(clock(e.atMs), style = HearthType.Tiny, modifier = Modifier.width(46.dp))
                Text(e.text, style = HearthType.Small.copy(color = HearthColors.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Change which widgets show on each Home page. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.CustomizeSheet(open: Boolean, onClose: () -> Unit) {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(0) }
    var picking by remember { mutableStateOf<Int?>(null) }
    fun edit(f: (MutableList<MutableList<WidgetSlot>>) -> Unit) = scope.launch {
        g.config.update { c -> val p = c.home.pages.map { it.toMutableList() }.toMutableList(); f(p); c.copy(home = c.home.copy(pages = p)) }
    }
    Sheet(open, { picking = null; onClose() }) {
        Text(tr("Tùy chỉnh trang chủ", "Customize Home"), style = HearthType.Title)
        Text(tr("Mỗi trang có 3 cột × 2 hàng. Thẻ rộng chiếm 2 cột.", "Each page is 3 columns by 2 rows. Wide cards take 2 columns."), style = HearthType.Small)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            cfg.home.pages.indices.forEach { i -> Chip(tr("Trang ${i + 1}", "Page ${i + 1}"), page == i, { page = i; picking = null }) }
            if (cfg.home.pages.size < 4) Chip(tr("Thêm trang", "Add page"), false, { edit { it.add(mutableListOf(WidgetSlot(WidgetKind.CLOCK))) } }, icon = "plus")
        }
        Spacer(Modifier.height(14.dp))
        val slots = cfg.home.pages.getOrNull(page).orEmpty()
        slots.forEachIndexed { i, s ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = HearthType.Label.copy(color = HearthColors.Muted), modifier = Modifier.width(26.dp))
                Chip(kindName(s.kind), picking == i, { picking = if (picking == i) null else i }, icon = "layout-grid")
                Spacer(Modifier.width(8.dp))
                Chip(if (s.span == 2) tr("Rộng", "Wide") else tr("Thường", "Normal"), s.span == 2, { edit { p -> p[page][i] = s.copy(span = if (s.span == 2) 1 else 2) } })
                Spacer(Modifier.weight(1f))
                IconButtonH("chevron-up", { if (i > 0) edit { p -> val l = p[page]; l.add(i - 1, l.removeAt(i)) } }, size = 40.dp)
                Spacer(Modifier.width(6.dp))
                IconButtonH("trash", { edit { p -> p[page].removeAt(i) }; picking = null }, size = 40.dp, tint = HearthColors.Rose)
            }
            if (picking == i) {
                Row(Modifier.fillMaxWidth().padding(start = 26.dp, top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WidgetKind.entries.chunked(6).forEach { col ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            col.forEach { k -> Chip(kindName(k), k == s.kind, { edit { p -> p[page][i] = s.copy(kind = k) }; picking = null }) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val used = slots.sumOf { it.span }
            HButton(tr("Thêm thẻ", "Add card"), { edit { p -> p[page].add(WidgetSlot(WidgetKind.NOTE, arg = "")) } }, icon = "plus", enabled = used < 6)
            if (cfg.home.pages.size > 1) HButton(tr("Xóa trang này", "Delete this page"), { edit { p -> p.removeAt(page) }; page = 0 }, icon = "trash", style = ButtonStyle.DANGER)
            Spacer(Modifier.weight(1f))
            HButton(tr("Xong", "Done"), onClose, style = ButtonStyle.PRIMARY)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun kindName(k: WidgetKind) = when (k) {
    WidgetKind.PC -> "PC"
    WidgetKind.SCENES -> tr("Cảnh", "Scenes")
    WidgetKind.CLOCK -> tr("Đồng hồ", "Clock")
    WidgetKind.ROOMS -> tr("Phòng", "Rooms")
    WidgetKind.MEDIA -> tr("Nhạc", "Media")
    WidgetKind.NETWORK -> tr("Mạng", "Network")
    WidgetKind.ACTIONS -> tr("Nút", "Actions")
    WidgetKind.CAMERA -> "Camera"
    WidgetKind.CALENDAR -> tr("Sắp tới", "Coming up")
    WidgetKind.CLIMATE -> tr("Khí hậu", "Climate")
    WidgetKind.NOTE -> tr("Ghi chú", "Note")
    WidgetKind.ACTIVITY -> tr("Hoạt động", "Activity")
}
