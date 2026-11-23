package app.pensel.core.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import app.pensel.core.model.Camera
import kotlin.math.roundToInt

/** An immutable copy of what to draw: visible layers (bottom to top) with their opacity and strokes. */
class RasterSnapshot internal constructor(internal val layers: List<Pair<Float, List<StrokeObject>>>) {
    val isEmpty: Boolean get() = layers.all { it.second.isEmpty() }

    /** World bounds of the content as minX, minY, maxX, maxY in [out]; false when empty. */
    fun bounds(out: DoubleArray): Boolean {
        var x0 = Double.POSITIVE_INFINITY; var y0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY; var y1 = Double.NEGATIVE_INFINITY
        for ((_, strokes) in layers) for (s in strokes) {
            x0 = minOf(x0, s.minX); y0 = minOf(y0, s.minY); x1 = maxOf(x1, s.maxX); y1 = maxOf(y1, s.maxY)
        }
        if (x0 > x1) return false
        out[0] = x0; out[1] = y0; out[2] = x1; out[3] = y1
        return true
    }
}

/**
 * Draws a drawing into a bitmap, independent of the screen: thumbnails and image export (plan §2.10).
 * Uses the same Ink renderer as the canvas, on a software canvas, so it can run on any thread.
 */
object SketchRasterizer {
    /** The paper colour of the canvas (an artwork colour, independent of the UI theme). */
    const val PaperColor: Int = app.pensel.core.model.PaperColors.Default

    /** Copies the visible layers (or only [only]) of [document]. Main thread; cheap (references only). */
    fun snapshot(document: SketchDocument, only: Collection<StrokeObject>? = null): RasterSnapshot {
        val ids = only?.mapTo(HashSet()) { it.id }
        return RasterSnapshot(
            document.layers.filter { it.visible }.map { layer ->
                val strokes = ArrayList<StrokeObject>()
                for (b in layer.batches) for (s in b.strokes) if (ids == null || s.id in ids) strokes += s
                layer.opacity to strokes
            },
        )
    }

    /**
     * Renders [snapshot] as seen through [camera]; the bitmap is the camera's viewport size. [background] fills it
     * first (null = transparent). Only strokes inside the viewport are drawn.
     */
    fun render(snapshot: RasterSnapshot, camera: Camera, background: Int?): Bitmap {
        val w = camera.viewportWidth.roundToInt().coerceAtLeast(1)
        val h = camera.viewportHeight.roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (background != null) canvas.drawColor(background)
        val renderer = CanvasStrokeRenderer.create(PenselTextures())
        val bounds = DoubleArray(4)
        camera.visibleWorldBounds(bounds, margin = 4.0)
        val matrix = Matrix()
        val values = FloatArray(9)
        for ((opacity, strokes) in snapshot.layers) {
            if (strokes.isEmpty()) continue
            val alpha = (opacity * 255 + 0.5f).toInt()
            val saved = if (alpha < 255) canvas.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), alpha) else -1
            for (s in strokes) {
                if (s.maxX < bounds[0] || s.minX > bounds[2] || s.maxY < bounds[1] || s.minY > bounds[3]) continue
                // Computed in double precision around the stroke's own origin (floating origin), then narrowed.
                (camera.screenFromLocal(s.originX, s.originY) * s.transform).toMatrixValues(values)
                matrix.setValues(values)
                canvas.save()
                canvas.concat(matrix)
                renderer.draw(canvas, s.stroke, matrix)
                canvas.restore()
            }
            if (saved >= 0) canvas.restoreToCount(saved)
        }
        return bitmap
    }

    /**
     * A camera that frames world rectangle [bounds] (minX, minY, maxX, maxY) plus [margin] world units on each side
     * at [pixelsPerUnit], unrotated.
     */
    fun cameraFor(bounds: DoubleArray, margin: Double, pixelsPerUnit: Double): Camera {
        val w = bounds[2] - bounds[0] + 2 * margin
        val h = bounds[3] - bounds[1] + 2 * margin
        return Camera(
            centerX = (bounds[0] + bounds[2]) / 2,
            centerY = (bounds[1] + bounds[3]) / 2,
            zoom = 1.0,
            rotation = 0.0,
            viewportWidth = (w * pixelsPerUnit).coerceAtLeast(1.0),
            viewportHeight = (h * pixelsPerUnit).coerceAtLeast(1.0),
            density = pixelsPerUnit,
        )
    }

    /** A [maxWidth]×[maxHeight] px thumbnail showing all content on [paper], or null when there is none. */
    fun thumbnail(snapshot: RasterSnapshot, maxWidth: Int, maxHeight: Int, paper: Int): Bitmap? {
        val b = DoubleArray(4)
        if (!snapshot.bounds(b)) return null
        val margin = maxOf(b[2] - b[0], b[3] - b[1]) * 0.06 + 8
        val w = b[2] - b[0] + 2 * margin; val h = b[3] - b[1] + 2 * margin
        // Fill the thumbnail's aspect ratio: widen the shorter side around the centre.
        val aspect = maxWidth.toDouble() / maxHeight
        val fw = if (w / h > aspect) w else h * aspect
        // Never enlarge tiny drawings beyond 2 px per unit (a single dot should not become a blob): they get more
        // paper around them instead, so the image is always the full thumbnail size.
        val scale = minOf(maxWidth / fw, 2.0)
        val cx = (b[0] + b[2]) / 2; val cy = (b[1] + b[3]) / 2
        val hw = maxWidth / scale / 2; val hh = maxHeight / scale / 2
        return render(snapshot, cameraFor(doubleArrayOf(cx - hw, cy - hh, cx + hw, cy + hh), 0.0, scale), paper)
    }
}
