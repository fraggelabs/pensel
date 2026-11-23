package app.pensel.feature.canvas.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LineWeight
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.pensel.core.designsystem.component.ChromeIconButton
import app.pensel.core.designsystem.component.ExpandingPanelState
import app.pensel.core.designsystem.component.ExpandingToolButton
import app.pensel.core.designsystem.component.ToolGroup
import app.pensel.core.designsystem.theme.ChromeMetrics
import app.pensel.core.designsystem.theme.Targets
import app.pensel.core.designsystem.component.PanelPlacement
import app.pensel.core.designsystem.theme.Spacing
import app.pensel.core.engine.SelectionInfo
import app.pensel.core.model.ArtColor
import app.pensel.feature.canvas.R
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

private enum class SelectionPanel { Color, Width }

/**
 * Contextual actions for the current selection, floating just above it (or below when there is no room above).
 * Hidden while the selection is being dragged so it never covers what is being moved.
 */
@Composable
internal fun SelectionBar(
    selection: SelectionInfo?,
    panels: ExpandingPanelState,
    color: ArtColor,
    recentColors: List<ArtColor>,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onColor: (ArtColor) -> Unit,
    onWidth: (Float) -> Unit,
    onWidthDone: () -> Unit,
) {
    // Keep the last position while the bar fades out.
    val last = remember { arrayOfNulls<SelectionInfo>(1) }
    if (selection != null) last[0] = selection
    val visible = selection != null && !selection.transforming
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val insets = WindowInsets.safeDrawing
    val gap = with(density) { (Spacing.l + 28.dp).roundToPx() } // clears the rotation handle above the frame
    val margin = with(density) { Spacing.chromeInset.roundToPx() }
    // Above the selection when it fits, otherwise below. Decided here (not during layout) from the bar's known height.
    val barHeight = with(density) { BarHeight.roundToPx() }
    val safeTop = insets.getTop(density) + margin
    val below = selection != null && selection.top - gap - barHeight < safeTop

    Layout(
        content = {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) + scaleIn(MaterialTheme.motionScheme.fastSpatialSpec(), initialScale = 0.9f),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + scaleOut(targetScale = 0.9f),
            ) {
                val placement = if (below) PanelPlacement.Below else PanelPlacement.Above
                // A standard tool group: same padding as every bar, and an open panel's button carries the indicator.
                ToolGroup(selectedKey = panels.openKey) {
                    ChromeIconButton(Icons.Rounded.ContentCopy, stringResource(R.string.selection_duplicate), onClick = onDuplicate, size = Targets.tool)
                    ExpandingToolButton(
                        key = SelectionPanel.Color,
                        state = panels,
                        contentDescription = stringResource(R.string.selection_color),
                        placement = placement,
                        panelContent = { ColorPanel(color, recentColors, onSelect = { onColor(it); panels.close() }) },
                    ) { Icon(Icons.Rounded.Palette, contentDescription = null, modifier = Modifier.size(22.dp)) }
                    ExpandingToolButton(
                        key = SelectionPanel.Width,
                        state = panels,
                        contentDescription = stringResource(R.string.selection_width),
                        placement = placement,
                        panelMaxWidth = 320.dp,
                        panelContent = { WidthPanel(onWidth, onWidthDone) },
                    ) { Icon(Icons.Rounded.LineWeight, contentDescription = null, modifier = Modifier.size(22.dp)) }
                    ChromeIconButton(Icons.Rounded.Delete, stringResource(R.string.selection_delete), onClick = onDelete, size = Targets.tool)
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        // Nothing to place once the bar has faded out (AnimatedVisibility drops its content).
        val placeable = measurables.firstOrNull()?.measure(constraints.copy(minWidth = 0, minHeight = 0))
            ?: return@Layout layout(constraints.maxWidth, constraints.maxHeight) {}
        layout(constraints.maxWidth, constraints.maxHeight) {
            val s = selection ?: last[0] ?: return@layout
            val left = insets.getLeft(density, layoutDirection) + margin
            val right = constraints.maxWidth - insets.getRight(density, layoutDirection) - margin
            val top = insets.getTop(density) + margin
            val bottom = constraints.maxHeight - insets.getBottom(density) - margin
            val w = placeable.width; val h = placeable.height
            val x = ((s.left + s.right) / 2 - w / 2f).roundToInt().coerceIn(left, (right - w).coerceAtLeast(left))
            val y = when {
                !below -> (s.top - gap - h).roundToInt().coerceAtLeast(top)
                else -> (s.bottom + gap).roundToInt().coerceAtMost((bottom - h).coerceAtLeast(top))
            }
            placeable.place(x, y)
        }
    }
}

/** Width relative to the selection's current width: ¼× … 4×, logarithmic so 1× sits in the middle. */
@Composable
private fun WidthPanel(onWidth: (Float) -> Unit, onDone: () -> Unit) {
    var slider by remember { mutableFloatStateOf(0.5f) }
    // One slider session = one undo step; it ends when the panel closes.
    DisposableEffect(Unit) { onDispose(onDone) }
    val factor = exp(ln(MinFactor) + slider * (ln(MaxFactor) - ln(MinFactor)))
    Column(Modifier.padding(Spacing.l)) {
        Text(stringResource(R.string.selection_width), style = MaterialTheme.typography.titleMedium)
        Text(
            "%.2f×".format(factor),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.s),
        )
        Slider(
            value = slider,
            onValueChange = { slider = it; onWidth(exp(ln(MinFactor) + it * (ln(MaxFactor) - ln(MinFactor)))) },
        )
    }
}

private val BarHeight = Targets.tool + ChromeMetrics.inset * 2
private const val MinFactor = 0.25f
private const val MaxFactor = 4f
