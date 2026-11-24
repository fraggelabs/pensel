package app.pensel

import android.app.Application
import android.content.Context
import app.pensel.core.storage.AppSettings
import app.pensel.core.storage.ProjectStorage
import app.pensel.core.engine.SketchSessions
import app.pensel.core.sync.SyncHost
import app.pensel.core.sync.SyncManager
import app.pensel.feature.canvas.export.ImageExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import app.pensel.core.designsystem.theme.ThemeMode
import app.pensel.core.designsystem.theme.ColorSource
import app.pensel.core.designsystem.theme.Accent
import app.pensel.core.billing.ProManager

/** Manual dependency container – the app is small enough that a DI framework would only add build cost. */
class AppContainer(context: Context) {
    /** Work that must outlive any single screen (final saves, thumbnails, committing deletes). */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Drawings on disk: the gallery list and the project files (plan §2.9). */
    val storage = ProjectStorage(context, appScope)
    val settings = AppSettings(context)
    val exporter = ImageExporter(context)

    /** Pensel Pro, bought once through Google Play (decision 0011). Debug builds get a switch to try it without buying. */
    val pro = ProManager(context.applicationContext, settings, appScope, developerBuild = BuildConfig.DEBUG)

    /** Google Drive sync (phase 8, decision 0010); a Pro feature. */
    val syncManager = SyncManager(context.applicationContext, storage, settings, appScope, allowed = pro.unlocked)

    init {
        // A drawing merged by sync must not be reopened from a stale in-memory copy.
        storage.onExternalChange = { id -> SketchSessions.discard(id.value) }
    }

    /** The theme the user picked (plan §2.9). Read once at start, before the first frame, so it never flashes. */
    val theme = MutableStateFlow(ThemeMode.System)

    fun setTheme(mode: ThemeMode) {
        theme.value = mode
        appScope.launch { settings.put(KeyTheme, mode.name) }
    }

    /** Pensel's own colours by default; Material You only when the user picks it. */
    val colors = MutableStateFlow(ColorSource.Pensel)

    fun setColors(source: ColorSource) {
        colors.value = source
        appScope.launch { settings.put(KeyColors, source.name) }
    }

    /** The accent the user picked. A Pro accent shows as turquoise while Pro is locked, and comes back with it. */
    val accent = MutableStateFlow(Accent.Turquoise)

    fun setAccent(value: Accent) {
        accent.value = value
        appScope.launch { settings.put(KeyAccent, value.name) }
    }

    suspend fun loadTheme() {
        settings.get(KeyAccent)?.let { saved -> Accent.entries.firstOrNull { it.name == saved } }?.let { accent.value = it }
        settings.get(KeyTheme)?.let { saved -> ThemeMode.entries.firstOrNull { it.name == saved } }?.let { theme.value = it }
        settings.get(KeyColors)?.let { saved -> ColorSource.entries.firstOrNull { it.name == saved } }?.let { colors.value = it }
    }

    companion object {
        /** The drawing that was open when the app last stopped, so a crash or kill reopens it (plan §2.9). */
        const val KeyOpenProject = "open_project"
        private const val KeyTheme = "theme"
        private const val KeyColors = "colors"
        private const val KeyAccent = "accent"
    }
}

class PenselApplication : Application(), SyncHost {
    val container: AppContainer by lazy { AppContainer(this) }
    override val syncManager: SyncManager get() = container.syncManager

    override fun onCreate() {
        super.onCreate()
        container.pro.start()
        container.syncManager.start()
    }
}
