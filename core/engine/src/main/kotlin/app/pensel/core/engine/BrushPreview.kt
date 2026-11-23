package app.pensel.core.engine

import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.ink.brush.InputToolType
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import app.pensel.core.model.BrushSpec
import kotlin.math.PI
import kotlin.math.sin

/**
 * A sample stroke drawn with the real brush engine, so the panel shows exactly what the canvas will draw:
 * texture, pressure response and smoothing included. The pen speeds up and presses harder in the middle of the
 * stroke and tilts a little, like a hand would.
 */
@Composable
fun BrushPreview(spec: BrushSpec, modifier: Modifier = Modifier) {
    val renderer = remember { CanvasStrokeRenderer.create(PenselTextures()) }
    val density = LocalDensity.current.density
    val matrix = remember { Matrix() }
    Canvas(modifier) {
        // World units are dp, so the preview shows the brush at 100 % zoom.
        val widthDp = size.width / density
        val heightDp = size.height / density
        val stroke = sampleStroke(spec, widthDp, heightDp, density)
        matrix.setScale(density, density)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save()
            native.concat(matrix)
            renderer.draw(native, stroke, matrix)
            native.restore()
        }
    }
}

private fun sampleStroke(spec: BrushSpec, widthDp: Float, heightDp: Float, density: Float): Stroke {
    val inset = maxOf(16f, spec.size)
    val usable = widthDp - inset * 2
    val amplitude = (heightDp / 2 - spec.size / 2 - 4f).coerceAtLeast(2f) * 0.6f
    val batch = MutableStrokeInputBatch()
    val points = 64
    for (i in 0..points) {
        val t = i / points.toFloat()
        val x = inset + usable * t
        val y = heightDp / 2 + sin(t * 2 * PI).toFloat() * amplitude
        val pressure = (0.25f + 0.75f * sin(t * PI).toFloat()).coerceIn(0f, 1f)
        batch.add(InputToolType.STYLUS, x, y, (t * 600).toLong(), 0.1f, pressure, 0.5f, 0f)
    }
    return Stroke(BrushCatalog.brush(spec, zoom = 1f, density = density), batch.toImmutable())
}
