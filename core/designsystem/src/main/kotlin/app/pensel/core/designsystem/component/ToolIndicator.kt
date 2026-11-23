package app.pensel.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Rect.Companion.Zero
import androidx.compose.animation.core.VectorConverter
import app.pensel.core.designsystem.theme.LocalReducedMotion
import app.pensel.core.designsystem.theme.Radii
import app.pensel.core.designsystem.theme.Spacing
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp

@Stable
internal class ToolIndicatorState {
    val targets = mutableStateMapOf<Any, LayoutCoordinates>()
    var host: LayoutCoordinates? by mutableStateOf(null)
}

private val LocalToolIndicator = staticCompositionLocalOf<ToolIndicatorState?> { null }

internal val isInsideToolIndicatorHost: Boolean
    @Composable get() = LocalToolIndicator.current != null

/**
 * Draws ONE selection indicator behind a group of tools and springs it from the previous tool to the new one.
 * Compared with every button fading its own background, this reads as a single object travelling – no flicker.
 *
 * [selectedKey] is shown if it is in this group, otherwise [fallbackKey] (so an open panel's button can borrow the
 * indicator and hand it back to the selected tool when it closes).
 *
 * Where the indicator touches the group's edge, its corners follow the surrounding toolbar: [outerCorner] is the
 * toolbar's corner radius minus the padding around this host, so the two curves stay concentric. Between tools the
 * corners are the normal, smaller radius, and they blend while the indicator slides.
 */
@Composable
fun ToolIndicatorHost(
    selectedKey: Any?,
    modifier: Modifier = Modifier,
    fallbackKey: Any? = null,
    outerCorner: Dp = Radii.xxl - Spacing.s,
    content: @Composable () -> Unit,
) {
    val state = remember { ToolIndicatorState() }
    val host = state.host
    val targetCoords = selectedKey?.let { state.targets[it] } ?: fallbackKey?.let { state.targets[it] }
    val target: Rect? = if (host != null && targetCoords != null && host.isAttached && targetCoords.isAttached) {
        host.localBoundingBoxOf(targetCoords)
    } else null

    val rect = remember { Animatable(Zero, Rect.VectorConverter) }
    var placed by remember { mutableStateOf(false) }
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Rect>()
    val reducedMotion = LocalReducedMotion.current
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        if (!placed || reducedMotion) {
            rect.snapTo(target)
            placed = true
        } else {
            rect.animateTo(target, spec)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (target != null) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "indicatorAlpha",
    )
    val color = SelectionColors.container
    val path = remember { Path() }
    Box(
        modifier
            .onGloballyPositioned { state.host = it }
            .drawBehind {
                val r = rect.value
                if (alpha > 0f && r.width > 0f) {
                    val inner = Radii.m.toPx()
                    val outer = outerCorner.toPx()
                    val half = minOf(r.width, r.height) / 2
                    // How far each corner is from the matching corner of the group; 0 = right in it.
                    fun corner(dx: Float, dy: Float): CornerRadius {
                        val d = maxOf(dx, dy).coerceAtLeast(0f)
                        val w = (1f - d / inner).coerceIn(0f, 1f)
                        val radius = (inner + (outer - inner) * w).coerceAtMost(half)
                        return CornerRadius(radius)
                    }
                    path.reset()
                    path.addRoundRect(
                        RoundRect(
                            rect = r,
                            topLeft = corner(r.left, r.top),
                            topRight = corner(size.width - r.right, r.top),
                            bottomRight = corner(size.width - r.right, size.height - r.bottom),
                            bottomLeft = corner(r.left, size.height - r.bottom),
                        ),
                    )
                    drawPath(path, color = color, alpha = alpha)
                }
            },
    ) {
        CompositionLocalProvider(LocalToolIndicator provides state, content = content)
    }
}

/** The one selection colour of the app: whatever is selected, open or active uses it. */
object SelectionColors {
    val container: Color @Composable get() = MaterialTheme.colorScheme.primary
    val content: Color @Composable get() = MaterialTheme.colorScheme.onPrimary
}

/** Registers this element as a possible indicator position under [key]. No-op outside a [ToolIndicatorHost]. */
@Composable
fun Modifier.toolIndicatorTarget(key: Any): Modifier {
    val state = LocalToolIndicator.current ?: return this
    DisposableEffect(state, key) { onDispose { state.targets.remove(key) } }
    return this.onGloballyPositioned { state.targets[key] = it }
}
