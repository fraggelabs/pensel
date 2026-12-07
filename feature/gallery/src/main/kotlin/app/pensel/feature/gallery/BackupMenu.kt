package app.pensel.feature.gallery

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.pensel.core.designsystem.component.ExpandingPanelState
import app.pensel.core.designsystem.component.ExpandingToolButton
import app.pensel.core.designsystem.component.PanelPlacement
import app.pensel.core.designsystem.theme.Radii
import app.pensel.core.designsystem.theme.Spacing
import app.pensel.core.designsystem.theme.Targets

enum class BackupAction { ImportDrawing, ExportBackup, ImportBackup }

/**
 * The import & backup button: grows into a fixed-width panel like the gallery's sort and theme panels.
 * Uses Android's system file picker (SAF) so users can store and load editable `.pensel` drawings or `.zip`
 * backups anywhere on the device or in any cloud provider (e.g. Google Drive, Nextcloud) without permissions.
 */
@Composable
internal fun BackupPanelButton(
    hasProjects: Boolean,
    busy: Boolean,
    onAction: (BackupAction) -> Unit,
    panels: ExpandingPanelState,
) {
    ExpandingToolButton(
        key = BackupPanelKey,
        state = panels,
        contentDescription = stringResource(R.string.backup_button),
        placement = PanelPlacement.Below,
        panelContent = {
            BackupPanel(hasProjects = hasProjects, busy = busy) { action ->
                panels.close()
                onAction(action)
            }
        },
    ) {
        Icon(Icons.Rounded.FolderOpen, contentDescription = null)
    }
}

private object BackupPanelKey

@Composable
private fun BackupPanel(hasProjects: Boolean, busy: Boolean, onAction: (BackupAction) -> Unit) {
    Column(Modifier.width(PanelWidth).padding(Spacing.l)) {
        Text(stringResource(R.string.backup_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(Spacing.xs))
        Text(
            stringResource(R.string.backup_explanation),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(Modifier.padding(vertical = Spacing.m))
        BackupRow(Icons.Rounded.FileOpen, R.string.backup_import_drawing, enabled = !busy) {
            onAction(BackupAction.ImportDrawing)
        }
        BackupRow(Icons.Rounded.Archive, R.string.backup_export_all, enabled = hasProjects && !busy) {
            onAction(BackupAction.ExportBackup)
        }
        BackupRow(Icons.Rounded.Unarchive, R.string.backup_import_all, enabled = !busy) {
            onAction(BackupAction.ImportBackup)
        }
    }
}

private val PanelWidth = 340.dp

@Composable
private fun BackupRow(icon: ImageVector, label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(Radii.m),
        color = Color.Transparent,
        contentColor = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.heightIn(min = Targets.minimum).padding(horizontal = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.width(Spacing.m))
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        }
    }
}
