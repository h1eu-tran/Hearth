package dev.hearth.ui.components

import androidx.compose.animation.animateColorAsState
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
fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, color: Color = HearthColors.Mint, enabled: Boolean = true) {
    val reduce = LocalReduceMotion.current
    val track by animateColorAsState(if (checked) color else HearthColors.Card3, if (reduce) snap() else HearthMotion.fast(), label = "track")
    val x by animateDpAsState(if (checked) 22.dp else 2.dp, if (reduce) snap() else HearthMotion.normal(), label = "thumb")
    Box(
        modifier
            .size(width = 48.dp, height = 28.dp)
            .semantics { role = Role.Switch; stateDescription = if (checked) "on" else "off" }
            .pressable(if (enabled) ({ onChange(!checked) }) else null, shape = CircleShape)
            .clip(CircleShape).background(track),
    ) {
        Box(Modifier.offset(x = x).align(Alignment.CenterStart).size(24.dp).clip(CircleShape).background(if (checked) HearthColors.Bg else HearthColors.Muted))
    }
}

/**
 * A wide slider with the value drawn inside the track. Drag or tap anywhere.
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
) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    var drag by remember { mutableFloatStateOf(Float.NaN) }
    val shown = if (drag.isNaN()) value else drag
    val frac = ((shown - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    BoxWithConstraints(
        modifier.fillMaxWidth().height(HearthDims.Touch + 4.dp).clip(RoundedCornerShape(14.dp)).background(HearthColors.Card3)
            .then(
                if (!enabled) Modifier else Modifier
                    .pointerInput(range) {
                        fun at(x: Float) = range.start + (x / size.width).coerceIn(0f, 1f) * (range.endInclusive - range.start)
                        detectHorizontalDragGestures(
                            onDragStart = { drag = at(it.x); change(drag) },
                            onDragEnd = { val v = drag; drag = Float.NaN; if (!v.isNaN()) done(v) },
                            onDragCancel = { drag = Float.NaN },
                        ) { ch, _ -> drag = at(ch.position.x); change(drag) }
                    }
                    .pointerInput(range) {
                        detectTapGestures { o ->
                            val v = range.start + (o.x / size.width).coerceIn(0f, 1f) * (range.endInclusive - range.start)
                            change(v); done(v)
                        }
                    },
            ),
    ) {
        Box(Modifier.fillMaxHeight().width(maxWidth * frac).background(color.copy(alpha = if (enabled) 0.9f else 0.35f)))
        Row(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            val onFill = frac > 0.18f
            if (icon != null) { HIcon(icon, tint = if (onFill) HearthColors.Bg else HearthColors.Text, size = 18.dp); Spacer(Modifier.width(10.dp)) }
            if (label != null) Text(label, style = HearthType.Label.copy(color = if (frac > 0.4f) HearthColors.Bg else HearthColors.Text), maxLines = 1)
            Spacer(Modifier.weight(1f))
            Text(format(shown), style = HearthType.Label.copy(color = if (frac > 0.92f) HearthColors.Bg else HearthColors.Text))
        }
    }
}

/** A row of choices where exactly one is picked. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(HearthColors.Card2).border(1.dp, HearthColors.Border, RoundedCornerShape(14.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (key, text) ->
            val on = key == selected
            Box(
                Modifier.weight(1f).height(40.dp).pressable({ onSelect(key) }, shape = RoundedCornerShape(11.dp))
                    .clip(RoundedCornerShape(11.dp)).background(if (on) HearthColors.Card3 else Color.Transparent)
                    .semantics { role = Role.Tab },
                contentAlignment = Alignment.Center,
            ) { Text(text, style = HearthType.Label.copy(color = if (on) HearthColors.Text else HearthColors.Muted, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium), maxLines = 1) }
        }
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String? = null, color: Color = HearthColors.Mint) {
    Row(
        modifier.height(38.dp).pressable(onClick, shape = CircleShape).clip(CircleShape)
            .background(if (selected) color.copy(alpha = 0.16f) else HearthColors.Card2)
            .border(1.dp, if (selected) color.copy(alpha = 0.5f) else HearthColors.Border, CircleShape)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { HIcon(icon, tint = if (selected) color else HearthColors.Muted, size = 16.dp); Spacer(Modifier.width(6.dp)) }
        Text(text, style = HearthType.Tiny.copy(color = if (selected) color else HearthColors.Text, fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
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
) {
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    val confirm by rememberUpdatedState(onConfirm)
    val shape = RoundedCornerShape(14.dp)
    BoxWithConstraints(
        modifier.height(HearthDims.Touch).clip(shape).background(color.copy(alpha = 0.12f)).border(1.dp, color.copy(alpha = 0.35f), shape)
            .semantics { role = Role.Button }
            .pointerInput(holdMs) {
                awaitEachGesture {
                    awaitFirstDown()
                    val job = scope.launch {
                        progress.snapTo(0f)
                        progress.animateTo(1f, tween(holdMs, easing = LinearEasing))
                        confirm()
                        progress.snapTo(0f)
                    }
                    waitForUpOrCancellation()
                    if (progress.value < 1f) {
                        job.cancel()
                        scope.launch { progress.animateTo(0f, tween(150)) }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(maxWidth * progress.value).background(color.copy(alpha = 0.35f)))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
            if (icon != null) { HIcon(icon, tint = color, size = 18.dp); Spacer(Modifier.width(8.dp)) }
            Text(if (progress.value > 0f && hint != null) hint else text, style = HearthType.Label.copy(color = color), maxLines = 1)
        }
    }
}
