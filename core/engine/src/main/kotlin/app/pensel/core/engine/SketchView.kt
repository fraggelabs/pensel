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
)

/** Whether undo/redo can do anything right now (drives the buttons' enabled state). */
data class HistoryState(val canUndo: Boolean = false, val canRedo: Boolean = false)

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
            field = value
            if (dry.background != value.background) { dry.background = value.background; dry.invalidate() }
        }

    var onStats: (SketchStats) -> Unit = {}
    /** Zoom (percent) and rotation (degrees) for the UI's zoom indicator; called only when the rounded values change. */
    var onView: (ViewInfo) -> Unit = {}
    var onHistory: (HistoryState) -> Unit = {}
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
        }

    // ------------------------------------------------------------------------------------------ input state

    private enum class Mode { Idle, Drawing, Navigating, Erasing, Lasso }
    private var mode = Mode.Idle
    private var drawPointer = -1
    private var drawIsStylus = false
    private var drawStartTime = 0L
    private var strokeId: InProgressStrokeId? = null
    /** World origin and brush of each wet stroke, needed when Ink hands it back as finished. */
    private class PendingStroke(val originX: Double, val originY: Double, val spec: BrushSpec)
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
        if (dry.selection.isNotEmpty() && dry.selection.any { !document.contains(it) }) {
            dry.selection = emptyList()
            stats = stats.copy(selected = 0)
        }
        dry.invalidate()
        onHistory(HistoryState(history.canUndo, history.canRedo))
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
            added += StrokeObject(document.newId(), p.originX, p.originY, stroke, p.spec)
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
        if (isStylus) { lastStylusTime = now; if (fingerDraws) { fingerDraws = false; publish() } }

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (action == MotionEvent.ACTION_DOWN) { requestUnbufferedDispatch(ev); cancelAnimation() }
                when {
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
                    mode == Mode.Drawing || mode == Mode.Erasing || mode == Mode.Lasso -> {
                        // A second finger: a young finger stroke was really the start of a pinch.
                        if (!drawIsStylus) {
                            when (mode) {
                                Mode.Erasing -> finishErase()
                                Mode.Lasso -> cancelLasso()
                                else -> if (now - drawStartTime < PinchGraceMs) cancelActiveStroke(ev) else finishActivePointer(ev)
                            }
                            startNavigation(ev)
                        }
                    }
                    mode == Mode.Navigating -> { addNavPointer(ev, pointerId); tapMaxPointers = maxOf(tapMaxPointers, ev.pointerCount) }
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
                Mode.Idle -> Unit
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                val canceled = ev.flags and MotionEvent.FLAG_CANCELED != 0
                when {
                    pointerId == drawPointer && mode == Mode.Drawing ->
                        if (canceled) cancelActiveStroke(ev) else finishActivePointer(ev)
                    pointerId == drawPointer && mode == Mode.Erasing -> finishErase()
                    pointerId == drawPointer && mode == Mode.Lasso -> finishLasso()
                    mode == Mode.Navigating -> removeNavPointer(ev, pointerId, lifted = action == MotionEvent.ACTION_UP)
                }
                if (action == MotionEvent.ACTION_UP && mode != Mode.Idle && mode != Mode.Navigating) {
                    if (mode == Mode.Erasing) finishErase() else if (mode == Mode.Lasso) cancelLasso()
                    mode = Mode.Idle
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (mode == Mode.Drawing) cancelActiveStroke(ev)
                if (mode == Mode.Erasing) finishErase()
                if (mode == Mode.Lasso) cancelLasso()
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
        when {
            sideButton || config.tool is Tool.Eraser -> {
                mode = Mode.Erasing
                val inv = camera.localFromScreen()
                val x = ev.getX(index).toDouble(); val y = ev.getY(index).toDouble()
                lastEraseX = inv.mapX(x, y); lastEraseY = inv.mapY(x, y)
                erase(ev)
            }
            config.tool is Tool.Lasso -> {
                mode = Mode.Lasso
                lassoN = 0; lassoPath.reset()
                dry.selection = emptyList()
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
        val spec = BrushSpec.of(config.brush, config.settings, config.color, zoom = camera.zoom.toFloat())
        val brush = BrushCatalog.brush(spec, zoom = camera.zoom.toFloat(), density = density.toFloat())
        val id = wet.startStroke(ev, drawPointer, brush, motionToLocal, identity)
        pending[id] = PendingStroke(ox, oy, spec)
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

    private fun extendLasso(ev: MotionEvent) {
        val i = ev.findPointerIndex(drawPointer); if (i < 0) return
        val inv = camera.localFromScreen()
        for (h in 0..ev.historySize) {
            val sx = (if (h < ev.historySize) ev.getHistoricalX(i, h) else ev.getX(i))
            val sy = (if (h < ev.historySize) ev.getHistoricalY(i, h) else ev.getY(i))
            if (lassoN == lassoXs.size) { lassoXs = lassoXs.copyOf(lassoN * 2); lassoYs = lassoYs.copyOf(lassoN * 2) }
            lassoXs[lassoN] = inv.mapX(sx.toDouble(), sy.toDouble()); lassoYs[lassoN] = inv.mapY(sx.toDouble(), sy.toDouble()); lassoN++
            if (lassoPath.isEmpty) lassoPath.moveTo(sx, sy) else lassoPath.lineTo(sx, sy)
        }
        dry.lassoPath = lassoPath
        dry.invalidate()
    }

    private fun finishLasso() {
        val t0 = SystemClock.elapsedRealtimeNanos()
        val selected = document.lasso(lassoXs, lassoYs, lassoN, threshold = config.tools.lassoMode.coverage)
        val ms = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
        Log.i(Tag, "lasso: ${selected.size} of ${document.strokeCount} strokes in %.2f ms (polygon $lassoN points)".format(ms))
        dry.selection = selected
        dry.lassoPath = null
        mode = Mode.Idle; drawPointer = -1
        dry.invalidate()
        stats = stats.copy(lastLassoMs = ms, selected = selected.size)
        publish()
    }

    // ----------------------------------------------------------------------------------- hover and mouse

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        val tool = ev.getToolType(0)
        when (ev.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> if (tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER) {
                lastStylusTime = SystemClock.uptimeMillis()
                dry.cursorX = ev.x; dry.cursorY = ev.y
                dry.cursorRadius = if (config.tool is Tool.Eraser || ev.isButtonPressed(MotionEvent.BUTTON_STYLUS_PRIMARY)) eraserRadiusPx().toFloat()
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
        dry.selection = emptyList()
        stats = stats.copy(selected = 0)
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
        dry.lassoPath = null; lassoN = 0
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

    fun changeFingerDraws(enabled: Boolean) { fingerDraws = enabled; lastStylusTime = -10_000L; publish() }

    companion object {
        const val Tag = "PenselSpike"
        const val PalmWindowMs = 400L
        const val PinchGraceMs = 250L
        const val TapMaxMs = 250L
        const val TapSlopDp = 20.0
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
