package app.pensel

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.pensel.core.model.ProjectId
import app.pensel.feature.canvas.CanvasRoute
import app.pensel.feature.canvas.CanvasViewModel
import app.pensel.feature.gallery.GalleryRoute
import app.pensel.feature.gallery.GalleryViewModel
import kotlinx.serialization.Serializable

@Serializable
data object GalleryKey : NavKey

@Serializable
data class CanvasKey(val projectId: String) : NavKey

/** @param reopenProject a drawing to open straight away (it was open when the app last stopped). */
@Composable
fun PenselNavigation(container: AppContainer, reopenProject: String?) {
    val backStack = if (reopenProject != null) rememberNavBackStack(GalleryKey, CanvasKey(reopenProject)) else rememberNavBackStack(GalleryKey)
    // Remember which drawing is open, so a crash or a killed process brings the user back to it.
    val top = backStack.lastOrNull()
    LaunchedEffect(top) {
        container.settings.put(AppContainer.KeyOpenProject, (top as? CanvasKey)?.projectId)
    }
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        NavDisplay(
            backStack = backStack,
            onBack = { backStack.removeLastOrNull() },
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider = entryProvider {
                entry<GalleryKey> {
                    val vm = viewModel { GalleryViewModel(container.storage, container.settings, container.appScope) }
                    val backup = rememberGalleryBackup(container)
                    GalleryRoute(
                        vm,
                        onOpenProject = { id -> backStack.add(CanvasKey(id.value)) },
                        onExportDrawing = backup.onExportDrawing,
                        onBackupAction = backup.onBackupAction,
                        backupBusy = backup.busy,
                        backupMessage = backup.message,
                        onBackupMessageShown = backup.onMessageShown,
                    )
                }
                entry<CanvasKey> { key ->
                    val vm = viewModel {
                        CanvasViewModel(
                            ProjectId(key.projectId), container.storage, container.storage, container.settings,
                            container.appScope, container.exporter,
                        )
                    }
                    CanvasRoute(vm, onBack = { backStack.removeLastOrNull() })
                }
            },
        )
    }
}
