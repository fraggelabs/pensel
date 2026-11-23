package app.pensel.core.engine

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Matrix
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.FrameMetrics
import android.view.MotionEvent
import android.view.Window
import android.widget.FrameLayout
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor
import app.pensel.core.model.ArtColor
import app.pensel.core.model.BrushKind
import app.pensel.core.model.BrushSettings
import app.pensel.core.model.Camera
import app.pensel.core.model.FlingDecay
import app.pensel.core.model.RotationGesture
import app.pensel.core.model.easeOutCubic
import app.pensel.core.model.fitting
import app.pensel.core.model.interpolateCamera
import app.pensel.core.model.CanvasBackground
import app.pensel.core.model.Tool
import app.pensel.core.model.BrushSpec
import app.pensel.core.model.ToolSettings
import app.pensel.core.model.PaperColors
import app.pensel.core.model.Affine2D
import app.pensel.core.model.SelectionFrame
import app.pensel.core.model.SelectionGestures
import app.pensel.core.model.SelectionShape
import app.pensel.core.model.SideButtonAction
import app.pensel.core.model.LayerId
import android.view.KeyEvent
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Everything the canvas needs from the UI layer to start a new stroke. */
data class InkConfig(
    val tool: Tool = Tool.Brush(BrushKind.InkPen),
    val brush: BrushKind = BrushKind.InkPen,
    val settings: BrushSettings = BrushSettings.defaultFor(BrushKind.InkPen),
    val color: ArtColor = ArtColor(0xFF1F1B16.toInt()),
    val background: CanvasBackground = CanvasBackground.Dots,
    val tools: ToolSettings = ToolSettings(),
    /** Paper colour (ARGB) of the drawing. */
    val paper: Int = PaperColors.Default,
)

/** The selection's screen bounds (px) for placing the action bar; [transforming] while it is being dragged. */
data class SelectionInfo(val count: Int, val left: Float, val top: Float, val right: Float, val bottom: Float, val transforming: Boolean)

/** Whether undo/redo can do anything right now (drives the buttons' enabled state). */
data class HistoryState(val canUndo: Boolean = false, val canRedo: Boolean = false)

/** One layer as the UI shows it. [name] is null until the user names it; the UI then shows "Layer [number]". */
data class LayerInfo(val id: LayerId, val number: Int, val name: String?, val visible: Boolean, val opacity: Float, val strokes: Int)

/** The layer stack, top last, and the layer new strokes go to. */
data class LayersState(val layers: List<LayerInfo> = emptyList(), val active: LayerId? = null)

data class SketchStats(
    val strokes: Int = 0,
    val chunks: Int = 0,
    val visibleChunks: Int = 0,
    val zoomPercent: Int = 100,
    val frameP50Ms: Double = 0.0,
    val frameP95Ms: Double = 0.0,
    val frameP99Ms: Double = 0.0,
    val jankPercent: Double = 0.0,
    val frames: Int = 0,
    val lastCommitMs: Double = 0.0,
    val lastHitTestMs: Double = 0.0,
    val lastLassoMs: Double = 0.0,
    val selected: Int = 0,
    val fingerDraws: Boolean = true,
    val message: String = "",
)

/**
 * The drawing surface (spike A/B): wet ink via Ink's front-buffered [InProgressStrokesView], dry ink via
 * [DryInkView], and all input arbitration – stylus vs finger, palm rejection, pinch/rotate navigation, eraser and
 * lasso – done here on raw MotionEvents so nothing in Compose gets in between.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class SketchView(context: Context, private val session: SketchSession) : FrameLayout(context) {
    private val textures = PenselTextures()
    private val renderer = CanvasStrokeRenderer.create(textures)
    val document = session.document
    private val history = session.history
    private val dry = DryInkView(context, document, renderer)
    private val wet = InProgressStrokesView(context).apply { textureBitmapStore = textures }
    private val predictor = MotionEventPredictor.newInstance(this)
    private val density = resources.displayMetrics.density.toDouble()

    var config = InkConfig()
        set(value) {
            val toolChanged = value.tool != field.tool
            field = value
            if (dry.background != value.background) { dry.background = value.background; dry.invalidate() }
            if (dry.paperColor != value.paper) dry.setPaper(value.paper)
            // A selection belongs to the selection tool; picking another tool lets it go.
            if (toolChanged && value.tool !is Tool.Lasso && dry.selection.isNotEmpty() && mode != Mode.Transforming) setSelection(emptyList())
        }

    var onStats: (SketchStats) -> Unit = {}
    /** Zoom (percent) and rotation (degrees) for the UI's zoom indicator; called only when the rounded values change. */
    var onView: (ViewInfo) -> Unit = {}
    var onHistory: (HistoryState) -> Unit = {}
    var onLayers: (LayersState) -> Unit = {}
    /** A colour picked with the pen button (eyedropper), as opaque ARGB. */
    var onColorPicked: (Int) -> Unit = {}
    /** Where the selection is on screen (for the action bar), or null when nothing is selected. */
    var onSelection: (SelectionInfo?) -> Unit = {}
    private var stats = SketchStats()
    private var lastViewInfo: ViewInfo? = null

    private var camera = session.camera ?: Camera(density = density)
        set(value) {
            field = value
            session.camera = value
            dry.camera = value
            dry.invalidate()
            val info = ViewInfo(
                zoomPercent = Math.round(value.zoom * 100).toInt(),
                rotationDegrees = Math.round(Math.toDegrees(value.rotation)).toInt(),
            )
            if (info != lastViewInfo) { lastViewInfo = info; onView(info) }
            if (dry.selectionFrame != null) publishSelection()
        }

    // ------------------------------------------------------------------------------------------ input state

    private enum class Mode { Idle, Drawing, Navigating, Erasing, Lasso, Transforming, Picking }
    private var mode = Mode.Idle
    private var drawPointer = -1
    private var drawIsStylus = false
    private var drawStartTime = 0L
    private var strokeId: InProgressStrokeId? = null
    /** World origin and brush of each wet stroke, needed when Ink hands it back as finished. */
    private class PendingStroke(val originX: Double, val originY: Double, val spec: BrushSpec, val layer: LayerId)
    private val pending = HashMap<InProgressStrokeId, PendingStroke>()

    /** Once a stylus has been seen, fingers navigate instead of drawing (Concepts-style default). */
    private var fingerDraws: Boolean
        get() = session.fingerDraws
        set(value) { session.fingerDraws = value }
    private var lastStylusTime = -10_000L

    // Navigation: last positions of up to two tracked touch pointers.
    private val navIds = IntArray(2) { -1 }
    private var navCount = 0
    private var lastCx = 0.0; private var lastCy = 0.0; private var lastDist = 0.0; private var lastAngle = 0.0
    private val navXs = DoubleArray(2); private val navYs = DoubleArray(2)
    private var rotationGesture: RotationGesture? = null
    private val velocity = VelocitySampler()
    // Two-finger tap → undo.
    private var tapStart = 0L
    /** Most fingers down at once during the gesture: two → undo, three → redo (if it was a quick tap). */
    private var tapMaxPointers = 0
    private var tapMoved = 0.0
    private var tapStartCx = 0.0; private var tapStartCy = 0.0

    // Eraser / lasso.
    private var lastEraseX = 0.0; private var lastEraseY = 0.0
    /** Strokes removed so far by the current eraser gesture; recorded as one undo step when the pen lifts. */
    private val erased = ArrayList<StrokeObject>()
    private var lassoXs = DoubleArray(256); private var lassoYs = DoubleArray(256); private var lassoN = 0
    private val lassoPath = Path()

    private val identity = Matrix()
    private val motionToLocal = Matrix()
    private val values = FloatArray(9)

    init {
        addView(dry, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(wet, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        wet.addFinishedStrokesListener(object : InProgressStrokesFinishedListener {
            override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) = commit(strokes)
        })
        // Warm up native code and the front buffer before the first touch.
        wet.eagerInit()
        dry.camera = camera
        // Hardware keyboards: undo/redo and view shortcuts.
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        history.onChange = historyListener
        historyChanged()
        metricsWindow = context.findActivity()?.window?.also {
            it.addOnFrameMetricsAvailableListener(metricsListener, Handler(Looper.getMainLooper()))
        }
        requestFocus()
        publish()
    }

    override fun onDetachedFromWindow() {
        if (history.onChange === historyListener) history.onChange = {}
        metricsWindow?.removeOnFrameMetricsAvailableListener(metricsListener)
        metricsWindow = null
        super.onDetachedFromWindow()
    }

    private val historyListener: () -> Unit = { historyChanged() }

    /** Any undo, redo or new command: the selection may refer to strokes that are gone, and chunks are dirty. */
    private fun historyChanged() {
        if (dry.selection.isNotEmpty() && mode != Mode.Transforming && dry.selection.any { !document.contains(it) }) {
            setSelection(emptyList())
        }
        dry.invalidate()
        onHistory(HistoryState(history.canUndo, history.canRedo))
        publishLayers()
        publish()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // The camera is centre-based, so the world point in the middle of the view stays put across device
        // rotation, split-screen resizing and re-attaching to a saved session.
        cancelAnimation()
        camera = camera.copy(viewportWidth = w.toDouble(), viewportHeight = h.toDouble(), density = density)
    }

    // --------------------------------------------------------------------------------------------- commit

    private fun commit(strokes: Map<InProgressStrokeId, Stroke>) {
        val t0 = SystemClock.elapsedRealtimeNanos()
        val added = ArrayList<StrokeObject>(strokes.size)
        for ((id, stroke) in strokes) {
            val p = pending.remove(id) ?: continue
            added += StrokeObject(document.newId(), p.originX, p.originY, stroke, p.spec, p.layer)
        }
        if (added.isNotEmpty()) history.execute(AddStrokes(document, added))
        // Same frame: dry view draws the new strokes, wet view drops them → no flicker on hand-off.
        dry.invalidate()
        wet.removeFinishedStrokes(strokes.keys)
        stats = stats.copy(lastCommitMs = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6)
        publish()
    }

    // ---------------------------------------------------------------------------------------------- touch

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        predictor.record(ev)
        val action = ev.actionMasked
        val index = ev.actionIndex
        val pointerId = ev.getPointerId(index)
        val tool = ev.getToolType(index)
        val isStylus = tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER
        val isMouse = tool == MotionEvent.TOOL_TYPE_MOUSE
        val now = SystemClock.uptimeMillis()
        // The first stylus touch switches fingers to navigation – unless the user chose a finger mode themselves.
        if (isStylus) { lastStylusTime = now; if (fingerDraws && !session.fingerModeChosen) { fingerDraws = false; publish() } }

        when (action) {
            // Eyedropper: the next touch picks a colour instead of drawing, and the rest of that gesture is ignored.
            MotionEvent.ACTION_DOWN if eyedropper != null -> {
                val inv = camera.localFromScreen()
                val sx = ev.getX(index).toDouble(); val sy = ev.getY(index).toDouble()
                val hit = document.topmostAt(inv.mapX(sx, sy), inv.mapY(sx, sy), TapHitDp * density / camera.scale)
                val callback = eyedropper; eyedropper = null
                mode = Mode.Picking
                callback?.invoke(hit?.spec?.argb?.or(0xFF000000.toInt()))
            }
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (action == MotionEvent.ACTION_DOWN) { requestUnbufferedDispatch(ev); cancelAnimation() }
                when {
                    mode == Mode.Picking -> Unit
                    // Mouse: right or middle drag pans.
                    isMouse && (ev.isButtonPressed(MotionEvent.BUTTON_SECONDARY) || ev.isButtonPressed(MotionEvent.BUTTON_TERTIARY)) ->
                        if (mode == Mode.Idle) startNavigation(ev)
                    isStylus || (isMouse && ev.isButtonPressed(MotionEvent.BUTTON_PRIMARY)) -> {
                        if (mode == Mode.Drawing && !drawIsStylus) cancelActiveStroke(ev)
                        if (mode == Mode.Navigating) endNavigation()
                        if (mode == Mode.Idle || mode == Mode.Navigating) beginPointerAction(ev, index, stylus = true)
                    }
                    // Palm rejection: the stylus owns the canvas while down and shortly after lifting/hovering.
                    mode == Mode.Drawing && drawIsStylus -> Unit
                    now - lastStylusTime < PalmWindowMs && !fingerDraws -> Unit
                    mode == Mode.Drawing || mode == Mode.Erasing || mode == Mode.Lasso || mode == Mode.Transforming -> {
                        // A second finger: a young finger stroke was really the start of a pinch.
                        if (!drawIsStylus) {
                            when (mode) {
                                Mode.Erasing -> finishErase()
                                Mode.Lasso -> cancelLasso()
                                Mode.Transforming -> finishTransform()
                                else -> if (now - drawStartTime < PinchGraceMs) cancelActiveStroke(ev) else finishActivePointer(ev)
                            }
                            startNavigation(ev)
                        }
                    }
                    mode == Mode.Navigating -> { addNavPointer(ev, pointerId); tapMaxPointers = maxOf(tapMaxPointers, ev.pointerCount) }
                    // A finger on the selection moves it, even when fingers otherwise navigate.
                    mode == Mode.Idle && ev.pointerCount == 1 && handleAt(ev.getX(index).toDouble(), ev.getY(index).toDouble()) != null ->
                        beginPointerAction(ev, index, stylus = false)
                    fingerDraws -> beginPointerAction(ev, index, stylus = false)
                    else -> startNavigation(ev)
                }
            }
            MotionEvent.ACTION_MOVE -> when (mode) {
                Mode.Drawing -> strokeId?.let { id ->
                    if (ev.findPointerIndex(drawPointer) >= 0) wet.addToStroke(ev, drawPointer, id, predictor.predict())
                }
                Mode.Erasing -> erase(ev)
                Mode.Lasso -> extendLasso(ev)
                Mode.Navigating -> navigate(ev)
                Mode.Transforming -> updateTransform(ev)
                Mode.Picking -> Unit
                Mode.Idle -> Unit
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                val canceled = ev.flags and MotionEvent.FLAG_CANCELED != 0
                when {
                    pointerId == drawPointer && mode == Mode.Drawing ->
                        if (canceled) cancelActiveStroke(ev) else finishActivePointer(ev)
                    pointerId == drawPointer && mode == Mode.Erasing -> finishErase()
                    pointerId == drawPointer && mode == Mode.Lasso -> finishLasso()
                    pointerId == drawPointer && mode == Mode.Transforming -> finishTransform()
                    mode == Mode.Navigating -> removeNavPointer(ev, pointerId, lifted = action == MotionEvent.ACTION_UP)
                }
                if (action == MotionEvent.ACTION_UP && mode != Mode.Idle && mode != Mode.Navigating) {
                    when (mode) {
                        Mode.Erasing -> finishErase()
                        Mode.Lasso -> cancelLasso()
                        Mode.Transforming -> finishTransform()
                        else -> Unit
                    }
                    mode = Mode.Idle
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (mode == Mode.Drawing) cancelActiveStroke(ev)
                if (mode == Mode.Erasing) finishErase()
                if (mode == Mode.Lasso) cancelLasso()
                if (mode == Mode.Transforming) finishTransform()
                mode = Mode.Idle; navCount = 0; drawPointer = -1
            }
        }
        return true
    }

    private fun beginPointerAction(ev: MotionEvent, index: Int, stylus: Boolean) {
        drawPointer = ev.getPointerId(index)
        drawIsStylus = stylus
        drawStartTime = SystemClock.uptimeMillis()
        val sideButton = ev.isButtonPressed(MotionEvent.BUTTON_STYLUS_PRIMARY) || ev.getToolType(index) == MotionEvent.TOOL_TYPE_ERASER
        // Holding the pen's button swaps in another tool for this stroke (set in the ⋯ menu); Off ignores the button.
        val side = if (sideButton) config.tools.sideButton.takeIf { it != SideButtonAction.Off } else null
        val handle = if (side != null) null else handleAt(ev.getX(index).toDouble(), ev.getY(index).toDouble())
        when {
            side == SideButtonAction.Eyedropper -> {
                val inv = camera.localFromScreen()
                val sx = ev.getX(index).toDouble(); val sy = ev.getY(index).toDouble()
                mode = Mode.Picking
                document.topmostAt(inv.mapX(sx, sy), inv.mapY(sx, sy), TapHitDp * density / camera.scale)
                    ?.let { onColorPicked(it.spec.argb or 0xFF000000.toInt()) }
            }
            handle != null -> beginTransform(ev, index, handle)
            side == SideButtonAction.Eraser || (side == null && config.tool is Tool.Eraser) -> {
                mode = Mode.Erasing
                val inv = camera.localFromScreen()
                val x = ev.getX(index).toDouble(); val y = ev.getY(index).toDouble()
                lastEraseX = inv.mapX(x, y); lastEraseY = inv.mapY(x, y)
                erase(ev)
            }
            side == SideButtonAction.Select || (side == null && config.tool is Tool.Lasso) -> {
                mode = Mode.Lasso
                lassoN = 0; lassoPath.reset()
                lassoStartX = ev.getX(index); lassoStartY = ev.getY(index)
                setSelection(emptyList())
                extendLasso(ev)
            }
            else -> startStroke(ev, index)
        }
    }

    private fun startStroke(ev: MotionEvent, index: Int) {
        mode = Mode.Drawing
        // Floating origin: the stroke's local (0,0) is the world point under the pen at stroke start.
        val inv = camera.localFromScreen()
        val sx = ev.getX(index).toDouble(); val sy = ev.getY(index).toDouble()
        val ox = inv.mapX(sx, sy); val oy = inv.mapY(sx, sy)
        camera.localFromScreen(ox, oy).toMatrixValues(values)
        motionToLocal.setValues(values)
        ensureActiveLayerVisible()
        val spec = BrushSpec.of(config.brush, config.settings, config.color, zoom = camera.zoom.toFloat())
        val brush = BrushCatalog.brush(spec, zoom = camera.zoom.toFloat(), density = density.toFloat())
        val id = wet.startStroke(ev, drawPointer, brush, motionToLocal, identity)
        pending[id] = PendingStroke(ox, oy, spec, session.activeLayer)
        strokeId = id
    }

    private fun finishActivePointer(ev: MotionEvent) {
        if (mode == Mode.Drawing) {
            strokeId?.let { if (ev.findPointerIndex(drawPointer) >= 0) wet.finishStroke(ev, drawPointer, it) }
        }
        strokeId = null; drawPointer = -1; mode = Mode.Idle
    }

    private fun cancelActiveStroke(ev: MotionEvent) {
        strokeId?.let { wet.cancelStroke(it, ev); pending.remove(it) }
        strokeId = null; drawPointer = -1; mode = Mode.Idle
    }

    // ----------------------------------------------------------------------------------------- navigation

    private fun startNavigation(ev: MotionEvent) {
        mode = Mode.Navigating
        navCount = 0
        tapStart = SystemClock.uptimeMillis(); tapMaxPointers = 0; tapMoved = 0.0
        for (i in 0 until ev.pointerCount) {
            if (navCount == 2) break
            val t = ev.getToolType(i)
            if (t == MotionEvent.TOOL_TYPE_FINGER || t == MotionEvent.TOOL_TYPE_MOUSE) navIds[navCount++] = ev.getPointerId(i)
        }
        tapMaxPointers = navCount
        velocity.reset()
        rebase(ev)
        tapStartCx = lastCx; tapStartCy = lastCy
    }

    private fun addNavPointer(ev: MotionEvent, id: Int) {
        if (navCount < 2) navIds[navCount++] = id
        tapMaxPointers = maxOf(tapMaxPointers, navCount)
        rebase(ev)
    }

    private fun removeNavPointer(ev: MotionEvent, id: Int, lifted: Boolean) {
        val idx = navIds.indexOf(id)
        if (idx in 0 until navCount) {
            if (idx == 0 && navCount == 2) navIds[0] = navIds[1]
            navCount--
        }
        if (lifted || navCount == 0) {
            // All fingers up: was it a quick two- or three-finger tap?
            val dt = SystemClock.uptimeMillis() - tapStart
            val tap = dt < TapMaxMs && tapMoved < TapSlopDp * density
            when {
                tap && tapMaxPointers == 2 -> undo()
                tap && tapMaxPointers >= 3 -> redo()
                else -> startFling(ev.eventTime)
            }
            endNavigation()
        } else rebase(ev, excluding = id)
    }

    private fun endNavigation() { mode = Mode.Idle; navCount = 0; rotationGesture = null }

    /** Re-anchors the gesture when the set of fingers changes, so nothing jumps. */
    private fun rebase(ev: MotionEvent, excluding: Int = -1) {
        var n = 0; var cx = 0.0; var cy = 0.0
        for (k in 0 until navCount) {
            val i = ev.findPointerIndex(navIds[k]); if (i < 0 || navIds[k] == excluding) continue
            navXs[n] = ev.getX(i).toDouble(); navYs[n] = ev.getY(i).toDouble(); cx += navXs[n]; cy += navYs[n]; n++
        }
        if (n == 0) return
        lastCx = cx / n; lastCy = cy / n
        if (n == 2) {
            lastDist = Camera.distance(navXs[0], navYs[0], navXs[1], navYs[1])
            lastAngle = Camera.angle(navXs[0], navYs[0], navXs[1], navYs[1])
            rotationGesture = RotationGesture(startRotation = camera.rotation)
        } else rotationGesture = null
        // A different finger set means a different focal point: old velocity samples no longer apply.
        velocity.reset()
        velocity.add(ev.eventTime, lastCx, lastCy)
    }

    private fun navigate(ev: MotionEvent) {
        var n = 0; var cx = 0.0; var cy = 0.0
        for (k in 0 until navCount) {
            val i = ev.findPointerIndex(navIds[k]); if (i < 0) continue
            navXs[n] = ev.getX(i).toDouble(); navYs[n] = ev.getY(i).toDouble(); cx += navXs[n]; cy += navYs[n]; n++
        }
        if (n == 0) return
        cx /= n; cy /= n
        var scale = 1.0; var rotateBy = 0.0
        if (n == 2) {
            val d = Camera.distance(navXs[0], navYs[0], navXs[1], navYs[1])
            val a = Camera.angle(navXs[0], navYs[0], navXs[1], navYs[1])
            if (lastDist > 0) scale = d / lastDist
            val wanted = rotationGesture?.update(Camera.normalizeAngle(a - lastAngle)) ?: camera.rotation
            rotateBy = Camera.normalizeAngle(wanted - camera.rotation)
            lastDist = d; lastAngle = a
        }
        tapMoved += hypot(cx - lastCx, cy - lastCy) + abs(scale - 1) * 100
        camera = camera.transformed(lastCx, lastCy, cx, cy, scaleBy = scale, rotateBy = rotateBy)
        lastCx = cx; lastCy = cy
        velocity.add(ev.eventTime, cx, cy)
        publish()
    }

    // ------------------------------------------------------------------------------------- camera animation

    private var animation: Choreographer.FrameCallback? = null

    fun cancelAnimation() {
        animation?.let { Choreographer.getInstance().removeFrameCallback(it) }
        animation = null
    }

    /** Runs [step] every frame with the elapsed seconds until it returns false or another gesture cancels it. */
    private fun animate(step: (seconds: Double) -> Boolean) {
        cancelAnimation()
        val choreographer = Choreographer.getInstance()
        var startNanos = -1L
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (animation !== this) return
                if (startNanos < 0) startNanos = frameTimeNanos
                val keepGoing = step((frameTimeNanos - startNanos) / 1e9)
                publish()
                if (keepGoing) choreographer.postFrameCallback(this) else animation = null
            }
        }
        animation = callback
        choreographer.postFrameCallback(callback)
    }

    private fun startFling(releaseTime: Long) {
        val (vx, vy) = velocity.estimate(releaseTime) ?: return
        val fling = FlingDecay(vx, vy, friction = FlingFriction, stopSpeed = FlingStopDp * density)
        if (fling.durationSeconds <= 0.0 || hypot(vx, vy) < FlingMinDp * density) return
        val start = camera
        val ax = start.viewportWidth / 2; val ay = start.viewportHeight / 2
        animate { t ->
            camera = start.transformed(ax, ay, ax + fling.offsetX(t), ay + fling.offsetY(t))
            !fling.isFinished(t)
        }
    }

    /** Smoothly moves the camera to [target] (viewport size is taken from the current camera). */
    fun animateCameraTo(target: Camera, durationMs: Double = CameraAnimMs) {
        val from = camera
        val to = target.copy(viewportWidth = from.viewportWidth, viewportHeight = from.viewportHeight, density = from.density)
        animate { t ->
            val p = (t * 1000 / durationMs).coerceIn(0.0, 1.0)
            camera = interpolateCamera(from, to, easeOutCubic(p))
            p < 1.0
        }
    }

    /** Frames all content (keeping the current rotation); an empty canvas goes back to 100 %. */
    fun fitToContent() {
        val b = DoubleArray(4)
        if (!document.contentBounds(b)) { resetView(); return }
        animateCameraTo(camera.fitting(b[0], b[1], b[2], b[3], paddingPx = FitPaddingDp * density, maxZoom = FitMaxZoom))
    }

    /** 100 % and upright, keeping the point in the middle of the screen where it is. */
    fun resetView() = animateCameraTo(camera.copy(zoom = 1.0, rotation = 0.0))

    fun resetRotation() = animateCameraTo(camera.copy(rotation = 0.0))

    // ---------------------------------------------------------------------------------------- eraser/lasso

    private fun erase(ev: MotionEvent) {
        val i = ev.findPointerIndex(drawPointer); if (i < 0) return
        val inv = camera.localFromScreen()
        val sx = ev.getX(i).toDouble(); val sy = ev.getY(i).toDouble()
        val x = inv.mapX(sx, sy); val y = inv.mapY(sx, sy)
        val radiusPx = eraserRadiusPx()
        val t0 = SystemClock.elapsedRealtimeNanos()
        val hits = document.hitTest(lastEraseX, lastEraseY, x, y, radiusPx / camera.scale)
        val ms = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
        if (hits.isNotEmpty()) { document.removeAll(hits); erased += hits }
        lastEraseX = x; lastEraseY = y
        dry.cursorX = sx.toFloat(); dry.cursorY = sy.toFloat(); dry.cursorRadius = radiusPx.toFloat()
        dry.invalidate()
        stats = stats.copy(lastHitTestMs = ms)
        if (hits.isNotEmpty()) publish()
    }

    private var lassoStartX = 0f
    private var lassoStartY = 0f
    /** Largest distance (px) the lasso pointer got from where it started – tells a tap from a lasso. */
    private var lassoReach = 0f

    private fun extendLasso(ev: MotionEvent) {
        val i = ev.findPointerIndex(drawPointer); if (i < 0) return
        val inv = camera.localFromScreen()
        if (config.tools.selectionShape == SelectionShape.Rectangle) {
            // Rectangle on screen (so it stays upright when the page is turned) → four world corners.
            val sx = ev.getX(i); val sy = ev.getY(i)
            lassoReach = maxOf(lassoReach, hypot((sx - lassoStartX).toDouble(), (sy - lassoStartY).toDouble()).toFloat())
            val xs = floatArrayOf(lassoStartX, sx, sx, lassoStartX); val ys = floatArrayOf(lassoStartY, lassoStartY, sy, sy)
            lassoPath.reset()
            for (k in 0 until 4) {
                lassoXs[k] = inv.mapX(xs[k].toDouble(), ys[k].toDouble()); lassoYs[k] = inv.mapY(xs[k].toDouble(), ys[k].toDouble())
                if (k == 0) lassoPath.moveTo(xs[k], ys[k]) else lassoPath.lineTo(xs[k], ys[k])
            }
            lassoPath.close()
            lassoN = 4
        } else {
            for (h in 0..ev.historySize) {
                val sx = (if (h < ev.historySize) ev.getHistoricalX(i, h) else ev.getX(i))
                val sy = (if (h < ev.historySize) ev.getHistoricalY(i, h) else ev.getY(i))
                lassoReach = maxOf(lassoReach, hypot((sx - lassoStartX).toDouble(), (sy - lassoStartY).toDouble()).toFloat())
                if (lassoN == lassoXs.size) { lassoXs = lassoXs.copyOf(lassoN * 2); lassoYs = lassoYs.copyOf(lassoN * 2) }
                lassoXs[lassoN] = inv.mapX(sx.toDouble(), sy.toDouble()); lassoYs[lassoN] = inv.mapY(sx.toDouble(), sy.toDouble()); lassoN++
                if (lassoPath.isEmpty) lassoPath.moveTo(sx, sy) else lassoPath.lineTo(sx, sy)
            }
        }
        dry.lassoPath = lassoPath
        dry.invalidate()
    }

    private fun finishLasso() {
        val t0 = SystemClock.elapsedRealtimeNanos()
        val selected = if (lassoReach < TapSlopDp * density) {
            // A tap: pick the topmost stroke under the pen.
            val inv = camera.localFromScreen()
            val x = inv.mapX(lassoStartX.toDouble(), lassoStartY.toDouble()); val y = inv.mapY(lassoStartX.toDouble(), lassoStartY.toDouble())
            listOfNotNull(document.topmostAt(x, y, TapHitDp * density / camera.scale))
        } else {
            document.lasso(lassoXs, lassoYs, lassoN, threshold = config.tools.lassoMode.coverage)
        }
        val ms = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
        Log.i(Tag, "select: ${selected.size} of ${document.strokeCount} strokes in %.2f ms (polygon $lassoN points)".format(ms))
        dry.lassoPath = null
        lassoN = 0; lassoReach = 0f
        mode = Mode.Idle; drawPointer = -1
        stats = stats.copy(lastLassoMs = ms)
        setSelection(selected)
    }

    // ------------------------------------------------------------------------------------------ selection

    /** What a pointer landing on the selection would grab. */
    private sealed interface Handle {
        data object Move : Handle
        data object Rotate : Handle
        data class Scale(val corner: Int) : Handle
    }

    /** The selection handle under screen point ([sx], [sy]), or null. Rotation and corners win over the body. */
    private fun handleAt(sx: Double, sy: Double): Handle? {
        val frame = dry.selectionFrame ?: return null
        if (dry.selection.isEmpty()) return null
        val m = camera.screenFromLocal()
        val reach = HandleTouchDp * density
        val dist = DryInkView.RotationHandleDp * density / camera.scale
        val hx = m.mapX(frame.rotationHandleX(dist), frame.rotationHandleY(dist)); val hy = m.mapY(frame.rotationHandleX(dist), frame.rotationHandleY(dist))
        if (hypot(sx - hx, sy - hy) <= reach) return Handle.Rotate
        for (i in 0 until 4) {
            val cx = m.mapX(frame.cornerX(i), frame.cornerY(i)); val cy = m.mapY(frame.cornerX(i), frame.cornerY(i))
            if (hypot(sx - cx, sy - cy) <= reach) return Handle.Scale(i)
        }
        val inv = camera.localFromScreen()
        return if (frame.contains(inv.mapX(sx, sy), inv.mapY(sx, sy))) Handle.Move else null
    }

    private var transformHandle: Handle = Handle.Move
    private var transformStartX = 0.0
    private var transformStartY = 0.0
    private var transformFrame: SelectionFrame? = null
    private var transformBase: List<StrokeObject> = emptyList()

    private fun beginTransform(ev: MotionEvent, index: Int, handle: Handle) {
        val frame = dry.selectionFrame ?: return
        mode = Mode.Transforming
        transformHandle = handle
        transformFrame = frame
        transformBase = dry.selection
        val inv = camera.localFromScreen()
        val sx = ev.getX(index).toDouble(); val sy = ev.getY(index).toDouble()
        transformStartX = inv.mapX(sx, sy); transformStartY = inv.mapY(sx, sy)
        // Out of the chunks and into one live recording for the duration of the drag.
        document.removeAll(transformBase)
        dry.beginLive(transformBase, frame.centerX, frame.centerY)
        dry.handlesVisible = false
        dry.invalidate()
        publishSelection()
    }

    private fun updateTransform(ev: MotionEvent) {
        val i = ev.findPointerIndex(drawPointer); if (i < 0) return
        val frame = transformFrame ?: return
        val inv = camera.localFromScreen()
        val sx = ev.getX(i).toDouble(); val sy = ev.getY(i).toDouble()
        val x = inv.mapX(sx, sy); val y = inv.mapY(sx, sy)
        dry.liveTransform = when (val h = transformHandle) {
            Handle.Move -> SelectionGestures.move(transformStartX, transformStartY, x, y)
            Handle.Rotate -> SelectionGestures.rotate(frame, transformStartX, transformStartY, x, y)
            is Handle.Scale -> SelectionGestures.scale(frame, h.corner, transformStartX, transformStartY, x, y)
        }
        dry.invalidate()
    }

    /** Puts the dragged strokes back – transformed – as one undoable step. A drag that went nowhere changes nothing. */
    private fun finishTransform() {
        val frame = transformFrame ?: return
        val m = dry.liveTransform
        dry.endLive()
        dry.handlesVisible = true
        mode = Mode.Idle; drawPointer = -1
        transformFrame = null
        val base = transformBase
        transformBase = emptyList()
        if (m.isNearIdentity()) {
            document.addAll(base)
            dry.invalidate()
            publishSelection()
            return
        }
        val moved = base.map { it.transformedBy(m) }
        document.addAll(moved)
        setSelection(moved, frame.transformed(m))
        history.record(ReplaceStrokes(document, base, moved))
    }

    private fun Affine2D.isNearIdentity(): Boolean {
        // In screen pixels: under half a pixel of movement and no visible scale or turn.
        val px = 0.5 / camera.scale
        return abs(tx) < px && abs(ty) < px && abs(a - 1) < 1e-4 && abs(d - 1) < 1e-4 && abs(b) < 1e-4 && abs(c) < 1e-4
    }

    /** Replaces the selection; [frame] defaults to an upright box around the strokes. */
    private fun setSelection(strokes: List<StrokeObject>, frame: SelectionFrame? = null) {
        dry.selection = strokes
        dry.selectionFrame = if (strokes.isEmpty()) null else frame ?: frameAround(strokes)
        widthBase = null
        stats = stats.copy(selected = strokes.size)
        dry.invalidate()
        publishSelection()
        publish()
    }

    private fun frameAround(strokes: List<StrokeObject>): SelectionFrame {
        var x0 = Double.POSITIVE_INFINITY; var y0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY; var y1 = Double.NEGATIVE_INFINITY
        for (s in strokes) { x0 = minOf(x0, s.minX); y0 = minOf(y0, s.minY); x1 = maxOf(x1, s.maxX); y1 = maxOf(y1, s.maxY) }
        return SelectionFrame.around(x0, y0, x1, y1, padding = FramePaddingDp * density / camera.scale)
    }

    private var lastSelectionInfo: SelectionInfo? = null

    /** Tells the UI where the selection is on screen, so the action bar can sit next to it. */
    private fun publishSelection() {
        val frame = dry.selectionFrame
        val info = if (frame == null || dry.selection.isEmpty()) null else {
            val m = camera.screenFromLocal()
            var l = Float.POSITIVE_INFINITY; var t = Float.POSITIVE_INFINITY
            var r = Float.NEGATIVE_INFINITY; var b = Float.NEGATIVE_INFINITY
            for (i in 0 until 4) {
                val x = m.mapX(frame.cornerX(i), frame.cornerY(i)).toFloat(); val y = m.mapY(frame.cornerX(i), frame.cornerY(i)).toFloat()
                l = minOf(l, x); r = maxOf(r, x); t = minOf(t, y); b = maxOf(b, y)
            }
            SelectionInfo(dry.selection.size, l, t, r, b, transforming = mode == Mode.Transforming)
        }
        if (info != lastSelectionInfo) { lastSelectionInfo = info; onSelection(info) }
    }

    // ------------------------------------------------------------------------------------------------ layers

    private var lastLayers: LayersState? = null

    /** Tells the UI about the layer stack (after any command, and after a layer is picked). */
    private fun publishLayers() {
        if (document.layer(session.activeLayer) == null) session.activeLayer = document.layers.last().id
        val state = LayersState(
            layers = document.layers.map { LayerInfo(it.id, it.number, it.name, it.visible, it.opacity, it.strokeCount) },
            active = session.activeLayer,
        )
        if (state != lastLayers) { lastLayers = state; onLayers(state) }
    }

    private fun props(layer: Layer) = LayerProps.Props(layer.name, layer.visible, layer.opacity)

    /** A new layer right above the active one, which becomes active. */
    fun addLayer() {
        if (mode == Mode.Transforming) return
        val index = document.layers.indexOfFirst { it.id == session.activeLayer } + 1
        val layer = document.newLayer()
        session.activeLayer = layer.id
        history.execute(AddLayer(document, layer, index))
    }

    /** Deletes a layer and its strokes (undoable). The last remaining layer cannot be deleted. */
    fun deleteLayer(id: LayerId) {
        val layer = document.layer(id) ?: return
        if (document.layers.size <= 1 || mode == Mode.Transforming) return
        if (session.activeLayer == id) {
            val i = document.layers.indexOf(layer)
            session.activeLayer = document.layers[if (i > 0) i - 1 else 1].id
        }
        history.execute(RemoveLayer(document, layer))
    }

    /** Moves a layer [delta] steps up (+) or down (−) the stack. */
    fun moveLayer(id: LayerId, delta: Int) {
        val layer = document.layer(id) ?: return
        val from = document.layers.indexOf(layer)
        val to = (from + delta).coerceIn(0, document.layers.lastIndex)
        if (to != from && mode != Mode.Transforming) history.execute(MoveLayer(document, layer, from, to))
    }

    fun selectLayer(id: LayerId) {
        if (document.layer(id) == null) return
        session.activeLayer = id
        publishLayers()
    }

    fun setLayerVisible(id: LayerId, visible: Boolean) {
        val layer = document.layer(id) ?: return
        if (layer.visible == visible) return
        // Hidden strokes cannot stay selected: they could be moved without being seen.
        if (!visible && dry.selection.any { it.layer == id }) setSelection(emptyList())
        history.execute(LayerProps(document, layer, props(layer), props(layer).copy(visible = visible)))
    }

    fun renameLayer(id: LayerId, name: String?) {
        val layer = document.layer(id) ?: return
        val clean = name?.trim()?.takeIf { it.isNotEmpty() }
        if (clean != layer.name) history.execute(LayerProps(document, layer, props(layer), props(layer).copy(name = clean)))
    }

    /** Key of the opacity-slider session in progress, so one drag is one undo step. */
    private var opacitySession: Any? = null

    fun setLayerOpacity(id: LayerId, opacity: Float) {
        val layer = document.layer(id) ?: return
        val key = opacitySession ?: Any().also { opacitySession = it }
        history.execute(LayerProps(document, layer, props(layer), props(layer).copy(opacity = opacity.coerceIn(0f, 1f)), mergeKey = key))
    }

    fun commitLayerOpacity() { opacitySession = null }

    /** Makes the active layer visible before drawing on it – drawing blind on a hidden layer helps no one. */
    private fun ensureActiveLayerVisible() {
        val layer = document.layer(session.activeLayer) ?: return
        if (!layer.visible) history.execute(LayerProps(document, layer, props(layer), props(layer).copy(visible = true)))
    }

    /** The selected strokes (empty when nothing is selected). */
    fun selectedStrokes(): List<StrokeObject> = dry.selection

    fun clearSelection() { if (dry.selection.isNotEmpty() && mode != Mode.Transforming) setSelection(emptyList()) }

    /** Pending eyedropper: called once with the colour (opaque ARGB) of the stroke tapped next, or null for none. */
    private var eyedropper: ((Int?) -> Unit)? = null

    fun startEyedropper(onPicked: (Int?) -> Unit) { eyedropper = onPicked }

    fun cancelEyedropper() { eyedropper = null }

    /** Copies the selection a little down and to the right and selects the copies. */
    fun duplicateSelection() {
        val selected = dry.selection
        if (selected.isEmpty() || mode == Mode.Transforming) return
        val offset = DuplicateOffsetDp * density / camera.scale
        val copies = selected.sortedBy { it.id }.map { it.duplicate(document.newId(), offset, offset) }
        val frame = dry.selectionFrame?.transformed(Affine2D.translation(offset, offset))
        history.execute(AddStrokes(document, copies))
        setSelection(copies, frame)
    }

    /** New colour for the selected strokes; each keeps its own opacity. */
    fun recolorSelection(argb: Int) {
        val selected = dry.selection
        if (selected.isEmpty() || mode == Mode.Transforming) return
        val recolored = selected.map { s ->
            val color = (argb and 0x00FFFFFF) or (s.spec.argb and 0xFF000000.toInt())
            s.restyled(s.stroke.copy(s.stroke.brush.copyWithColorIntArgb(color)), s.spec.copy(argb = color))
        }
        setSelection(recolored, dry.selectionFrame)
        history.execute(ReplaceStrokes(document, selected, recolored))
    }

    /** Strokes as they were when the width slider was first moved for this selection. */
    private var widthBase: List<StrokeObject>? = null

    /**
     * Sets the selected strokes' width to [factor] × their width when the slider was first touched. The meshes are
     * regenerated from the original pen input; consecutive calls merge into one undo step.
     */
    fun setSelectionWidth(factor: Float) {
        val selected = dry.selection
        if (selected.isEmpty() || mode == Mode.Transforming) return
        val base = widthBase ?: selected
        val resized = base.map { s ->
            val size = (s.spec.size * factor).coerceAtLeast(0.05f)
            val brush = s.stroke.brush.copy(s.stroke.brush.family, size, s.stroke.brush.epsilon)
            s.restyled(s.stroke.copy(brush), s.spec.copy(size = size))
        }
        setSelection(resized, dry.selectionFrame)
        widthBase = base
        history.execute(ReplaceStrokes(document, selected, resized, mergeKey = base))
    }

    /** Ends a width-slider drag, so the next one starts from the current widths. */
    fun commitSelectionWidth() { widthBase = null }

    // ----------------------------------------------------------------------------------- hover and mouse

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        val tool = ev.getToolType(0)
        when (ev.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> if (tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER) {
                lastStylusTime = SystemClock.uptimeMillis()
                dry.cursorX = ev.x; dry.cursorY = ev.y
                val sideEraser = ev.isButtonPressed(MotionEvent.BUTTON_STYLUS_PRIMARY) && config.tools.sideButton == SideButtonAction.Eraser
                dry.cursorRadius = if (config.tool is Tool.Eraser || sideEraser) eraserRadiusPx().toFloat()
                else (config.settings.size * density / 2).toFloat()
                dry.invalidate()
                return true
            }
            MotionEvent.ACTION_HOVER_EXIT -> { dry.cursorX = Float.NaN; dry.invalidate(); return true }
            MotionEvent.ACTION_SCROLL -> {
                cancelAnimation()
                val v = ev.getAxisValue(MotionEvent.AXIS_VSCROLL).toDouble()
                val x = ev.x.toDouble(); val y = ev.y.toDouble()
                camera = if (ev.metaState and android.view.KeyEvent.META_CTRL_ON != 0) camera.transformed(x, y, x, y, rotateBy = v * PI / 36)
                else camera.transformed(x, y, x, y, scaleBy = Math.pow(1.15, v))
                publish()
                return true
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    // -------------------------------------------------------------------------------------------- actions

    // All document changes go through the history; historyChanged() refreshes view, selection and buttons.

    fun undo() { if (mode == Mode.Idle || mode == Mode.Navigating) history.undo() }

    fun redo() { if (mode == Mode.Idle || mode == Mode.Navigating) history.redo() }

    /** Removes everything as one undoable step. */
    fun clear() {
        if (document.strokeCount > 0) history.execute(RemoveStrokes(document, document.strokes.toList()))
    }

    fun deleteSelection() {
        val selected = dry.selection
        if (selected.isEmpty()) return
        setSelection(emptyList())
        history.execute(RemoveStrokes(document, selected))
    }

    /** Records the strokes the eraser removed during this gesture as one undo step. */
    private fun finishErase() {
        if (erased.isNotEmpty()) {
            history.record(RemoveStrokes(document, erased.toList()))
            erased.clear()
        }
        mode = Mode.Idle; drawPointer = -1
        dry.cursorX = Float.NaN
        dry.invalidate()
    }

    private fun cancelLasso() {
        dry.lassoPath = null; lassoN = 0; lassoReach = 0f
        mode = Mode.Idle; drawPointer = -1
        dry.invalidate()
    }

    private fun eraserRadiusPx(): Double = config.tools.eraserSize * density / 2

    // ------------------------------------------------------------------------------------------- keyboard

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val ctrl = event.isCtrlPressed
        when {
            ctrl && keyCode == KeyEvent.KEYCODE_Z && event.isShiftPressed -> redo()
            ctrl && keyCode == KeyEvent.KEYCODE_Z -> undo()
            ctrl && keyCode == KeyEvent.KEYCODE_Y -> redo()
            ctrl && keyCode == KeyEvent.KEYCODE_0 -> fitToContent()
            ctrl && keyCode == KeyEvent.KEYCODE_1 -> resetView()
            (keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_FORWARD_DEL) && dry.selection.isNotEmpty() -> deleteSelection()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    /** Adds synthetic content (built off the main thread) and frames it. */
    fun addSynthetic(objs: List<StrokeObject>, extent: Double, genMs: Double) {
        cancelAnimation()
        val t0 = SystemClock.elapsedRealtimeNanos()
        history.execute(AddStrokes(document, objs))
        val addMs = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
        // Show the whole generated area.
        val fit = minOf(camera.viewportWidth, camera.viewportHeight) / (extent * density)
        camera = camera.copy(centerX = 0.0, centerY = 0.0, zoom = fit.coerceIn(Camera.MinZoom, 1.0), rotation = 0.0)
        val msg = "${objs.size} streck genererade på %.0f ms (index %.1f ms)".format(genMs, addMs)
        Log.i(Tag, msg)
        stats = stats.copy(message = msg)
        publish()
    }

    // ---------------------------------------------------------------------------------------- benchmark

    /**
     * Scripted pan / pinch-zoom / rotate for [durationMs] while collecting frame metrics. Reproducible numbers for
     * the spike report (logcat tag PenselSpike).
     */
    fun runBenchmark(durationMs: Long = 8_000) {
        cancelAnimation()
        val start = camera
        frameTimes.clear()
        val t0 = SystemClock.uptimeMillis()
        val choreographer = Choreographer.getInstance()
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val t = (SystemClock.uptimeMillis() - t0).toDouble() / durationMs
                if (t >= 1.0) {
                    camera = start
                    val s = summary()
                    val msg = "BENCH strokes=${document.strokeCount} chunks=${document.chunkCount} frames=${s.frames} " +
                        "p50=%.2f p95=%.2f p99=%.2f ms, >8.3 ms: %.1f %%".format(s.p50, s.p95, s.p99, s.jank)
                    Log.i(Tag, msg)
                    postDelayed({ dry.dumpChunks() }, 1000)
                    stats = stats.copy(message = msg); publish()
                    return
                }
                // Zoom out 1 → 1/12 → 1 (log-space), slow rotation, circular pan.
                val zoom = start.zoom * Math.pow(12.0, -sin(t * PI))
                camera = start.copy(
                    zoom = zoom,
                    rotation = sin(t * 2 * PI) * 0.6,
                    centerX = start.centerX + cos(t * 4 * PI) * 300 / zoom,
                    centerY = start.centerY + sin(t * 4 * PI) * 300 / zoom,
                )
                choreographer.postFrameCallback(this)
            }
        }
        choreographer.postFrameCallback(callback)
    }

    // -------------------------------------------------------------------------------------- frame metrics

    private val frameTimes = ArrayList<Double>()
    private var metricsWindow: Window? = null
    private val metricsListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val ms = metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1e6
        synchronized(frameTimes) { frameTimes += ms; if (frameTimes.size > 2_000) frameTimes.subList(0, 1_000).clear() }
    }

    private data class Summary(val frames: Int, val p50: Double, val p95: Double, val p99: Double, val jank: Double)

    private fun summary(): Summary {
        val sorted = synchronized(frameTimes) { frameTimes.sorted() }
        if (sorted.isEmpty()) return Summary(0, 0.0, 0.0, 0.0, 0.0)
        fun p(q: Double) = sorted[((sorted.size - 1) * q).toInt()]
        // 120 Hz budget.
        val jank = sorted.count { it > 8.34 } * 100.0 / sorted.size
        return Summary(sorted.size, p(0.5), p(0.95), p(0.99), jank)
    }

    private var publishPending = false

    /** Coalesces stats updates to at most one per frame. */
    private fun publish() {
        if (publishPending) return
        publishPending = true
        postOnAnimation {
            publishPending = false
            val s = summary()
            stats = stats.copy(
                strokes = document.strokeCount,
                chunks = document.chunkCount,
                visibleChunks = dry.lastVisibleChunks,
                zoomPercent = (camera.zoom * 100).toInt(),
                frameP50Ms = s.p50, frameP95Ms = s.p95, frameP99Ms = s.p99, jankPercent = s.jank, frames = s.frames,
                fingerDraws = fingerDraws,
            )
            onStats(stats)
        }
    }

    fun resetFrameStats() { synchronized(frameTimes) { frameTimes.clear() }; publish() }

    fun changeFingerDraws(enabled: Boolean) { fingerDraws = enabled; session.fingerModeChosen = true; lastStylusTime = -10_000L; publish() }

    companion object {
        const val Tag = "PenselSpike"
        const val PalmWindowMs = 400L
        const val PinchGraceMs = 250L
        const val TapMaxMs = 250L
        const val TapSlopDp = 20.0
        /** How close (dp) a tap must be to a stroke to select it. */
        const val TapHitDp = 10.0
        /** Touch radius (dp) of the selection's corner and rotation handles. */
        const val HandleTouchDp = 24.0
        /** Space (dp) between the selected strokes and their frame. */
        const val FramePaddingDp = 8.0
        /** How far (dp) a duplicate lands from the original. */
        const val DuplicateOffsetDp = 24.0
        const val CameraAnimMs = 320.0
        const val FitPaddingDp = 48.0
        const val FitMaxZoom = 2.0
        /** Fling friction per second; ~1/4 s time constant feels like a sheet of paper on a desk. */
        const val FlingFriction = 4.0
        const val FlingStopDp = 10.0
        const val FlingMinDp = 250.0
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Rounded view state for the zoom indicator. */
data class ViewInfo(val zoomPercent: Int = 100, val rotationDegrees: Int = 0)

/** Velocity of the gesture's focal point from the samples of the last [WindowMs] (px/s). */
internal class VelocitySampler {
    private val t = LongArray(Size); private val x = DoubleArray(Size); private val y = DoubleArray(Size)
    private var count = 0; private var head = 0

    fun reset() { count = 0; head = 0 }

    fun add(timeMs: Long, px: Double, py: Double) {
        t[head] = timeMs; x[head] = px; y[head] = py
        head = (head + 1) % Size
        if (count < Size) count++
    }

    /** Null when the fingers rested before lifting (newest sample older than [StaleMs]) or there is too little data. */
    fun estimate(releaseMs: Long): Pair<Double, Double>? {
        if (count < 2) return null
        val newest = (head - 1 + Size) % Size
        if (releaseMs - t[newest] > StaleMs) return null
        var oldest = newest
        for (k in 1 until count) {
            val i = (newest - k + Size) % Size
            if (t[newest] - t[i] > WindowMs) break
            oldest = i
        }
        val dt = (t[newest] - t[oldest]) / 1000.0
        if (dt <= 0.0) return null
        return (x[newest] - x[oldest]) / dt to (y[newest] - y[oldest]) / dt
    }

    private companion object {
        const val Size = 16
        const val WindowMs = 80L
        const val StaleMs = 40L
    }
}
