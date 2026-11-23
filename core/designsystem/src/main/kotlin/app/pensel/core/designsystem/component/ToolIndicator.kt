package app.pensel.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity

@Stable
internal class ToolIndicatorState {
    val targets = mutableStateMapOf<Any, LayoutCoordinates>()
    var host: LayoutCoordinates? by mutableStateOf(null)
    /** Corner radius where an item meets the group's edge (see [groupCorners]). */
    var outerCorner: Dp = Radii.xxl - Spacing.s
    /** Items whose shape depends on their place in the group; re-run when the group or the item moves. */
    val shapeListeners = HashMap<Any, () -> Unit>()
    /** The item the indicator sits on now (the open panel's button, else the selected tool), or null. */
    var activeKey: Any? by mutableStateOf(null)
}

/**
 * Corner radii (top-left, top-right, bottom-right, bottom-left, in px) for an item at [r] inside a group of
 * [width] × [height]. Inside the group corners are [inner]; where the item meets the group's edge they become
 * [outer], so the item's shape is concentric with the toolbar around it. Between the two the radius blends with the
 * distance to the edge, which keeps a sliding indicator smooth.
 */
internal fun groupCorners(r: Rect, width: Float, height: Float, inner: Float, outer: Float): FloatArray {
    val half = minOf(r.width, r.height) / 2
    fun corner(dx: Float, dy: Float): Float {
        val d = maxOf(dx, dy).coerceAtLeast(0f)
        val w = (1f - d / inner).coerceIn(0f, 1f)
        return (inner + (outer - inner) * w).coerceIn(0f, half)
    }
    return floatArrayOf(
        corner(r.left, r.top),
        corner(width - r.right, r.top),
        corner(width - r.right, height - r.bottom),
        corner(r.left, height - r.bottom),
    )
}

private val LocalToolIndicator = staticCompositionLocalOf<ToolIndicatorState?> { null }

internal val isInsideToolIndicatorHost: Boolean
    @Composable get() = LocalToolIndicator.current != null

/**
 * Whether the group's indicator sits on [key] right now, i.e. whether the item should use the selection content
 * colour. A selected tool whose indicator an open panel's button borrowed is not highlighted (on a light bar its
 * white icon would vanish). Outside a group this is just [selected].
 */
@Composable
internal fun carriesIndicator(key: Any, selected: Boolean): Boolean {
    val state = LocalToolIndicator.current ?: return selected
    return state.activeKey == key
}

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
    val activeKey = if (selectedKey != null && state.targets[selectedKey] != null) selectedKey else fallbackKey?.takeIf { state.targets[it] != null }
    SideEffect { state.activeKey = activeKey }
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
    state.outerCorner = outerCorner
    val color = SelectionColors.container
    val path = remember { Path() }
    Box(
        modifier
            .onGloballyPositioned {
                state.host = it
                state.shapeListeners.values.forEach { update -> update() }
            }
            .drawBehind {
                val r = rect.value
                if (alpha > 0f && r.width > 0f) {
                    val c = groupCorners(r, size.width, size.height, Radii.m.toPx(), outerCorner.toPx())
                    path.reset()
                    path.addRoundRect(
                        RoundRect(
                            rect = r,
                            topLeft = CornerRadius(c[0]),
                            topRight = CornerRadius(c[1]),
                            bottomRight = CornerRadius(c[2]),
                            bottomLeft = CornerRadius(c[3]),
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
    return this.onGloballyPositioned {
        state.targets[key] = it
        state.shapeListeners[key]?.invoke()
    }
}

/**
 * The shape of the item registered under [key] (with [toolIndicatorTarget]) in the surrounding tool group: the
 * normal rounded square inside the group, the group's own rounding where it meets the ends. Use it for everything
 * that outlines the item – hover, press ripple, clip and the panel morph – so they all match the indicator.
 * Outside a group this is [fallback].
 */
@Composable
fun groupItemShape(key: Any, fallback: Shape = RoundedCornerShape(Radii.m)): Shape {
    val state = LocalToolIndicator.current ?: return fallback
    val density = LocalDensity.current
    var radii by remember(state, key) { mutableStateOf<List<Float>?>(null) }
    DisposableEffect(state, key, density) {
        state.shapeListeners[key] = {
            val host = state.host
            val item = state.targets[key]
            if (host != null && item != null && host.isAttached && item.isAttached) {
                val r = host.localBoundingBoxOf(item)
                val inner = with(density) { Radii.m.toPx() }
                val outer = with(density) { state.outerCorner.toPx() }
                val new = groupCorners(r, host.size.width.toFloat(), host.size.height.toFloat(), inner, outer).toList()
                if (new != radii) radii = new
            }
        }
        state.shapeListeners[key]?.invoke()
        onDispose { state.shapeListeners.remove(key) }
    }
    val r = radii ?: return RoundedCornerShape(Radii.m)
    return remember(r, density) {
        with(density) { RoundedCornerShape(r[0].toDp(), r[1].toDp(), r[2].toDp(), r[3].toDp()) }
    }
}
