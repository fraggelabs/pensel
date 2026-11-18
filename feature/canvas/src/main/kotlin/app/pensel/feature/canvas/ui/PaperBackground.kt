package app.pensel.feature.canvas.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import app.pensel.core.model.CanvasBackground

private val PatternInk = Color(0x1F2A2622)
private val PatternInkStrong = Color(0x2E2A2622)

/**
 * Procedural paper pattern. Phase 1a draws it in screen space; phase 2 drives spacing/offset from the camera
 * (with adaptive subdivision by zoom).
 */
@Composable
internal fun PaperBackground(background: CanvasBackground, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        drawRect(PaperColor)
        val step = 24.dp.toPx()
        when (background) {
            CanvasBackground.Blank -> Unit
            CanvasBackground.Dots -> dots(step)
            CanvasBackground.Grid -> grid(step)
            CanvasBackground.Lined -> lines(step * 1.5f)
        }
    }
}

private fun DrawScope.dots(step: Float) {
    val r = 1.2.dp.toPx()
    var y = step
    while (y < size.height) {
        var x = step
        while (x < size.width) {
            drawCircle(PatternInk, r, Offset(x, y))
            x += step
        }
        y += step
    }
}

private fun DrawScope.grid(step: Float) {
    val w = 1.dp.toPx()
    var i = 0
    var x = step
    while (x < size.width) {
        drawLine(if (++i % 4 == 0) PatternInkStrong else PatternInk, Offset(x, 0f), Offset(x, size.height), w)
        x += step
    }
    i = 0
    var y = step
    while (y < size.height) {
        drawLine(if (++i % 4 == 0) PatternInkStrong else PatternInk, Offset(0f, y), Offset(size.width, y), w)
        y += step
    }
}

private fun DrawScope.lines(step: Float) {
    val w = 1.dp.toPx()
    var y = step
    while (y < size.height) {
        drawLine(PatternInk, Offset(0f, y), Offset(size.width, y), w)
        y += step
    }
}
