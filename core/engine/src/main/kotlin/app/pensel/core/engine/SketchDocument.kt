package app.pensel.core.engine

import android.graphics.RenderNode
import androidx.ink.geometry.AffineTransform
import androidx.ink.geometry.ImmutableParallelogram
import androidx.ink.geometry.ImmutableSegment
import androidx.ink.geometry.ImmutableVec
import androidx.ink.geometry.Intersection.intersects
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import app.pensel.core.model.BrushSpec
import app.pensel.core.model.PolygonMask
import app.pensel.core.model.Affine2D
import app.pensel.core.model.LayerId
import app.pensel.core.model.LayerRecord
import app.pensel.core.model.ObjectIdGenerator

/**
 * One vector stroke. Ink geometry is in *local* float coordinates; [originX]/[originY] place it in the
 * double-precision world (floating origin). [id] is also the stacking order: higher ids are drawn on top.
 * [spec] describes the brush so the look can be regenerated from the raw input.
 *
 * [transform] maps local stroke coordinates to an offset from the origin: world = origin + transform · local.
 * Moving, scaling and rotating an object only changes origin and transform – the pen data is never rewritten,
 * so edits are lossless. Objects are immutable; an edit replaces the object with a new one of the same [id].
 */
class StrokeObject(
    val id: Long,
    val originX: Double,
    val originY: Double,
    val stroke: Stroke,
    val spec: BrushSpec,
    /** The layer the stroke belongs to. */
    val layer: LayerId,
    val transform: Affine2D = Affine2D.Identity,
    cachedPoints: FloatArray? = null,
) {
    // World-space bounds (doubles), cached for culling, spatial lookup and hit pre-filtering.
    val minX: Double
    val minY: Double
    val maxX: Double
    val maxY: Double

    init {
        val box = stroke.shape.computeBoundingBox()
        if (box == null) {
            minX = originX; minY = originY; maxX = originX; maxY = originY
        } else {
            var x0 = Double.POSITIVE_INFINITY; var y0 = Double.POSITIVE_INFINITY
            var x1 = Double.NEGATIVE_INFINITY; var y1 = Double.NEGATIVE_INFINITY
            for (i in 0 until 4) {
                val lx = (if (i and 1 == 0) box.xMin else box.xMax).toDouble()
                val ly = (if (i < 2) box.yMin else box.yMax).toDouble()
                val x = transform.mapX(lx, ly); val y = transform.mapY(lx, ly)
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
            }
            minX = originX + x0; minY = originY + y0
            maxX = originX + x1; maxY = originY + y1
        }
    }

    val centerX get() = (minX + maxX) / 2
    val centerY get() = (minY + maxY) / 2

    private var pointCache = cachedPoints

    /** Local input positions as x,y pairs – read once, since per-point access through Ink is a JNI call each. */
    val points: FloatArray
        get() = pointCache ?: run {
            val inputs = stroke.inputs
            val input = StrokeInput()
            FloatArray(inputs.size * 2).also { out ->
                for (i in 0 until inputs.size) {
                    inputs.populate(i, input)
                    out[2 * i] = input.x; out[2 * i + 1] = input.y
                }
                pointCache = out
            }
        }

    /** World x of local point ([lx], [ly]). */
    fun worldX(lx: Double, ly: Double): Double = originX + transform.mapX(lx, ly)
    fun worldY(lx: Double, ly: Double): Double = originY + transform.mapY(lx, ly)

    /** This object after the world transform [m] (a move, scale or rotation of the selection). Same id. */
    fun transformedBy(m: Affine2D): StrokeObject = StrokeObject(
        id = id,
        // The origin travels with the content, so the stored transform stays free of large translations.
        originX = m.mapX(originX, originY),
        originY = m.mapY(originX, originY),
        stroke = stroke,
        spec = spec,
        layer = layer,
        transform = m.linear * transform,
        cachedPoints = pointCache,
    )

    /** Same geometry, new look (colour, width, brush). Same id. */
    fun restyled(stroke: Stroke, spec: BrushSpec) = StrokeObject(id, originX, originY, stroke, spec, layer, transform, pointCache)

    /** The same stroke on another layer. */
    fun movedTo(layer: LayerId) = StrokeObject(id, originX, originY, stroke, spec, layer, transform, pointCache)

    /** A copy with a new identity, shifted by ([dx], [dy]) world units. */
    fun duplicate(newId: Long, dx: Double, dy: Double) = StrokeObject(newId, originX + dx, originY + dy, stroke, spec, layer, transform, pointCache)
}

/**
 * A run of strokes that are consecutive in the stacking order (ids ascending) and close together in the world.
 * Its strokes are recorded once into a [RenderNode] (in batch-local coordinates at [recordedScale]) and replayed
 * every frame under the camera transform.
 *
 * Batches replace the spatial grid of the spike: a grid cell drew all its strokes before the next cell, so strokes
 * in different cells could overlap in the wrong order. Batches are drawn in id order, so the stacking is always
 * right, and their bounds still let off-screen batches be skipped.
 */
class Chunk internal constructor(val seq: Long, val originX: Double, val originY: Double) {
    val strokes = ArrayList<StrokeObject>()
    var node: RenderNode? = null
    var dirty = true
    /** Screen pixels per world unit baked into the current recording (anti-aliasing is computed for this scale). */
    var recordedScale = 0.0

    var minX = Double.POSITIVE_INFINITY; var minY = Double.POSITIVE_INFINITY
    var maxX = Double.NEGATIVE_INFINITY; var maxY = Double.NEGATIVE_INFINITY

    val firstId: Long get() = strokes.first().id
    val lastId: Long get() = strokes.last().id

    fun recomputeBounds() {
        minX = Double.POSITIVE_INFINITY; minY = Double.POSITIVE_INFINITY
        maxX = Double.NEGATIVE_INFINITY; maxY = Double.NEGATIVE_INFINITY
        for (s in strokes) include(s)
    }

    fun include(s: StrokeObject) {
        if (s.minX < minX) minX = s.minX; if (s.minY < minY) minY = s.minY
        if (s.maxX > maxX) maxX = s.maxX; if (s.maxY > maxY) maxY = s.maxY
    }

    /** Whether [s] can join this batch at the top without making it too large to cull or re-record cheaply. */
    internal fun accepts(s: StrokeObject): Boolean {
        if (strokes.size >= SketchDocument.BatchMaxStrokes) return false
        val w = maxOf(maxX, s.maxX) - minOf(minX, s.minX)
        val h = maxOf(maxY, s.maxY) - minOf(minY, s.minY)
        return w <= SketchDocument.BatchMaxExtent && h <= SketchDocument.BatchMaxExtent
    }

    /** Whether [s] can join this batch without making it larger than [SketchDocument.BatchMaxExtent] (or it is empty). */
    internal fun fitsSpatially(s: StrokeObject): Boolean {
        if (strokes.isEmpty()) return true
        val w = maxOf(maxX, s.maxX) - minOf(minX, s.minX)
        val h = maxOf(maxY, s.maxY) - minOf(minY, s.minY)
        return w <= SketchDocument.BatchMaxExtent && h <= SketchDocument.BatchMaxExtent
    }

    fun intersects(x0: Double, y0: Double, x1: Double, y1: Double) =
        strokes.isNotEmpty() && maxX >= x0 && minX <= x1 && maxY >= y0 && minY <= y1

    internal fun release() { node?.discardDisplayList(); node = null }
}

/**
 * One layer of the drawing. [number] is its default name ("Layer 3") until the user names it.
 * Its strokes live in [batches], bottom to top.
 */
class Layer internal constructor(val id: LayerId, val number: Int) {
    var name: String? = null
        internal set
    var visible = true
        internal set
    var opacity = 1f
        internal set
    val batches = ArrayList<Chunk>()
    val strokeCount: Int get() = batches.sumOf { it.strokes.size }
}

/** The document: layers of vector strokes. Main-thread only; every change goes through a command. */
class SketchDocument {
    private val layerList = ArrayList<Layer>()
    private val order = ArrayList<StrokeObject>()
    /** Stroke ids: unique across devices (for sync) and in creation order (= stacking order). Thread-safe. */
    val ids = ObjectIdGenerator()
    private var nextBatch = 1L
    private var nextLayerNumber = 1

    // Change tracking for incremental autosave: the latest state of every stroke touched since the last save
    // (null = removed), and whether anything about the layers changed.
    private val changedStrokes = HashMap<Long, StrokeObject?>()
    private var layersChanged = false
    private var everythingChanged = false

    /** Called after every change (on the main thread). The autosave listens here. */
    var onChange: () -> Unit = {}

    private fun strokeChanged(obj: StrokeObject, present: Boolean) {
        changedStrokes[obj.id] = if (present) obj else null
        onChange()
    }

    private fun layersChanged() {
        layersChanged = true
        onChange()
    }

    /** Layers, bottom to top. */
    val layers: List<Layer> get() = layerList
    val strokeCount get() = order.size
    val chunkCount get() = layerList.sumOf { it.batches.size }
    val allChunks: Sequence<Chunk> get() = layerList.asSequence().flatMap { it.batches.asSequence() }

    /** All strokes, bottom to top within each layer (by id). */
    val strokes: List<StrokeObject> get() = order

    init { addLayer(newLayer(), 0) }

    fun newId(): Long = ids.next()

    fun layer(id: LayerId): Layer? = layerList.firstOrNull { it.id == id }

    // ------------------------------------------------------------------------------------------------ strokes

    /**
     * Adds [obj] to its layer at its place in the stacking order (by id), so a stroke restored by undo goes back
     * under the strokes drawn after it.
     */
    fun add(obj: StrokeObject) {
        val layer = layer(obj.layer) ?: layerList.last()
        insertSorted(order, obj)
        ids.observe(obj.id)
        val batches = layer.batches
        val batch = when {
            batches.isEmpty() -> null
            obj.id > batches.last().lastId -> batches.last().takeIf { it.accepts(obj) }
            // Somewhere in the middle (undo, redo, an edited object): the batch whose range it falls in – unless the
            // object now lies far from that batch (moved a long way), which would stretch its bounds and spoil culling.
            else -> {
                val i = batchIndexFor(batches, obj.id)
                if (batches[i].fitsSpatially(obj)) batches[i] else splitFor(batches, i, obj)
            }
        } ?: Chunk(nextBatch++, obj.originX, obj.originY).also { batches += it }
        insertSorted(batch.strokes, obj)
        batch.include(obj)
        batch.dirty = true
        strokeChanged(obj, present = true)
    }

    /**
     * A new batch of its own for [obj], placed so batches stay in id order: before batch [i] when [obj] is below it,
     * otherwise right after the part of batch [i] below [obj] (the part above moves into a further new batch).
     */
    private fun splitFor(batches: ArrayList<Chunk>, i: Int, obj: StrokeObject): Chunk {
        val own = Chunk(nextBatch++, obj.originX, obj.originY)
        val b = batches[i]
        if (obj.id < b.firstId) {
            batches.add(i, own)
            return own
        }
        val above = b.strokes.filter { it.id > obj.id }
        if (above.isNotEmpty()) {
            b.strokes.removeAll(above.toSet())
            b.recomputeBounds(); b.dirty = true
            val tail = Chunk(nextBatch++, b.originX, b.originY)
            tail.strokes += above
            tail.recomputeBounds(); tail.dirty = true
            batches.add(i + 1, tail)
        }
        batches.add(i + 1, own)
        return own
    }

    fun addAll(objs: List<StrokeObject>) = objs.forEach(::add)

    fun remove(obj: StrokeObject) {
        removeSorted(order, obj)
        strokeChanged(obj, present = false)
        val layer = layer(obj.layer) ?: return
        val batches = layer.batches
        if (batches.isEmpty()) return
        val i = batchIndexFor(batches, obj.id)
        val batch = batches[i]
        removeSorted(batch.strokes, obj)
        if (batch.strokes.isEmpty()) { batch.release(); batches.removeAt(i) } else { batch.recomputeBounds(); batch.dirty = true }
    }

    fun removeAll(objs: List<StrokeObject>) = objs.forEach(::remove)

    /** Whether this exact object (not just an object with its id) is in the document. */
    fun contains(obj: StrokeObject): Boolean = order.binarySearchById(obj.id).let { it >= 0 && order[it] === obj }

    /** Index of the last batch whose first id is ≤ [id] (or 0). */
    private fun batchIndexFor(batches: List<Chunk>, id: Long): Int {
        var lo = 0; var hi = batches.lastIndex; var found = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (batches[mid].firstId <= id) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }

    private fun insertSorted(list: ArrayList<StrokeObject>, obj: StrokeObject) {
        // New strokes almost always go on top: check the end first.
        if (list.isEmpty() || list[list.lastIndex].id < obj.id) { list += obj; return }
        val i = list.binarySearchById(obj.id)
        if (i >= 0) return // already present
        list.add(-i - 1, obj)
    }

    private fun removeSorted(list: ArrayList<StrokeObject>, obj: StrokeObject) {
        val i = list.binarySearchById(obj.id)
        if (i >= 0) list.removeAt(i)
    }

    private fun List<StrokeObject>.binarySearchById(id: Long): Int = binarySearch { it.id.compareTo(id) }

    // ------------------------------------------------------------------------------------------------- layers

    /** A fresh, empty layer with the next default number. Not in the document until [addLayer]. */
    fun newLayer(): Layer = Layer(LayerId(java.util.UUID.randomUUID().toString()), nextLayerNumber++)

    fun addLayer(layer: Layer, index: Int) {
        layerList.add(index.coerceIn(0, layerList.size), layer)
        for (b in layer.batches) for (s in b.strokes) insertSorted(order, s)
        for (b in layer.batches) b.dirty = true
        for (b in layer.batches) for (s in b.strokes) changedStrokes[s.id] = s
        layersChanged()
    }

    /** Takes [layer] (with its strokes) out of the document; returns its index so undo can put it back. */
    fun removeLayer(layer: Layer): Int {
        val index = layerList.indexOf(layer)
        if (index < 0) return -1
        layerList.removeAt(index)
        for (b in layer.batches) { for (s in b.strokes) { removeSorted(order, s); changedStrokes[s.id] = null }; b.release() }
        layersChanged()
        return index
    }

    fun moveLayer(layer: Layer, toIndex: Int) {
        if (!layerList.remove(layer)) return
        layerList.add(toIndex.coerceIn(0, layerList.size), layer)
        layersChanged()
    }

    fun setLayerProps(layer: Layer, name: String?, visible: Boolean, opacity: Float) {
        layer.name = name; layer.visible = visible; layer.opacity = opacity.coerceIn(0f, 1f)
        layersChanged()
    }

    // -------------------------------------------------------------------------------------------- queries

    /**
     * World bounds of all visible content as minX, minY, maxX, maxY in [out]; false when there is none.
     * Derived from the batches' bounds.
     */
    fun contentBounds(out: DoubleArray): Boolean {
        var x0 = Double.POSITIVE_INFINITY; var y0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY; var y1 = Double.NEGATIVE_INFINITY
        for (layer in layerList) {
            if (!layer.visible) continue
            for (c in layer.batches) {
                if (c.minX < x0) x0 = c.minX; if (c.minY < y0) y0 = c.minY
                if (c.maxX > x1) x1 = c.maxX; if (c.maxY > y1) y1 = c.maxY
            }
        }
        if (x0 > x1) return false
        out[0] = x0; out[1] = y0; out[2] = x1; out[3] = y1
        return true
    }

    /** Frees the cached recordings (the session is being dropped; its content is saved). */
    fun releaseRenderNodes() {
        for (layer in layerList) for (b in layer.batches) { b.release(); b.dirty = true }
    }

    /** Removes every stroke (the layers stay). */
    fun clear() {
        for (layer in layerList) { layer.batches.forEach { it.release() }; layer.batches.clear() }
        for (s in order) changedStrokes[s.id] = null
        order.clear()
        onChange()
    }

    /** Calls [block] for every batch of a visible layer whose content overlaps the world rectangle. */
    inline fun forChunksIn(x0: Double, y0: Double, x1: Double, y1: Double, block: (Chunk) -> Unit) {
        for (layer in layers) {
            if (!layer.visible) continue
            for (c in layer.batches) if (c.intersects(x0, y0, x1, y1)) block(c)
        }
    }

    // ------------------------------------------------------------------------------------------- hit testing

    /**
     * Strokes on visible layers touched by an eraser swept from (x0,y0) to (x1,y1) with [radius], all in world
     * units. Bounding boxes pre-filter; the exact test runs against the Ink mesh in the stroke's local space.
     */
    fun hitTest(x0: Double, y0: Double, x1: Double, y1: Double, radius: Double): List<StrokeObject> {
        val hits = ArrayList<StrokeObject>()
        val qx0 = minOf(x0, x1) - radius; val qx1 = maxOf(x0, x1) + radius
        val qy0 = minOf(y0, y1) - radius; val qy1 = maxOf(y0, y1) + radius
        forChunksIn(qx0, qy0, qx1, qy1) { chunk ->
            for (s in chunk.strokes) {
                if (s.maxX < qx0 || s.minX > qx1 || s.maxY < qy0 || s.minY > qy1) continue
                // Into the stroke's local space, where the Ink mesh lives (inverse of origin + transform).
                val inv = s.transform.inverse()
                val ax = x0 - s.originX; val ay = y0 - s.originY; val bx = x1 - s.originX; val by = y1 - s.originY
                val seg = ImmutableSegment(
                    ImmutableVec(inv.mapX(ax, ay).toFloat(), inv.mapY(ax, ay).toFloat()),
                    ImmutableVec(inv.mapX(bx, by).toFloat(), inv.mapY(bx, by).toFloat()),
                )
                val area = ImmutableParallelogram.fromSegmentAndPadding(seg, (radius / s.transform.uniformScale).toFloat())
                if (s.stroke.shape.intersects(area, AffineTransform.IDENTITY)) hits += s
            }
        }
        return hits
    }

    /** The stroke drawn on top at a point (highest layer, then highest id), or null. */
    fun topmostAt(x: Double, y: Double, radius: Double): StrokeObject? {
        val hits = hitTest(x, y, x, y, radius)
        if (hits.isEmpty()) return null
        val layerIndex = layerList.withIndex().associate { it.value.id to it.index }
        return hits.maxWith(compareBy<StrokeObject>({ layerIndex[it.layer] ?: -1 }, { it.id }))
    }

    /**
     * Strokes on visible layers at least [threshold] inside the closed lasso polygon ([xs],[ys] in world units).
     * Coverage is the share of the stroke's input points inside the polygon (even–odd rule).
     */
    fun lasso(xs: DoubleArray, ys: DoubleArray, n: Int, threshold: Float = 0.5f): List<StrokeObject> {
        if (n < 3) return emptyList()
        var x0 = Double.POSITIVE_INFINITY; var y0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY; var y1 = Double.NEGATIVE_INFINITY
        for (i in 0 until n) { x0 = minOf(x0, xs[i]); x1 = maxOf(x1, xs[i]); y0 = minOf(y0, ys[i]); y1 = maxOf(y1, ys[i]) }
        val result = ArrayList<StrokeObject>()
        val mask = PolygonMask(xs, ys, n)
        forChunksIn(x0, y0, x1, y1) { chunk ->
            for (s in chunk.strokes) {
                if (s.maxX < x0 || s.minX > x1 || s.maxY < y0 || s.minY > y1) continue
                val pts = s.points
                val count = pts.size / 2
                if (count == 0) continue
                var inside = 0
                for (i in 0 until count) {
                    if (mask.contains(s.worldX(pts[2 * i].toDouble(), pts[2 * i + 1].toDouble()), s.worldY(pts[2 * i].toDouble(), pts[2 * i + 1].toDouble()))) inside++
                }
                if (inside >= threshold * count) result += s
            }
        }
        return result
    }

    // ------------------------------------------------------------------------------------------- persistence

    /** Strokes and layers changed since the last [takeChanges], for an incremental save. */
    class Changes(
        val upserts: List<StrokeObject>,
        val deletedIds: List<Long>,
        /** All layers (bottom to top) if any layer changed, else null. */
        val layers: List<LayerRecord>?,
        /** [upserts] holds every stroke and replaces what is stored (after a failed save). */
        val fullRewrite: Boolean,
        val strokeCount: Int,
        val layerCount: Int,
    )

    /** Hands over and forgets the changes since the last call. Main thread. */
    fun takeChanges(): Changes {
        val full = everythingChanged
        val changes = Changes(
            upserts = if (full) order.toList() else changedStrokes.values.filterNotNull(),
            deletedIds = if (full) emptyList() else changedStrokes.entries.filter { it.value == null }.map { it.key },
            layers = if (full || layersChanged) layerRecords() else null,
            fullRewrite = full,
            strokeCount = order.size,
            layerCount = layerList.size,
        )
        changedStrokes.clear(); layersChanged = false; everythingChanged = false
        return changes
    }

    /** The next [takeChanges] rewrites the whole drawing (used after a save failed, so nothing is lost). */
    fun markAllChanged() {
        everythingChanged = true
        onChange()
    }

    fun layerRecords(): List<LayerRecord> = layerList.map { LayerRecord(it.id, it.number, it.name, it.visible, it.opacity) }

    /**
     * Replaces the whole content with a loaded drawing. Strokes whose layer is missing go to the top layer. Without
     * stored layers (a new drawing) the default layer stays. Nothing counts as changed afterwards, except repairs.
     */
    fun restore(layers: List<LayerRecord>, strokes: List<StrokeObject>) {
        for (layer in layerList) layer.batches.forEach { it.release() }
        layerList.clear(); order.clear()
        ids.reset()
        if (layers.isEmpty()) {
            nextLayerNumber = 1
            layerList += newLayer()
        } else {
            for (r in layers) layerList += Layer(r.id, r.number).also { it.name = r.name; it.visible = r.visible; it.opacity = r.opacity.coerceIn(0f, 1f) }
            nextLayerNumber = layers.maxOf { it.number } + 1
        }
        val top = layerList.last().id
        var repaired = false
        for (s in strokes) {
            if (layer(s.layer) != null) add(s) else { add(s.movedTo(top)); repaired = true }
        }
        changedStrokes.clear()
        layersChanged = layers.isEmpty()
        everythingChanged = repaired
    }

    companion object {
        /** Strokes per batch: bounds the cost of re-recording the top batch after each new stroke. */
        const val BatchMaxStrokes = 256
        /** Largest batch extent (world units) – keeps batches small enough to cull and to cache as textures. */
        const val BatchMaxExtent = 1024.0
    }
}
