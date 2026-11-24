package app.pensel.feature.gallery

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import app.pensel.core.designsystem.theme.Targets
import app.pensel.core.designsystem.component.ExpandingPanelState
import app.pensel.core.designsystem.component.ExpandingToolButton
import app.pensel.core.designsystem.component.PanelPlacement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncDisabled
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Surface
import app.pensel.core.designsystem.theme.Radii
import app.pensel.core.designsystem.theme.Spacing
import app.pensel.core.model.ProjectId

/** Sync as the gallery shows it (decision 0010 D6). The app maps its sync manager onto this. */
data class GallerySync(
    val state: State = State.Unavailable,
    val account: String? = null,
    val lastSyncMillis: Long? = null,
    /** Drawings with changes not uploaded yet. */
    val pending: Set<ProjectId> = emptySet(),
    /** Sync needs Pensel Pro (decision 0011): turning it on opens the Pro sheet instead. */
    val locked: Boolean = false,
) {
    enum class State { Unavailable, Off, Syncing, UpToDate, Offline, NeedsConsent, Failed }

    val on: Boolean get() = state != State.Off && state != State.Unavailable
}

enum class SyncAction { TurnOn, SyncNow, TurnOff }

/**
 * The cloud button: it grows into a panel with the sync status and actions, like the theme panel and the canvas
 * toolbar's panels. Needs the gallery's [ExpandingPanelHost].
 */
@Composable
internal fun SyncPanelButton(sync: GallerySync, onAction: (SyncAction) -> Unit, panels: ExpandingPanelState) {
    if (sync.state == GallerySync.State.Unavailable) return
    val (icon, status) = statusOf(sync)
    ExpandingToolButton(
        key = SyncPanelKey,
        state = panels,
        contentDescription = stringResource(R.string.sync_button, status),
        placement = PanelPlacement.Below,
        panelContent = {
            SyncPanel(sync, status) { action ->
                // Turning sync on or off leads elsewhere (Google's consent, the Pro sheet) or is done; "Sync now"
                // keeps the panel open so the status can be watched.
                if (action != SyncAction.SyncNow) panels.close()
                onAction(action)
            }
        },
    ) {
        Icon(icon, contentDescription = null)
    }
}

private object SyncPanelKey

@Composable
private fun SyncPanel(sync: GallerySync, status: String, onAction: (SyncAction) -> Unit) {
    Column(Modifier.width(PanelWidth).padding(Spacing.l)) {
        Text(stringResource(R.string.sync_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(Spacing.xs))
        Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (sync.on && sync.account != null) {
            Text(sync.account, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!sync.on) {
            Text(
                stringResource(R.string.sync_explanation),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.s),
            )
        }
        HorizontalDivider(Modifier.padding(vertical = Spacing.m))
        when {
            !sync.on -> PanelRow(
                icon = if (sync.locked) Icons.Rounded.Lock else Icons.Rounded.Cloud,
                label = R.string.sync_turn_on,
                trailing = { if (sync.locked) ProBadge() },
            ) { onAction(SyncAction.TurnOn) }
            sync.state == GallerySync.State.NeedsConsent -> {
                PanelRow(Icons.Rounded.Cloud, R.string.sync_allow_again) { onAction(SyncAction.TurnOn) }
                PanelRow(Icons.Rounded.SyncDisabled, R.string.sync_turn_off) { onAction(SyncAction.TurnOff) }
            }
            else -> {
                PanelRow(Icons.Rounded.Sync, R.string.sync_now, enabled = sync.state != GallerySync.State.Syncing) { onAction(SyncAction.SyncNow) }
                PanelRow(Icons.Rounded.SyncDisabled, R.string.sync_turn_off) { onAction(SyncAction.TurnOff) }
            }
        }
    }
}

/** One width whatever the status says, so the panel does not change size while it is open. */
private val PanelWidth = 340.dp

/** A small "Pro" label next to things that need Pensel Pro. */
@Composable
private fun ProBadge() {
    Surface(shape = RoundedCornerShape(Radii.s), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Text(
            stringResource(app.pensel.core.designsystem.R.string.pro_badge),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** An action row in the panel, like the canvas ⋯ panel's rows. */
@Composable
private fun PanelRow(icon: ImageVector, label: Int, enabled: Boolean = true, trailing: @Composable () -> Unit = {}, onClick: () -> Unit) {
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
            trailing()
        }
    }
}

@Composable
private fun statusOf(sync: GallerySync): Pair<ImageVector, String> = when (sync.state) {
    GallerySync.State.Unavailable, GallerySync.State.Off -> Icons.Rounded.CloudOff to stringResource(R.string.sync_off)
    GallerySync.State.Syncing -> Icons.Rounded.CloudSync to stringResource(R.string.sync_syncing)
    GallerySync.State.UpToDate -> Icons.Rounded.CloudDone to (
        if (sync.pending.isNotEmpty()) stringResource(R.string.sync_waiting)
        else sync.lastSyncMillis?.let { at ->
            val now = System.currentTimeMillis()
            val ago = if (now - at < DateUtils.MINUTE_IN_MILLIS) stringResource(R.string.sync_just_now)
            else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
            stringResource(R.string.sync_up_to_date_at, ago)
        } ?: stringResource(R.string.sync_up_to_date)
        )
    GallerySync.State.Offline -> Icons.Rounded.CloudOff to stringResource(R.string.sync_offline)
    GallerySync.State.NeedsConsent -> Icons.Rounded.SyncProblem to stringResource(R.string.sync_needs_consent)
    GallerySync.State.Failed -> Icons.Rounded.SyncProblem to stringResource(R.string.sync_failed)
}
