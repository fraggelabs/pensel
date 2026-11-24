package app.pensel.core.engine

import app.pensel.core.model.Camera
import app.pensel.core.model.CommandHistory
import app.pensel.core.model.DocumentMeta
import app.pensel.core.model.LayerId
import app.pensel.core.model.LayerRecord

/**
 * State of one open drawing that must outlive the view: the document, its undo history, the active layer and where
 * the user was looking. A [SketchView] attaches to a session; rotating the device or leaving the canvas and coming
 * back reuses it. The project file is the durable copy; the undo history is not saved (plan §2.7).
 */
class SketchSession {
    val document = SketchDocument()
    /** Every document change goes through here (plan §2.7). */
    val history = CommandHistory()
    /** Layer new strokes go to. */
    var activeLayer: LayerId = document.layers.last().id
        internal set
    /** Last camera, or null before the first layout. The viewport size is re-applied on attach. */
    var camera: Camera? = null
        internal set
    internal var fingerDraws = true
    /** Set once the user picks a finger mode, so a stylus touch no longer switches it automatically. */
    internal var fingerModeChosen = false
    /** Document settings that live with the drawing (kept here so reopening an in-memory drawing keeps them). */
    var background: app.pensel.core.model.CanvasBackground = app.pensel.core.model.CanvasBackground.Dots
    var paper: Int = app.pensel.core.model.PaperColors.Default
    /** True once the content came from the project file (or the file has nothing to load). */
    var loaded = false
        private set

    /** Puts a loaded drawing in place. Main thread, before a view attaches. */
    fun restore(layers: List<LayerRecord>, strokes: List<StrokeObject>, meta: DocumentMeta?) {
        history.clear()
        document.restore(layers, strokes)
        activeLayer = meta?.activeLayer?.takeIf { document.layer(it) != null } ?: document.layers.last().id
        camera = meta?.let { Camera(centerX = it.centerX, centerY = it.centerY, zoom = it.zoom, rotation = it.rotation) }
        meta?.let { background = it.background; paper = it.paper }
        loaded = true
    }

    /** Camera and active layer for the project file. */
    fun meta(name: String?, background: app.pensel.core.model.CanvasBackground, paper: Int): DocumentMeta {
        val c = camera
        return DocumentMeta(
            name = name,
            centerX = c?.centerX ?: 0.0,
            centerY = c?.centerY ?: 0.0,
            zoom = c?.zoom ?: 1.0,
            rotation = c?.rotation ?: 0.0,
            background = background,
            paper = paper,
            activeLayer = activeLayer,
        )
    }
}

/**
 * Process-wide sessions keyed by project id. The few most recently opened stay in memory (with their undo
 * history), so going back to the gallery and in again is instant; older ones are dropped – their file is saved.
 */
object SketchSessions {
    private const val MaxKept = 3
    private val sessions = object : LinkedHashMap<String, SketchSession>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SketchSession>): Boolean {
            if (size <= MaxKept) return false
            eldest.value.document.releaseRenderNodes()
            return true
        }
    }

    fun forProject(projectId: String): SketchSession = synchronized(sessions) { sessions.getOrPut(projectId) { SketchSession() } }

    /** Drops a kept session (its file changed, e.g. through sync). Safe from any thread. */
    fun discard(projectId: String) {
        val dropped = synchronized(sessions) { sessions.remove(projectId) } ?: return
        android.os.Handler(android.os.Looper.getMainLooper()).post { dropped.document.releaseRenderNodes() }
    }
}
