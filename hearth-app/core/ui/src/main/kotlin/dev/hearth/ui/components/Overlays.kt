package dev.hearth.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthMotion
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Horizontal pages instead of vertical scrolling. Labelled dots and arrows sit under the page,
 * so every page is reachable with a tap as well as a swipe. [start] and [end] hold page actions.
 */
@Composable
fun HearthPager(
    labels: List<String>,
    modifier: Modifier = Modifier,
    state: PagerState = rememberPagerState { labels.size },
    prevLabel: String = "Previous page",
    nextLabel: String = "Next page",
    start: @Composable RowScope.() -> Unit = {},
    end: @Composable RowScope.() -> Unit = {},
    page: @Composable BoxScope.(Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val reduce = LocalReduceMotion.current
    fun go(i: Int) { if (i in labels.indices) scope.launch { if (reduce) state.scrollToPage(i) else state.animateScrollToPage(i) } }
    Column(modifier) {
        // The pages either side are already built, so a swipe never shows an empty page while the next one composes.
        HorizontalPager(state, Modifier.fillMaxWidth().weight(1f), pageSpacing = HearthDims.Page, beyondViewportPageCount = 1) { i ->
            Box(Modifier.fillMaxSize()) { page(i) }
        }
        Row(Modifier.fillMaxWidth().height(HearthDims.Footer), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = start)
            PageIndicator(labels, state.currentPage, ::go, prevLabel, nextLabel, Modifier.widthIn(max = 720.dp))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically, content = end)
        }
    }
}

@Composable
fun PageIndicator(labels: List<String>, current: Int, onSelect: (Int) -> Unit, prevLabel: String, nextLabel: String, modifier: Modifier = Modifier) {
    if (labels.size <= 1) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButtonH("chevron-left", { onSelect(current - 1) }, enabled = current > 0, tint = HearthColors.Muted, contentDescription = prevLabel, bare = true)
        // With more pages than fit, the row follows the page so its name is always in view.
        val scroll = rememberScrollState()
        val spots = remember { mutableStateMapOf<Int, Rect>() }
        val reduce = LocalReduceMotion.current
        LaunchedEffect(current, scroll.viewportSize, scroll.maxValue) {
            val spot = snapshotFlow { spots[current] }.filterNotNull().first()
            val to = (spot.center.x - scroll.viewportSize / 2f).toInt().coerceIn(0, scroll.maxValue)
            if (reduce) scroll.scrollTo(to) else scroll.animateScrollTo(to)
        }
        Row(Modifier.weight(1f, fill = false).horizontalScroll(scroll)) {
            labels.forEachIndexed { i, l ->
                val on = i == current
                val w by animateDpAsState(if (on) 22.dp else 7.dp, if (LocalReduceMotion.current) snap() else HearthMotion.normal(), label = "dot")
                Row(
                    Modifier.onPlaced { c -> c.parentLayoutCoordinates?.let { row -> spots[i] = row.localBoundingBoxOf(c, clipBounds = false) } }
                        .height(HearthDims.Touch).semantics { role = Role.Tab; selected = on }
                        .pressable({ onSelect(i) }, shape = CircleShape).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(width = w, height = 7.dp).clip(CircleShape).background(if (on) HearthColors.Mint else HearthColors.Border2))
                    Spacer(Modifier.size(8.dp))
                    Text(l, style = HearthType.Small.copy(color = if (on) HearthColors.Text else HearthColors.Muted, fontWeight = FontWeight.SemiBold), maxLines = 1)
                }
            }
        }
        IconButtonH("chevron-right", { onSelect(current + 1) }, enabled = current < labels.lastIndex, tint = HearthColors.Muted, contentDescription = nextLabel, bare = true)
    }
}

/** A scrim that closes on tap and on Back. */
@Composable
fun Scrim(visible: Boolean, onDismiss: () -> Unit) {
    val reduce = LocalReduceMotion.current
    AnimatedVisibility(visible, enter = fadeIn(if (reduce) snap() else HearthMotion.normal()), exit = fadeOut(if (reduce) snap() else HearthMotion.fast())) {
        Box(
            Modifier.fillMaxSize().background(HearthColors.Scrim)
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
}

/**
 * A sheet that rises from the bottom, centred and capped in width so it reads well on a landscape tablet.
 * Place it inside a full-screen Box above the page.
 */
@Composable
fun BoxScope.Sheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 720.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val reduce = LocalReduceMotion.current
    if (visible) BackHandler(onBack = onDismiss)
    Scrim(visible, onDismiss)
    // Pull down to close: the sheet follows the finger; far enough or fast enough and it goes, otherwise it springs back.
    // A sheet that refuses (unsaved changes ask first) simply springs back too.
    val pull = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val stillVisible by rememberUpdatedState(visible)
    val dismiss by rememberUpdatedState(onDismiss)
    val density = LocalDensity.current
    LaunchedEffect(visible) { if (visible) pull.snapTo(0f) }
    fun release(velocity: Float) {
        val far = with(density) { 120.dp.toPx() }
        scope.launch {
            if (pull.value > far || (velocity > 1400f && pull.value > 8f)) {
                dismiss()
                delay(60)
                if (stillVisible) pull.animateTo(0f, Liquid.settle())
            } else pull.animateTo(0f, Liquid.settle())
        }
    }
    val nested = remember {
        object : NestedScrollConnection {
            // Pulling the sheet back up first takes back what it was pulled down, before the content scrolls.
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0f && pull.value > 0f) {
                    val used = maxOf(available.y, -pull.value)
                    scope.launch { pull.snapTo(pull.value + used) }
                    return Offset(0f, used)
                }
                return Offset.Zero
            }
            // Once the content is at its top, a further pull moves the sheet.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0f && source == NestedScrollSource.UserInput) {
                    scope.launch { pull.snapTo(pull.value + available.y) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull.value > 0f) { release(available.y); return available }
                return Velocity.Zero
            }
        }
    }
    AnimatedVisibility(
        visible,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = if (reduce) fadeIn(snap()) else slideInVertically(HearthMotion.slow()) { it } + fadeIn(HearthMotion.normal()),
        exit = if (reduce) fadeOut(snap()) else slideOutVertically(HearthMotion.normal()) { it } + fadeOut(HearthMotion.fast()),
    ) {
        Column(
            modifier.widthIn(max = maxWidth).fillMaxWidth()
                .graphicsLayer { translationY = pull.value }
                .nestedScroll(nested)
                .draggable(
                    rememberDraggableState { d -> scope.launch { pull.snapTo((pull.value + d).coerceAtLeast(0f)) } },
                    Orientation.Vertical,
                    onDragStopped = { v -> release(v) },
                )
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(HearthColors.Sheet.copy(alpha = 1f))
                .border(1.dp, HearthColors.Border2, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                // Swallow taps so they don't reach the scrim.
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .padding(horizontal = HearthDims.Pad, vertical = 14.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 44.dp, height = 5.dp).clip(CircleShape).background(HearthColors.Border2))
            Spacer(Modifier.height(16.dp))
            content()
        }
    }
}

/** A sheet that asks before something risky. With [hold], the user must press and hold. */
@Composable
fun BoxScope.ConfirmSheet(
    visible: Boolean,
    title: String,
    body: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    hold: Boolean = false,
    holdHint: String? = null,
    danger: Boolean = true,
    icon: String = "triangle-alert",
) {
    Sheet(visible, onDismiss, maxWidth = 520.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, if (danger) HearthColors.Rose else HearthColors.Sky, 48.dp)
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = HearthType.Title)
                Text(body, style = HearthType.Small)
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HButton(cancelLabel, onDismiss, Modifier.weight(1f), style = ButtonStyle.GHOST)
            if (hold) HoldButton(confirmLabel, { onConfirm(); onDismiss() }, Modifier.weight(1f), color = if (danger) HearthColors.Rose else HearthColors.Mint, hint = holdHint)
            else HButton(confirmLabel, { onConfirm(); onDismiss() }, Modifier.weight(1f), style = if (danger) ButtonStyle.DANGER else ButtonStyle.PRIMARY)
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** One toast. [undo] adds an Undo button; toasts with Undo stay a little longer. */
data class Toast(val id: Long, val text: String, val tone: Tone = Tone.NEUTRAL, val undoLabel: String? = null, val undo: (() -> Unit)? = null)

@Stable
class ToastState {
    var current by mutableStateOf<Toast?>(null)
        private set
    private var seq = 0L
    fun show(text: String, tone: Tone = Tone.NEUTRAL, undoLabel: String? = null, undo: (() -> Unit)? = null) {
        current = Toast(++seq, text, tone, undoLabel, undo)
    }
    fun dismiss(id: Long) { if (current?.id == id) current = null }
}

@Composable
fun rememberToastState() = remember { ToastState() }

@Composable
fun BoxScope.ToastHost(state: ToastState) {
    val reduce = LocalReduceMotion.current
    val toast = state.current
    LaunchedEffect(toast?.id) {
        if (toast != null) { delay(if (toast.undo != null) 6000 else 3200); state.dismiss(toast.id) }
    }
    AnimatedVisibility(
        toast != null,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp),
        enter = if (reduce) fadeIn(snap()) else slideInVertically(HearthMotion.normal()) { it / 2 } + fadeIn(HearthMotion.normal()),
        exit = fadeOut(if (reduce) snap() else HearthMotion.fast()),
    ) {
        val t = toast ?: return@AnimatedVisibility
        Row(
            Modifier.widthIn(min = 280.dp, max = 640.dp).clip(RoundedCornerShape(16.dp)).background(HearthColors.Sheet)
                .border(1.dp, HearthColors.Border2, RoundedCornerShape(16.dp)).padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Dot(t.tone.color(), 8.dp)
            Spacer(Modifier.size(12.dp))
            Text(t.text, style = HearthType.Body, modifier = Modifier.weight(1f, fill = false).padding(vertical = 8.dp))
            if (t.undo != null && t.undoLabel != null) {
                Spacer(Modifier.size(12.dp))
                HButton(t.undoLabel, { t.undo.invoke(); state.dismiss(t.id) }, icon = "undo-2", compact = true, style = ButtonStyle.GHOST)
            }
        }
    }
}
