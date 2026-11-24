package app.pensel

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.pensel.core.sync.SyncStatus
import app.pensel.core.designsystem.theme.LocalPro
import app.pensel.feature.gallery.GallerySync
import app.pensel.feature.gallery.R as GalleryR
import app.pensel.feature.gallery.SyncAction
import kotlinx.coroutines.launch

class GallerySyncBinding(val state: GallerySync, val onAction: (SyncAction) -> Unit)

/** The sync manager as the gallery sees it, plus the Google consent screen when sync is turned on. */
@Composable
fun rememberGallerySync(container: AppContainer): GallerySyncBinding {
    val manager = container.syncManager
    val status by manager.status.collectAsState()
    val account by manager.account.collectAsState()
    val records by container.storage.syncRecords.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val declined = stringResource(GalleryR.string.sync_declined)
    val pro = LocalPro.current

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        scope.launch {
            if (!manager.finishEnable(result.data)) Toast.makeText(context, declined, Toast.LENGTH_SHORT).show()
        }
    }

    val state = GallerySync(
        state = when (status) {
            SyncStatus.Off -> GallerySync.State.Off
            SyncStatus.Syncing -> GallerySync.State.Syncing
            is SyncStatus.UpToDate -> GallerySync.State.UpToDate
            SyncStatus.Offline -> GallerySync.State.Offline
            SyncStatus.NeedsConsent -> GallerySync.State.NeedsConsent
            is SyncStatus.Failed -> GallerySync.State.Failed
        },
        account = account,
        lastSyncMillis = (status as? SyncStatus.UpToDate)?.atMillis,
        pending = records.values.filter { it.pending && it.deletedAt == null }.mapTo(HashSet()) { it.id },
        locked = !pro.unlocked,
    )
    return GallerySyncBinding(state) { action ->
        when (action) {
            SyncAction.TurnOn -> if (!pro.unlocked) pro.onUnlock() else scope.launch {
                try {
                    manager.beginEnable()?.let { consent.launch(IntentSenderRequest.Builder(it).build()) }
                } catch (e: Exception) {
                    android.util.Log.w("PenselSync", "could not start sign-in", e)
                    Toast.makeText(context, declined, Toast.LENGTH_SHORT).show()
                }
            }
            SyncAction.SyncNow -> manager.syncNow()
            SyncAction.TurnOff -> manager.disable()
        }
    }
}
