package app.pensel.core.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderNode
import android.os.SystemClock
import android.view.View
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import app.pensel.core.model.Affine2D
import app.pensel.core.model.Camera
import app.pensel.core.model.CanvasBackground
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.round

/**
 * Draws the paper pattern and all committed ("dry") strokes.
 *
 * Each [Chunk] is recorded once into a RenderNode in chunk-local coordinates and replayed under the camera
 * transform, so pan/rotate cost only GPU replay. Ink computes anti-aliasing for the scale it records at, so chunks
 * are re-recorded when the zoom drifts more than √2 from their recording scale – within a per-frame time budget so a
 * pinch never stalls; chunks over budget are replayed stale (slightly soft or crisp-aliased) for a frame or two.
 */
@SuppressLint("ViewConstructor")
internal class DryInkView(
    context: Context,
    private val document: SketchDocument,
    private val renderer: CanvasStrokeRenderer,
) : View(context) {
    var camera = Camera()
    var background = CanvasBackground.Dots
    var paperColor = 0xFFFBF8F3.toInt()

    // Overlays owned by SketchView.
    var lassoPath: Path? = null
    var selection: List<StrokeObject> = emptyList()
    var cursorX = Float.NaN
    var cursorY = Float.NaN
    var cursorRadius = 0f

    /** Diagnostics for the spike HUD. */
    var lastVisibleChunks = 0; private set
    var lastRecordedChunks = 0; private set
    var lastStaleChunks = 0; private set

    private val strokeMatrix = Matrix()
    private val chunkMatrix = Matrix()
    private val values = FloatArray(9)
    private val bounds = DoubleArray(4)
    private val patternPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1F2A2622; strokeCap = Paint.Cap.ROUND }
    private val patternStrong = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2E2A2622 }
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0xFF3D6FD8.toInt(); strokeWidth = 2f * resources.displayMetrics.density
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }
    private val selectionFill = Paint().apply { color = 0x1A3D6FD8 }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0x992A2622.toInt(); strokeWidth = resources.displayMetrics.density
    }

    init {
        setWillNotDraw(false)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(paperColor)
        drawPattern(canvas)
        drawStrokes(canvas)
        drawOverlays(canvas)
    }

    private fun drawStrokes(canvas: Canvas) {
        camera.visibleWorldBounds(bounds, margin = 8.0)
        val scale = camera.scale
        val deadline = SystemClock.uptimeMillis() + RecordBudgetMs
        var visible = 0; var recorded = 0; var stale = 0
        document.forChunksIn(bounds[0], bounds[1], bounds[2], bounds[3]) { chunk ->
            visible++
            val needsScale = chunk.recordedScale == 0.0 || abs(ln(scale / chunk.recordedScale)) > ln(2.0) / 2
            if (chunk.dirty || needsScale) {
                // Dirty content must always be recorded (it is new ink); a scale refresh may wait for a later frame.
                if (chunk.dirty || SystemClock.uptimeMillis() < deadline) {
                    record(chunk, bucketScale(scale)); recorded++
                } else stale++
            }
            val node = chunk.node ?: return@forChunksIn
            // screen ← chunk-local (double precision) · scale(1 / recordedScale)
            val m = camera.screenFromLocal(chunk.originX, chunk.originY) * Affine2D(a = 1 / chunk.recordedScale, d = 1 / chunk.recordedScale)
            m.toMatrixValues(values)
            chunkMatrix.setValues(values)
            canvas.save()
            canvas.concat(chunkMatrix)
            if (canvas.isHardwareAccelerated) canvas.drawRenderNode(node) else drawChunkDirect(canvas, chunk)
            canvas.restore()
        }
        lastVisibleChunks = visible; lastRecordedChunks = recorded; lastStaleChunks = stale
        if (stale > 0) postInvalidateOnAnimation()
    }

    private fun record(chunk: Chunk, recordScale: Double) {
        val node = chunk.node ?: RenderNode("chunk ${chunk.cx},${chunk.cy}").also {
            it.setClipToBounds(false)
            chunk.node = it
        }
        // Position = content bounds in recorded (scaled, chunk-local) pixels; HWUI uses them for quick-reject.
        val pad = 4.0
        val left = floor((chunk.minX - chunk.originX) * recordScale - pad).toInt()
        val top = floor((chunk.minY - chunk.originY) * recordScale - pad).toInt()
        val right = ceil((chunk.maxX - chunk.originX) * recordScale + pad).toInt()
        val bottom = ceil((chunk.maxY - chunk.originY) * recordScale + pad).toInt()
        node.setPosition(left, top, maxOf(right, left + 1), maxOf(bottom, top + 1))
        val rc = node.beginRecording()
        try {
            rc.translate(-left.toFloat(), -top.toFloat())
            drawChunkContent(rc, chunk, recordScale)
        } finally {
            node.endRecording()
        }
        chunk.recordedScale = recordScale
        chunk.dirty = false
    }

    /** Draws a chunk's strokes into [canvas] whose space is chunk-local × [scale]. */
    private fun drawChunkContent(canvas: Canvas, chunk: Chunk, scale: Double) {
        for (s in chunk.strokes) {
            val dx = (s.originX - chunk.originX) * scale
            val dy = (s.originY - chunk.originY) * scale
            strokeMatrix.setScale(scale.toFloat(), scale.toFloat())
            strokeMatrix.postTranslate(dx.toFloat(), dy.toFloat())
            canvas.save()
            canvas.concat(strokeMatrix)
            // The renderer needs the full stroke→canvas transform for anti-aliasing; the canvas already has it.
            renderer.draw(canvas, s.stroke, strokeMatrix)
            canvas.restore()
        }
    }

    private fun drawChunkDirect(canvas: Canvas, chunk: Chunk) = drawChunkContent(canvas, chunk, chunk.recordedScale.takeIf { it > 0 } ?: 1.0)

    // --------------------------------------------------------------------------------------------- paper

    private fun drawPattern(canvas: Canvas) {
        if (background == CanvasBackground.Blank) return
        val density = resources.displayMetrics.density
        val scale = camera.scale
        // Spacing in world units: 24 dp at 100 %, doubled/halved so it stays 18–36 dp on screen.
        var step = 24.0
        while (step * scale < 18 * density) step *= 2
        while (step * scale > 36 * density) step /= 2
        camera.visibleWorldBounds(bounds, margin = step * scale)
        val i0 = floor(bounds[0] / step).toLong(); val i1 = ceil(bounds[2] / step).toLong()
        val j0 = floor(bounds[1] / step).toLong(); val j1 = ceil(bounds[3] / step).toLong()
        if ((i1 - i0) * (j1 - j0) > 40_000) return
        // Local origin at the first grid point keeps float coordinates small.
        val ox = i0 * step; val oy = j0 * step
        camera.screenFromLocal(ox, oy).toMatrixValues(values)
        chunkMatrix.setValues(values)
        canvas.save()
        canvas.concat(chunkMatrix)
        val px = (1.0 / scale).toFloat()
        val nx = (i1 - i0).toInt(); val ny = (j1 - j0).toInt()
        val s = step.toFloat()
        when (background) {
            CanvasBackground.Dots -> {
                patternPaint.strokeWidth = 2.6f * density * px
                val pts = FloatArray((nx + 1) * (ny + 1) * 2)
                var k = 0
                for (j in 0..ny) for (i in 0..nx) { pts[k++] = i * s; pts[k++] = j * s }
                canvas.drawPoints(pts, patternPaint)
            }
            CanvasBackground.Grid -> {
                patternPaint.strokeWidth = density * px; patternStrong.strokeWidth = density * px
                for (i in 0..nx) canvas.drawLine(i * s, 0f, i * s, ny * s, if ((i0 + i) % 4 == 0L) patternStrong else patternPaint)
                for (j in 0..ny) canvas.drawLine(0f, j * s, nx * s, j * s, if ((j0 + j) % 4 == 0L) patternStrong else patternPaint)
            }
            CanvasBackground.Lined -> {
                patternPaint.strokeWidth = density * px
                for (j in 0..ny) canvas.drawLine(0f, j * s, nx * s, j * s, patternPaint)
            }
            CanvasBackground.Blank -> Unit
        }
        canvas.restore()
    }

    // ------------------------------------------------------------------------------------------- overlays

    private fun drawOverlays(canvas: Canvas) {
        if (selection.isNotEmpty()) {
            val m = camera.screenFromLocal()
            for (s in selection) {
                // Selection boxes in screen space (axis-aligned in world → rotated on screen).
                val path = Path()
                val cs = doubleArrayOf(s.minX, s.minY, s.maxX, s.minY, s.maxX, s.maxY, s.minX, s.maxY)
                for (i in 0 until 4) {
                    val x = m.mapX(cs[i * 2], cs[i * 2 + 1]).toFloat(); val y = m.mapY(cs[i * 2], cs[i * 2 + 1]).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                canvas.drawPath(path, selectionFill)
            }
        }
        lassoPath?.let { canvas.drawPath(it, overlayPaint) }
        if (!cursorX.isNaN()) canvas.drawCircle(cursorX, cursorY, cursorRadius.coerceAtLeast(2f), cursorPaint)
    }

    companion object {
        /** Max time per frame spent refreshing chunk recordings after a zoom change. */
        const val RecordBudgetMs = 4L

        /** Recording scales snap to √2 steps so small zoom jitter never forces a re-record. */
        fun bucketScale(scale: Double): Double = 2.0.pow(round(ln(scale) / ln(2.0) * 2) / 2)
    }
}

@Suppress("unused")
private val Transparent = Color.TRANSPARENT
