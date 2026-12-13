package dev.hearth.ui.components

import dev.hearth.ui.theme.LocalResting
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.hearth.model.PcPower
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthMotion
import dev.hearth.ui.theme.LocalReduceMotion
import kotlin.math.cos
import kotlin.math.sin

/** The hearth's colour from the hottest chip: mint while cool, amber when warm, rose from 85 degrees. */
fun heatColor(tempC: Float?): Color = when {
    tempC == null || tempC <= 50f -> HearthColors.Mint
    tempC >= 85f -> HearthColors.Rose
    tempC >= 80f -> HearthColors.Amber
    else -> lerp(HearthColors.Mint, HearthColors.Amber, (tempC - 50f) / 30f)
}

private const val W = 420f
private const val H = 262f

/**
 * The app's one showpiece: the desk PC as a hearth. Its light is live data, not decoration. The glow
 * follows load, its colour follows the hottest chip, the fans turn with load, and the light behind the
 * monitor is the real colour of the desk's LED strip ([backlight]).
 * [signal] is false when nothing has been heard from the PC; the picture fades rather than lying.
 */
@Composable
fun PcHearth(
    power: PcPower,
    description: String,
    modifier: Modifier = Modifier,
    load: Float = 0f,
    tempC: Float? = null,
    backlight: Color? = null,
    signal: Boolean = true,
) {
    val reduce = LocalReduceMotion.current
    val on = power == PcPower.ON
    val lit by animateFloatAsState(if (on) 1f else 0f, if (reduce) snap() else if (on) HearthMotion.ignite() else tween(500, easing = HearthMotion.Ease), label = "lit")
    val heat by animateFloatAsState(tempC ?: 40f, if (reduce) snap() else tween(800), label = "heat")
    val work by animateFloatAsState(load.coerceIn(0f, 1f), if (reduce) snap() else tween(800, easing = LinearEasing), label = "load")
    var angle by remember { mutableFloatStateOf(20f) }
    val speed by rememberUpdatedState(60f + 500f * work)
    val spinning = !reduce && !LocalResting.current && (on || power == PcPower.BOOTING)
    LaunchedEffect(spinning) {
        var last = 0L
        while (spinning) withFrameNanos { t -> if (last != 0L) angle = (angle + speed * (t - last) / 1e9f) % 360f; last = t }
    }
    Canvas(modifier.semantics { contentDescription = description }.graphicsLayer { alpha = if (signal) 1f else 0.4f }) {
        val s = minOf(size.width / W, size.height / H)
        val ox = (size.width - W * s) / 2
        val oy = (size.height - H * s) / 2
        val glow = if (power == PcPower.SLEEPING) HearthColors.Sky else heatColor(heat)
        val strength = if (power == PcPower.SLEEPING) 0.07f else lit * (0.13f + 0.13f * work)
        if (strength > 0f) {
            // A wide, low pool of light on the desk.
            val c = Offset(ox + 205f * s, oy + 236f * s)
            scale(1f, 0.42f, c) {
                drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = strength * 1.5f), glow.copy(alpha = strength * 0.5f), Color.Transparent), c, 290f * s), 290f * s, c)
            }
        }
        if (backlight != null) {
            // The strip keeps its real colour but stays behind the PC's own glow, and almost out when the PC is off.
            val k = 0.2f + 0.8f * lit
            val c = Offset(ox + 160f * s, oy + 102f * s)
            drawCircle(Brush.radialGradient(0f to backlight.copy(alpha = 0.2f * k), 0.55f to backlight.copy(alpha = 0.08f * k), 1f to Color.Transparent, center = c, radius = 205f * s), 205f * s, c)
        }
        translate(ox, oy) { scale(s, s, Offset.Zero) { desk(power, lit, glow, angle) } }
    }
}

private fun DrawScope.box(c: Color, x: Float, y: Float, w: Float, h: Float, r: Float = 0f) = drawRoundRect(c, Offset(x, y), Size(w, h), CornerRadius(r))

private fun DrawScope.edge(c: Color, x: Float, y: Float, w: Float, h: Float, r: Float) = drawRoundRect(c, Offset(x, y), Size(w, h), CornerRadius(r), style = Stroke(1.2f))

private fun shape(vararg p: Float) = Path().apply { moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]); close() }

private val ScreenOff = Color(0xFF0D1116)
private val Metal = Color(0xFF1B222B)
private val MetalLight = Color(0xFF29313C)

private fun DrawScope.desk(power: PcPower, lit: Float, heat: Color, angle: Float) {
    val on = power == PcPower.ON
    val busy = power == PcPower.BOOTING || power == PcPower.SHUTTING_DOWN
    val line = HearthColors.Border2
    drawOval(Color.Black.copy(alpha = 0.4f), Offset(16f, 242f), Size(388f, 14f))
    // Stand and foot.
    drawPath(shape(143f, 184f, 177f, 184f, 186f, 234f, 134f, 234f), Metal)
    drawPath(shape(143f, 184f, 151f, 184f, 144f, 234f, 134f, 234f), MetalLight)
    box(MetalLight, 106f, 231f, 108f, 9f, 4.5f)
    // Monitor.
    box(Color(0xFF07090C), 28f, 18f, 264f, 168f, 12f)
    edge(line, 28f, 18f, 264f, 168f, 12f)
    box(ScreenOff, 38f, 28f, 244f, 146f, 5f)
    if (lit > 0f) screenOn(lit)
    when (power) {
        PcPower.BOOTING -> for (i in 0..7) {
            val a = Math.toRadians((angle * 0.8f + i * 45f).toDouble())
            drawCircle(HearthColors.Text.copy(alpha = 0.2f + i * 0.1f), 2.6f, Offset(160f + 16f * cos(a).toFloat(), 101f + 16f * sin(a).toFloat()))
        }
        PcPower.SLEEPING -> {
            // A crescent: a sky circle with a screen-coloured bite.
            drawCircle(HearthColors.Sky.copy(alpha = 0.75f), 13f, Offset(160f, 101f))
            drawCircle(ScreenOff, 12f, Offset(166f, 96f))
        }
        else -> if (!on) drawPath(shape(46f, 34f, 120f, 34f, 66f, 168f, 46f, 168f), Color.White.copy(alpha = 0.025f))
    }
    // Tower.
    box(Color(0xFF131820), 314f, 62f, 88f, 178f, 11f)
    edge(line, 314f, 62f, 88f, 178f, 11f)
    box(Color(0xFF1D242E), 315f, 63f, 12f, 176f, 6f)
    val led = when { on -> heat; busy -> HearthColors.Sky; power == PcPower.SLEEPING -> HearthColors.Sky.copy(alpha = 0.5f); else -> Color(0xFF262D36) }
    if (on || busy) box(led.copy(alpha = 0.18f), 332f, 80f, 14f, 142f, 7f)
    box(led, 337f, 80f, 4f, 142f, 2f)
    // Power button: an amber ember while off, so it reads as something you can light.
    val button = if (on) heat else if (busy) HearthColors.Sky else HearthColors.Amber
    if (!on) drawCircle(Brush.radialGradient(listOf(button.copy(alpha = 0.35f), Color.Transparent), Offset(378f, 90f), 22f), 22f, Offset(378f, 90f))
    drawArc(button, -60f, 300f, false, Offset(370f, 82f), Size(16f, 16f), style = Stroke(2.2f, cap = StrokeCap.Round))
    drawLine(button, Offset(378f, 80f), Offset(378f, 88f), 2.2f, StrokeCap.Round)
    listOf(134f, 184f).forEachIndexed { i, y ->
        val c = Offset(374f, y)
        drawCircle(ScreenOff, 19f, c)
        drawCircle(if (on) heat.copy(alpha = 0.45f) else line, 19f, c, style = Stroke(1.6f))
        val blade = Path().apply { moveTo(c.x, c.y); quadraticTo(c.x + 9f, c.y - 6f, c.x + 3f, c.y - 15f); quadraticTo(c.x - 4f, c.y - 9f, c.x, c.y); close() }
        for (k in 0..2) rotate((if (i == 0) angle else -angle) + k * 120f, c) { drawPath(blade, if (on) heat.copy(alpha = 0.8f) else Color(0xFF2A323D)) }
        drawCircle(if (on) heat else Color(0xFF3A4452), 2.6f, c)
    }
}

private fun DrawScope.screenOn(a: Float) {
    drawRoundRect(
        Brush.linearGradient(listOf(Color(0xFF15375C), Color(0xFF2B5C6C), Color(0xFF69B892)), Offset(38f, 28f), Offset(282f, 174f)),
        Offset(38f, 28f), Size(244f, 146f), CornerRadius(5f), alpha = a,
    )
    fun bar(c: Color, x: Float, y: Float, w: Float, h: Float = 3.4f) = box(c.copy(alpha = c.alpha * a), x, y, w, h, h / 2)
    box(Color(0xFF131A22).copy(alpha = 0.95f * a), 54f, 42f, 132f, 92f, 5f)
    val code = HearthColors.Sky.copy(alpha = 0.8f)
    bar(HearthColors.Mint, 64f, 54f, 24f); bar(code, 92f, 54f, 34f); bar(code, 64f, 64f, 88f); bar(code, 73f, 74f, 64f)
    bar(HearthColors.Mint, 73f, 84f, 18f); bar(code, 95f, 84f, 30f); bar(code, 64f, 94f, 74f)
    bar(HearthColors.Amber, 64f, 104f, 22f); bar(code, 90f, 104f, 26f); bar(code, 64f, 114f, 44f)
    box(HearthColors.Text.copy(alpha = 0.96f * a), 170f, 72f, 96f, 72f, 5f)
    bar(Color(0xFF1F7A63), 180f, 83f, 52f, 5f)
    listOf(76f, 68f, 74f, 40f).forEachIndexed { i, w -> bar(Color(0xFFB7C0CB), 180f, 96f + i * 10f, w, 4f) }
    box(Color.Black.copy(alpha = 0.42f * a), 38f, 162f, 244f, 12f)
    for (i in 0..4) drawCircle(Color.White.copy(alpha = (if (i == 2) 0.9f else 0.35f) * a), 2.4f, Offset(144f + i * 8f, 168f))
}
