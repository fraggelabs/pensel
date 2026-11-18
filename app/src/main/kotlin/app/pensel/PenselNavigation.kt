package app.pensel

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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

@Composable
fun PenselNavigation(container: AppContainer) {
    val backStack = rememberNavBackStack(GalleryKey)
    val appContext = LocalContext.current.applicationContext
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
                    val vm = viewModel { GalleryViewModel(container.projects, container.appScope) }
                    GalleryRoute(vm, onOpenProject = { id -> backStack.add(CanvasKey(id.value)) })
                }
                entry<CanvasKey> { key ->
                    val vm = viewModel {
                        CanvasViewModel(ProjectId(key.projectId), container.projects) { n ->
                            appContext.getString(app.pensel.feature.canvas.R.string.layers_default_name, n)
                        }
                    }
                    CanvasRoute(vm, onBack = { backStack.removeLastOrNull() })
                }
            },
        )
    }
}
