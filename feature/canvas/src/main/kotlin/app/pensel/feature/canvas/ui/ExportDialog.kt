package app.pensel.feature.canvas.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.pensel.core.designsystem.component.ChoiceGroup
import app.pensel.core.designsystem.component.TrackColors
import app.pensel.core.designsystem.theme.Spacing
import app.pensel.core.model.ExportArea
import app.pensel.core.model.ExportFormat
import app.pensel.core.model.ExportOptions
import app.pensel.core.model.ExportPlan
import app.pensel.feature.canvas.R

/**
 * Image export (plan §2.10): format, area, size and transparency, with the exact pixel size of the result.
 * Saves to Pictures/Pensel or hands the image to the share sheet.
 */
@Composable
internal fun ExportDialog(
    options: ExportOptions,
    hasSelection: Boolean,
    plan: ExportPlan?,
    exporting: Boolean,
    onOptions: (ExportOptions) -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    val areas = if (hasSelection) ExportArea.entries else ExportArea.entries - ExportArea.Selection
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_title)) },
        text = {
            Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                SectionLabel(stringResource(R.string.export_area))
                Spacer(Modifier.height(Spacing.s))
                ChoiceGroup(areas, options.area, { onOptions(options.copy(area = it)) }, label = { it.label() })
                Spacer(Modifier.height(Spacing.l))
                SectionLabel(stringResource(R.string.export_format))
                Spacer(Modifier.height(Spacing.s))
                ChoiceGroup(ExportFormat.entries, options.format, { onOptions(options.copy(format = it)) }, label = { it.name.uppercase() })
                Spacer(Modifier.height(Spacing.l))
                SectionLabel(stringResource(R.string.export_size))
                Spacer(Modifier.height(Spacing.s))
                ChoiceGroup(ExportOptions.Scales, options.scale, { onOptions(options.copy(scale = it)) }, label = { "$it×" })
                Spacer(Modifier.height(Spacing.l))
                // The same rounded track as the choice groups above, so label and switch read as one control.
                val pngOnly = options.format == ExportFormat.Png
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = TrackColors.track,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .toggleable(
                                value = options.usesTransparency,
                                enabled = pngOnly,
                                role = Role.Switch,
                                onValueChange = { onOptions(options.copy(transparent = it)) },
                            )
                            .heightIn(min = 52.dp)
                            .padding(start = Spacing.l, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
                    ) {
                        Column(Modifier.weight(1f).padding(end = Spacing.m)) {
                            Text(
                                stringResource(R.string.export_transparent),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (pngOnly) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (!pngOnly) {
                                Text(
                                    stringResource(R.string.export_transparent_png_only),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Switch(checked = options.usesTransparency, onCheckedChange = null, enabled = pngOnly)
                    }
                }
                Spacer(Modifier.height(Spacing.m))
                Text(
                    when {
                        plan == null -> stringResource(R.string.export_nothing)
                        plan.downscaled -> stringResource(R.string.export_pixels_downscaled, plan.width, plan.height)
                        else -> stringResource(R.string.export_pixels, plan.width, plan.height)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (plan?.downscaled == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                if (exporting) CircularProgressIndicator(Modifier.padding(end = Spacing.s).size(20.dp), strokeWidth = 2.dp)
                TextButton(onClick = onShare, enabled = plan != null && !exporting) { Text(stringResource(R.string.export_share)) }
                TextButton(onClick = onSave, enabled = plan != null && !exporting) { Text(stringResource(R.string.export_save)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.export_cancel)) } },
    )
}

@Composable
private fun ExportArea.label(): String = stringResource(
    when (this) {
        ExportArea.Visible -> R.string.export_area_visible
        ExportArea.Selection -> R.string.export_area_selection
        ExportArea.Everything -> R.string.export_area_everything
    },
)
