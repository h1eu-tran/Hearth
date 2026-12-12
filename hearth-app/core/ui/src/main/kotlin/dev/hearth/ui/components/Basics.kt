package dev.hearth.ui.components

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val scale by animateFloatAsState(if (pressed && !reduce) 0.97f else 1f, HearthMotion.fast(), label = "press")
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
 * The base card. [hero] adds the soft mint glow used on the one main card of each page.
 */
@Composable
fun HearthCard(
    modifier: Modifier = Modifier,
    hero: Boolean = false,
    glow: Color = HearthColors.Mint,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(HearthDims.Pad),
    background: Color = HearthColors.Card,
    borderColor: Color = HearthColors.Border,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .pressable(onClick, onLongClick)
            .clip(HearthShape)
            .background(background)
            .then(
                if (hero) Modifier.drawBehind {
                    drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.16f), Color.Transparent), center = Offset(size.width * 0.12f, 0f), radius = size.maxDimension * 0.85f))
                } else Modifier,
            )
            .border(HearthDims.Stroke, if (hero) glow.copy(alpha = 0.22f) else borderColor, HearthShape)
            .padding(padding),
        content = content,
    )
}

@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = HearthColors.Muted) {
    Text(text.uppercase(), modifier, style = HearthType.Eyebrow.copy(color = color), maxLines = 1)
}

/** Eyebrow, big title and an optional trailing slot, used at the top of every page. */
@Composable
fun PageHeader(eyebrow: String, title: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Eyebrow(eyebrow)
            Spacer(Modifier.height(4.dp))
            Text(title, style = HearthType.Display, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

/** Card header: tinted icon at top left, small title, optional trailing action. */
@Composable
fun CardHeader(icon: String, title: String, tint: Color = HearthColors.Sky, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, tint, size = 34.dp)
        Spacer(Modifier.width(12.dp))
        Text(title, style = HearthType.Label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), content = trailing)
    }
}

@Composable
fun IconBadge(icon: String, tint: Color, size: Dp = 40.dp, filled: Boolean = false) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(if (filled) tint else tint.copy(alpha = 0.13f)),
        contentAlignment = Alignment.Center,
    ) { HIcon(icon, tint = if (filled) HearthColors.OnMint else tint, size = size * 0.5f) }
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

@Composable
fun StatusPill(text: String, tone: Tone, modifier: Modifier = Modifier, icon: String? = null, onClick: (() -> Unit)? = null) {
    val c = tone.color()
    Row(
        modifier.pressable(onClick, shape = CircleShape).clip(CircleShape).background(c.copy(alpha = 0.12f))
            .border(1.dp, c.copy(alpha = 0.25f), CircleShape).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) HIcon(icon, tint = c, size = 14.dp) else Dot(c, 7.dp)
        Spacer(Modifier.width(7.dp))
        Text(text, style = HearthType.Tiny.copy(color = c, fontWeight = FontWeight.SemiBold), maxLines = 1)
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
        ButtonStyle.PRIMARY -> Triple(HearthColors.Mint, HearthColors.OnMint, Color.Transparent)
        ButtonStyle.TONAL -> Triple(HearthColors.Card3, HearthColors.Text, HearthColors.Border2)
        ButtonStyle.GHOST -> Triple(Color.Transparent, HearthColors.Text, HearthColors.Border2)
        ButtonStyle.DANGER -> Triple(HearthColors.Rose.copy(alpha = 0.14f), HearthColors.Rose, HearthColors.Rose.copy(alpha = 0.3f))
    }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .defaultMinSize(minHeight = if (compact) 40.dp else HearthDims.Touch)
            .pressable(onClick, enabled = enabled, shape = shape)
            .clip(shape).background(bg).border(1.dp, border, shape)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .padding(horizontal = if (compact) 14.dp else 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { HIcon(icon, tint = fg, size = 18.dp); if (text.isNotEmpty()) Spacer(Modifier.width(8.dp)) }
        if (text.isNotEmpty()) Text(text, style = HearthType.Label.copy(color = fg), maxLines = 1)
    }
}

@Composable
fun IconButtonH(icon: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = HearthColors.Text, contentDescription: String? = null, badge: Int = 0, size: Dp = HearthDims.Touch) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(size).pressable(onClick, shape = RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                .background(HearthColors.Card).border(1.dp, HearthColors.Border, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) { HIcon(icon, tint = tint, size = 20.dp, contentDescription = contentDescription) }
        if (badge > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp).size(18.dp).clip(CircleShape).background(HearthColors.Rose),
                contentAlignment = Alignment.Center,
            ) { Text(if (badge > 9) "9+" else "$badge", style = HearthType.Tiny.copy(color = HearthColors.Bg, fontWeight = FontWeight.Bold, fontSize = 10.sp)) }
        }
    }
}

/**
 * A device or shortcut tile. When [on], the tile lights up in [glow]: a light shows its real colour.
 */
@Composable
fun Tile(
    icon: String,
    label: String,
    sub: String?,
    modifier: Modifier = Modifier,
    on: Boolean = false,
    glow: Color = HearthColors.Mint,
    unavailable: Boolean = false,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val reduce = LocalReduceMotion.current
    val bg by animateColorAsState(if (on && !unavailable) glow.copy(alpha = 0.12f) else HearthColors.Card, if (reduce) androidx.compose.animation.core.snap() else HearthMotion.normal(), label = "tileBg")
    val border = when {
        selected -> HearthColors.Mint
        on && !unavailable -> glow.copy(alpha = 0.35f)
        else -> HearthColors.Border
    }
    Column(
        modifier
            .pressable(onClick, onLongClick)
            .clip(HearthShape)
            .background(bg)
            .then(if (on && !unavailable) Modifier.drawBehind {
                drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.22f), Color.Transparent), center = Offset(size.width * 0.15f, size.height * 0.1f), radius = size.maxDimension))
            } else Modifier)
            .border(if (selected) 1.5.dp else 1.dp, border, HearthShape)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(13.dp))
                    .background(if (on && !unavailable) glow.copy(alpha = 0.95f) else HearthColors.Card3),
                contentAlignment = Alignment.Center,
            ) { HIcon(icon, tint = if (on && !unavailable) HearthColors.Bg else if (unavailable) HearthColors.Faint else HearthColors.Muted, size = 20.dp) }
            Spacer(Modifier.weight(1f))
            trailing?.invoke()
        }
        Spacer(Modifier.weight(1f).defaultMinSize(minHeight = 12.dp))
        Text(label, style = HearthType.Label.copy(color = if (unavailable) HearthColors.Muted else HearthColors.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub != null) Text(sub, style = HearthType.Tiny.copy(color = if (unavailable) HearthColors.Rose.copy(alpha = 0.8f) else HearthColors.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A big number with a small label under it. */
@Composable
fun Stat(value: String, label: String, modifier: Modifier = Modifier, color: Color = HearthColors.Text, big: Boolean = true) {
    Column(modifier) {
        Text(value, style = (if (big) HearthType.Big else HearthType.Title).copy(color = color), maxLines = 1)
        Text(label, style = HearthType.Tiny, maxLines = 1)
    }
}

/** When something can't be reached: what, when it was last seen, and a Retry button. */
@Composable
fun Unreachable(title: String, detail: String?, retryLabel: String, onRetry: () -> Unit, modifier: Modifier = Modifier, icon: String = "wifi-off") {
    Column(modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IconBadge(icon, HearthColors.Amber, 52.dp)
        Text(title, style = HearthType.Title)
        if (detail != null) Text(detail, style = HearthType.Small)
        HButton(retryLabel, onRetry, icon = "refresh-cw", compact = true)
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(HearthColors.Border))

@Composable
fun SmallCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(HearthShapeSmall).background(HearthColors.Card2).border(1.dp, HearthColors.Border, HearthShapeSmall).padding(14.dp), content = content)
}
