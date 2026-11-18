package app.pensel

import android.app.Application
import app.pensel.core.model.InMemoryProjectRepository
import app.pensel.core.model.ProjectRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Manual dependency container – the app is small enough that a DI framework would only add build cost. */
class AppContainer {
    /** Work that must outlive any single screen (committing deletes, autosave flushes). */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Phase 6 swaps this for the Room-backed repository in :core:storage.
    val projects: ProjectRepository = InMemoryProjectRepository()
}

class PenselApplication : Application() {
    val container: AppContainer by lazy { AppContainer() }
}
