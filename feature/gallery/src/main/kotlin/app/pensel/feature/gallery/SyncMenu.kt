package app.pensel.feature.gallery

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncDisabled
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

@Composable
internal fun SyncMenuButton(sync: GallerySync, onAction: (SyncAction) -> Unit) {
    if (sync.state == GallerySync.State.Unavailable) return
    var open by remember { mutableStateOf(false) }
    val (icon, status) = statusOf(sync)
    Box {
        IconButton(onClick = { open = true }) {
            Icon(icon, contentDescription = stringResource(R.string.sync_button, status))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = RoundedCornerShape(Radii.m)) {
            Column(Modifier.widthIn(max = 320.dp).padding(horizontal = Spacing.l, vertical = Spacing.s)) {
                Text(stringResource(R.string.sync_title), style = MaterialTheme.typography.titleSmall)
                Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (sync.on && sync.account != null) {
                    Text(sync.account, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!sync.on) {
                    Text(
                        stringResource(R.string.sync_explanation),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Spacing.xs),
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = Spacing.xs))
            when {
                !sync.on -> DropdownMenuItem(
                    text = { Text(stringResource(R.string.sync_turn_on)) },
                    leadingIcon = { Icon(if (sync.locked) Icons.Rounded.Lock else Icons.Rounded.Cloud, null) },
                    trailingIcon = { if (sync.locked) ProBadge() },
                    onClick = { open = false; onAction(SyncAction.TurnOn) },
                )
                sync.state == GallerySync.State.NeedsConsent -> {
                    Item(Icons.Rounded.Cloud, R.string.sync_allow_again) { open = false; onAction(SyncAction.TurnOn) }
                    Item(Icons.Rounded.SyncDisabled, R.string.sync_turn_off) { open = false; onAction(SyncAction.TurnOff) }
                }
                else -> {
                    Item(Icons.Rounded.Sync, R.string.sync_now, enabled = sync.state != GallerySync.State.Syncing) { open = false; onAction(SyncAction.SyncNow) }
                    Item(Icons.Rounded.SyncDisabled, R.string.sync_turn_off) { open = false; onAction(SyncAction.TurnOff) }
                }
            }
        }
    }
}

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

@Composable
private fun Item(icon: ImageVector, label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label)) }, leadingIcon = { Icon(icon, null) }, enabled = enabled, onClick = onClick)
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
