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
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.hearth.model.Tint
import dev.hearth.ui.R

/**
 * Design tokens. Liquid glass: every surface is a tint of white over the moving ambient background, so cards read as
 * layers of glass rather than boxes. Nested surfaces add up (a tile on a card is lighter than the card).
 * Overlays that sit on top of other content use [Sheet], which is nearly opaque, because there is no real blur behind it.
 */
object HearthColors {
    /** Under the ambient background, and behind anything drawn before it. */
    val Bg = Color(0xFF070B12)
    val Card = Color(0x17FFFFFF)
    val Card2 = Color(0x1CFFFFFF)
    val Card3 = Color(0x26FFFFFF)
    val Border = Color(0x1FFFFFFF)
    val Border2 = Color(0x33FFFFFF)
    /** Drawers, sheets, the palette and toasts: dark smoked glass that keeps text readable over busy content. */
    val Sheet = Color(0xEB0D1520)
    /** The bright rim along the top edge of a glass surface, where light catches it. */
    val Rim = Color(0x59FFFFFF)
    val Text = Color(0xFFF3F6FA)
    /** Secondary text. Bright enough for 4.5:1 on a selected tile inside a card, the darkest place it sits. */
    val Muted = Color(0xFFC3CDD9)
    /** Hints and idle icons. Still 4.5:1 on a tile inside a card, so it can carry text. */
    val Faint = Color(0xFFA9B5C4)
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
    val Radius = 28.dp
    val RadiusTile = 22.dp
    val RadiusSmall = 16.dp
    /** Space around the page. */
    val Page = 32.dp
    /** Space inside a card. */
    val Pad = 24.dp
    val PadSmall = 20.dp
    val Gap = 18.dp
    val TileGap = 12.dp
    val Touch = 48.dp
    val Rail = 96.dp
    val TopBar = 92.dp
    val Footer = 56.dp
    val Stroke = 1.dp
    /** The screen every page is laid out for. Other tablets are scaled to it, so none of them looks cramped. */
    const val CanvasWidth = 1280f
    const val CanvasHeight = 800f
}

val HearthShape = RoundedCornerShape(HearthDims.Radius)
val HearthShapeTile = RoundedCornerShape(HearthDims.RadiusTile)
val HearthShapeSmall = RoundedCornerShape(HearthDims.RadiusSmall)

@OptIn(ExperimentalTextApi::class)
private fun montserrat(w: FontWeight) = Font(R.font.montserrat, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))

/** Montserrat, with the full set of Vietnamese marks. Letters run wide, so sizes stay small and weights light. */
val HearthFont = FontFamily(montserrat(FontWeight.Light), montserrat(FontWeight.Normal), montserrat(FontWeight.Medium), montserrat(FontWeight.SemiBold), montserrat(FontWeight.Bold))

/**
 * Type scale. Size and space do the work, not weight: large numbers are light, names are medium, the rest is small and muted.
 * Line heights leave room for stacked Vietnamese marks such as ễ and ộ. Numbers keep a fixed width so live values don't jitter.
 */
object HearthType {
    private fun style(size: Double, line: Int, weight: FontWeight, color: Color = HearthColors.Text, spacing: Double = 0.0) =
        TextStyle(fontFamily = HearthFont, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, color = color, letterSpacing = spacing.em, fontFeatureSettings = "tnum",
            // Places glyphs between pixels. Without it, rounding on a 160 to 240 dpi tablet closes the gaps between words.
            textMotion = TextMotion.Animated)

    val Clock = style(80.0, 88, FontWeight.Light, spacing = -0.03)
    val Hero = style(38.0, 46, FontWeight.Light, spacing = -0.02)
    val Display = style(22.0, 30, FontWeight.SemiBold, spacing = -0.01)
    val Big = style(19.0, 26, FontWeight.Medium, spacing = -0.01)
    val Title = style(15.5, 22, FontWeight.SemiBold)
    val Label = style(14.0, 20, FontWeight.Medium)
    val Body = style(14.0, 22, FontWeight.Normal)
    /** Label inside a dense tile: two short lines. */
    val TileLabel = style(13.5, 19, FontWeight.Medium)
    val Small = style(13.0, 19, FontWeight.Normal, HearthColors.Muted)
    val Tiny = style(12.5, 18, FontWeight.Normal, HearthColors.Muted)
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
            displayLarge = t.displayLarge.copy(fontFamily = HearthFont), displayMedium = t.displayMedium.copy(fontFamily = HearthFont),
            headlineLarge = t.headlineLarge.copy(fontFamily = HearthFont), headlineMedium = t.headlineMedium.copy(fontFamily = HearthFont),
            titleLarge = t.titleLarge.copy(fontFamily = HearthFont), titleMedium = t.titleMedium.copy(fontFamily = HearthFont),
            bodyLarge = t.bodyLarge.copy(fontFamily = HearthFont), bodyMedium = t.bodyMedium.copy(fontFamily = HearthFont),
            labelLarge = t.labelLarge.copy(fontFamily = HearthFont), labelMedium = t.labelMedium.copy(fontFamily = HearthFont),
        )
    }
    CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
