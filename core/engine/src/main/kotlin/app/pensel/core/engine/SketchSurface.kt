package app.pensel.core.engine

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.pensel.core.model.LayerId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * Handle the UI uses to talk to the drawing surface (undo, camera commands, debug actions) and to observe it.
 * Keep it in a ViewModel: it holds the [session], which must survive configuration changes.
 */
@Stable
class SketchController(val session: SketchSession) {
    internal var view: SketchView? = null
    var stats by mutableStateOf(SketchStats())
        internal set
    var viewInfo by mutableStateOf(ViewInfo())
        internal set
    var history by mutableStateOf(HistoryState(session.history.canUndo, session.history.canRedo))
        internal set
    var selection by mutableStateOf<SelectionInfo?>(null)
        internal set
    var layers by mutableStateOf(LayersState())
        internal set
    /** True while the eyedropper waits for a tap on the canvas. */
    var eyedropperActive by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set

    fun undo() = view?.undo()
    fun redo() = view?.redo()
    fun clear() = view?.clear()
    fun deleteSelection() = view?.deleteSelection()
    fun duplicateSelection() = view?.duplicateSelection()
    fun clearSelection() = view?.clearSelection()

    /**
     * A copy of what to export or thumbnail: all visible layers, or only the selection (null if nothing is
     * selected). Main thread.
     */
    fun rasterSnapshot(selectionOnly: Boolean = false): RasterSnapshot? {
        if (!selectionOnly) return SketchRasterizer.snapshot(session.document)
        val selected = view?.selectedStrokes().orEmpty()
        return if (selected.isEmpty()) null else SketchRasterizer.snapshot(session.document, selected)
    }
    fun recolorSelection(argb: Int) = view?.recolorSelection(argb)
    fun setSelectionWidth(factor: Float) = view?.setSelectionWidth(factor)
    fun commitSelectionWidth() = view?.commitSelectionWidth()
    fun addLayer() = view?.addLayer()
    fun deleteLayer(id: LayerId) = view?.deleteLayer(id)
    fun moveLayer(id: LayerId, delta: Int) = view?.moveLayer(id, delta)
    fun selectLayer(id: LayerId) = view?.selectLayer(id)
    fun setLayerVisible(id: LayerId, visible: Boolean) = view?.setLayerVisible(id, visible)
    fun renameLayer(id: LayerId, name: String?) = view?.renameLayer(id, name)
    fun setLayerOpacity(id: LayerId, opacity: Float) = view?.setLayerOpacity(id, opacity)
    fun commitLayerOpacity() = view?.commitLayerOpacity()

    /** Picks the colour of the next stroke tapped; [onPicked] gets an opaque ARGB colour, or nothing if no stroke was hit. */
    fun startEyedropper(onPicked: (Int) -> Unit) {
        val v = view ?: return
        eyedropperActive = true
        v.startEyedropper { argb -> eyedropperActive = false; if (argb != null) onPicked(argb) }
    }

    fun cancelEyedropper() { view?.cancelEyedropper(); eyedropperActive = false }

    /** Receives colours picked with the pen button. */
    var onColorPicked: (Int) -> Unit = {}
    fun resetView() = view?.resetView()
    fun resetRotation() = view?.resetRotation()
    fun fitToContent() = view?.fitToContent()
    fun runBenchmark() = view?.runBenchmark()
    fun resetFrameStats() = view?.resetFrameStats()
    fun setFingerDraws(enabled: Boolean) = view?.changeFingerDraws(enabled)

    suspend fun generate(count: Int) {
        val v = view ?: return
        busy = true
        try {
            val ids = AtomicLong(1_000_000_000L + v.document.strokeCount)
            val t0 = SystemClock.elapsedRealtimeNanos()
            val (objs, extent) = withContext(Dispatchers.Default) {
                SyntheticStrokes.generate(count, session.activeLayer, seed = v.document.strokeCount + 1) { ids.incrementAndGet() }
            }
            v.addSynthetic(objs, extent, (SystemClock.elapsedRealtimeNanos() - t0) / 1e6)
        } finally {
            busy = false
        }
    }
}

@Composable
fun SketchSurface(controller: SketchController, config: InkConfig, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { context ->
            SketchView(context, controller.session).also { view ->
                view.onStats = { controller.stats = it }
                view.onView = { controller.viewInfo = it }
                view.onHistory = { controller.history = it }
                view.onSelection = { controller.selection = it }
                view.onLayers = { controller.layers = it }
                view.onColorPicked = { controller.onColorPicked(it) }
                controller.view = view
            }
        },
        update = { it.config = config },
        onRelease = { if (controller.view === it) controller.view = null },
        modifier = modifier,
    )
}
