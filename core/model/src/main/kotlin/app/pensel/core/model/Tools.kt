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
