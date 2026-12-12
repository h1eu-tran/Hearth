package dev.hearth.ui.theme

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
    val Faint = Color(0xFF5C6878)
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
    val RadiusSmall = 12.dp
    val Pad = 22.dp
    val Gap = 16.dp
    val Touch = 48.dp
    val Rail = 92.dp
    val Stroke = 1.dp
}

val HearthShape = RoundedCornerShape(HearthDims.Radius)
val HearthShapeSmall = RoundedCornerShape(HearthDims.RadiusSmall)

val Jakarta = FontFamily(
    Font(R.font.plus_jakarta_sans_regular, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans_medium, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans_bold, FontWeight.Bold),
    Font(R.font.plus_jakarta_sans_extrabold, FontWeight.ExtraBold),
)

/** Type scale: an eyebrow over a big title, one big number per card, everything else small and muted. */
object HearthType {
    val Eyebrow = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, letterSpacing = 1.4.sp, color = HearthColors.Muted)
    val Display = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = (-0.4).sp, color = HearthColors.Text)
    val Clock = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.Bold, fontSize = 88.sp, letterSpacing = (-2).sp, color = HearthColors.Text)
    val Big = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = (-0.3).sp, color = HearthColors.Text)
    val Title = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = HearthColors.Text)
    val Body = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = HearthColors.Text)
    val Small = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = HearthColors.Muted)
    val Tiny = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.Medium, fontSize = 12.sp, color = HearthColors.Muted)
    val Label = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = HearthColors.Text)
    val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = HearthColors.Text)
}

/** Motion: cubic-bezier(0.16, 1, 0.3, 1), 150 to 300 ms. Off when the system asks to remove animations. */
object HearthMotion {
    val Ease = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    fun <T> fast() = tween<T>(150, easing = Ease)
    fun <T> normal() = tween<T>(220, easing = Ease)
    fun <T> slow() = tween<T>(300, easing = Ease)
}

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
