package app.pensel.feature.canvas.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import app.pensel.core.designsystem.icon.PenselIcons
import app.pensel.core.model.ArtColor
import app.pensel.core.model.BrushKind
import app.pensel.feature.canvas.R

internal val BrushKind.icon: ImageVector
    get() = when (this) {
        BrushKind.InkPen -> PenselIcons.InkPen
        BrushKind.Pencil -> PenselIcons.Pencil
        BrushKind.Fineliner -> PenselIcons.Fineliner
        BrushKind.Marker -> PenselIcons.Marker
        BrushKind.Sketch -> PenselIcons.Sketch
    }

@Composable
internal fun BrushKind.label(): String = stringResource(
    when (this) {
        BrushKind.InkPen -> R.string.brush_ink_pen
        BrushKind.Pencil -> R.string.brush_pencil
        BrushKind.Fineliner -> R.string.brush_fineliner
        BrushKind.Marker -> R.string.brush_marker
        BrushKind.Sketch -> R.string.brush_sketch
    },
)

/** Artwork colour → Compose colour for previews/swatches only (never the other way round). */
internal fun ArtColor.toComposeColor(alpha: Float = 1f): Color = Color(argb).copy(alpha = alpha)

/** Paper tone of the canvas (document setting; independent of the UI theme). */
internal val PaperColor = Color(0xFFFBF8F3)
