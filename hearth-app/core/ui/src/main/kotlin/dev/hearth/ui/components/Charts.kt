package dev.hearth.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthMotion
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.LocalReduceMotion

/** A progress ring with a value in the middle. [fraction] is 0..1. */
@Composable
fun Ring(
    fraction: Float,
    value: String,
    label: String?,
    modifier: Modifier = Modifier,
    color: Color = HearthColors.Mint,
    size: Dp = 96.dp,
    stroke: Dp = 8.dp,
) {
    val reduce = LocalReduceMotion.current
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), if (reduce) androidx.compose.animation.core.snap() else HearthMotion.slow(), label = "ring")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = stroke.toPx()
            val inset = sw / 2
            val arcSize = Size(this.size.width - sw, this.size.height - sw)
            drawArc(HearthColors.Card3, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(sw))
            drawArc(color, -90f, 360f * f, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = if (size >= 90.dp) HearthType.Big else HearthType.Label)
            if (label != null) Text(label, style = HearthType.Tiny)
        }
    }
}

/** A smooth line with a soft fill under it. Values are scaled to [min]..[max], or to the data when null. */
@Composable
fun Sparkline(
    values: List<Float>,
    modifier: Modifier = Modifier,
    color: Color = HearthColors.Sky,
    min: Float? = null,
    max: Float? = null,
    fill: Boolean = true,
) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val lo = min ?: values.min()
        val hi = (max ?: values.max()).let { if (it - lo < 0.0001f) lo + 1f else it }
        val stepX = size.width / (values.size - 1)
        val pad = 2.dp.toPx()
        fun y(v: Float) = pad + (size.height - pad * 2) * (1f - ((v - lo) / (hi - lo)).coerceIn(0f, 1f))
        val line = Path()
        values.forEachIndexed { i, v ->
            val x = i * stepX
            if (i == 0) line.moveTo(x, y(v)) else {
                val px = (i - 1) * stepX
                val pv = values[i - 1]
                val cx = (px + x) / 2
                line.cubicTo(cx, y(pv), cx, y(v), x, y(v))
            }
        }
        if (fill) {
            val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.16f), Color.Transparent)))
        }
        drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Uptime history: one bar per sample, mint when up and rose when down, newest on the right. */
@Composable
fun UptimeBar(history: List<Boolean?>, modifier: Modifier = Modifier, bars: Int = 48, height: Dp = 28.dp) {
    val shown = history.takeLast(bars)
    val padded = List(bars - shown.size) { null } + shown
    Row(modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        padded.forEach { up ->
            Box(
                Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(2.dp)).background(
                    when (up) {
                        true -> HearthColors.Mint.copy(alpha = 0.6f)
                        false -> HearthColors.Rose
                        null -> HearthColors.Card3
                    },
                ),
            )
        }
    }
}

/** A dial open at the bottom, for air quality: one large light number, its unit under it. [fraction] is 0..1. */
@Composable
fun Dial(fraction: Float, value: String, unit: String, color: Color, modifier: Modifier = Modifier, size: Dp = 128.dp) {
    val reduce = LocalReduceMotion.current
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), if (reduce) androidx.compose.animation.core.snap() else HearthMotion.slow(), label = "dial")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = 7.dp.toPx()
            val box = Size(this.size.width - sw, this.size.height - sw)
            drawArc(HearthColors.Card3, 135f, 270f, false, Offset(sw / 2, sw / 2), box, style = Stroke(sw, cap = StrokeCap.Round))
            if (f > 0f) drawArc(color, 135f, 270f * f, false, Offset(sw / 2, sw / 2), box, style = Stroke(sw, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = HearthType.Hero, maxLines = 1)
            Text(unit, style = HearthType.Tiny, maxLines = 1)
        }
    }
}

/** A thin horizontal meter, used for CPU, RAM and disk rows. */
@Composable
fun Meter(fraction: Float, modifier: Modifier = Modifier, color: Color = HearthColors.Mint, height: Dp = 6.dp) {
    val reduce = LocalReduceMotion.current
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), if (reduce) androidx.compose.animation.core.snap() else HearthMotion.slow(), label = "meter")
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(3.dp)).background(HearthColors.Card3)) {
        Box(Modifier.fillMaxWidth(f).fillMaxSize().clip(RoundedCornerShape(3.dp)).background(color))
    }
}

/** Colour for a load percentage: calm blue while normal, amber over 70, rose over 90. */
fun loadColor(percent: Float): Color = when {
    percent >= 90f -> HearthColors.Rose
    percent >= 70f -> HearthColors.Amber
    else -> HearthColors.Sky
}
