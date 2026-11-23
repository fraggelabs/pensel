@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3ExpressiveApi::class)

package app.pensel.core.designsystem.component

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.pensel.core.designsystem.theme.Elevation
import app.pensel.core.designsystem.theme.LocalReducedMotion
import app.pensel.core.designsystem.theme.Radii
import app.pensel.core.designsystem.theme.Spacing
import app.pensel.core.designsystem.theme.Targets
import kotlinx.coroutines.CancellationException

/** Where a panel grows relative to the button that owns it. */
enum class PanelPlacement { End, Start, Above, Below }

/**
 * Which panel (if any) is open. Only one contextual panel is open at a time – opening another closes the first.
 */
@Stable
class ExpandingPanelState {
    var openKey: Any? by mutableStateOf(null)
        private set

    internal val panels = mutableStateMapOf<Any, PanelSpec>()

    fun open(key: Any) { openKey = key }
    fun close() { openKey = null }
    fun toggle(key: Any) { openKey = if (openKey == key) null else key }
    fun isOpen(key: Any): Boolean = openKey == key
}

internal class PanelSpec(
    val anchorInRoot: Rect,
    val placement: PanelPlacement,
    val maxWidth: Dp,
    val content: @Composable () -> Unit,
)

private class PanelHost(val state: ExpandingPanelState, val sharedScope: SharedTransitionScope)

private val LocalPanelHost = staticCompositionLocalOf<PanelHost?> { null }

/**
 * Hosts expanding panels. Put this at the root of a screen; place [ExpandingToolButton]s anywhere inside.
 *
 * The button and its panel are one continuous surface: on open, the button's bounds and corners spring out
 * into the panel (shared bounds), and the motion reverses back into the button on close. Predictive back
 * shrinks the panel with the gesture.
 */
@Composable
fun ExpandingPanelHost(
    state: ExpandingPanelState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var hostOrigin by remember { mutableStateOf(Offset.Zero) }
    SharedTransitionLayout(modifier.onGloballyPositioned { hostOrigin = it.positionInRoot() }) {
        val host = remember(state, this) { PanelHost(state, this) }
        CompositionLocalProvider(LocalPanelHost provides host) {
            Box(Modifier.fillMaxSize()) {
                content()

                val openKey = state.openKey
                var backProgress by remember { mutableFloatStateOf(0f) }
                PredictiveBackHandler(enabled = openKey != null) { events ->
                    try {
                        events.collect { backProgress = it.progress }
                        state.close()
                    } catch (e: CancellationException) {
                        // gesture cancelled – panel springs back
                    } finally {
                        backProgress = 0f
                    }
                }

                if (openKey != null) {
                    // Tap anywhere outside the panel closes it (and does not reach the canvas).
                    Box(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false).consume()
                                    state.close()
                                }
                            },
                    )
                }

                val boundsSpec = MaterialTheme.motionScheme.fastSpatialSpec<Rect>()
                val fadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                val boundsTransform = remember(boundsSpec) { BoundsTransform { _, _ -> boundsSpec } }
                val shape = RoundedCornerShape(Radii.xl)

                for ((key, spec) in state.panels) {
                    AnimatedVisibility(
                        visible = openKey == key,
                        enter = fadeIn(fadeSpec),
                        exit = fadeOut(fadeSpec),
                    ) {
                        PanelLayout(anchor = spec.anchorInRoot.translate(-hostOrigin), placement = spec.placement, maxWidth = spec.maxWidth) {
                            Surface(
                                shape = shape,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                tonalElevation = Elevation.floatingTonal,
                                shadowElevation = Elevation.panelShadow,
                                modifier = Modifier
                                    .graphicsLayer {
                                        val s = 1f - 0.08f * backProgress
                                        scaleX = s
                                        scaleY = s
                                        transformOrigin = spec.placement.transformOrigin()
                                    }
                                    .then(
                                        with(this@SharedTransitionLayout) {
                                            Modifier.sharedBounds(
                                                sharedContentState = rememberSharedContentState(key),
                                                animatedVisibilityScope = this@AnimatedVisibility,
                                                boundsTransform = boundsTransform,
                                                clipInOverlayDuringTransition = OverlayClip(shape),
                                            )
                                        },
                                    ),
                            ) {
                                // Lay content out at its final size so it does not reflow while the container grows.
                                Box(with(this@SharedTransitionLayout) { Modifier.skipToLookaheadSize() }) {
                                    spec.content()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun PanelPlacement.transformOrigin() = when (this) {
    PanelPlacement.End -> TransformOrigin(0f, 0.5f)
    PanelPlacement.Start -> TransformOrigin(1f, 0.5f)
    PanelPlacement.Above -> TransformOrigin(0.5f, 1f)
    PanelPlacement.Below -> TransformOrigin(0.5f, 0f)
}

/** Positions the panel next to its anchor, clamped inside the safe drawing area. */
@Composable
private fun PanelLayout(anchor: Rect, placement: PanelPlacement, maxWidth: Dp, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val insets = WindowInsets.safeDrawing
    Layout(content = content, modifier = Modifier.fillMaxSize()) { measurables, constraints ->
        val margin = Spacing.chromeInset.roundToPx()
        val gap = Spacing.xl.roundToPx() // clears the toolbar container around the button
        val left = insets.getLeft(density, layoutDirection) + margin
        val top = insets.getTop(density) + margin
        val right = constraints.maxWidth - insets.getRight(density, layoutDirection) - margin
        val bottom = constraints.maxHeight - insets.getBottom(density) - margin
        val availableW = (right - left).coerceAtLeast(0)
        val availableH = (bottom - top).coerceAtLeast(0)
        val placeable = measurables.first().measure(
            Constraints(maxWidth = minOf(maxWidth.roundToPx(), availableW), maxHeight = availableH),
        )
        val w = placeable.width
        val h = placeable.height
        val (x, y) = when (placement) {
            PanelPlacement.End -> (anchor.right.toInt() + gap) to anchor.top.toInt()
            PanelPlacement.Start -> (anchor.left.toInt() - gap - w) to anchor.top.toInt()
            PanelPlacement.Above -> (anchor.center.x.toInt() - w / 2) to (anchor.top.toInt() - gap - h)
            PanelPlacement.Below -> (anchor.center.x.toInt() - w / 2) to (anchor.bottom.toInt() + gap)
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable.place(
                x.coerceIn(left, (right - w).coerceAtLeast(left)),
                y.coerceIn(top, (bottom - h).coerceAtLeast(top)),
            )
        }
    }
}

/**
 * A toolbar button that owns an expanding panel. While the panel is open the button's surface *becomes* the
 * panel; its slot in the toolbar keeps its size so nothing around it shifts.
 *
 * With [onSelect] it behaves as a tool: the first tap selects the tool (and does not open anything), a tap on the
 * already selected tool opens its settings, and a long press selects and opens at once. [indicatorKey] lets a
 * surrounding [ToolIndicatorHost] slide its selection indicator to this button.
 */
@Composable
fun ExpandingToolButton(
    key: Any,
    state: ExpandingPanelState,
    contentDescription: String,
    placement: PanelPlacement,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onSelect: (() -> Unit)? = null,
    indicatorKey: Any? = null,
    panelMaxWidth: Dp = 360.dp,
    panelContent: @Composable () -> Unit,
    icon: @Composable () -> Unit,
) {
    val host = checkNotNull(LocalPanelHost.current) { "ExpandingToolButton must be inside ExpandingPanelHost" }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    val haptics = LocalHapticFeedback.current
    val reducedMotion = LocalReducedMotion.current

    SideEffect { state.panels[key] = PanelSpec(anchor, placement, panelMaxWidth, panelContent) }
    DisposableEffect(key) { onDispose { state.panels.remove(key) } }

    val open = state.isOpen(key)
    val showOwnSelection = selected && !isInsideToolIndicatorHost
    Box(
        modifier
            // Every expanding button can carry the group's travelling indicator while its panel is open.
            .toolIndicatorTarget(indicatorKey ?: key)
            .size(Targets.tool)
            .onGloballyPositioned { anchor = it.boundsInRoot() }
            .semantics {
                this.contentDescription = contentDescription
                role = if (onSelect != null) Role.RadioButton else Role.Button
                this.selected = selected
                stateDescription = if (open) "expanded" else "collapsed"
            },
        contentAlignment = Alignment.Center,
    ) {
        val boundsSpec = MaterialTheme.motionScheme.fastSpatialSpec<Rect>()
        val boundsTransform = remember(boundsSpec) { BoundsTransform { _, _ -> boundsSpec } }
        val fade = if (reducedMotion) spring<Float>(stiffness = Spring.StiffnessHigh) else MaterialTheme.motionScheme.fastEffectsSpec()
        // Placeholder, button, clip and panel morph share one shape, which follows the button's place in its group.
        val shape = groupItemShape(indicatorKey ?: key)
        // While the panel is out, the button's own surface *is* the panel. Keep the icon in its slot, highlighted, so
        // the toolbar does not show a hole and it stays clear which button the panel belongs to.
        AnimatedVisibility(visible = open, enter = fadeIn(fade), exit = fadeOut(fade)) {
            // Inside a toolbar group the travelling indicator moves here and paints the background (see the host).
            val onIndicator = isInsideToolIndicatorHost
            Surface(
                shape = shape,
                color = when {
                    onIndicator -> Color.Transparent // the travelling indicator already paints the background
                    else -> SelectionColors.container
                },
                contentColor = SelectionColors.content,
                modifier = Modifier.size(Targets.tool),
            ) {
                Box(contentAlignment = Alignment.Center) { icon() }
            }
        }
        AnimatedVisibility(visible = !open, enter = fadeIn(fade), exit = fadeOut(fade)) {
            Surface(
                shape = shape,
                color = if (showOwnSelection) SelectionColors.container else Color.Transparent,
                contentColor = if (carriesIndicator(indicatorKey ?: key, selected)) SelectionColors.content else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = with(host.sharedScope) {
                    Modifier
                        .size(Targets.tool)
                        .sharedBounds(
                            sharedContentState = rememberSharedContentState(key),
                            animatedVisibilityScope = this@AnimatedVisibility,
                            boundsTransform = boundsTransform,
                            clipInOverlayDuringTransition = OverlayClip(shape),
                        )
                        .clip(shape)
                        .combinedClickable(
                            role = if (onSelect != null) Role.RadioButton else Role.Button,
                            onLongClick = if (onSelect == null) null else {
                                {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (!selected) onSelect()
                                    state.open(key)
                                }
                            },
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                if (onSelect != null && !selected) onSelect() else state.toggle(key)
                            },
                        )
                },
            ) {
                Box(contentAlignment = Alignment.Center) { icon() }
            }
        }
    }
}
