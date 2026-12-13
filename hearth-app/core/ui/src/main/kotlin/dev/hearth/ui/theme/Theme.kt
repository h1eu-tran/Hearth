package dev.hearth.ui.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.hearth.model.Tint
import dev.hearth.ui.R

/** Design tokens. Values come from the Hub OS prototypes. */
object HearthColors {
    val Bg = Color(0xFF0A0E13)
    val Card = Color(0xFF121821)
    val Card2 = Color(0xFF19212C)
    val Card3 = Color(0xFF212A37)
    val Border = Color(0xFF212A36)
    val Border2 = Color(0xFF2D3846)
    val Text = Color(0xFFEEF2F7)
    val Muted = Color(0xFF8D99A9)
    /** Hints and idle icons. Still 4.5:1 on a card, so it can carry text. */
    val Faint = Color(0xFF7B8798)
    val Mint = Color(0xFF8EE6B5)
    val OnMint = Color(0xFF0B2618)
    val Sky = Color(0xFF93B8FF)
    val Amber = Color(0xFFF2C98A)
    val Rose = Color(0xFFFF8F8F)
    val Scrim = Color(0xB3050709)
}

fun Tint.color(): Color = when (this) {
    Tint.MINT -> HearthColors.Mint
    Tint.SKY -> HearthColors.Sky
    Tint.AMBER -> HearthColors.Amber
    Tint.ROSE -> HearthColors.Rose
}

object HearthDims {
    val Radius = 18.dp
    val RadiusTile = 14.dp
    val RadiusSmall = 12.dp
    /** Space around the page. */
    val Page = 24.dp
    /** Space inside a card. */
    val Pad = 20.dp
    val PadSmall = 16.dp
    val Gap = 14.dp
    val TileGap = 10.dp
    val Touch = 48.dp
    val Rail = 216.dp
    val TopBar = 84.dp
    val Footer = 56.dp
    val Stroke = 1.dp
}

val HearthShape = RoundedCornerShape(HearthDims.Radius)
val HearthShapeTile = RoundedCornerShape(HearthDims.RadiusTile)
val HearthShapeSmall = RoundedCornerShape(HearthDims.RadiusSmall)

val Jakarta = FontFamily(
    Font(R.font.plus_jakarta_sans_regular, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans_medium, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans_bold, FontWeight.Bold),
    Font(R.font.plus_jakarta_sans_extrabold, FontWeight.ExtraBold),
)

/**
 * Type scale. One lead number per card, a bold card title, everything else small and muted.
 * Nothing is smaller than 12sp, and numbers keep a fixed width so live values don't jitter.
 */
object HearthType {
    private fun style(size: Int, line: Int, weight: FontWeight, color: Color = HearthColors.Text) =
        TextStyle(fontFamily = Jakarta, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, color = color, fontFeatureSettings = "tnum",
            // Places glyphs between pixels. Without it, rounding on a 160 to 240 dpi tablet closes the gaps between words.
            textMotion = TextMotion.Animated)

    val Clock = style(96, 100, FontWeight.SemiBold)
    val Hero = style(40, 44, FontWeight.Bold)
    val Display = style(26, 32, FontWeight.Bold)
    val Big = style(24, 28, FontWeight.Bold)
    val Title = style(16, 22, FontWeight.Bold)
    val Label = style(14, 19, FontWeight.SemiBold)
    val Body = style(14, 20, FontWeight.Medium)
    /** Label inside a dense tile: two short lines. */
    val TileLabel = style(13, 17, FontWeight.SemiBold)
    val Small = style(13, 18, FontWeight.Medium, HearthColors.Muted)
    val Tiny = style(12, 16, FontWeight.Medium, HearthColors.Muted)
    val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp, color = HearthColors.Text)
}

/** Motion: cubic-bezier(0.16, 1, 0.3, 1), 150 to 300 ms. Off when the system asks to remove animations. */
object HearthMotion {
    val Ease = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    fun <T> fast() = tween<T>(150, easing = Ease)
    fun <T> normal() = tween<T>(220, easing = Ease)
    fun <T> slow() = tween<T>(300, easing = Ease)
    /** The PC lighting up. */
    fun <T> ignite() = tween<T>(900, easing = Ease)
}

/** True while the rest screen covers the app, so nothing keeps animating behind it. */
val LocalResting = compositionLocalOf { false }
val LocalReduceMotion = staticCompositionLocalOf { false }

@Composable
fun HearthTheme(reduceMotion: Boolean = false, content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = HearthColors.Mint, onPrimary = HearthColors.OnMint,
        secondary = HearthColors.Sky, tertiary = HearthColors.Amber, error = HearthColors.Rose,
        background = HearthColors.Bg, onBackground = HearthColors.Text,
        surface = HearthColors.Card, onSurface = HearthColors.Text,
        surfaceVariant = HearthColors.Card2, onSurfaceVariant = HearthColors.Muted,
        surfaceContainer = HearthColors.Card, surfaceContainerHigh = HearthColors.Card2, surfaceContainerHighest = HearthColors.Card3,
        outline = HearthColors.Border2, outlineVariant = HearthColors.Border,
    )
    val typography = MaterialTheme.typography.let { t ->
        t.copy(
            displayLarge = t.displayLarge.copy(fontFamily = Jakarta), displayMedium = t.displayMedium.copy(fontFamily = Jakarta),
            headlineLarge = t.headlineLarge.copy(fontFamily = Jakarta), headlineMedium = t.headlineMedium.copy(fontFamily = Jakarta),
            titleLarge = t.titleLarge.copy(fontFamily = Jakarta), titleMedium = t.titleMedium.copy(fontFamily = Jakarta),
            bodyLarge = t.bodyLarge.copy(fontFamily = Jakarta), bodyMedium = t.bodyMedium.copy(fontFamily = Jakarta),
            labelLarge = t.labelLarge.copy(fontFamily = Jakarta), labelMedium = t.labelMedium.copy(fontFamily = Jakarta),
        )
    }
    CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
