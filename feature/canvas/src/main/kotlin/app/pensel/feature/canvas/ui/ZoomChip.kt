package app.pensel.feature.canvas.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.pensel.core.designsystem.component.FloatingChrome
import app.pensel.core.designsystem.theme.Spacing
import app.pensel.core.engine.ViewInfo
import app.pensel.feature.canvas.R

/**
 * Zoom indicator. Shows the zoom and, when the page is turned, a needle pointing to the page's "up".
 * Tap: back to 100 % and upright, or – if already there – show the whole drawing.
 */
@Composable
internal fun ZoomChip(info: ViewInfo, onReset: () -> Unit, onFit: () -> Unit, modifier: Modifier = Modifier) {
    val atHome = info.zoomPercent == 100 && info.rotationDegrees == 0
    val description = stringResource(R.string.zoom_indicator, info.zoomPercent, info.rotationDegrees)
    FloatingChrome(modifier) {
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = if (atHome) onFit else onReset)
                .semantics(mergeDescendants = true) { contentDescription = description }
                .padding(horizontal = Spacing.l),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(
                visible = info.rotationDegrees != 0,
                enter = fadeIn() + expandHorizontally(),
                exit = fadeOut() + shrinkHorizontally(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Navigation,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = info.rotationDegrees.toFloat() },
                    )
                    Spacer(Modifier.width(Spacing.xs))
                }
            }
            Text(
                "${info.zoomPercent} %",
                // Tabular figures so the chip does not wobble while zooming.
                style = MaterialTheme.typography.labelLarge.merge(TextStyle(fontFeatureSettings = "tnum")),
            )
        }
    }
}
