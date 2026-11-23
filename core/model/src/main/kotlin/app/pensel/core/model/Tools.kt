package app.pensel.core.model

import kotlinx.serialization.Serializable

/** The five v1 brushes. Order is the order shown in the UI. */
@Serializable
enum class BrushKind { InkPen, Pencil, Fineliner, Marker, Sketch }

/** What a pointer does on the canvas. */
sealed interface Tool {
    data class Brush(val kind: BrushKind) : Tool
    data object Eraser : Tool
    data object Lasso : Tool
}

/** User-tweakable parameters of one brush. Values are normalised so the UI can map them freely. */
@Serializable
data class BrushSettings(
    /** Nominal tip size in world units at 100 % zoom. */
    val size: Float,
    /** 0..1 */
    val opacity: Float,
    /** 0..1, maps to Ink brush epsilon / input smoothing. */
    val smoothing: Float,
    val pressureEnabled: Boolean,
) {
    companion object {
        val SizeRange = 0.5f..120f

        fun defaultFor(kind: BrushKind): BrushSettings = when (kind) {
            BrushKind.InkPen -> BrushSettings(size = 4f, opacity = 1f, smoothing = 0.35f, pressureEnabled = true)
            BrushKind.Pencil -> BrushSettings(size = 3f, opacity = 0.9f, smoothing = 0.2f, pressureEnabled = true)
            BrushKind.Fineliner -> BrushSettings(size = 2f, opacity = 1f, smoothing = 0.4f, pressureEnabled = false)
            BrushKind.Marker -> BrushSettings(size = 18f, opacity = 0.45f, smoothing = 0.5f, pressureEnabled = false)
            BrushKind.Sketch -> BrushSettings(size = 10f, opacity = 0.8f, smoothing = 0.15f, pressureEnabled = true)
        }
    }
}

/**
 * Everything needed to regenerate one stroke's look from its raw input. Stored per stroke, so brush, size and colour
 * can be changed later without losing the original pen data.
 */
@Serializable
data class BrushSpec(
    val kind: BrushKind,
    /** Tip size in world units (the slider value divided by the zoom the stroke was drawn at). */
    val size: Float,
    /** Colour with the brush opacity already in the alpha channel. */
    val argb: Int,
    /** 0..1 */
    val smoothing: Float,
    val pressureEnabled: Boolean,
) {
    companion object {
        fun of(kind: BrushKind, settings: BrushSettings, color: ArtColor, zoom: Float): BrushSpec {
            val alpha = (settings.opacity.coerceIn(0f, 1f) * 255 + 0.5f).toInt()
            return BrushSpec(
                kind = kind,
                size = settings.size / zoom,
                argb = (color.argb and 0x00FFFFFF) or (alpha shl 24),
                smoothing = settings.smoothing.coerceIn(0f, 1f),
                pressureEnabled = settings.pressureEnabled && kind.supportsPressure,
            )
        }
    }
}

/** Whether the brush reacts to stylus pressure at all (the pressure switch is hidden otherwise). */
val BrushKind.supportsPressure: Boolean
    get() = this == BrushKind.InkPen || this == BrushKind.Pencil || this == BrushKind.Sketch

/** How much of a stroke must lie inside the lasso for it to be selected. */
@Serializable
enum class LassoMode(val coverage: Float) {
    /** At least half of the stroke. */
    Partly(0.5f),
    /** The whole stroke. */
    Fully(1f),
}

/** Whether the selection tool draws a freehand lasso or a rectangle. */
@Serializable
enum class SelectionShape { Freehand, Rectangle }

/** What holding the stylus button does. */
@Serializable
enum class SideButtonAction { Eraser, Select, Eyedropper, Off }

/** Settings of the non-brush tools. */
@Serializable
data class ToolSettings(
    /** Eraser diameter in dp on screen. */
    val eraserSize: Float = 20f,
    val lassoMode: LassoMode = LassoMode.Partly,
    val selectionShape: SelectionShape = SelectionShape.Freehand,
    /** What holding the S Pen button does while drawing. */
    val sideButton: SideButtonAction = SideButtonAction.Eraser,
) {
    companion object {
        val EraserSizeRange = 6f..120f
    }
}
