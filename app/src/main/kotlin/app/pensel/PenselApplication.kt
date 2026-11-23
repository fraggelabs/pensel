package app.pensel

import android.app.Application
import android.content.Context
import app.pensel.core.storage.AppSettings
import app.pensel.core.storage.ProjectStorage
import app.pensel.feature.canvas.export.ImageExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Manual dependency container – the app is small enough that a DI framework would only add build cost. */
class AppContainer(context: Context) {
    /** Work that must outlive any single screen (final saves, thumbnails, committing deletes). */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Drawings on disk: the gallery list and the project files (plan §2.9). */
    val storage = ProjectStorage(context, appScope)
    val settings = AppSettings(context)
    val exporter = ImageExporter(context)

    companion object {
        /** The drawing that was open when the app last stopped, so a crash or kill reopens it (plan §2.9). */
        const val KeyOpenProject = "open_project"
    }
}

class PenselApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
