package app.pensel.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pensel.core.designsystem.theme.Radii
import app.pensel.core.designsystem.theme.Spacing

private val OptionHeight = 44.dp
private val TrackInset = Spacing.xs

/**
 * A single choice among a few options: a rounded track with the same travelling selection indicator as the tool
 * palette. The indicator sits [TrackInset] inside the track and its outer corners follow the track's round ends,
 * so choices, tools and menus all look like one family.
 */
@Composable
fun <T : Any> ChoiceGroup(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
) {
    val trackShape = RoundedCornerShape(OptionHeight / 2 + TrackInset)
    Surface(shape = trackShape, color = TrackColors.track, modifier = modifier.fillMaxWidth()) {
        ToolIndicatorHost(
            selectedKey = selected,
            modifier = Modifier.padding(TrackInset),
            // Track radius minus the inset: the indicator's ends are half-circles inside the track's.
            outerCorner = OptionHeight / 2,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                options.forEach { option ->
                    val isSelected = option == selected
                    val content by animateColorAsState(
                        targetValue = if (isSelected) SelectionColors.content else MaterialTheme.colorScheme.onSurface,
                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        label = "choiceContent",
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(OptionHeight)
                            .toolIndicatorTarget(option)
                            .clip(groupItemShape(option))
                            .clickable(role = Role.RadioButton) { onSelect(option) }
                            .semantics { this.selected = isSelected },
                    ) {
                        Text(
                            label(option),
                            style = MaterialTheme.typography.labelLarge,
                            color = content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = Spacing.xs),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Background of choice tracks and setting rows inside panels. In dark theme the highest surface tone stands out
 * clearly; in light theme the surface tones are only a few percent apart, so the track is a light grey wash of the
 * text colour instead, which reads as a recessed well on any light panel or dialog.
 */
object TrackColors {
    val track: Color
        @Composable get() {
            val scheme = MaterialTheme.colorScheme
            return if (scheme.surface.luminance() > 0.5f) {
                scheme.onSurface.copy(alpha = 0.08f).compositeOver(scheme.surfaceContainer)
            } else {
                scheme.surfaceContainerHighest
            }
        }
}
