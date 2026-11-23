package app.pensel.core.designsystem.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 4 dp spacing scale. Use these instead of literal dp values in layouts. */
@Immutable
object Spacing {
    val xxs: Dp = 2.dp
    val xs: Dp = 4.dp
    val s: Dp = 8.dp
    val m: Dp = 12.dp
    val l: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
    val xxxl: Dp = 48.dp

    /** Distance between floating chrome and the window edge / safe area. */
    val chromeInset: Dp = 12.dp
}

/** Corner radii. Expressive UI uses larger, softer radii on floating surfaces. */
@Immutable
object Radii {
    val xs: Dp = 8.dp
    val s: Dp = 12.dp
    val m: Dp = 16.dp
    val l: Dp = 20.dp
    val xl: Dp = 28.dp
    val xxl: Dp = 36.dp
}

/**
 * Floating toolbars: corner radius, the padding between the bar and its buttons, and the gap between buttons.
 * Every bar uses these (through ToolGroup), so the selection indicator and button shapes line up everywhere.
 */
@Immutable
object ChromeMetrics {
    val corner: Dp = Radii.xxl
    val inset: Dp = Spacing.s
    val gap: Dp = Spacing.xxs
}

/** Tonal elevation (surface tint) and shadow elevation for floating chrome. Keep shadows subtle. */
@Immutable
object Elevation {
    val flat: Dp = 0.dp
    val raisedTonal: Dp = 1.dp
    val floatingTonal: Dp = 3.dp
    val floatingShadow: Dp = 6.dp
    val panelShadow: Dp = 10.dp
}

/** Touch-target sizes. Toolbars use the larger target for comfortable stylus + finger use. */
@Immutable
object Targets {
    val minimum: Dp = 48.dp
    val tool: Dp = 52.dp
    val toolIcon: Dp = 26.dp
}

internal val PenselShapes = Shapes(
    extraSmall = RoundedCornerShape(Radii.xs),
    small = RoundedCornerShape(Radii.s),
    medium = RoundedCornerShape(Radii.m),
    large = RoundedCornerShape(Radii.l),
    extraLarge = RoundedCornerShape(Radii.xl),
)

/** True when the user turned animations off (animator duration scale = 0) – motion falls back to fades. */
val LocalReducedMotion = staticCompositionLocalOf { false }
