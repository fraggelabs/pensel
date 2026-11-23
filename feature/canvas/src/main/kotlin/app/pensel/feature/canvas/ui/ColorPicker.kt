package app.pensel.feature.canvas.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.pensel.core.designsystem.theme.Radii
import app.pensel.core.designsystem.theme.Spacing
import app.pensel.core.model.ArtColor
import app.pensel.feature.canvas.R

/**
 * Saturation/brightness square and hue bar. [onChange] fires continuously while dragging (for a live preview),
 * [onDone] once when the finger lifts (the colour then counts as used).
 *
 * The HSV state is kept here rather than derived from [color], so the hue survives dragging into grey or black,
 * where RGB no longer carries it.
 */
@Composable
internal fun HsvPicker(color: ArtColor, onChange: (ArtColor) -> Unit, onDone: (ArtColor) -> Unit) {
    var hsv by remember { mutableStateOf(color.toHsv()) }
    // A colour picked elsewhere (palette, eyedropper, hex) moves the handles.
    LaunchedEffect(color) { if (ArtColor.fromHsv(hsv).argb and 0xFFFFFF != color.argb and 0xFFFFFF) hsv = color.toHsv() }
    val description = stringResource(R.string.color_picker)

    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .height(168.dp)
                .clip(RoundedCornerShape(Radii.m))
                .semantics { contentDescription = description }
                .drawBehind {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hsv.hue, 1f, 1f))))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    drawThumb(Offset(hsv.saturation * size.width, (1 - hsv.value) * size.height))
                }
                .pointerInput(Unit) {
                    fun update(p: Offset) {
                        hsv = hsv.copy(
                            saturation = (p.x / size.width).coerceIn(0f, 1f),
                            value = 1 - (p.y / size.height).coerceIn(0f, 1f),
                        )
                        onChange(ArtColor.fromHsv(hsv))
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        update(down.position)
                        drag(down.id) { update(it.position); it.consume() }
                        onDone(ArtColor.fromHsv(hsv))
                    }
                },
        )
        Spacer(Modifier.height(Spacing.m))
        Box(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(14.dp))
                .drawBehind {
                    drawRect(Brush.horizontalGradient(HueStops))
                    drawThumb(Offset(hsv.hue / 360f * size.width, size.height / 2))
                }
                .pointerInput(Unit) {
                    fun update(p: Offset) {
                        hsv = hsv.copy(hue = (p.x / size.width).coerceIn(0f, 1f) * 360f)
                        // Picking a hue on pure grey would show nothing; give it some colour.
                        if (hsv.saturation < 0.05f) hsv = hsv.copy(saturation = 1f)
                        if (hsv.value < 0.05f) hsv = hsv.copy(value = 1f)
                        onChange(ArtColor.fromHsv(hsv))
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        update(down.position)
                        drag(down.id) { update(it.position); it.consume() }
                        onDone(ArtColor.fromHsv(hsv))
                    }
                },
        )
    }
}

private val HueStops = (0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) }

private fun DrawScope.drawThumb(center: Offset) {
    drawCircle(Color.Black.copy(alpha = 0.35f), radius = 11.dp.toPx(), center = center, style = Stroke(1.dp.toPx()))
    drawCircle(Color.White, radius = 9.dp.toPx(), center = center, style = Stroke(3.dp.toPx()))
}

