package app.pensel.core.model

import kotlinx.serialization.Serializable
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Serializable
enum class ExportFormat(val extension: String, val mimeType: String) {
    Png("png", "image/png"),
    Jpeg("jpg", "image/jpeg"),
}

@Serializable
enum class ExportArea {
    /** What is on screen, rotation included. */
    Visible,
    /** The selected strokes only. */
    Selection,
    /** All visible content. */
    Everything,
}

@Serializable
data class ExportOptions(
    val format: ExportFormat = ExportFormat.Png,
    val area: ExportArea = ExportArea.Everything,
    /** 1×, 2× or 4×: pixels per screen pixel at 100 % zoom (Visible: per screen pixel as shown). */
    val scale: Int = 2,
    /** PNG only; JPEG has no transparency and always gets the paper colour. */
    val transparent: Boolean = false,
) {
    val usesTransparency: Boolean get() = transparent && format == ExportFormat.Png

    companion object {
        val Scales = listOf(1, 2, 4)
    }
}

/** The camera to render an export with and its size; [downscaled] when it had to be made smaller to fit in memory. */
data class ExportPlan(val camera: Camera, val width: Int, val height: Int, val downscaled: Boolean)

/** Works out what an export renders (plan §2.10). Pure, so the size shown in the dialog matches the file exactly. */
object ExportPlanner {
    /** World units of paper around exported content. */
    const val ContentMargin = 16.0

    /**
     * @param view the canvas camera (for [ExportArea.Visible]).
     * @param contentBounds minX, minY, maxX, maxY of what is exported (for the other areas), or null if empty.
     * @param density screen pixels per world unit at 100 %.
     * @param maxPixels the largest bitmap that fits in memory; larger exports are scaled down to fit.
     * @return null when there is nothing to export.
     */
    fun plan(options: ExportOptions, view: Camera?, contentBounds: DoubleArray?, density: Double, maxPixels: Long): ExportPlan? {
        val wanted = options.scale.toDouble()
        val base: Camera = when (options.area) {
            ExportArea.Visible -> view ?: return null
            else -> {
                val b = contentBounds ?: return null
                val w = b[2] - b[0] + 2 * ContentMargin
                val h = b[3] - b[1] + 2 * ContentMargin
                Camera(
                    centerX = (b[0] + b[2]) / 2, centerY = (b[1] + b[3]) / 2, zoom = 1.0, rotation = 0.0,
                    viewportWidth = w * density, viewportHeight = h * density, density = density,
                )
            }
        }
        var factor = wanted
        val pixels = base.viewportWidth * base.viewportHeight * factor * factor
        val downscaled = pixels > maxPixels
        // Shrink just enough that the rounded size still fits.
        if (downscaled) factor = floor(sqrt(maxPixels / (base.viewportWidth * base.viewportHeight)) * 1000) / 1000
        val width = (base.viewportWidth * factor).roundToInt().coerceAtLeast(1)
        val height = (base.viewportHeight * factor).roundToInt().coerceAtLeast(1)
        val camera = base.copy(viewportWidth = width.toDouble(), viewportHeight = height.toDouble(), density = base.density * factor)
        return ExportPlan(camera, width, height, downscaled)
    }

    /** A file name from the drawing's name: no path separators or other characters file systems reject. */
    fun fileName(projectName: String, format: ExportFormat): String {
        val clean = projectName.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim().trim('.').take(80)
        return "${clean.ifEmpty { "Pensel" }}.${format.extension}"
    }
}
