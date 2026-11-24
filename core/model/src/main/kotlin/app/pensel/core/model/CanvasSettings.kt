package app.pensel.core.model

import kotlinx.serialization.Serializable

/** Simple procedural canvas backgrounds. Drawn in screen space; never part of the exported artwork unless asked. */
@Serializable
enum class CanvasBackground { Blank, Dots, Grid, Lined }

/** Which side the main tool palette sits on (mirrors for left-handed use). */
@Serializable
enum class Handedness { Right, Left }

@JvmInline
@Serializable
value class LayerId(val value: String)

/**
 * Paper colours a drawing can have (ARGB). A document setting, saved with the drawing and used by export and
 * thumbnails – never derived from the UI theme. The first is the default warm off-white.
 */
object PaperColors {
    const val Default: Int = 0xFFFBF8F3.toInt()
    const val White: Int = 0xFFFFFFFF.toInt()
    /** Mid-tone grey: dark lines plus white highlights, the classic toned-paper sketch. */
    const val Toned: Int = 0xFFC9C5BE.toInt()
    /** Deep graphite rather than pure black: softer contrast, light lines read well. */
    const val Dark: Int = 0xFF2E2C29.toInt()
    val Presets = listOf(Default, White, Toned, Dark)

    /** Relative luminance (0–1, sRGB) of an opaque ARGB colour. */
    fun luminance(argb: Int): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.04045) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel((argb shr 16) and 0xFF) + 0.7152 * channel((argb shr 8) and 0xFF) + 0.0722 * channel(argb and 0xFF)
    }

    /** Dark paper needs light pattern lines and light system bar icons. */
    fun isDark(argb: Int): Boolean = luminance(argb) < 0.25
}
