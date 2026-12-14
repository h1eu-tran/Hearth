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
import dev.hearth.model.AppBackground
import dev.hearth.model.IdleAnimation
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

/** The still backgrounds for everyday use: top and bottom of a quiet vertical gradient, plus one faint light. */
object AppBackgrounds {
    data class Look(val top: Color, val bottom: Color, val light: Color)
    fun of(b: AppBackground) = when (b) {
        AppBackground.CLASSIC -> Look(Color(0xFF0A0E13), Color(0xFF0A0E13), Color.Transparent)
        AppBackground.MIDNIGHT -> Look(Color(0xFF0C1526), Color(0xFF05080F), Color(0xFF1C3A6B))
        AppBackground.GRAPHITE -> Look(Color(0xFF17181B), Color(0xFF0A0A0C), Color(0xFF3A3D44))
        AppBackground.OCEAN -> Look(Color(0xFF082029), Color(0xFF040C11), Color(0xFF0F4B52))
        AppBackground.PLUM -> Look(Color(0xFF1A1226), Color(0xFF09070F), Color(0xFF3E2457))
    }
}

/** The background behind the app in use: drawn once, never moves, costs nothing while the tablet sits on the wall. */
@Composable
fun StaticBackground(kind: AppBackground, modifier: Modifier = Modifier) {
    val look = AppBackgrounds.of(kind)
    Spacer(modifier.fillMaxSize().drawBehind {
        if (look.top == look.bottom) drawRect(look.top) else drawRect(Brush.verticalGradient(listOf(look.top, look.bottom)))
        if (look.light.alpha > 0f) {
            val r = maxOf(size.width, size.height) * 0.7f
            val c = Offset(size.width * 0.78f, size.height * 0.12f)
            drawCircle(Brush.radialGradient(listOf(look.light.copy(alpha = 0.45f), Color.Transparent), c, r), r, c)
        }
    })
}

/**
 * The moving light behind the rest screen. Large glows drift on slow loops and two ribbons of light flow across,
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
    style: IdleAnimation = IdleAnimation.AURORA,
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
    val stars = remember { List(160) { Star(rand(it * 5 + 400), rand(it * 5 + 401), 0.6f + rand(it * 5 + 402) * 1.8f, 0.3f + rand(it * 5 + 403) * 1.2f, rand(it * 5 + 404) * 6.28f) } }
    Spacer(modifier.fillMaxSize().drawBehind { drawAmbient(style, palette, clock.value * speed.coerceAtLeast(0f), rain, drops, stars, dim) })
}

private fun seconds() = (System.currentTimeMillis() % 10_000_000L) / 1000f
private fun minuteOfDay() = LocalTime.now().let { it.hour * 60 + it.minute }

/** A stable pseudo-random number in 0..1, so the rain doesn't reshuffle on every recomposition. */
private fun rand(i: Int): Float { val x = sin(i * 12.9898 + 78.233) * 43758.5453; return (x - kotlin.math.floor(x)).toFloat() }

private class Star(val x: Float, val y: Float, val r: Float, val rate: Float, val phase: Float)

private fun DrawScope.glow(c: Color, cx: Float, cy: Float, r: Float, a: Float) =
    drawCircle(Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = a * 0.35f), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))

private fun DrawScope.drawAmbient(style: IdleAnimation, p: AmbientPalette, t: Float, rain: Boolean, drops: List<Triple<Float, Float, Float>>, stars: List<Star>, dim: Float) {
    val w = size.width; val h = size.height; val big = maxOf(w, h)
    when (style) {
        // Drifting glows and two ribbons of light, like reflections behind frosted glass.
        IdleAnimation.AURORA -> {
            drawRect(Brush.verticalGradient(listOf(p.top, p.bottom)))
            glow(p.glowA, w * (0.18f + 0.10f * sin(t * 0.031f)), h * (0.22f + 0.10f * cos(t * 0.027f)), big * 0.55f, 0.55f)
            glow(p.glowB, w * (0.82f + 0.08f * cos(t * 0.023f)), h * (0.70f + 0.12f * sin(t * 0.019f)), big * 0.60f, 0.50f)
            glow(p.glowC, w * (0.55f + 0.18f * sin(t * 0.013f + 1.7f)), h * (0.95f + 0.06f * cos(t * 0.017f)), big * 0.45f, 0.45f)
            // Soft edges come from stacked strokes, which costs far less than a blur on every frame.
            ribbon(p.ribbon, t * 0.09f, 0.62f, 0.13f, 1.15f, 0f)
            ribbon(p.ribbon, t * 0.06f + 2.1f, 0.34f, 0.10f, 0.85f, 0.9f)
        }
        // Only soft lights wandering on wide, slow loops over a near-black field, like a lava lamp seen through smoked glass.
        IdleAnimation.ORBS -> {
            drawRect(Brush.verticalGradient(listOf(lerp(p.top, Color.Black, 0.35f), lerp(p.bottom, Color.Black, 0.35f))))
            glow(p.glowA, w * (0.5f + 0.38f * sin(t * 0.021f)), h * (0.45f + 0.32f * sin(t * 0.034f + 0.6f)), big * 0.42f, 0.5f)
            glow(p.glowB, w * (0.5f + 0.40f * cos(t * 0.017f + 1.1f)), h * (0.5f + 0.35f * sin(t * 0.026f + 2.3f)), big * 0.48f, 0.45f)
            glow(p.glowC, w * (0.5f + 0.36f * sin(t * 0.012f + 3.4f)), h * (0.55f + 0.30f * cos(t * 0.022f)), big * 0.38f, 0.5f)
            glow(p.ribbon, w * (0.5f + 0.30f * cos(t * 0.028f + 4.2f)), h * (0.4f + 0.28f * sin(t * 0.015f + 1.9f)), big * 0.22f, 0.16f)
        }
        // A night sky: faint stars that breathe at their own pace, and one low light along the horizon.
        IdleAnimation.STARS -> {
            drawRect(Brush.verticalGradient(listOf(lerp(p.top, Color.Black, 0.55f), lerp(p.bottom, Color.Black, 0.2f))))
            glow(p.glowA, w * (0.3f + 0.05f * sin(t * 0.01f)), h * 1.05f, big * 0.6f, 0.35f)
            glow(p.glowC, w * (0.85f + 0.04f * cos(t * 0.012f)), h * 0.95f, big * 0.45f, 0.3f)
            val drift = t * 0.002f
            stars.forEach { s ->
                val tw = 0.5f + 0.5f * sin(t * s.rate + s.phase)
                val x = ((s.x + drift) % 1f) * w
                drawCircle(Color.White.copy(alpha = 0.12f + 0.5f * tw * (1f - s.y * 0.6f)), s.r * density, Offset(x, s.y * h * 0.85f))
            }
        }
        // Layers of slow swell rising from the bottom, each a little brighter and slower than the one behind.
        IdleAnimation.WAVES -> {
            drawRect(Brush.verticalGradient(listOf(lerp(p.top, Color.Black, 0.3f), p.bottom)))
            glow(p.glowA, w * 0.25f, h * 0.15f, big * 0.5f, 0.3f)
            val layers = listOf(Triple(p.glowC, 0.52f, 0.22f), Triple(p.glowB, 0.62f, 0.3f), Triple(p.glowA, 0.72f, 0.34f), Triple(p.ribbon, 0.84f, 0.12f))
            layers.forEachIndexed { i, (c, base, a) -> wave(c, base, a, t * (0.11f - i * 0.018f) + i * 1.7f, 0.035f + i * 0.006f, 1.1f + i * 0.35f) }
        }
    }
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

private fun DrawScope.wave(c: Color, base: Float, a: Float, phase: Float, amp: Float, freq: Float) {
    val w = size.width; val h = size.height
    val path = Path()
    val n = 40
    path.moveTo(0f, h)
    for (i in 0..n) {
        val u = i / n.toFloat()
        val y = h * (base + amp * sin(u * freq * 2f * PI.toFloat() + phase) + amp * 0.4f * sin(u * 3.1f - phase * 1.3f))
        path.lineTo(u * w, y)
    }
    path.lineTo(w, h); path.close()
    drawPath(path, Brush.verticalGradient(listOf(c.copy(alpha = a), c.copy(alpha = a * 0.25f), Color.Transparent), startY = h * (base - amp), endY = h))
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
