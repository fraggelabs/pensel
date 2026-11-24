@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.pensel.core.designsystem.component

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.pensel.core.designsystem.theme.Elevation
import app.pensel.core.designsystem.theme.ChromeMetrics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.remember
import app.pensel.core.designsystem.theme.Radii
import app.pensel.core.designsystem.theme.Targets

/** A floating tonal container for canvas chrome (toolbars, the top bar islands). */
@Composable
fun FloatingChrome(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radii.xxl),
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = Elevation.floatingTonal,
        shadowElevation = Elevation.floatingShadow,
        border = chromeBorder(),
        content = content,
    )
}

/**
 * Hairline around floating chrome and panels. The panels' colour is close to the default paper in the light theme
 * (about 1.07:1) and to the dark paper in the dark theme (about 1.18:1), and a shadow barely shows on dark paper,
 * so the edge is what keeps them apart from the drawing.
 */
@Composable
fun chromeBorder(): BorderStroke = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)


/**
 * A floating toolbar of buttons: the standard container, padding, spacing and shared selection indicator.
 * Buttons inside get their shape from their place in the group ([groupItemShape]) – the indicator, hover and press
 * all follow the bar's rounded ends – so a new button or bar needs no manual shapes or padding.
 *
 * [selectedKey]/[fallbackKey] choose where the indicator sits (see [ToolIndicatorHost]).
 */
@Composable
fun ToolGroup(
    modifier: Modifier = Modifier,
    selectedKey: Any? = null,
    fallbackKey: Any? = null,
    vertical: Boolean = false,
    content: @Composable () -> Unit,
) {
    FloatingChrome(modifier, shape = RoundedCornerShape(ChromeMetrics.corner)) {
        ToolIndicatorHost(
            selectedKey = selectedKey,
            fallbackKey = fallbackKey,
            modifier = Modifier.padding(ChromeMetrics.inset),
            outerCorner = ChromeMetrics.corner - ChromeMetrics.inset,
        ) {
            if (vertical) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(ChromeMetrics.gap),
                ) { content() }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ChromeMetrics.gap),
                ) { content() }
            }
        }
    }
}

/**
 * Tool selector button. The selected state morphs the container: a rounded square that tightens its corners
 * and fills with the secondary container colour, driven by the expressive spatial spring.
 */
@Composable
fun ToolToggle(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    indicatorKey: Any = label,
) {
    val haptics = LocalHapticFeedback.current
    // Inside a ToolIndicatorHost the host draws one travelling indicator; the button itself stays transparent.
    val sharedIndicator = isInsideToolIndicatorHost
    val corner by animateDpAsState(
        targetValue = if (selected || sharedIndicator) Radii.m else Targets.tool / 2,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "toolCorner",
    )
    val container by animateColorAsState(
        targetValue = if (selected && !sharedIndicator) SelectionColors.container else Color.Transparent,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "toolContainer",
    )
    val highlighted = carriesIndicator(indicatorKey, selected)
    val content by animateColorAsState(
        targetValue = if (highlighted) SelectionColors.content else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "toolContent",
    )
    WithTooltip(label) {
        Surface(
            onClick = {
                if (!selected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onClick()
            },
            // In a group the shape comes from the button's place in it, so hover and ripple match the indicator.
            shape = if (sharedIndicator) groupItemShape(indicatorKey) else RoundedCornerShape(corner),
            color = container,
            contentColor = content,
            modifier = modifier
                .toolIndicatorTarget(indicatorKey)
                .size(Targets.tool)
                .semantics {
                    role = Role.RadioButton
                    this.selected = selected
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(Targets.toolIcon))
            }
        }
    }
}

/** Plain icon action for chrome (undo, layers, …). */
@Composable
fun ChromeIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = Targets.minimum,
) {
    // Inside a tool group the button takes its shape from its place there (round where it meets the bar's end).
    val inGroup = isInsideToolIndicatorHost
    val itemKey = remember { Any() }
    val shape = if (inGroup) groupItemShape(itemKey, RoundedCornerShape(size / 2)) else RoundedCornerShape(size / 2)
    val target = if (inGroup) Modifier.toolIndicatorTarget(itemKey) else Modifier
    WithTooltip(label) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = shape,
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = modifier.then(target).size(size),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** Tooltips matter for keyboard/mouse and stylus-hover users on tablets. */
@Composable
fun WithTooltip(label: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
        content = content,
    )
}

/**
 * Layout classes from the window size, not the device type (works for split screen and resizable windows). A window
 * that is wide but short (a phone in landscape) is Compact too: the vertical tool rail needs about 560 dp of height.
 */
enum class LayoutClass { Compact, Medium, Expanded }

@Composable
fun AdaptiveBox(modifier: Modifier = Modifier, content: @Composable BoxScope.(LayoutClass) -> Unit) {
    BoxWithConstraints(modifier) {
        val layoutClass = when {
            maxWidth < 600.dp || maxHeight < 560.dp -> LayoutClass.Compact
            maxWidth < 840.dp -> LayoutClass.Medium
            else -> LayoutClass.Expanded
        }
        content(layoutClass)
    }
}
