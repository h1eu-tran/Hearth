package dev.hearth.ui.components

import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import dev.hearth.ui.theme.HearthShapeTile
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthMotion
import dev.hearth.ui.theme.HearthShape
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.LocalReduceMotion

/** Press feedback: scale to 0.97 while held. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.pressable(
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    shape: androidx.compose.ui.graphics.Shape = HearthShape,
): Modifier {
    if (onClick == null && onLongClick == null) return this
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val reduce = LocalReduceMotion.current
    // Sinks fast under the finger, then springs back with a little give, like pressing into liquid.
    val scale by animateFloatAsState(if (pressed && !reduce) 0.955f else 1f, if (pressed) HearthMotion.fast() else Liquid.bounce(), label = "press")
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clip(shape)
        .combinedClickable(
            interactionSource = source,
            indication = androidx.compose.material3.ripple(color = HearthColors.Text),
            enabled = enabled,
            onLongClick = onLongClick,
            onClick = { onClick?.invoke() },
        )
}

/**
 * Liquid glass: a tint of white over whatever is behind, a little brighter at the top where light falls on it,
 * and a bright rim that fades from the top-left edge. [tint] is the surface's base colour, usually one of the Card tokens.
 * [rim] off is for small things packed together, where many rims would turn into noise.
 */
fun Modifier.glass(shape: Shape = HearthShape, tint: Color = HearthColors.Card, rim: Boolean = true): Modifier {
    if (tint.alpha >= 0.9f) return clip(shape).background(tint).then(if (rim) Modifier.border(1.dp, HearthColors.Border, shape) else Modifier)
    val fill = Brush.verticalGradient(listOf(tint.copy(alpha = (tint.alpha * 1.45f).coerceAtMost(1f)), tint.copy(alpha = tint.alpha * 0.7f)))
    return clip(shape).background(fill).then(if (rim) Modifier.border(1.dp, GlassRim, shape) else Modifier)
}

/** Bright along the top-left edges, almost gone at the bottom-right, a touch brighter again at the very corner. */
private val GlassRim = Brush.linearGradient(
    0f to HearthColors.Rim, 0.35f to Color.White.copy(alpha = 0.10f), 0.8f to Color.White.copy(alpha = 0.05f), 1f to Color.White.copy(alpha = 0.14f),
    start = Offset.Zero, end = Offset.Infinite,
)

/** The base card: a pane of glass. Space separates things here, not lines. */
@Composable
fun HearthCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(HearthDims.Pad),
    background: Color = HearthColors.Card,
    borderColor: Color = Color.Transparent,
    /** With no [onClick], tapping the card's empty space opens it bigger: see [CardExpand]. */
    expand: CardExpand = CardExpand.AUTO,
    content: @Composable ColumnScope.() -> Unit,
) {
    val fit = remember { CardFit() }
    val open = if (onClick == null) rememberExpandTap(expand, fit, padding, background, content) else null
    Column(
        modifier
            .appear(shape = HearthShape)
            .pressable(onClick ?: open, onLongClick)
            .glass(HearthShape, background)
            .border(HearthDims.Stroke, borderColor, HearthShape)
            .padding(padding),
    ) { CompositionLocalProvider(LocalCardFit provides fit) { content() } }
}

/** Card header: a bare muted icon, the title, and an optional action on the right. */
@Composable
fun CardHeader(icon: String, title: String, modifier: Modifier = Modifier, sub: String? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
        HIcon(icon, tint = HearthColors.Muted, size = 17.dp)
        Spacer(Modifier.width(10.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = HearthType.Title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (sub != null) { Spacer(Modifier.width(10.dp)); Text(sub, style = HearthType.Small, maxLines = 1) }
        }
        Spacer(Modifier.width(10.dp))
        // Taller controls spill into the card padding, so titles line up across cards.
        Row(Modifier.wrapContentHeight(unbounded = true), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = trailing)
    }
}

/** A quiet text action, such as "All 6" in a card header. Compose widens the touch area to 48dp. */
@Composable
fun TextLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String? = "chevron-right") {
    Row(
        modifier.pressable(onClick, shape = HearthShapeSmall).padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = HearthType.Small.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
        if (icon != null) { Spacer(Modifier.width(2.dp)); HIcon(icon, tint = HearthColors.Muted, size = 16.dp) }
    }
}

/**
 * The disc behind an icon. No [tint] means idle or neutral; a tint marks a category;
 * [active] fills it, which is how a tile says "on" without washing the whole tile in colour.
 */
@Composable
fun IconBadge(icon: String, tint: Color? = null, size: Dp = 36.dp, active: Boolean = false, modifier: Modifier = Modifier) {
    // A logo has its own shape and colours, so no disc goes behind it.
    if (dev.hearth.ui.icons.Logos.isLogo(icon)) { Box(modifier.size(size), contentAlignment = Alignment.Center) { HIcon(icon, size = size * 0.88f) }; return }
    val reduce = LocalReduceMotion.current
    val fill by animateFloatAsState(if (active) 1f else 0f, if (reduce) snap() else HearthMotion.normal(), label = "badge")
    val c = tint ?: HearthColors.Mint
    Box(
        modifier.size(size).clip(CircleShape)
            .background(if (tint == null) HearthColors.Card3 else tint.copy(alpha = 0.14f))
            // Fills from the centre when the thing turns on.
            .drawBehind { if (fill > 0f) drawCircle(c, radius = this.size.maxDimension * 0.75f * fill) },
        contentAlignment = Alignment.Center,
    ) { HIcon(icon, tint = if (active) HearthColors.OnMint else tint ?: HearthColors.Muted, size = size * 0.48f) }
}

enum class Tone { NEUTRAL, GOOD, INFO, WARN, BAD }

fun Tone.color() = when (this) {
    Tone.NEUTRAL -> HearthColors.Muted
    Tone.GOOD -> HearthColors.Mint
    Tone.INFO -> HearthColors.Sky
    Tone.WARN -> HearthColors.Amber
    Tone.BAD -> HearthColors.Rose
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

/** A dot and a word. The dot carries the colour, the word carries the meaning. */
@Composable
fun StatusPill(text: String, tone: Tone, modifier: Modifier = Modifier, icon: String? = null, onClick: (() -> Unit)? = null, height: Dp = 32.dp) {
    val c = tone.color()
    Row(
        modifier.pressable(onClick, shape = CircleShape).glass(CircleShape, HearthColors.Card2)
            .heightIn(min = height).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) HIcon(icon, tint = c, size = 15.dp) else Dot(c, 8.dp)
        Spacer(Modifier.width(8.dp))
        Text(text, style = HearthType.Small.copy(color = if (tone == Tone.BAD) c else HearthColors.Text, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

enum class ButtonStyle { PRIMARY, TONAL, GHOST, DANGER }

@Composable
fun HButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: String? = null,
    style: ButtonStyle = ButtonStyle.TONAL,
    enabled: Boolean = true,
    compact: Boolean = false,
) {
    val (bg, fg, border) = when (style) {
        // Faded mint still looks like a live button, so a primary that can't be used loses its colour altogether.
        ButtonStyle.PRIMARY -> if (enabled) Triple(HearthColors.Mint, HearthColors.OnMint, Color.Transparent) else Triple(HearthColors.Card3, HearthColors.Muted, Color.Transparent)
        ButtonStyle.TONAL -> Triple(HearthColors.Card3, HearthColors.Text, Color.Transparent)
        ButtonStyle.GHOST -> Triple(Color.Transparent, HearthColors.Text, HearthColors.Border2)
        ButtonStyle.DANGER -> Triple(HearthColors.Card3, HearthColors.Rose, Color.Transparent)
    }
    Row(
        modifier
            .graphicsLayer { alpha = if (enabled || style == ButtonStyle.PRIMARY) 1f else 0.45f }
            .pressable(onClick, enabled = enabled, shape = HearthShapeSmall)
            .then(if (style == ButtonStyle.PRIMARY || style == ButtonStyle.GHOST) Modifier.clip(HearthShapeSmall).background(bg) else Modifier.glass(HearthShapeSmall, bg)).border(1.dp, border, HearthShapeSmall)
            .heightIn(min = if (compact) 40.dp else HearthDims.Touch)
            .padding(horizontal = if (compact) 14.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { HIcon(icon, tint = fg, size = 18.dp); if (text.isNotEmpty()) Spacer(Modifier.width(8.dp)) }
        if (text.isNotEmpty()) Text(text, style = HearthType.Label.copy(color = fg), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** An icon on its own. [filled] is for the one main control in a group, such as play. [solid] fills the icon itself, for something switched on. */
@Composable
fun IconButtonH(
    icon: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = HearthColors.Text,
    contentDescription: String? = null,
    badge: Int = 0,
    size: Dp = HearthDims.Touch,
    enabled: Boolean = true,
    filled: Boolean = false,
    bare: Boolean = false,
    solid: Boolean = false,
) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(size).graphicsLayer { alpha = if (enabled) 1f else 0.4f }
                .pressable(onClick, enabled = enabled, shape = CircleShape)
                .then(if (filled) Modifier.clip(CircleShape).background(HearthColors.Mint) else if (bare) Modifier.clip(CircleShape) else Modifier.glass(CircleShape, HearthColors.Card3)),
            contentAlignment = Alignment.Center,
        ) { HIcon(icon, tint = if (filled) HearthColors.OnMint else tint, size = if (size < 44.dp) 18.dp else 20.dp, contentDescription = contentDescription, solid = solid) }
        if (badge > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-5).dp).size(20.dp).clip(CircleShape).background(HearthColors.Rose),
                contentAlignment = Alignment.Center,
            ) { Text(if (badge > 9) "9+" else "$badge", style = HearthType.Tiny.copy(color = HearthColors.Bg, fontWeight = FontWeight.Bold)) }
        }
    }
}

/**
 * A wide, short tile: badge on the left, up to two lines of label. Fits a 2 by 2 block on Home.
 * [onClick] stays last, so a trailing lambda is always the tap and never runs while drawing.
 */
@Composable
fun RowTile(
    icon: String,
    label: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    tint: Color? = null,
    on: Boolean = false,
    dimmed: Boolean = false,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier.pressable(onClick, onLongClick, shape = HearthShapeTile)
            .glass(HearthShapeTile, if (selected) HearthColors.Card3 else HearthColors.Card2, rim = !on)
            .border(1.dp, if (on) (tint ?: HearthColors.Mint).copy(alpha = 0.3f) else if (selected) HearthColors.Border2 else Color.Transparent, HearthShapeTile)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, if (dimmed) null else tint, active = on)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = HearthType.TileLabel.copy(color = if (dimmed) HearthColors.Muted else HearthColors.Text), maxLines = if (sub == null) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
    }
}

/** A tall tile for rooms, apps and actions: badge at the top, label and state at the bottom. */
@Composable
fun Tile(
    icon: String,
    label: String,
    sub: String?,
    modifier: Modifier = Modifier,
    on: Boolean = false,
    tint: Color? = null,
    unavailable: Boolean = false,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    labelLines: Int = 1,
    /** Leads with the state in large type, for tiles with room to spare. */
    big: Boolean = false,
    /** 0 to 1, drawn as a bar under a big tile's name. */
    level: Float? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val reduce = LocalReduceMotion.current
    val lit = on && !unavailable
    val border by animateColorAsState(
        when { selected -> HearthColors.Text.copy(alpha = 0.85f); lit -> (tint ?: HearthColors.Mint).copy(alpha = 0.3f); else -> Color.Transparent },
        if (reduce) snap() else HearthMotion.normal(), label = "tileBorder",
    )
    Column(
        modifier
            .appear(sheen = false)
            .pressable(onClick, onLongClick, shape = HearthShapeTile)
            .glass(HearthShapeTile, if (selected) HearthColors.Card3 else HearthColors.Card2, rim = border.alpha == 0f)
            .border(if (selected) 1.5.dp else 1.dp, border, HearthShapeTile)
            .padding(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            IconBadge(icon, if (unavailable) null else tint, 40.dp, active = lit)
            Spacer(Modifier.weight(1f))
            trailing?.invoke()
        }
        Spacer(Modifier.weight(1f).defaultMinSize(minHeight = 8.dp))
        val name = if (unavailable) HearthColors.Muted else HearthColors.Text
        if (big && sub != null) {
            // "30%, Tự động, PM2.5 12" reads as a large 30% with the rest beside the name.
            Text(sub.substringBefore(", "), style = HearthType.Big.copy(color = if (unavailable) HearthColors.Rose else if (lit || trailing == null) HearthColors.Text else HearthColors.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = HearthType.Label.copy(color = name), maxLines = labelLines, overflow = TextOverflow.Ellipsis)
                sub.substringAfter(", ", "").takeIf { it.isNotEmpty() }?.let { Spacer(Modifier.width(8.dp)); Text(it, style = HearthType.Small, maxLines = 1) }
            }
            if (level != null) { Spacer(Modifier.height(10.dp)); Meter(level, color = if (lit) tint ?: HearthColors.Mint else HearthColors.Border2, height = 4.dp) }
        } else {
            Text(label, style = HearthType.Label.copy(color = name), maxLines = labelLines, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = HearthType.Tiny.copy(color = if (unavailable) HearthColors.Rose else HearthColors.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A small label over a number, the way every card shows a reading. */
@Composable
fun Stat(value: String, label: String, modifier: Modifier = Modifier, color: Color = HearthColors.Text, unit: String? = null, style: TextStyle = HearthType.Big) {
    Column(modifier) {
        Text(label, style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = style.copy(color = color), maxLines = 1)
            if (unit != null) Text(unit, style = HearthType.Small, maxLines = 1, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
        }
    }
}

/** One line in a list: badge or dot, title, detail, and whatever belongs on the right. */
@Composable
fun ListRow(
    title: String,
    sub: String?,
    modifier: Modifier = Modifier,
    icon: String? = null,
    tint: Color? = null,
    dot: Color? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(modifier.fillMaxWidth().pressable(onClick, shape = HearthShapeSmall).heightIn(min = 52.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { IconBadge(icon, tint); Spacer(Modifier.width(12.dp)) }
        if (dot != null) { Dot(dot); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = HearthType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), content = trailing)
    }
}

/** Nothing here yet, or something can't be reached: what happened and the one thing to do next. */
@Composable
fun Unreachable(title: String, detail: String?, actionLabel: String?, onAction: () -> Unit, modifier: Modifier = Modifier, icon: String = "wifi-off", actionIcon: String? = "refresh-cw", primary: Boolean = false) {
    Column(modifier.widthIn(max = 420.dp).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IconBadge(icon, null, 48.dp)
        Text(title, style = HearthType.Title, textAlign = TextAlign.Center)
        if (detail != null) Text(detail, style = HearthType.Small, textAlign = TextAlign.Center)
        if (actionLabel != null) HButton(actionLabel, onAction, Modifier.padding(top = 6.dp), icon = actionIcon, style = if (primary) ButtonStyle.PRIMARY else ButtonStyle.TONAL)
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(HearthColors.Border))
