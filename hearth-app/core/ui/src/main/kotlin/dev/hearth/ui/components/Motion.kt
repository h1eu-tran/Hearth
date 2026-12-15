package dev.hearth.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import android.os.SystemClock
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Motion that feels like liquid: quick to start, a little overshoot, settles softly. */
object Liquid {
    fun <T> settle(): SpringSpec<T> = spring(dampingRatio = 0.72f, stiffness = 380f)
    fun <T> bounce(): SpringSpec<T> = spring(dampingRatio = 0.48f, stiffness = 520f)
    /** The leading edge of a moving drop: snappy. */
    fun <T> lead(): SpringSpec<T> = spring(dampingRatio = 0.8f, stiffness = 900f)
    /** The trailing edge: lazier, so the drop stretches as it travels and pulls itself together on arrival. */
    fun <T> trail(): SpringSpec<T> = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow)
}

/**
 * Until when (SystemClock.uptimeMillis) panes still play their arrival. A section sets it when it opens, so its first
 * view assembles; anything that comes into view after that, a page swiped to or a row scrolled to, is simply there.
 */
val LocalAppearUntil = staticCompositionLocalOf { Long.MAX_VALUE }

/** How long after a section opens its panes still arrive, in ms. */
const val APPEAR_WINDOW_MS = 600L

/**
 * A pane of glass arriving: it rises a little, sharpens from a slight shrink, and a band of light runs across it once.
 * Panes start in a wave from the top-left of the screen, so a page assembles instead of popping in.
 * [order] adds a fixed delay step for things that should come in a set order regardless of where they sit.
 */
fun Modifier.appear(order: Int = -1, sheen: Boolean = true, shape: Shape? = null): Modifier = composed {
    if (LocalReduceMotion.current) return@composed this
    val until = LocalAppearUntil.current
    if (!remember { SystemClock.uptimeMillis() < until }) return@composed this
    val p = remember { Animatable(0f) }
    val light = remember { Animatable(if (sheen) 0f else 1f) }
    var placed by remember { mutableStateOf<Rect?>(null) }
    val window = LocalWindowInfo.current.containerSize
    LaunchedEffect(placed != null) {
        val r = placed ?: return@LaunchedEffect
        val wave = if (order >= 0) order * 55L else {
            val span = (window.width + window.height).coerceAtLeast(1)
            ((r.left + r.top) / span * 160f).toLong().coerceIn(0L, 160L)
        }
        delay(wave)
        launch { p.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 260f)) }
        if (sheen) { delay(90); light.animateTo(1f, tween(900)) }
    }
    val rise = with(LocalDensity.current) { 22.dp.toPx() }
    this
        .onPlaced { if (placed == null) placed = it.boundsInRoot() }
        .graphicsLayer {
            val v = p.value
            alpha = v.coerceIn(0f, 1f)
            translationY = (1f - v) * rise
            val s = 0.965f + 0.035f * v
            scaleX = s; scaleY = s
        }
        .then(
            if (!sheen) Modifier else Modifier.drawWithContent {
                drawContent()
                val t = light.value
                if (t <= 0f || t >= 1f) return@drawWithContent
                // A soft diagonal band crossing from the top-left, brightest mid-way.
                val w = size.width + size.height
                val x = -size.height + t * (w + size.height * 0.6f)
                val a = 0.11f * (1f - kotlin.math.abs(t - 0.5f) * 2f).coerceAtLeast(0f) + 0.02f
                val band = Brush.linearGradient(
                    0f to Color.Transparent, 0.5f to Color.White.copy(alpha = a), 1f to Color.Transparent,
                    start = Offset(x, 0f), end = Offset(x + size.height * 0.9f, size.height),
                )
                if (shape != null) drawOutline(shape.createOutline(size, layoutDirection, this), band) else drawRect(band)
            },
        )
}

/**
 * A selection marker that moves like a drop of liquid between [target] rects (in the same coordinates as this box):
 * its leading edge leaps, its trailing edge follows, so it stretches mid-way and gathers back on arrival.
 */
@Composable
fun LiquidIndicator(target: Rect?, vertical: Boolean, shape: Shape, tint: Color, rim: Boolean = true) {
    if (target == null) return
    val reduce = LocalReduceMotion.current
    val a = remember { Animatable(if (vertical) target.top else target.left) }
    val b = remember { Animatable(if (vertical) target.bottom else target.right) }
    val cross = remember { Animatable(if (vertical) target.left else target.top) }
    LaunchedEffect(target) {
        val start = if (vertical) target.top else target.left
        val end = if (vertical) target.bottom else target.right
        val c = if (vertical) target.left else target.top
        if (reduce) { a.snapTo(start); b.snapTo(end); cross.snapTo(c); return@LaunchedEffect }
        val forward = start > a.value
        launch { a.animateTo(start, if (forward) Liquid.trail() else Liquid.lead()) }
        launch { b.animateTo(end, if (forward) Liquid.lead() else Liquid.trail()) }
        launch { cross.animateTo(c, Liquid.settle()) }
    }
    val d = LocalDensity.current
    val thick = if (vertical) target.width else target.height
    // A stretched drop is thinner in the middle of its run, the way liquid necks when pulled.
    val natural = if (vertical) target.height else target.width
    val len = (b.value - a.value).coerceAtLeast(1f)
    val neck = (1f - ((len - natural) / natural).coerceIn(0f, 1f) * 0.18f)
    val t = thick * neck
    with(d) {
        val mod = if (vertical) Modifier.offset { IntOffset((cross.value + (thick - t) / 2).roundToInt(), a.value.roundToInt()) }.size(t.toDp(), len.toDp())
        else Modifier.offset { IntOffset(a.value.roundToInt(), (cross.value + (thick - t) / 2).roundToInt()) }.size(len.toDp(), t.toDp())
        Box(mod.glass(shape, tint, rim))
    }
}

/** Where fingers touched, so the light under the glass can answer. */
@Stable
class TouchLight {
    internal val ripples = mutableStateListOf<Pair<Offset, Animatable<Float, *>>>()
}

/** Put on the outermost box: notices every touch without taking it from what's underneath. */
fun Modifier.touchSource(light: TouchLight, enabled: Boolean = true): Modifier = if (!enabled) this else composed {
    val scope = rememberCoroutineScope()
    pointerInput(light) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                e.changes.filter { it.changedToDown() }.forEach { c ->
                    val anim = Animatable(0f)
                    val item = c.position to anim
                    if (light.ripples.size > 4) light.ripples.removeAt(0)
                    light.ripples.add(item)
                    scope.launch { anim.animateTo(1f, tween(1100)); light.ripples.remove(item) }
                }
            }
        }
    }
}

/** Draws the glow of recent touches: a soft light that swells out under the glass and fades. Nothing to draw when idle. */
fun Modifier.touchGlow(light: TouchLight, color: Color = HearthColors.Mint): Modifier = drawBehind {
    light.ripples.forEach { (at, anim) ->
        val t = anim.value
        val r = (90f + 420f * t) * density
        val a = 0.16f * (1f - t) * (1f - t)
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = a), Color.White.copy(alpha = a * 0.35f), Color.Transparent), center = at, radius = r), r, at)
    }
}
