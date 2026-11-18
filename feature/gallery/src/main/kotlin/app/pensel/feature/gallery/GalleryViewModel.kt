package app.pensel.feature.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.pensel.core.model.ProjectId
import app.pensel.core.model.ProjectRepository
import app.pensel.core.model.ProjectSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GalleryUiState(
    val loading: Boolean = true,
    val projects: List<ProjectSummary> = emptyList(),
    /** Project hidden while its "deleted – undo" snackbar is showing. */
    val pendingDelete: ProjectSummary? = null,
)

/** @param appScope outlives the ViewModel so a confirmed delete is never lost when the screen goes away. */
class GalleryViewModel(
    private val repository: ProjectRepository,
    private val appScope: CoroutineScope,
) : ViewModel() {
    private val pendingDelete = MutableStateFlow<ProjectSummary?>(null)

    val uiState: StateFlow<GalleryUiState> = combine(repository.projects, pendingDelete) { projects, pending ->
        GalleryUiState(
            loading = false,
            projects = if (pending == null) projects else projects.filterNot { it.id == pending.id },
            pendingDelete = pending,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GalleryUiState())

    fun create(name: String, onCreated: (ProjectId) -> Unit) {
        viewModelScope.launch { onCreated(repository.create(name)) }
    }

    fun rename(id: ProjectId, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { repository.rename(id, trimmed) }
    }

    fun duplicate(id: ProjectId, copyName: String) {
        viewModelScope.launch { repository.duplicate(id, copyName) }
    }

    /** Hides the project immediately; the delete is committed by [commitDelete] unless [undoDelete] is called. */
    fun requestDelete(project: ProjectSummary) {
        commitDelete()
        pendingDelete.value = project
    }

    fun undoDelete() {
        pendingDelete.value = null
    }

    fun commitDelete() {
        val project = pendingDelete.value ?: return
        pendingDelete.update { null }
        appScope.launch { repository.delete(project.id) }
    }

    override fun onCleared() {
        commitDelete()
    }
}
