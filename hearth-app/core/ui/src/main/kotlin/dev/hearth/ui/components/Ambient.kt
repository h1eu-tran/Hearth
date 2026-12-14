package dev.hearth.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import dev.hearth.model.AmbientTheme
import dev.hearth.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The colours of one time of day. The glows are large soft lights; the ribbon is the thin flowing band of light. */
@Immutable
data class AmbientPalette(val top: Color, val bottom: Color, val glowA: Color, val glowB: Color, val glowC: Color, val ribbon: Color)

object AmbientPalettes {
    val Dawn = AmbientPalette(Color(0xFF121933), Color(0xFF2E2238), Color(0xFFD9876A), Color(0xFF7A68A8), Color(0xFF2C5A86), Color(0xFFFFD2B3))
    val Day = AmbientPalette(Color(0xFF0B2036), Color(0xFF0D3346), Color(0xFF2B88B3), Color(0xFF34AFA1), Color(0xFF4F74CC), Color(0xFFC8F2FF))
    val Dusk = AmbientPalette(Color(0xFF17132C), Color(0xFF331B2A), Color(0xFFD9744C), Color(0xFFA34B75), Color(0xFF363A75), Color(0xFFFFBD94))
    val Night = AmbientPalette(Color(0xFF04070F), Color(0xFF091321), Color(0xFF15305A), Color(0xFF0D3A42), Color(0xFF261C4A), Color(0xFF7FB0DC))

    fun of(theme: AmbientTheme) = when (theme) {
        AmbientTheme.DAWN -> Dawn; AmbientTheme.DAY -> Day; AmbientTheme.DUSK -> Dusk; AmbientTheme.NIGHT -> Night
        AmbientTheme.AUTO -> null
    }

    /** Minute of the day to palette. Neighbouring keys blend, so the light changes over an hour, never in a jump. */
    private val keys = listOf(0 to Night, 5 * 60 to Night, 6 * 60 + 30 to Dawn, 8 * 60 to Day, 16 * 60 + 30 to Day, 18 * 60 to Dusk, 19 * 60 + 30 to Night, 24 * 60 to Night)

    fun at(minute: Int): AmbientPalette {
        val m = minute.coerceIn(0, 24 * 60)
        val i = keys.indexOfLast { it.first <= m }.coerceAtMost(keys.size - 2)
        val (m0, a) = keys[i]
        val (m1, b) = keys[i + 1]
        return mix(a, b, if (m1 == m0) 0f else (m - m0) / (m1 - m0).toFloat())
    }

    fun mix(a: AmbientPalette, b: AmbientPalette, f: Float) = if (f <= 0f) a else if (f >= 1f) b else AmbientPalette(
        lerp(a.top, b.top, f), lerp(a.bottom, b.bottom, f), lerp(a.glowA, b.glowA, f), lerp(a.glowB, b.glowB, f), lerp(a.glowC, b.glowC, f), lerp(a.ribbon, b.ribbon, f),
    )

    /** Overcast and rain wash the colour out toward slate. */
    fun weathered(p: AmbientPalette, code: Int?): AmbientPalette {
        val grey = when (code) { null, 0, 1, 2 -> 0f; 3, 45, 48 -> 0.35f; else -> 0.5f }
        if (grey == 0f) return p
        val slate = Color(0xFF2B3746)
        return p.copy(glowA = lerp(p.glowA, slate, grey), glowB = lerp(p.glowB, slate, grey), glowC = lerp(p.glowC, slate, grey), ribbon = lerp(p.ribbon, Color(0xFFC9D6E3), grey))
    }
}

fun isRain(code: Int?) = code != null && (code in 51..67 || code in 80..82 || code in 95..99)

/**
 * The moving light behind the whole app. Large glows drift on slow loops and two ribbons of light flow across,
 * like the reflections behind frosted glass. Drawn on the GPU in the draw phase only: each frame repaints, nothing recomposes.
 * It ticks at about 20 frames a second, which is plenty for motion this slow and keeps a wall tablet cool around the clock.
 *
 * [speed] 0 holds it still. [paused] stops it while something opaque covers it. [dim] darkens it for night.
 */
@Composable
fun AmbientBackground(
    modifier: Modifier = Modifier,
    theme: AmbientTheme = AmbientTheme.AUTO,
    weatherCode: Int? = null,
    speed: Float = 1f,
    dim: Float = 0f,
    paused: Boolean = false,
) {
    val reduce = LocalReduceMotion.current
    val moving = !paused && !reduce && speed > 0f
    // A State object, not a delegate: only the draw lambda reads it, so each frame redraws without recomposing.
    val clock = produceState(seconds(), moving) {
        value = seconds()
        while (moving) { delay(50L); value = seconds() }
    }
    val minute by produceState(minuteOfDay()) { while (true) { delay(30_000L); value = minuteOfDay() } }
    val palette = remember(theme, minute, weatherCode) { AmbientPalettes.weathered(AmbientPalettes.of(theme) ?: AmbientPalettes.at(minute), weatherCode) }
    val rain = isRain(weatherCode)
    val drops = remember { List(70) { Triple(rand(it * 3), rand(it * 3 + 1), 0.6f + rand(it * 3 + 2) * 0.8f) } }
    Spacer(modifier.fillMaxSize().drawBehind { drawAmbient(palette, clock.value * speed.coerceAtLeast(0f), rain, drops, dim) })
}

private fun seconds() = (System.currentTimeMillis() % 10_000_000L) / 1000f
private fun minuteOfDay() = LocalTime.now().let { it.hour * 60 + it.minute }

/** A stable pseudo-random number in 0..1, so the rain doesn't reshuffle on every recomposition. */
private fun rand(i: Int): Float { val x = sin(i * 12.9898 + 78.233) * 43758.5453; return (x - kotlin.math.floor(x)).toFloat() }

private fun DrawScope.drawAmbient(p: AmbientPalette, t: Float, rain: Boolean, drops: List<Triple<Float, Float, Float>>, dim: Float) {
    val w = size.width; val h = size.height; val big = maxOf(w, h)
    drawRect(Brush.verticalGradient(listOf(p.top, p.bottom)))
    // Three glows on slow, out-of-step loops.
    fun glow(c: Color, cx: Float, cy: Float, r: Float, a: Float) =
        drawCircle(Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = a * 0.35f), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
    glow(p.glowA, w * (0.18f + 0.10f * sin(t * 0.031f)), h * (0.22f + 0.10f * cos(t * 0.027f)), big * 0.55f, 0.55f)
    glow(p.glowB, w * (0.82f + 0.08f * cos(t * 0.023f)), h * (0.70f + 0.12f * sin(t * 0.019f)), big * 0.60f, 0.50f)
    glow(p.glowC, w * (0.55f + 0.18f * sin(t * 0.013f + 1.7f)), h * (0.95f + 0.06f * cos(t * 0.017f)), big * 0.45f, 0.45f)
    // Two ribbons of light. Soft edges come from stacked strokes, which costs far less than a blur on every frame.
    ribbon(p.ribbon, t * 0.09f, 0.62f, 0.13f, 1.15f, 0f)
    ribbon(p.ribbon, t * 0.06f + 2.1f, 0.34f, 0.10f, 0.85f, 0.9f)
    if (rain) {
        val len = h * 0.05f
        drops.forEach { (x0, y0, v) ->
            val y = ((y0 + t * 0.12f * v) % 1f) * (h + len) - len
            val x = (x0 * (w + h * 0.15f)) - y * 0.15f
            drawLine(Color.White.copy(alpha = 0.07f * v), Offset(x, y), Offset(x - len * 0.15f, y + len * v), strokeWidth = 1.5f, cap = StrokeCap.Round)
        }
    }
    // Darker edges keep text at the corners readable, whatever the light is doing.
    drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)), Offset(w / 2, h / 2), big * 0.75f))
    if (dim > 0f) drawRect(Color.Black.copy(alpha = dim.coerceIn(0f, 0.95f)))
}

private fun DrawScope.ribbon(c: Color, phase: Float, base: Float, amp: Float, freq: Float, tilt: Float) {
    val w = size.width; val h = size.height
    val path = Path()
    val n = 48
    for (i in 0..n) {
        val x = w * (i / n.toFloat()) * 1.2f - w * 0.1f
        val u = x / w
        val y = h * (base + amp * sin((u * freq * 2f * PI.toFloat()) + phase) + 0.05f * sin(u * 5.3f + phase * 1.7f) + tilt * 0.08f * (u - 0.5f))
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    // Fades in from the left and out to the right, like light sliding over a curve.
    fun brush(a: Float) = Brush.horizontalGradient(listOf(Color.Transparent, c.copy(alpha = a), c.copy(alpha = a * 0.6f), Color.Transparent))
    // No crisp core line: without a real blur behind the glass, a sharp line would show straight through every card.
    listOf(h * 0.26f to 0.03f, h * 0.15f to 0.045f, h * 0.07f to 0.06f, h * 0.03f to 0.07f).forEach { (width, a) ->
        drawPath(path, brush(a), style = Stroke(width, cap = StrokeCap.Round))
    }
}
