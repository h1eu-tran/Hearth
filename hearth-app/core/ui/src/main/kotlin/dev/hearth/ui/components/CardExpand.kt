package dev.hearth.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthMotion
import dev.hearth.ui.theme.HearthShape
import dev.hearth.ui.theme.LocalReduceMotion

/** How a card opens bigger when its empty space is tapped. */
enum class CardExpand {
    /** In a large window, but only while something in the card is cut short. */
    AUTO,
    /** Over the whole screen, always: for pictures, such as a camera. */
    FULL,
    /** Never. */
    OFF,
}

/**
 * Whether anything inside one card is cut short: a list that dropped items, a scroll that hides rows,
 * a layout that left things out for lack of room. Parts say so with [ReportClipped].
 */
@Stable
class CardFit {
    private val parts = mutableStateMapOf<Any, Boolean>()
    val clipped: Boolean get() = parts.values.any { it }
    internal fun set(key: Any, clipped: Boolean) { if (parts[key] != clipped) parts[key] = clipped }
    internal fun drop(key: Any) { parts.remove(key) }
}

val LocalCardFit = staticCompositionLocalOf<CardFit?> { null }

/** True inside an opened card, so content can use the room, such as showing a whole picture instead of cropping it. */
val LocalCardExpanded = staticCompositionLocalOf { false }

/** Tells the card around it that this part can't show everything at its size. */
@Composable
fun ReportClipped(clipped: Boolean) {
    val fit = LocalCardFit.current ?: return
    val key = remember { Any() }
    SideEffect { fit.set(key, clipped) }
    DisposableEffect(fit) { onDispose { fit.drop(key) } }
}

/** A vertical scroll that tells its card when it hides something. Before the first layout the size is unknown, so it says nothing. */
@Composable
fun Modifier.cardScroll(state: ScrollState = rememberScrollState()): Modifier {
    ReportClipped(state.maxValue in 1 until Int.MAX_VALUE)
    return verticalScroll(state)
}

/** The card that is open bigger, if any. The app keeps one and shows it with [CardExpandHost]. */
@Stable
class CardExpander {
    var open by mutableStateOf<OpenCard?>(null)
        private set

    fun show(card: OpenCard) { open = card }
    fun close() { open = null }

    /** The card shown bigger. Its [content] follows the card on the page, so what it shows stays live. */
    class OpenCard(internal val id: Any, val full: Boolean, val padding: PaddingValues, val background: Color, content: @Composable ColumnScope.() -> Unit) {
        var content by mutableStateOf(content)
    }
}

val LocalCardExpander = staticCompositionLocalOf<CardExpander?> { null }

/**
 * What a card does when tapped on its own (not on a control inside it): opens bigger, if [expand] and its size allow.
 * Also keeps an open copy of the card in step with it, and closes it if the card goes away.
 */
@Composable
internal fun rememberExpandTap(expand: CardExpand, fit: CardFit, padding: PaddingValues, background: Color, content: @Composable ColumnScope.() -> Unit): (() -> Unit)? {
    val expander = LocalCardExpander.current ?: return null
    val id = remember { Any() }
    val open = expander.open
    if (open?.id === id) SideEffect { open.content = content }
    DisposableEffect(expander) { onDispose { if (expander.open?.id === id) expander.close() } }
    val can = when (expand) { CardExpand.OFF -> false; CardExpand.FULL -> true; CardExpand.AUTO -> fit.clipped }
    return if (can) { { expander.show(CardExpander.OpenCard(id, expand == CardExpand.FULL, padding, background, content)) } } else null
}

/** Shows the open card over the page, with a close button. Tapping outside it or Back closes it. Place it above the page. */
@Composable
fun CardExpandHost(expander: CardExpander, closeLabel: String) {
    val open = expander.open
    var last by remember { mutableStateOf<CardExpander.OpenCard?>(null) }
    if (open != null) last = open
    if (open != null) BackHandler { expander.close() }
    val reduce = LocalReduceMotion.current
    AnimatedVisibility(
        open != null,
        enter = if (reduce) fadeIn(snap()) else fadeIn(HearthMotion.normal()) + scaleIn(HearthMotion.normal(), initialScale = 0.94f),
        exit = if (reduce) fadeOut(snap()) else fadeOut(HearthMotion.fast()) + scaleOut(HearthMotion.fast(), targetScale = 0.97f),
    ) {
        Box(
            Modifier.fillMaxSize().background(HearthColors.Bg.copy(alpha = 0.5f))
                .clickable(remember { MutableInteractionSource() }, indication = null) { expander.close() },
            contentAlignment = Alignment.Center,
        ) {
            val card = last ?: return@Box
            CompositionLocalProvider(LocalCardExpander provides null, LocalCardExpanded provides true) {
                if (card.full) Box(Modifier.fillMaxSize().padding(16.dp)) {
                    OpenCardBody(card, Modifier.fillMaxSize())
                    IconButtonH("x", { expander.close() }, Modifier.align(Alignment.TopEnd).padding(10.dp), filled = true, contentDescription = closeLabel)
                } else Column(Modifier.fillMaxWidth(0.8f).fillMaxHeight(0.9f), horizontalAlignment = Alignment.End) {
                    IconButtonH("x", { expander.close() }, filled = true, contentDescription = closeLabel)
                    Spacer(Modifier.height(8.dp))
                    OpenCardBody(card, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
}

@Composable
private fun OpenCardBody(card: CardExpander.OpenCard, modifier: Modifier) {
    // Solid like a sheet: the blur softens the page behind, but the cards there must not read through this one.
    HearthCard(
        modifier.background(HearthColors.Sheet.copy(alpha = 1f), HearthShape)
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
        padding = card.padding, background = card.background,
    ) { card.content(this) }
}

/** A list state that tells its card when the list hides rows. */
@Composable
fun rememberCardListState(): androidx.compose.foundation.lazy.LazyListState {
    val s = androidx.compose.foundation.lazy.rememberLazyListState()
    ReportClipped(s.canScrollForward || s.canScrollBackward)
    return s
}
