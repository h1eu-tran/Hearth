package dev.hearth.ui.components

import androidx.compose.ui.semantics.disabled
import kotlinx.coroutines.delay
import dev.hearth.ui.theme.HearthShapeTile
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.hearth.ui.theme.HearthShapeSmall
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.toSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthMotion
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.LocalReduceMotion
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, color: Color = HearthColors.Mint, enabled: Boolean = true, label: String? = null) {
    val reduce = LocalReduceMotion.current
    val track by animateColorAsState(if (checked) color else HearthColors.Card3, if (reduce) snap() else HearthMotion.fast(), label = "track")
    val x by animateDpAsState(if (checked) 25.dp else 3.dp, if (reduce) snap() else Liquid.bounce(), label = "thumb")
    // The thumb is a drop: it widens under the finger and while it travels, then rounds up again.
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val moving = kotlin.math.abs(x.value - (if (checked) 25f else 3f)) > 1.5f
    val stretch by animateDpAsState(if ((pressed || moving) && !reduce) 7.dp else 0.dp, if (reduce) snap() else Liquid.settle(), label = "stretch")
    Box(
        modifier
            .size(width = 52.dp, height = 30.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .semantics { role = Role.Switch; toggleableState = ToggleableState(checked); if (label != null) contentDescription = label }
            .clip(CircleShape)
            .clickable(source, indication = null, enabled = enabled) { onChange(!checked) }
            .background(track).border(1.dp, if (checked) Color.Transparent else HearthColors.Border2, CircleShape),
    ) {
        Box(Modifier.offset(x = x - if (checked) stretch else 0.dp).align(Alignment.CenterStart).size(width = 24.dp + stretch, height = 24.dp).clip(CircleShape).background(if (checked) HearthColors.OnMint else HearthColors.Muted))
    }
}

/**
 * Where a control was left by the finger, held until the device catches up. Without it, lifting the finger shows the old
 * value for the moment the command is on its way, and the control jumps back and then forward again.
 * It lets go as soon as [actual] changes, or after [patienceMs] if the device never agrees, so a failed command still shows.
 */
@Stable
class HeldValue internal constructor() { var value by mutableFloatStateOf(Float.NaN) }

@Composable
fun rememberHeld(actual: Any?, patienceMs: Long = 4_000): HeldValue {
    val h = remember { HeldValue() }
    LaunchedEffect(actual) { h.value = Float.NaN }
    LaunchedEffect(h.value) { if (!h.value.isNaN()) { delay(patienceMs); h.value = Float.NaN } }
    return h
}

/** A hand-sized dimmer: drag anywhere across it, or tap where you want it. Shows "off" as an empty pad. */
@Composable
fun LevelPad(
    percent: Int,
    on: Boolean,
    label: String,
    offText: String,
    color: Color,
    onDone: (Int) -> Unit,
    modifier: Modifier = Modifier,
    min: Int = 1,
) {
    val done by rememberUpdatedState(onDone)
    var drag by remember { mutableFloatStateOf(Float.NaN) }
    val held = rememberHeld(percent to on)
    val frac = when { !drag.isNaN() -> drag; !held.value.isNaN() -> held.value; on -> percent / 100f; else -> 0f }
    val shown = (frac * 100).roundToInt()
    fun set(f: Float) { val p = (f * 100).roundToInt().coerceIn(min, 100); held.value = p / 100f; done(p) }
    Box(
        modifier.fillMaxWidth().height(128.dp).clip(HearthShapeTile).background(HearthColors.Card2)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), 0f..100f)
                setProgress { v -> set(v / 100f); true }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { val v = drag; drag = Float.NaN; if (!v.isNaN()) set(v) },
                    onDragCancel = { drag = Float.NaN },
                ) { ch, _ -> ch.consume(); drag = (ch.position.x / size.width).coerceIn(0f, 1f) }
            }
            .pointerInput(Unit) { detectTapGestures { set(it.x / size.width) } }
            .drawBehind {
                if (frac <= 0f) return@drawBehind
                val x = (size.width * frac).coerceAtLeast(14.dp.toPx())
                drawRect(color.copy(alpha = 0.26f), size = Size(x, size.height))
                val h = 44.dp.toPx(); val w = 4.dp.toPx()
                drawRoundRect(color, Offset(x - 10.dp.toPx(), (size.height - h) / 2), Size(w, h), CornerRadius(w / 2))
            }
            .border(1.dp, HearthColors.Border2, HearthShapeTile),
    ) {
        Column(Modifier.align(Alignment.CenterStart).padding(start = 20.dp)) {
            Text(if (frac <= 0f) offText else "$shown%", style = HearthType.Hero.copy(color = if (frac <= 0f) HearthColors.Muted else HearthColors.Text), maxLines = 1)
            Text(label, style = HearthType.Small.copy(color = HearthColors.Text.copy(alpha = 0.75f)), maxLines = 1)
        }
    }
}

/**
 * A fan's own numbered speeds as rising bars. Tap a bar, or slide across them. One command goes out when the finger lifts.
 */
@Composable
fun LevelBars(
    level: Int,
    count: Int,
    on: Boolean,
    label: String,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = HearthColors.Sky,
    height: Dp = 64.dp,
) {
    val pick by rememberUpdatedState(onPick)
    var drag by remember { mutableIntStateOf(0) }
    val held = rememberHeld(level to on)
    val shown = when { drag > 0 -> drag; !held.value.isNaN() -> held.value.toInt(); on -> level; else -> 0 }
    Row(
        modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = "$shown / $count"
                progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), 0f..count.toFloat(), count - 1)
                setProgress { v -> val n = v.roundToInt().coerceIn(1, count); held.value = n.toFloat(); pick(n); true }
            }
            .pointerInput(count) {
                fun at(x: Float) = (x / size.width * count).toInt().coerceIn(0, count - 1) + 1
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    drag = at(down.position.x)
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) { if (!c.isConsumed) { c.consume(); held.value = drag.toFloat(); pick(drag) }; break }
                        drag = at(c.position.x)
                        c.consume()
                    }
                    drag = 0
                }
            },
        horizontalArrangement = Arrangement.spacedBy(if (count > 6) 6.dp else 10.dp),
    ) {
        for (i in 1..count) {
            val lit = i <= shown
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier.fillMaxWidth().height(height * (0.32f + 0.68f * i / count)).clip(RoundedCornerShape(10.dp))
                            .background(if (lit) color.copy(alpha = 0.45f + 0.55f * i / count) else HearthColors.Card3),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text("$i", style = HearthType.Tiny.copy(color = if (i == shown) HearthColors.Text else HearthColors.Muted, fontWeight = if (i == shown) FontWeight.SemiBold else FontWeight.Normal), maxLines = 1)
            }
        }
    }
}

/**
 * Label and value on top, the track below, so text never sits on the fill.
 * [onChange] fires while dragging, [onDone] once when the finger lifts, so a device gets one command.
 */
@Composable
fun HSlider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = 0f..100f,
    color: Color = HearthColors.Mint,
    icon: String? = null,
    label: String? = null,
    format: (Float) -> String = { "${it.roundToInt()}%" },
    onDone: (Float) -> Unit = {},
    enabled: Boolean = true,
    /** Paints the whole track instead of filling it, for colour temperature. */
    track: List<Color>? = null,
) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    var drag by remember { mutableFloatStateOf(Float.NaN) }
    val held = rememberHeld(value)
    val shown = when { !drag.isNaN() -> drag; !held.value.isNaN() -> held.value; else -> value }
    val span = range.endInclusive - range.start
    val frac = ((shown - range.start) / span).coerceIn(0f, 1f)
    Column(modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else 0.45f }) {
        if (label != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { HIcon(icon, tint = HearthColors.Muted, size = 16.dp); Spacer(Modifier.width(8.dp)) }
            Text(label, style = HearthType.Small, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(format(shown), style = HearthType.Label, maxLines = 1)
        }
        Canvas(
            Modifier.fillMaxWidth().height(if (label != null) 40.dp else HearthDims.Touch)
                .semantics {
                    if (label != null) contentDescription = label
                    stateDescription = format(shown)
                    progressBarRangeInfo = ProgressBarRangeInfo(shown.coerceIn(range), range)
                    if (enabled) setProgress { v -> val n = v.coerceIn(range); held.value = n; change(n); done(n); true }
                }
                .then(
                    if (!enabled) Modifier else Modifier
                        .pointerInput(range) {
                            fun at(x: Float) = range.start + ((x - 12.dp.toPx()) / (size.width - 24.dp.toPx())).coerceIn(0f, 1f) * span
                            detectHorizontalDragGestures(
                                onDragStart = { drag = at(it.x); change(drag) },
                                onDragEnd = { val v = drag; if (!v.isNaN()) { held.value = v; done(v) }; drag = Float.NaN },
                                onDragCancel = { drag = Float.NaN },
                            ) { ch, _ -> drag = at(ch.position.x); change(drag) }
                        }
                        .pointerInput(range) {
                            detectTapGestures { o ->
                                val v = range.start + ((o.x - 12.dp.toPx()) / (size.width - 24.dp.toPx())).coerceIn(0f, 1f) * span
                                held.value = v; change(v); done(v)
                            }
                        },
                ),
        ) {
            val h = 8.dp.toPx(); val r = 12.dp.toPx(); val cy = size.height / 2
            val x = r + (size.width - 2 * r) * frac
            val corner = CornerRadius(h / 2)
            if (track != null) drawRoundRect(Brush.horizontalGradient(track), Offset(0f, cy - h / 2), Size(size.width, h), corner)
            else {
                drawRoundRect(HearthColors.Card3, Offset(0f, cy - h / 2), Size(size.width, h), corner)
                drawRoundRect(color, Offset(0f, cy - h / 2), Size(x, h), corner)
            }
            drawCircle(HearthColors.Card, r, Offset(x, cy))
            drawCircle(HearthColors.Text, r - 3.dp.toPx(), Offset(x, cy))
        }
    }
}

/** A row of choices where exactly one is picked. Sizes to its labels; [fill] shares the full width instead. With [icon], only the icon shows and the label is read out. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, fill: Boolean = false, icon: ((T) -> String?)? = null) {
    // Each option reports where it sits; one glass drop slides between them.
    val spots = remember { mutableStateMapOf<Int, androidx.compose.ui.geometry.Rect>() }
    val at = options.indexOfFirst { it.first == selected }
    Box(modifier.clip(HearthShapeSmall).background(Color.Black.copy(alpha = 0.22f)).border(1.dp, Color.White.copy(alpha = 0.06f), HearthShapeSmall).padding(4.dp)) {
        LiquidIndicator(spots[at], vertical = false, shape = RoundedCornerShape(11.dp), tint = HearthColors.Card3)
        Row(Modifier.then(if (fill) Modifier.fillMaxWidth() else Modifier), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEachIndexed { i, (key, text) ->
                val on = key == selected
                val tint by animateColorAsState(if (on) HearthColors.Text else HearthColors.Muted, HearthMotion.normal(), label = "segText")
                Box(
                    (if (fill) Modifier.weight(1f) else Modifier).height(40.dp)
                        .onPlaced { c -> c.parentLayoutCoordinates?.let { row -> spots[i] = row.localBoundingBoxOf(c, clipBounds = false) } }
                        .semantics { role = Role.RadioButton; this.selected = on }
                        .pressable({ onSelect(key) }, shape = RoundedCornerShape(11.dp))
                        .padding(horizontal = if (fill) 4.dp else 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val shown = icon?.invoke(key)
                    if (shown != null) HIcon(shown, tint = tint, size = 19.dp, contentDescription = text)
                    else Text(text, style = HearthType.TileLabel.copy(color = tint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String? = null, enabled: Boolean = true) {
    Row(
        modifier.semantics { this.selected = selected }.graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .height(40.dp).pressable(onClick, enabled = enabled, shape = CircleShape).clip(CircleShape)
            .background(if (selected) HearthColors.Mint.copy(alpha = 0.14f) else HearthColors.Card2)
            .border(1.dp, if (selected) HearthColors.Mint.copy(alpha = 0.4f) else Color.Transparent, CircleShape)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { HIcon(icon, tint = if (selected) HearthColors.Mint else HearthColors.Muted, size = 16.dp); if (text.isNotEmpty()) Spacer(Modifier.width(8.dp)) }
        if (text.isNotEmpty()) Text(text, style = HearthType.Small.copy(color = if (selected) HearthColors.Mint else HearthColors.Text, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A colour to pick, for light swatches and button tints. */
@Composable
fun Swatch(color: Color, selected: Boolean, onClick: () -> Unit, name: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(
        modifier.size(size).semantics { contentDescription = name; this.selected = selected }
            .pressable(onClick, shape = CircleShape)
            .border(2.dp, if (selected) HearthColors.Text else Color.Transparent, CircleShape)
            .padding(5.dp).clip(CircleShape).background(color),
    )
}

/**
 * Press and hold for [holdMs] to confirm. The fill shows progress; letting go early cancels.
 * Used for risky actions such as shutdown or restarting a service.
 */
@Composable
fun HoldButton(
    text: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    icon: String? = null,
    color: Color = HearthColors.Rose,
    holdMs: Int = 1000,
    hint: String? = null,
    enabled: Boolean = true,
    /** Called when the finger lifts too early, to explain that this one needs a hold. */
    onShortPress: () -> Unit = {},
    /** What a screen reader's double tap does, since it can't hold. Risky buttons must ask here instead of acting. */
    onAccessibilityClick: () -> Unit = onConfirm,
) {
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    val confirm by rememberUpdatedState(onConfirm)
    val short by rememberUpdatedState(onShortPress)
    val spoken by rememberUpdatedState(onAccessibilityClick)
    val shape = HearthShapeSmall
    BoxWithConstraints(
        modifier.height(HearthDims.Touch).clip(shape).background(HearthColors.Card3).border(1.dp, if (progress.value > 0f) color.copy(alpha = 0.6f) else Color.Transparent, shape)
            .semantics(mergeDescendants = true) { role = Role.Button; if (enabled) onClick { spoken(); true } else disabled() }
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .pointerInput(holdMs, enabled) {
                if (enabled) awaitEachGesture {
                    // Consumed, so a card behind the button never counts this as a tap of its own.
                    awaitFirstDown().consume()
                    val fill = scope.launch { progress.snapTo(0f); progress.animateTo(1f, tween(holdMs, easing = LinearEasing)) }
                    // Timed by the clock, never by the animation: with animations removed the fill ends at once.
                    val job = scope.launch {
                        delay(holdMs.toLong())
                        confirm()
                        fill.cancel()
                        progress.snapTo(0f)
                    }
                    waitForUpOrCancellation()?.consume()
                    fill.cancel()
                    if (job.isActive) {
                        job.cancel()
                        short()
                        scope.launch { progress.animateTo(0f, tween(150)) }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // An empty track along the bottom says "hold me" before anyone touches it.
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(color.copy(alpha = 0.28f)))
        Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(maxWidth * progress.value).background(color.copy(alpha = 0.35f)))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
            if (icon != null) { HIcon(icon, tint = color, size = 18.dp); Spacer(Modifier.width(8.dp)) }
            Text(if (progress.value > 0f && hint != null) hint else text, style = HearthType.Label.copy(color = color), maxLines = 1)
        }
    }
}
