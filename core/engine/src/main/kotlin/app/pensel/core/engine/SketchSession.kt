package app.pensel.core.engine

import app.pensel.core.model.Camera
import app.pensel.core.model.CommandHistory
import app.pensel.core.model.LayerId

/**
 * State of one open drawing that must outlive the view: the document, its undo history, the active layer and where
 * the user was looking. A [SketchView] attaches to a session; rotating the device or leaving the canvas and coming
 * back reuses it.
 *
 * In memory only until the project file arrives (phase 6).
 */
class SketchSession {
    val document = SketchDocument()
    /** Every document change goes through here (plan §2.7). Not saved between app runs in v1. */
    val history = CommandHistory()
    /** Layer new strokes go to. */
    var activeLayer: LayerId = document.layers.last().id
        internal set
    /** Last camera, or null before the first layout. The viewport size is re-applied on attach. */
    internal var camera: Camera? = null
    internal var fingerDraws = true
    /** Set once the user picks a finger mode, so a stylus touch no longer switches it automatically. */
    internal var fingerModeChosen = false
}

/** Process-wide sessions keyed by project id. */
object SketchSessions {
    private val sessions = HashMap<String, SketchSession>()

    fun forProject(projectId: String): SketchSession = synchronized(sessions) { sessions.getOrPut(projectId) { SketchSession() } }

    fun discard(projectId: String) {
        synchronized(sessions) { sessions.remove(projectId) }?.let { it.history.clear(); it.document.clear() }
    }
}
