package app.pensel.feature.canvas

import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.pensel.core.engine.DocumentCodec
import app.pensel.core.engine.SketchController
import app.pensel.core.engine.SketchRasterizer
import app.pensel.core.engine.SketchSessions
import app.pensel.core.model.ArtColor
import app.pensel.core.model.AutosaveScheduler
import app.pensel.core.model.BrushKind
import app.pensel.core.model.BrushSettings
import app.pensel.core.model.CanvasBackground
import app.pensel.core.model.DocumentChanges
import app.pensel.core.model.DocumentStore
import app.pensel.core.model.ExportArea
import app.pensel.core.model.ExportOptions
import app.pensel.core.model.ExportPlan
import app.pensel.core.model.ExportPlanner
import app.pensel.core.model.Handedness
import app.pensel.core.model.LoadOutcome
import app.pensel.core.model.PaperColors
import app.pensel.core.model.ProjectId
import app.pensel.core.model.ProjectRepository
import app.pensel.core.model.SettingsStore
import app.pensel.core.model.Tool
import app.pensel.core.model.ToolSettings
import app.pensel.feature.canvas.export.ImageExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream

/** Short messages shown over the canvas. */
enum class CanvasNotice { RestoredFromBackup, Unreadable, StrokesSkipped, SaveFailed, Exported, ExportDownscaled, ExportFailed, NothingToExport }

data class CanvasUiState(
    val projectName: String = "",
    /** True until the drawing has been read from its file. */
    val loading: Boolean = true,
    /** The drawing no longer exists (deleted elsewhere): the screen closes. */
    val missing: Boolean = false,
    val tool: Tool = Tool.Brush(BrushKind.InkPen),
    /** Last brush used, so eraser/lasso can hand back to it. */
    val lastBrush: BrushKind = BrushKind.InkPen,
    val brushSettings: Map<BrushKind, BrushSettings> = BrushKind.entries.associateWith(BrushSettings::defaultFor),
    val toolSettings: ToolSettings = ToolSettings(),
    val color: ArtColor = ArtColor.DefaultPalette.first(),
    val recentColors: List<ArtColor> = emptyList(),
    val background: CanvasBackground = CanvasBackground.Dots,
    /** Paper colour of this drawing (ARGB); saved with it. */
    val paper: Int = PaperColors.Default,
    val handedness: Handedness = Handedness.Right,
    val chromeHidden: Boolean = false,
    val notice: CanvasNotice? = null,
    val exportOptions: ExportOptions = ExportOptions(),
    val exportDialogOpen: Boolean = false,
    val exporting: Boolean = false,
) {
    val activeBrush: BrushKind get() = (tool as? Tool.Brush)?.kind ?: lastBrush
    val activeBrushSettings: BrushSettings get() = brushSettings.getValue(activeBrush)
}

/** Tool preferences kept between drawings and app runs. */
@Serializable
private data class ToolPreferences(
    val brushSettings: Map<BrushKind, BrushSettings>,
    val toolSettings: ToolSettings,
    val color: Int,
    val recentColors: List<Int>,
    val lastBrush: BrushKind,
    val handedness: Handedness,
    val exportOptions: ExportOptions = ExportOptions(),
)

/**
 * Canvas screen state: tools and their settings, colours and chrome. The drawing itself – layers included – lives
 * in the [sketch] session (document, undo history, active layer, camera) and is saved to its project file:
 * incrementally 1.5 s after the last change (10 s at most), and right away when the app goes to the background
 * or the screen closes (plan §2.9).
 *
 * @param appScope outlives this ViewModel, for the final save and the thumbnail after the screen closes.
 */
class CanvasViewModel(
    private val projectId: ProjectId,
    private val repository: ProjectRepository,
    private val store: DocumentStore,
    private val settings: SettingsStore,
    private val appScope: CoroutineScope,
    private val exporter: ImageExporter,
) : ViewModel() {
    private val state = MutableStateFlow(CanvasUiState())
    val uiState: StateFlow<CanvasUiState> = state.asStateFlow()

    init {
        // Before the session is taken: from here on, sync leaves this drawing alone until it is closed.
        store.setOpen(projectId, true)
    }

    private val session = SketchSessions.forProject(projectId.value)

    /** Drawing surface handle. Lives here (not in composition) so the document and camera survive rotation. */
    val sketch = SketchController(session)

    private val autosave = AutosaveScheduler(viewModelScope, clock = SystemClock::uptimeMillis) { save().await() }
    /** Content changed since the thumbnail was last drawn. */
    private var thumbnailStale = false
    private var toolsChanged = false

    init {
        viewModelScope.launch {
            val project = repository.get(projectId)
            if (project == null) {
                state.update { it.copy(missing = true) }
                return@launch
            }
            state.update { it.copy(projectName = project.name) }
            restoreToolPreferences()
            if (!session.loaded) load() else state.update { it.copy(loading = false, background = session.background, paper = session.paper) }
            session.document.onChange = {
                thumbnailStale = true
                autosave.changed()
            }
        }
    }

    private suspend fun load() {
        val t0 = SystemClock.elapsedRealtime()
        val stored = store.load(projectId)
        val t1 = SystemClock.elapsedRealtime()
        // Regenerating meshes is the expensive part: spread it over all cores (strokes are independent).
        val decoded = withContext(Dispatchers.Default) {
            val parts = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
            stored.strokes.chunked(((stored.strokes.size + parts - 1) / parts).coerceAtLeast(1)).map { part ->
                async {
                    part.map { r -> runCatching { DocumentCodec.decode(r) }.onFailure { Log.e(Tag, "stroke ${r.id} is damaged", it) }.getOrNull() }
                }
            }.awaitAll().flatten()
        }
        val skipped = decoded.count { it == null }
        val strokes = decoded.filterNotNull()
        val t2 = SystemClock.elapsedRealtime()
        session.restore(stored.layers, strokes, stored.meta)
        Log.i(
            Tag,
            "opened ${strokes.size} strokes, ${stored.layers.size} layers in ${SystemClock.elapsedRealtime() - t0} ms " +
                "(read ${t1 - t0}, meshes ${t2 - t1}, document ${SystemClock.elapsedRealtime() - t2}; ${stored.outcome})",
        )
        val notice = when {
            stored.outcome == LoadOutcome.RestoredFromBackup -> CanvasNotice.RestoredFromBackup
            stored.outcome == LoadOutcome.Unreadable -> CanvasNotice.Unreadable
            skipped > 0 -> CanvasNotice.StrokesSkipped
            else -> null
        }
        state.update { it.copy(loading = false, background = stored.meta?.background ?: it.background, paper = stored.meta?.paper ?: it.paper, notice = notice ?: it.notice) }
        // Opened cleanly: this is now the backup to fall back on if the file is ever damaged.
        if (stored.outcome == LoadOutcome.Ok && stored.strokes.isNotEmpty() && skipped == 0) store.backup(projectId)
        // Repairs (a missing layer, an unreadable file replaced by an empty one) are saved right away.
        if (stored.outcome != LoadOutcome.Ok || skipped > 0) session.document.markAllChanged()
    }

    // ------------------------------------------------------------------------------------------------ saving

    /** Queues a save of everything changed since the last one. Main thread. */
    private fun save(): Deferred<Unit> {
        val document = session.document
        val changes = document.takeChanges()
        val meta = session.meta(name = null, background = state.value.background, paper = state.value.paper)
        val result = store.save(projectId) {
            // Runs on the storage thread: encoding pen data never blocks the UI.
            DocumentChanges(
                upserts = changes.upserts.map(DocumentCodec::encode),
                deletedIds = changes.deletedIds,
                layers = changes.layers,
                meta = meta,
                fullRewrite = changes.fullRewrite,
                strokeCount = changes.strokeCount,
                layerCount = changes.layerCount,
            )
        }
        result.invokeOnCompletion { error ->
            if (error != null) appScope.launch(Dispatchers.Main) {
                // Nothing is lost: the next save rewrites the whole drawing.
                document.markAllChanged()
                state.update { it.copy(notice = CanvasNotice.SaveFailed) }
            }
        }
        return result
    }

    /** The app went to the background: save now (the process may be killed any time after this). */
    fun onStop() {
        if (state.value.loading || state.value.missing) return
        save()
        updateThumbnail()
        saveToolPreferences()
    }

    override fun onCleared() {
        autosave.cancel()
        if (!state.value.loading && !state.value.missing) {
            session.document.onChange = {}
            save()
            updateThumbnail()
            saveToolPreferences()
        }
        // The final save is queued before anything sync queues after this.
        store.setOpen(projectId, false)
    }

    private fun updateThumbnail() {
        if (!thumbnailStale) return
        thumbnailStale = false
        val snapshot = SketchRasterizer.snapshot(session.document)
        val paper = state.value.paper
        appScope.launch(Dispatchers.Default) {
            val png = SketchRasterizer.thumbnail(snapshot, ThumbWidth, ThumbHeight, paper)?.let { bitmap ->
                ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it); bitmap.recycle() }.toByteArray()
            }
            store.saveThumbnail(projectId, png)
        }
    }

    // ------------------------------------------------------------------------------------------- preferences

    private suspend fun restoreToolPreferences() {
        val text = settings.get(KeyTools) ?: return
        val prefs = runCatching { json.decodeFromString(ToolPreferences.serializer(), text) }.getOrNull() ?: return
        state.update {
            it.copy(
                // Brushes added in later versions keep their defaults.
                brushSettings = it.brushSettings + prefs.brushSettings,
                toolSettings = prefs.toolSettings,
                color = ArtColor(prefs.color),
                recentColors = prefs.recentColors.map(::ArtColor),
                lastBrush = prefs.lastBrush,
                tool = Tool.Brush(prefs.lastBrush),
                handedness = prefs.handedness,
                exportOptions = prefs.exportOptions,
            )
        }
    }

    private fun saveToolPreferences() {
        if (!toolsChanged) return
        toolsChanged = false
        val s = state.value
        val text = json.encodeToString(
            ToolPreferences.serializer(),
            ToolPreferences(s.brushSettings, s.toolSettings, s.color.argb, s.recentColors.map { it.argb }, s.lastBrush, s.handedness, s.exportOptions),
        )
        appScope.launch { settings.put(KeyTools, text) }
    }

    private inline fun changeTools(crossinline transform: (CanvasUiState) -> CanvasUiState) {
        toolsChanged = true
        state.update { transform(it) }
    }

    // ------------------------------------------------------------------------------------------------- tools

    fun selectTool(tool: Tool) = changeTools {
        it.copy(tool = tool, lastBrush = (tool as? Tool.Brush)?.kind ?: it.lastBrush)
    }

    fun updateBrush(kind: BrushKind, transform: (BrushSettings) -> BrushSettings) = changeTools {
        it.copy(brushSettings = it.brushSettings + (kind to transform(it.brushSettings.getValue(kind))))
    }

    fun updateTools(transform: (ToolSettings) -> ToolSettings) = changeTools { it.copy(toolSettings = transform(it.toolSettings)) }

    /** Shows [color] as current without adding it to the recent colours (live picker preview). */
    fun previewColor(color: ArtColor) = state.update { it.copy(color = color) }

    fun selectColor(color: ArtColor) = changeTools {
        it.copy(color = color, recentColors = (listOf(color) + it.recentColors.filterNot { c -> c == color }).take(MaxRecentColors))
    }

    fun setBackground(background: CanvasBackground) {
        state.update { it.copy(background = background) }
        session.background = background
        // A document setting: saved with the drawing.
        autosave.changed()
    }

    /** A document setting: saved with the drawing, and the thumbnail is redrawn. */
    fun setPaper(argb: Int) {
        if (argb == state.value.paper) return
        state.update { it.copy(paper = argb) }
        session.paper = argb
        thumbnailStale = true
        autosave.changed()
    }

    fun setHandedness(handedness: Handedness) = changeTools { it.copy(handedness = handedness) }

    fun setChromeHidden(hidden: Boolean) = state.update { it.copy(chromeHidden = hidden) }

    fun showNotice(notice: CanvasNotice?) = state.update { it.copy(notice = notice) }

    // ------------------------------------------------------------------------------------------------ export

    fun openExport() = state.update { it.copy(exportDialogOpen = true) }
    fun closeExport() = state.update { it.copy(exportDialogOpen = false) }

    fun setExportOptions(options: ExportOptions) = changeTools { it.copy(exportOptions = options) }

    /** Whether there is a selection to export (main thread). */
    fun hasSelection(): Boolean = sketch.selection != null

    /** The export's size for [options], or null if there is nothing to export. Main thread. */
    fun planExport(options: ExportOptions): ExportPlan? {
        val (snapshot, bounds) = exportContent(options) ?: return null
        if (snapshot.isEmpty && options.area != ExportArea.Visible) return null
        val density = session.camera?.density ?: 1.0
        return ExportPlanner.plan(options, session.camera, bounds, density, exporter.maxPixels())
    }

    private fun exportContent(options: ExportOptions): Pair<app.pensel.core.engine.RasterSnapshot, DoubleArray?>? {
        val snapshot = sketch.rasterSnapshot(selectionOnly = options.area == ExportArea.Selection) ?: return null
        val bounds = DoubleArray(4)
        return snapshot to (if (snapshot.bounds(bounds)) bounds else null)
    }

    /**
     * Renders and writes the image: into Pictures/Pensel, or (with [share]) a file for the share sheet, whose URI
     * goes to [onShare].
     */
    fun export(share: Boolean, onShare: (Uri, String) -> Unit) {
        val options = state.value.exportOptions
        val paper = state.value.paper
        val plan = planExport(options)
        val content = exportContent(options)
        if (plan == null || content == null) { showNotice(CanvasNotice.NothingToExport); return }
        val name = ExportPlanner.fileName(state.value.projectName, options.format)
        state.update { it.copy(exporting = true) }
        appScope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) {
                    val t0 = SystemClock.elapsedRealtime()
                    val background = if (options.usesTransparency) null else paper
                    val bitmap = SketchRasterizer.render(content.first, plan.camera, background)
                    Log.i(Tag, "export ${plan.width}×${plan.height} rendered in ${SystemClock.elapsedRealtime() - t0} ms")
                    try {
                        withContext(Dispatchers.IO) {
                            if (share) exporter.writeForSharing(bitmap, name, options.format) else exporter.saveToPictures(bitmap, name, options.format)
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            withContext(Dispatchers.Main) {
                result.onFailure { Log.e(Tag, "export failed", it) }
                val notice = when {
                    result.isFailure -> CanvasNotice.ExportFailed
                    share -> null
                    plan.downscaled -> CanvasNotice.ExportDownscaled
                    else -> CanvasNotice.Exported
                }
                state.update { it.copy(exporting = false, notice = notice ?: it.notice) }
                if (share) result.getOrNull()?.let { onShare(it, options.format.mimeType) }
            }
        }
    }

    companion object {
        const val MaxRecentColors = 12
        private const val Tag = "PenselCanvas"
        private const val KeyTools = "canvas.tools"
        private const val ThumbWidth = 480
        private const val ThumbHeight = 360
        private val json = Json { ignoreUnknownKeys = true }
    }
}
