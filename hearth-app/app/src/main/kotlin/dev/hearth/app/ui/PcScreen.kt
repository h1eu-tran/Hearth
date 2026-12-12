package dev.hearth.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hearth.domain.MouseButton
import dev.hearth.model.PcPower
import dev.hearth.model.PcPowerAction
import dev.hearth.model.Route
import dev.hearth.model.StepStatus
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.CardHeader
import dev.hearth.ui.components.Dot
import dev.hearth.ui.components.Eyebrow
import dev.hearth.ui.components.HButton
import dev.hearth.ui.components.HSlider
import dev.hearth.ui.components.HearthCard
import dev.hearth.ui.components.HearthPager
import dev.hearth.ui.components.IconBadge
import dev.hearth.ui.components.IconButtonH
import dev.hearth.ui.components.Meter
import dev.hearth.ui.components.PageHeader
import dev.hearth.ui.components.Ring
import dev.hearth.ui.components.Sparkline
import dev.hearth.ui.components.Stat
import dev.hearth.ui.components.StatusPill
import dev.hearth.ui.components.Toggle
import dev.hearth.ui.components.Unreachable
import dev.hearth.ui.components.loadColor
import dev.hearth.ui.components.pressable
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.color
import dev.hearth.ui.components.color

@Composable
fun PcScreen() {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    val pc by g.pc.state.state()
    val lang = LocalLang.current
    HearthPager(
        listOf(tr("Tổng quan", "Overview"), tr("Điều khiển", "Remote"), tr("Mở nhanh", "Launcher")),
        header = { ind ->
            PageHeader("PC · ${pc.power.label(lang)}", pc.hostname ?: cfg.pc.name, Modifier.padding(bottom = 18.dp)) { ind() }
        },
    ) { p ->
        when (p) {
            0 -> PcOverview()
            1 -> PcRemote()
            else -> PcLauncher()
        }
    }
}

@Composable
private fun PcOverview() {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val pc by g.pc.state.state()
    val cfg by g.config.config.state()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1.1f).fillMaxHeight(), hero = true) {
            CardHeader("power", tr("Nguồn", "Power"), HearthColors.Mint) { StatusPill(pc.power.label(lang), pc.power.tone()) }
            Spacer(Modifier.height(16.dp))
            InfoRow(tr("Kết nối agent", "Agent"), pc.agent.label(lang), pc.agent.tone())
            InfoRow(tr("Đường kết nối", "Route"), when (pc.route) { Route.LAN -> tr("Mạng nhà", "Home network"); Route.TAILSCALE -> "Tailscale"; Route.NONE -> "—" })
            pc.powerDrawW?.let { InfoRow(tr("Điện năng", "Power draw"), "$it W") }
            pc.stats?.let { InfoRow(tr("Đã bật", "Uptime"), duration(it.uptimeSec, lang)) }
            InfoRow(tr("Bật qua", "Turns on with"), "Blynk ${cfg.pc.blynkPowerPin}" + if (cfg.pc.wolMac != null) " + Wake-on-LAN" else "")
            if (pc.bootSteps.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Eyebrow(tr("Tiến trình bật", "Start-up"))
                Spacer(Modifier.height(6.dp))
                pc.bootSteps.forEach { b ->
                    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        val (icon, tint) = when (b.status) {
                            StepStatus.DONE -> "circle-check" to HearthColors.Mint
                            StepStatus.RUNNING -> "loader-circle" to HearthColors.Amber
                            StepStatus.FAILED -> "circle-x" to HearthColors.Rose
                            else -> "circle-dot" to HearthColors.Faint
                        }
                        HIcon(icon, tint = tint, size = 16.dp); Spacer(Modifier.width(10.dp))
                        Column {
                            Text(b.label, style = HearthType.Small.copy(color = HearthColors.Text))
                            if (b.detail != null) Text(b.detail!!, style = HearthType.Tiny)
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (!pc.isOn) HButton(tr("Bật PC", "Turn on PC"), { shell.pcPower(ui, g, lang, PcPowerAction.ON) }, Modifier.fillMaxWidth(), icon = "power", style = ButtonStyle.PRIMARY, enabled = pc.power != PcPower.BOOTING)
            else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HButton(tr("Khóa", "Lock"), { shell.pcPower(ui, g, lang, PcPowerAction.LOCK) }, Modifier.weight(1f), icon = "lock")
                    HButton(tr("Ngủ", "Sleep"), { shell.pcPower(ui, g, lang, PcPowerAction.SLEEP) }, Modifier.weight(1f), icon = "moon")
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HButton(tr("Khởi động lại", "Restart"), { shell.pcPower(ui, g, lang, PcPowerAction.RESTART) }, Modifier.weight(1f), icon = "rotate-ccw")
                    HButton(tr("Tắt máy", "Shut down"), { shell.pcPower(ui, g, lang, PcPowerAction.SHUTDOWN) }, Modifier.weight(1f), icon = "power", style = ButtonStyle.DANGER)
                }
            }
        }
        Column(Modifier.weight(1.4f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
            HearthCard(Modifier.weight(1f).fillMaxWidth()) {
                CardHeader("cpu", tr("Hiệu năng", "Performance"), HearthColors.Sky)
                val st = pc.stats
                if (!pc.isOn || st == null) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Unreachable(
                            if (pc.isOn) tr("Chưa nối được agent", "Agent not connected") else tr("PC đang tắt", "PC is off"),
                            pc.lastSeenMs?.let { tr("Lần cuối thấy ${ago(it, lang)}", "Last seen ${ago(it, lang)}") },
                            tr("Thử lại", "Retry"), { ui.run { g.pc.refresh(); Result.success(Unit) } },
                            icon = if (pc.isOn) "monitor-off" else "power",
                        )
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Ring(st.cpuPercent / 100f, "${st.cpuPercent.toInt()}%", "CPU" + (st.cpuTempC?.let { " ${it.toInt()}°" } ?: ""), color = loadColor(st.cpuPercent), size = 110.dp)
                        st.gpuPercent?.let { Ring(it / 100f, "${it.toInt()}%", "GPU" + (st.gpuTempC?.let { t -> " ${t.toInt()}°" } ?: ""), color = loadColor(it), size = 110.dp) }
                        Ring(st.ramUsedGb / st.ramTotalGb.coerceAtLeast(1f), "%.1f".format(st.ramUsedGb), "GB RAM", color = HearthColors.Sky, size = 110.dp)
                        st.diskPercent?.let { Ring(it / 100f, "${it.toInt()}%", tr("Ổ đĩa", "Disk"), color = loadColor(it), size = 110.dp) }
                    }
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("CPU 60 giây qua", "CPU, last 60 s"), style = HearthType.Tiny)
                            Sparkline(pc.cpuHistory, Modifier.fillMaxWidth().height(44.dp), color = HearthColors.Mint, min = 0f, max = 100f)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(tr("GPU 60 giây qua", "GPU, last 60 s"), style = HearthType.Tiny)
                            Sparkline(pc.gpuHistory, Modifier.fillMaxWidth().height(44.dp), color = HearthColors.Sky, min = 0f, max = 100f)
                        }
                        Stat("↓ %.1f".format(st.netDownKbps / 1000f), "MB/s", big = false)
                        Stat("↑ %.1f".format(st.netUpKbps / 1000f), "MB/s", big = false)
                    }
                }
            }
            Row(Modifier.weight(0.75f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
                HearthCard(Modifier.weight(1f).fillMaxHeight(), padding = PaddingValues(18.dp)) {
                    CardHeader(if (pc.audio.muted) "volume-x" else "volume-2", tr("Âm thanh", "Sound"), HearthColors.Amber) {
                        Toggle(!pc.audio.muted, { on -> ui.run { g.pc.setMuted(!on) } }, enabled = pc.isOn)
                    }
                    Spacer(Modifier.weight(1f))
                    var vol by remember(pc.audio.volume) { mutableStateOf(pc.audio.volume.toFloat()) }
                    HSlider(vol, { vol = it }, icon = "volume-2", label = pc.audio.device ?: tr("Âm lượng", "Volume"), color = HearthColors.Amber, enabled = pc.isOn, onDone = { v -> ui.run { g.pc.setVolume(v.toInt()) } })
                }
                MediaWidget(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, tone: dev.hearth.ui.components.Tone? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = HearthType.Small, modifier = Modifier.weight(1f))
        if (tone != null) { Dot(tone.color(), 7.dp); Spacer(Modifier.width(8.dp)) }
        Text(value, style = HearthType.Label, maxLines = 1)
    }
}

private val combos = listOf(
    "Ctrl+C" to "copy", "Ctrl+V" to "copy", "Ctrl+Z" to "undo-2", "Alt+Tab" to "layers",
    "Win+D" to "monitor", "Win+L" to "lock", "Ctrl+Shift+Esc" to "activity", "Alt+F4" to "x",
    "Esc" to "log-out", "Enter" to "arrow-right", "Space" to "minus", "Win" to "layout-grid",
)

@Composable
private fun PcRemote() {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val pc by g.pc.state.state()
    val cfg by g.config.config.state()
    var text by remember { mutableStateOf("") }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1.3f).fillMaxHeight(), padding = PaddingValues(18.dp)) {
            CardHeader("mouse-pointer-2", tr("Bàn di chuột", "Trackpad"), HearthColors.Sky) {
                if (!pc.isOn) StatusPill(tr("PC đang tắt", "PC is off"), dev.hearth.ui.components.Tone.NEUTRAL)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(HearthColors.Card2)
                        .border(1.dp, HearthColors.Border, RoundedCornerShape(16.dp))
                        .pointerInput(Unit) { detectDragGestures { ch, d -> ch.consume(); g.pc.mouseMove(d.x * 1.6f, d.y * 1.6f) } }
                        .pointerInput(Unit) { detectTapGestures(onTap = { g.pc.click(MouseButton.LEFT) }, onDoubleTap = { g.pc.click(MouseButton.LEFT, true) }, onLongPress = { g.pc.click(MouseButton.RIGHT) }) },
                    contentAlignment = Alignment.Center,
                ) {
                    val frame = rememberScreenFrame(cfg.tablet.screenPreviewEnabled && pc.isOn)
                    if (frame != null) Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alpha = 0.55f)
                    Text(tr("Kéo để di chuột · chạm để bấm · giữ để chuột phải", "Drag to move · tap to click · hold for right-click"), style = HearthType.Tiny.copy(color = HearthColors.Faint))
                }
                Box(
                    Modifier.width(56.dp).fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(HearthColors.Card2)
                        .pointerInput(Unit) { detectVerticalDragGestures { ch, d -> ch.consume(); g.pc.scroll(-d / 8f) } },
                    contentAlignment = Alignment.Center,
                ) { HIcon("chevron-up", tint = HearthColors.Faint); Box(Modifier.padding(top = 60.dp)) { HIcon("chevron-down", tint = HearthColors.Faint) } }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HButton(tr("Chuột trái", "Left click"), { g.pc.click(MouseButton.LEFT) }, Modifier.weight(1f), enabled = pc.isOn)
                HButton(tr("Chuột phải", "Right click"), { g.pc.click(MouseButton.RIGHT) }, Modifier.weight(1f), enabled = pc.isOn)
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
            HearthCard(Modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
                CardHeader("keyboard", tr("Gõ chữ lên PC", "Type on the PC"), HearthColors.Mint)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(14.dp)).background(HearthColors.Card2).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) Text(tr("Nhập rồi bấm Gửi…", "Type, then Send…"), style = HearthType.Body.copy(color = HearthColors.Faint))
                        BasicTextField(
                            text, { text = it }, Modifier.fillMaxWidth(), textStyle = HearthType.Body, singleLine = true, cursorBrush = SolidColor(HearthColors.Mint),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { val t = text; text = ""; ui.run { g.pc.sendText(t) } }),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    HButton(tr("Gửi", "Send"), { val t = text; text = ""; ui.run { g.pc.sendText(t) } }, icon = "send", style = ButtonStyle.PRIMARY, enabled = pc.isOn && text.isNotEmpty())
                }
            }
            HearthCard(Modifier.weight(1f).fillMaxWidth(), padding = PaddingValues(18.dp)) {
                CardHeader("command", tr("Phím tắt", "Shortcuts"), HearthColors.Amber)
                Spacer(Modifier.height(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    combos.chunked(3).forEach { row ->
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (combo, _) ->
                                Box(
                                    Modifier.weight(1f).fillMaxHeight().pressable(if (pc.isOn) ({ ui.run { g.pc.sendKeys(combo) } }) else null, shape = RoundedCornerShape(12.dp))
                                        .clip(RoundedCornerShape(12.dp)).background(HearthColors.Card2).border(1.dp, HearthColors.Border, RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center,
                                ) { Text(combo, style = HearthType.Label.copy(color = if (pc.isOn) HearthColors.Text else HearthColors.Faint), maxLines = 1) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Live screen preview at about one frame a second, only when turned on in Tablet settings. */
@Composable
private fun rememberScreenFrame(enabled: Boolean): ImageBitmap? {
    val g = LocalGraph.current
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(enabled) {
        if (!enabled) { img = null; return@LaunchedEffect }
        g.pc.screenFrames(1).collect { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()?.let { img = it } }
    }
    return img
}

@Composable
private fun PcLauncher() {
    val lang = LocalLang.current
    val g = LocalGraph.current
    val ui = LocalUi.current
    val cfg by g.config.config.state()
    val pc by g.pc.state.state()
    LazyVerticalGrid(GridCells.Fixed(6), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        items(cfg.launch, key = { it.id }) { item ->
            val c = item.tint.color()
            Column(
                Modifier.height(132.dp).pressable(if (pc.isOn) ({ ui.run(lang.t("Đang mở ${item.name}", "Opening ${item.name}")) { g.pc.launch(item.id) } }) else ({ ui.say(lang.t("PC đang tắt", "The PC is off")) }))
                    .clip(RoundedCornerShape(HearthDims.Radius)).background(HearthColors.Card).border(1.dp, HearthColors.Border, RoundedCornerShape(HearthDims.Radius)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                IconBadge(item.icon, c, 52.dp)
                Spacer(Modifier.height(10.dp))
                Text(item.name, style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(when (item.kind) { dev.hearth.model.LaunchKind.APP -> tr("Ứng dụng", "App"); dev.hearth.model.LaunchKind.URL -> tr("Trang web", "Website"); dev.hearth.model.LaunchKind.SCRIPT -> "Script" }, style = HearthType.Tiny)
            }
        }
    }
}
