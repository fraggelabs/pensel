package app.pensel.core.model

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A colour in the artwork (sRGB, non-premultiplied ARGB). Deliberately independent of any UI theme type
 * so that app theming can never leak into the drawing.
 */
@JvmInline
@Serializable
value class ArtColor(val argb: Int) {
    val alpha: Int get() = (argb ushr 24) and 0xFF
    val red: Int get() = (argb ushr 16) and 0xFF
    val green: Int get() = (argb ushr 8) and 0xFF
    val blue: Int get() = argb and 0xFF

    /** "#RRGGBB" (opacity is a brush property, not part of the swatch). */
    fun toHex(): String = "#%06X".format(argb and 0xFFFFFF)

    fun toHsv(): Hsv {
        val r = red / 255f
        val g = green / 255f
        val b = blue / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val hue = when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta).mod(6f))
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        val saturation = if (max == 0f) 0f else delta / max
        return Hsv(hue, saturation, max)
    }

    companion object {
        fun rgb(red: Int, green: Int, blue: Int): ArtColor =
            ArtColor((0xFF shl 24) or (red.coerceIn(0, 255) shl 16) or (green.coerceIn(0, 255) shl 8) or blue.coerceIn(0, 255))

        /** Parses "#RGB", "#RRGGBB" or "RRGGBB" (case-insensitive). Returns null for invalid input. */
        fun parseHex(text: String): ArtColor? {
            val hex = text.trim().removePrefix("#")
            val expanded = when (hex.length) {
                3 -> hex.map { "$it$it" }.joinToString("")
                6 -> hex
                else -> return null
            }
            val value = expanded.toIntOrNull(16) ?: return null
            return ArtColor((0xFF shl 24) or value)
        }

        fun fromHsv(hsv: Hsv): ArtColor {
            val h = hsv.hue.mod(360f)
            val c = hsv.value * hsv.saturation
            val x = c * (1 - abs((h / 60f).mod(2f) - 1))
            val m = hsv.value - c
            val (r, g, b) = when {
                h < 60 -> Triple(c, x, 0f)
                h < 120 -> Triple(x, c, 0f)
                h < 180 -> Triple(0f, c, x)
                h < 240 -> Triple(0f, x, c)
                h < 300 -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
            return rgb(((r + m) * 255).roundToInt(), ((g + m) * 255).roundToInt(), ((b + m) * 255).roundToInt())
        }

        /** A curated default palette: graphite, warm and cool neutrals and a few clear pigments. */
        val DefaultPalette: List<ArtColor> = listOf(
            0xFF1C1B1F, 0xFF4A4A52, 0xFF8E8E96, 0xFFFFFFFF,
            0xFFB3261E, 0xFFE8743B, 0xFFF2C14E, 0xFF5B8E55,
            0xFF2E7D8C, 0xFF2F5DA8, 0xFF6A4C9C, 0xFFC2588F,
        ).map { ArtColor(it.toInt()) }
    }
}

/** hue 0..360, saturation 0..1, value 0..1 */
@Serializable
data class Hsv(val hue: Float, val saturation: Float, val value: Float)
