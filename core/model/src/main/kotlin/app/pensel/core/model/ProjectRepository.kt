package app.pensel.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/** Gallery-level project operations. Always sorted by most recently modified first. */
interface ProjectRepository {
    val projects: Flow<List<ProjectSummary>>
    suspend fun create(name: String): ProjectId
    suspend fun rename(id: ProjectId, name: String)
    suspend fun duplicate(id: ProjectId, copyName: String): ProjectId
    suspend fun delete(id: ProjectId)
    suspend fun get(id: ProjectId): ProjectSummary?
}

/**
 * In-memory implementation: a fake for tests (the app uses the file-backed store in :core:storage).
 * Fully functional, but nothing survives process death.
 */
class InMemoryProjectRepository(
    private val clock: () -> Long = System::currentTimeMillis,
) : ProjectRepository {
    private val state = MutableStateFlow<List<ProjectSummary>>(emptyList())
    override val projects: StateFlow<List<ProjectSummary>> = state.asStateFlow()

    override suspend fun create(name: String): ProjectId {
        val now = clock()
        val id = ProjectId(UUID.randomUUID().toString())
        state.update { sorted(it + ProjectSummary(id, name, now, now, objectCount = 0, layerCount = 1)) }
        return id
    }

    override suspend fun rename(id: ProjectId, name: String) {
        state.update { list -> sorted(list.map { if (it.id == id) it.copy(name = name, modifiedAtMillis = clock()) else it }) }
    }

    override suspend fun duplicate(id: ProjectId, copyName: String): ProjectId {
        val source = state.value.firstOrNull { it.id == id } ?: error("Unknown project $id")
        val now = clock()
        val copy = source.copy(id = ProjectId(UUID.randomUUID().toString()), name = copyName, createdAtMillis = now, modifiedAtMillis = now)
        state.update { sorted(it + copy) }
        return copy.id
    }

    override suspend fun delete(id: ProjectId) {
        state.update { list -> list.filterNot { it.id == id } }
    }

    override suspend fun get(id: ProjectId): ProjectSummary? = state.value.firstOrNull { it.id == id }

    private fun sorted(list: List<ProjectSummary>) = list.sortedByDescending { it.modifiedAtMillis }
}
