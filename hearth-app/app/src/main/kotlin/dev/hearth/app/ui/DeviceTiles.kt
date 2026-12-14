package dev.hearth.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.hearth.domain.DeviceWords
import dev.hearth.model.ControlKind
import dev.hearth.model.Device
import dev.hearth.model.DeviceCommand
import dev.hearth.model.DeviceState
import dev.hearth.model.DeviceType
import dev.hearth.model.FanLevels
import dev.hearth.model.ReadingKind
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthMotion
import dev.hearth.ui.theme.HearthShape
import dev.hearth.ui.theme.HearthShapeTile
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.LocalReduceMotion

/** Types with enough going on to earn a large tile with its controls on it. */
internal val richTypes = listOf(DeviceType.PURIFIER, DeviceType.FAN, DeviceType.CLIMATE)

/** A round power switch. Filled while the thing is on, so a glance is enough. */
@Composable
internal fun PowerDot(on: Boolean, name: String, tint: Color, enabled: Boolean = true, size: Dp = HearthDims.Touch, onChange: (Boolean) -> Unit) {
    Box(
        Modifier.size(size)
            .semantics { role = Role.Switch; toggleableState = ToggleableState(on); contentDescription = name }
            .pressable({ onChange(!on) }, enabled = enabled, shape = CircleShape).clip(CircleShape)
            .background(if (on) tint else HearthColors.Card3),
        contentAlignment = Alignment.Center,
    ) { HIcon("power", tint = if (on) HearthColors.OnMint else HearthColors.Muted, size = 18.dp) }
}

/** A round button for something that is on or off beside a main control, such as a fan's swing. */
@Composable
internal fun RoundToggle(icon: String, on: Boolean, name: String, tint: Color, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Box(
        Modifier.size(HearthDims.Touch)
            .semantics { role = Role.Switch; toggleableState = ToggleableState(on); contentDescription = name }
            .pressable({ onChange(!on) }, enabled = enabled, shape = CircleShape).clip(CircleShape)
            .background(if (on) tint.copy(alpha = 0.2f) else HearthColors.Card3),
        contentAlignment = Alignment.Center,
    ) { HIcon(icon, tint = if (on) tint else HearthColors.Muted, size = 19.dp) }
}

/** Mode names in plain words, sharing the width. Long lists fall back to chips in the device's own page. */
@Composable
internal fun ModeBar(s: DeviceState, send: (DeviceCommand) -> Unit, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    Segmented(s.modes.take(4).map { it to DeviceWords.mode(it, lang) }, if (s.on) s.mode.orEmpty() else "", { send(DeviceCommand.Mode(it)) }, modifier, fill = true)
}

/** A fan, a purifier or an AC with its real controls, for Home. Tap anywhere else on it to open the rest. */
@Composable
internal fun RichTile(d: Device, modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val devices by g.home.devices.state()
    val s = devices[d.id] ?: DeviceState(d.id, available = false)
    val on = s.on && s.available
    val tint = if (d.type == DeviceType.PURIFIER) HearthColors.Mint else HearthColors.Sky
    fun send(c: DeviceCommand) { ui.run { g.home.send(d.id, c) } }
    HearthCard(modifier, onClick = { shell.deviceSheet = d.id }, padding = PaddingValues(HearthDims.PadSmall)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(d.icon(), if (on) tint else null, 40.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(d.name, style = HearthType.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        !s.available -> tr("Không phản hồi", "Unavailable")
                        !on -> tr("Đang tắt", "Off")
                        d.type == DeviceType.CLIMATE -> listOfNotNull(s.mode, s.preset?.takeIf { it != "none" }).joinToString(", ") { DeviceWords.ac(it) }
                        else -> s.mode?.let { DeviceWords.mode(it, lang) } ?: tr("Đang bật", "On")
                    },
                    style = HearthType.Small, maxLines = 1,
                )
            }
            PowerDot(on, d.name, tint, enabled = s.available) { send(DeviceCommand.Power(it)) }
        }
        Spacer(Modifier.weight(1f))
        when (d.type) {
            DeviceType.PURIFIER -> AirSummary(s, 118.dp)
            DeviceType.CLIMATE -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val target = s.targetTempC ?: 26.0
                IconButtonH("minus", { send(DeviceCommand.Temperature((target - 1).coerceAtLeast(16.0))) }, size = 52.dp, contentDescription = tr("Giảm 1 độ", "1 degree cooler"))
                Text("${num(target, lang)}°", Modifier.weight(1f), style = HearthType.Hero.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center), maxLines = 1)
                IconButtonH("plus", { send(DeviceCommand.Temperature((target + 1).coerceAtMost(30.0))) }, size = 52.dp, contentDescription = tr("Tăng 1 độ", "1 degree warmer"))
            }
            else -> FanSpeed(s, 58.dp, ::send)
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (d.type == DeviceType.CLIMATE && s.modes.isNotEmpty()) Segmented(s.modes.map { it to DeviceWords.ac(it) }, if (s.on) s.mode.orEmpty() else "", { send(DeviceCommand.Mode(it)) }, Modifier.weight(1f), fill = true, icon = { DeviceWords.acIcon(it) })
            else if (s.modes.isNotEmpty()) ModeBar(s, ::send, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            if (d.type == DeviceType.FAN) {
                s.oscillating?.let { sw -> RoundToggle("move-horizontal", sw, tr("Đảo gió", "Swing"), HearthColors.Sky, s.available) { send(DeviceCommand.Oscillate(it)) } }
                s.controls.firstOrNull { it.kind == ControlKind.LIGHT }?.let { c ->
                    RoundToggle("lightbulb", c.on, tr("Đèn của quạt", "Fan light"), HearthColors.Amber, c.available) { send(DeviceCommand.Control(c.entityId, if (it) "on" else "off", c.name)) }
                }
            }
        }
    }
}

/** A wall switch with several lamps, for Home: one button for all of them and each lamp under it. Tap anywhere else to open the rest. */
@Composable
internal fun LampsTile(d: Device, modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val devices by g.home.devices.state()
    val s = devices[d.id] ?: DeviceState(d.id, available = false)
    BoxWithConstraints(modifier) {
        val scale = LocalDensity.current.fontScale
        // Too low for a row of lamps under the name: the plain tile, which switches them all.
        if (maxHeight < 100.dp * (scale / 1.15f).coerceAtLeast(1f) || s.channels.isEmpty()) { DeviceCell(d, Modifier.fillMaxSize()); return@BoxWithConstraints }
        // Under each other where the height allows, two by two from four lamps on, otherwise all in one row.
        val n = s.channels.size
        val tallCols = if (n <= 3) 1 else 2
        val cols = if (maxHeight >= 130.dp + 56.dp * ((n + tallCols - 1) / tallCols)) tallCols else n
        val rows = s.channels.chunked(cols)
        val low = maxHeight < 160.dp
        val lowest = maxHeight < 112.dp
        val gap = if (lowest) 6.dp else if (low) 8.dp else 10.dp
        val on = s.on && s.available
        HearthCard(Modifier.fillMaxSize(), onClick = { shell.deviceSheet = d.id }, padding = if (low) PaddingValues(horizontal = 16.dp, vertical = if (lowest) 8.dp else 10.dp) else PaddingValues(HearthDims.PadSmall)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(d.icon(), if (on) HearthColors.Amber else null, if (low) 34.dp else 40.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.name, style = if (low) HearthType.Label else HearthType.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(deviceSub(d.type, s, LocalLang.current), style = if (low) HearthType.Tiny else HearthType.Small, maxLines = 1)
                }
                PowerDot(on, d.name, HearthColors.Amber, enabled = s.available, size = if (lowest) 40.dp else if (low) 44.dp else HearthDims.Touch) { ui.run { g.home.send(d.id, DeviceCommand.Power(it)) } }
            }
            Spacer(Modifier.height(if (low) gap else 16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(gap)) {
                rows.forEach { row ->
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { c ->
                            SwitchCell("lightbulb", c.name, c.on, HearthColors.Amber, Modifier.weight(1f).fillMaxHeight(), c.available, brief = low || cols > 2 || scale > 1.5f) {
                                ui.run { g.home.send(d.id, DeviceCommand.Control(c.entityId, if (it) "on" else "off", c.name)) }
                            }
                        }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** PM2.5 on a dial with what it means beside it, then the room's temperature and humidity. */
@Composable
internal fun AirSummary(s: DeviceState, dial: Dp) {
    val lang = LocalLang.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val pm = s.pm25
        // The dial runs to 75 µg/m³, where air is bad enough that the exact number stops mattering.
        Dial((pm ?: 0) / 75f, pm?.toString() ?: "–", "µg/m³", airTint(s), size = dial)
        Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f)) {
            Text(s.reading(ReadingKind.AIR_QUALITY)?.let { DeviceWords.air(it.value, lang) } ?: pm?.let { DeviceWords.pm25(it, lang) } ?: tr("Chưa có số đo", "No reading"), style = HearthType.Display, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (s.reading(ReadingKind.AIR_QUALITY) != null) tr("Bụi mịn PM2.5, theo máy", "PM2.5 dust, says the purifier") else tr("Bụi mịn PM2.5", "PM2.5 dust"), style = HearthType.Small, maxLines = 1)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                s.currentTempC?.let { Fact("thermometer", "${num(it, lang)}°") }
                s.humidity?.let { Fact("droplets", "$it%") }
                s.reading(ReadingKind.FILTER_LIFE)?.number?.let { Fact("layers", tr("Lõi ${num(it, lang)}%", "Filter ${num(it, lang)}%"), filterColor(it)) }
            }
        }
    }
}

@Composable
internal fun Fact(icon: String, text: String, tint: Color = HearthColors.Text) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        HIcon(icon, tint = if (tint == HearthColors.Text) HearthColors.Muted else tint, size = 16.dp)
        Spacer(Modifier.width(6.dp))
        Text(text, style = HearthType.Label.copy(color = tint), maxLines = 1)
    }
}

/** The fan's own numbers when it has them, otherwise a smooth slider. */
@Composable
internal fun FanSpeed(s: DeviceState, bars: Dp, send: (DeviceCommand) -> Unit) {
    val n = s.speedLevels
    val on = s.on && s.available
    if (n == null) {
        LevelPad(s.speed ?: 50, on, tr("Tốc độ gió", "Fan speed"), tr("Đang tắt", "Off"), HearthColors.Sky, { send(DeviceCommand.Speed(it)) }, Modifier.height(bars + 40.dp))
        return
    }
    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            // In these modes the purifier picks the speed, so this is a reading until someone takes over.
            val auto = on && s.reading(ReadingKind.PM25) != null && s.mode?.lowercase() in setOf("auto", "sleep")
            Text(if (auto) tr("Máy đang tự chạy ở mức", "Running by itself at") else tr("Tốc độ", "Speed"), Modifier.weight(1f), style = HearthType.Small)
            Text(if (on) "${s.level ?: "–"}" else "0", style = HearthType.Big.copy(color = if (on) HearthColors.Text else HearthColors.Muted), maxLines = 1)
            Text(" / $n", style = HearthType.Small, maxLines = 1)
        }
        Spacer(Modifier.height(8.dp))
        LevelBars(s.level ?: 0, n, on, tr("Tốc độ gió", "Fan speed"), { send(FanLevels.speed(it, n)) }, height = bars)
    }
}

/**
 * A small device tile that is itself the switch. On, it takes a tint of its own colour, the way a lit lamp would.
 * Tap switches, press and hold opens everything. With [onSelect], tap selects and the round button switches.
 */
@Composable
internal fun DeviceCell(d: Device, modifier: Modifier = Modifier, base: Color = HearthColors.Card, selected: Boolean = false, onSelect: (() -> Unit)? = null) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val devices by g.home.devices.state()
    val s = devices[d.id]
    val gone = s?.available == false
    val can = isToggleable(d.type)
    val on = s?.on == true && !gone && can
    val tint = deviceTint(d.type, s) ?: HearthColors.Mint
    fun flip() { ui.run { g.home.send(d.id, DeviceCommand.Power(!on)) } }
    val reduce = LocalReduceMotion.current
    val fill by animateColorAsState(if (on) tint.copy(alpha = 0.13f).compositeOver(base) else base, if (reduce) snap() else HearthMotion.normal(), label = "cell")
    BoxWithConstraints(
        modifier.pressable({ if (onSelect != null) onSelect() else if (can && !gone) flip() else shell.deviceSheet = d.id }, { shell.deviceSheet = d.id }, shape = HearthShapeTile)
            .clip(HearthShapeTile).background(fill)
            .border(1.5.dp, if (selected) HearthColors.Text.copy(alpha = 0.7f) else Color.Transparent, HearthShapeTile),
    ) {
        val pad = if (maxHeight < 92.dp) 12.dp else 16.dp
        // A long name takes a second line wherever the tile is tall enough for one.
        val lines = if (maxHeight - pad * 2 >= 40.dp + 56.dp * LocalDensity.current.fontScale) 2 else 1
        Column(Modifier.fillMaxSize().padding(pad)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                HIcon(d.icon(), tint = if (on) tint else HearthColors.Muted, size = 22.dp)
                Spacer(Modifier.weight(1f))
                if (onSelect != null && can) Box(Modifier.offset(x = 6.dp, y = (-6).dp)) { PowerDot(on, d.name, tint, enabled = !gone, size = 40.dp) { flip() } }
            }
            Spacer(Modifier.weight(1f))
            Text(d.name, style = HearthType.Label.copy(color = if (gone) HearthColors.Muted else HearthColors.Text), maxLines = lines, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(deviceSub(d.type, s, lang), style = HearthType.Tiny.copy(color = if (gone) HearthColors.Rose else if (on) HearthColors.Text.copy(alpha = 0.75f) else HearthColors.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** An infrared remote in one line: its first buttons right here, timers and the rest a tap away. */
@Composable
internal fun RemoteStrip(d: Device, modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val devices by g.home.devices.state()
    val s = devices[d.id]
    Row(
        modifier.pressable({ shell.deviceSheet = d.id }, shape = HearthShape).clip(HearthShapeTile).background(HearthColors.Card).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HIcon(d.icon(), tint = HearthColors.Muted, size = 22.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(d.name, style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (s?.mode == null && d.buttons.size > 2) tr("Chạm để hẹn giờ", "Tap for timers") else deviceSub(d.type, s, lang), style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            d.buttons.take(2).forEach { b -> HButton(b.label, { ui.run(lang.t("Đã gửi: ${d.name}, ${b.label.lowercase()}", "Sent: ${d.name}, ${b.label.lowercase()}")) { g.home.send(d.id, DeviceCommand.Press(b.label)) } }) }
        }
    }
}

private val acName = Regex("(^|\\s)(ac|điều hòa|điều hoà|máy lạnh)(\\s|$)", RegexOption.IGNORE_CASE)

/** A remote for an AC looks like an AC, not like a radio. */
internal fun Device.icon() = if (type == DeviceType.SCENE_BUTTON && acName.containsMatchIn(name)) "snowflake" else type.icon()
