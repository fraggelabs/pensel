package app.pensel.feature.canvas.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.pensel.core.model.ArtColor
import kotlin.math.abs

/**
 * The current drawing colour as a plain circle. Its edge comes from [swatchBorder]: barely there for most colours,
 * clearly visible when the colour would blend into the toolbar (black on a dark bar, white on a light one).
 */
@Composable
internal fun ColorDot(color: ArtColor, size: Dp, modifier: Modifier = Modifier) {
    val c = color.toComposeColor()
    Box(
        modifier
            .size(size)
            .background(c, CircleShape)
            .border(swatchBorder(c, width = 1.5.dp), CircleShape),
    )
}

/**
 * Edge for a colour swatch on the chrome: subtle normally, clearly visible when the colour is close to the
 * surface behind it (black on a dark panel, white on a light one), so no swatch disappears into the panel.
 */
@Composable
internal fun swatchBorder(color: Color, width: Dp = 1.dp): BorderStroke {
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val blendsIn = abs(color.compositeOverOpaque(surface).luminance() - surface.luminance()) < BlendThreshold
    return if (blendsIn) {
        BorderStroke(width + 0.5.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
    } else {
        BorderStroke(width, MaterialTheme.colorScheme.outlineVariant)
    }
}

/** Luminance difference below which a colour counts as "the same tone" as the surface. */
private const val BlendThreshold = 0.12f

private fun Color.compositeOverOpaque(background: Color): Color {
    val a = alpha
    return Color(red * a + background.red * (1 - a), green * a + background.green * (1 - a), blue * a + background.blue * (1 - a))
}
