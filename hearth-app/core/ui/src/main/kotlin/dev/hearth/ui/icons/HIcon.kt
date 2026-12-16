package dev.hearth.ui.icons

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.hearth.ui.theme.HearthColors

/** Lucide-style stroke icons, looked up by name. Config files store icon names, so unknown names fall back to a dot. */
object HearthIcons {
    private val aliases = mapOf(
        "home" to "house", "gamepad" to "gamepad-2", "door" to "door-open", "code" to "code-xml",
        "message" to "message-circle", "alert-triangle" to "triangle-alert", "alert" to "triangle-alert",
        "alert-circle" to "circle-alert", "check-circle" to "circle-check", "x-circle" to "circle-x",
        "loader" to "loader-circle", "tablet" to "tablet-smartphone", "key" to "key-round",
        "mouse-pointer" to "mouse-pointer-2", "maximize" to "maximize-2", "brightness" to "sun-medium",
        "bulb" to "lightbulb", "light" to "lightbulb", "strip" to "audio-lines", "climate" to "snowflake",
        "purifier" to "wind", "sensor" to "thermometer", "scene" to "wand-sparkles", "pc" to "monitor",
        "info" to "info", "undo" to "undo-2", "trash-2" to "trash", "utensils" to "utensils",
    )
    private val cache = HashMap<String, ImageVector>()

    /** [solid] fills the shape in as well, for an icon that is switched on, such as a favourite's star. */
    fun get(name: String, solid: Boolean = false): ImageVector {
        val key = aliases[name] ?: name
        return cache.getOrPut(if (solid) "$key/solid" else key) { build(key, LucidePaths.all[key] ?: LucidePaths.all.getValue("circle-dot"), solid) }
    }

    private fun build(name: String, paths: List<String>, solid: Boolean): ImageVector {
        val b = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        for (d in paths) {
            b.addPath(
                pathData = addPathNodes(d),
                fill = if (solid) SolidColor(Color.Black) else null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }
}

@Composable
fun HIcon(name: String, modifier: Modifier = Modifier, tint: Color = HearthColors.Text, size: Dp = 20.dp, contentDescription: String? = null, solid: Boolean = false) {
    Logos.drawable(name)?.let { Image(painterResource(it), contentDescription, modifier.size(size)); return }
    // The loader turns, so "working" never looks like a frozen, broken icon. It stays still when motion is reduced.
    val spin = (name == "loader-circle" || name == "loader") && !dev.hearth.ui.theme.LocalReduceMotion.current
    val m = if (!spin) modifier else {
        val turn by androidx.compose.animation.core.rememberInfiniteTransition(label = "spin").animateFloat(
            0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween<Float>(900, easing = androidx.compose.animation.core.LinearEasing)), label = "turn",
        )
        modifier.graphicsLayer { rotationZ = turn }
    }
    Icon(HearthIcons.get(name, solid), contentDescription, m.size(size), tint = tint)
}
