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
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/**
 * One vector stroke. Ink geometry is in *local* float coordinates; [originX]/[originY] place it in the
 * double-precision world (floating origin). [id] is also the stacking order: higher ids are drawn on top.
 * [spec] describes the brush so the look can be regenerated from the raw input.
 */
class StrokeObject(
    val id: Long,
    val originX: Double,
    val originY: Double,
    val stroke: Stroke,
    val spec: BrushSpec,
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
            minX = originX + box.xMin; minY = originY + box.yMin
            maxX = originX + box.xMax; maxY = originY + box.yMax
        }
    }

    val centerX get() = (minX + maxX) / 2
    val centerY get() = (minY + maxY) / 2

    /** Local input positions as x,y pairs – read once, since per-point access through Ink is a JNI call each. */
    val points: FloatArray by lazy(LazyThreadSafetyMode.NONE) {
        val inputs = stroke.inputs
        val input = StrokeInput()
        FloatArray(inputs.size * 2).also { out ->
            for (i in 0 until inputs.size) {
                inputs.populate(i, input)
                out[2 * i] = input.x; out[2 * i + 1] = input.y
            }
        }
    }
}

/**
 * A square region of the world. Its strokes are recorded once into a [RenderNode] (in chunk-local coordinates at
 * [recordedScale]) and replayed every frame under the camera transform.
 */
class Chunk(val cx: Int, val cy: Int) {
    val originX: Double = cx * SketchDocument.ChunkSize
    val originY: Double = cy * SketchDocument.ChunkSize
    val strokes = ArrayList<StrokeObject>()
    var node: RenderNode? = null
    var dirty = true
    /** Screen pixels per world unit baked into the current recording (anti-aliasing is computed for this scale). */
    var recordedScale = 0.0

    // World bounds of all content (strokes may extend past the chunk square).
    var minX = Double.POSITIVE_INFINITY; var minY = Double.POSITIVE_INFINITY
    var maxX = Double.NEGATIVE_INFINITY; var maxY = Double.NEGATIVE_INFINITY

    fun recomputeBounds() {
        minX = Double.POSITIVE_INFINITY; minY = Double.POSITIVE_INFINITY
        maxX = Double.NEGATIVE_INFINITY; maxY = Double.NEGATIVE_INFINITY
        for (s in strokes) include(s)
    }

    fun include(s: StrokeObject) {
        if (s.minX < minX) minX = s.minX; if (s.minY < minY) minY = s.minY
        if (s.maxX > maxX) maxX = s.maxX; if (s.maxY > maxY) maxY = s.maxY
    }

    fun intersects(x0: Double, y0: Double, x1: Double, y1: Double) =
        strokes.isNotEmpty() && maxX >= x0 && minX <= x1 && maxY >= y0 && minY <= y1
}

/** Spike document: a flat list of strokes bucketed into spatial chunks. Main-thread only. */
class SketchDocument {
    private val chunks = HashMap<Long, Chunk>()
    private val order = ArrayList<StrokeObject>()
    private var nextId = 1L
    /** Largest stroke extent seen; widens spatial queries so long strokes owned by far chunks are not missed. */
    private var maxExtent = 0.0

    val strokeCount get() = order.size
    val chunkCount get() = chunks.size
    val allChunks: Collection<Chunk> get() = chunks.values

    fun newId() = nextId++

    /** All strokes, bottom to top. */
    val strokes: List<StrokeObject> get() = order

    /**
     * Adds [obj] at its place in the stacking order (by id), so a stroke restored by undo goes back under the
     * strokes drawn after it.
     */
    fun add(obj: StrokeObject) {
        insertSorted(order, obj)
        val chunk = chunkFor(obj.centerX, obj.centerY)
        insertSorted(chunk.strokes, obj)
        chunk.include(obj)
        chunk.dirty = true
        maxExtent = max(maxExtent, max(obj.maxX - obj.minX, obj.maxY - obj.minY))
        if (obj.id >= nextId) nextId = obj.id + 1
    }

    fun addAll(objs: List<StrokeObject>) = objs.forEach(::add)

    fun remove(obj: StrokeObject) {
        removeSorted(order, obj)
        val chunk = chunks[key(cellOf(obj.centerX), cellOf(obj.centerY))] ?: return
        removeSorted(chunk.strokes, obj)
        chunk.recomputeBounds()
        chunk.dirty = true
    }

    fun removeAll(objs: List<StrokeObject>) = objs.forEach(::remove)

    fun contains(obj: StrokeObject): Boolean = order.binarySearchById(obj.id) >= 0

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

    /**
     * World bounds of all content as minX, minY, maxX, maxY in [out]; false when the document is empty.
     * Derived from the chunks' bounds, so it costs O(chunks).
     */
    fun contentBounds(out: DoubleArray): Boolean {
        var x0 = Double.POSITIVE_INFINITY; var y0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY; var y1 = Double.NEGATIVE_INFINITY
        for (c in chunks.values) {
            if (c.strokes.isEmpty()) continue
            if (c.minX < x0) x0 = c.minX; if (c.minY < y0) y0 = c.minY
            if (c.maxX > x1) x1 = c.maxX; if (c.maxY > y1) y1 = c.maxY
        }
        if (x0 > x1) return false
        out[0] = x0; out[1] = y0; out[2] = x1; out[3] = y1
        return true
    }

    fun clear() {
        chunks.values.forEach { it.node?.discardDisplayList() }
        chunks.clear(); order.clear(); maxExtent = 0.0
    }

    /** Calls [block] for every non-empty chunk whose content overlaps the world rectangle. */
    inline fun forChunksIn(x0: Double, y0: Double, x1: Double, y1: Double, block: (Chunk) -> Unit) {
        val reach = queryReach()
        val cx0 = cellOf(x0) - reach; val cx1 = cellOf(x1) + reach
        val cy0 = cellOf(y0) - reach; val cy1 = cellOf(y1) + reach
        val cells = (cx1 - cx0 + 1).toLong() * (cy1 - cy0 + 1)
        if (cells > allChunks.size) {
            // Zoomed far out: iterating the existing chunks is cheaper than probing empty cells.
            for (c in allChunks) if (c.intersects(x0, y0, x1, y1)) block(c)
        } else {
            for (cy in cy0..cy1) for (cx in cx0..cx1) {
                val c = chunkAt(cx, cy) ?: continue
                if (c.intersects(x0, y0, x1, y1)) block(c)
            }
        }
    }

    fun queryReach(): Int = ceil(maxExtent / 2 / ChunkSize).toInt()
    fun chunkAt(cx: Int, cy: Int): Chunk? = chunks[key(cx, cy)]

    // ------------------------------------------------------------------------------------------- hit testing

    /**
     * Strokes touched by an eraser swept from (x0,y0) to (x1,y1) with [radius], all in world units.
     * Bounding boxes pre-filter; the exact test runs against the Ink mesh in the stroke's local space.
     */
    fun hitTest(x0: Double, y0: Double, x1: Double, y1: Double, radius: Double): List<StrokeObject> {
        val hits = ArrayList<StrokeObject>()
        val qx0 = minOf(x0, x1) - radius; val qx1 = maxOf(x0, x1) + radius
        val qy0 = minOf(y0, y1) - radius; val qy1 = maxOf(y0, y1) + radius
        forChunksIn(qx0, qy0, qx1, qy1) { chunk ->
            for (s in chunk.strokes) {
                if (s.maxX < qx0 || s.minX > qx1 || s.maxY < qy0 || s.minY > qy1) continue
                val seg = ImmutableSegment(
                    ImmutableVec((x0 - s.originX).toFloat(), (y0 - s.originY).toFloat()),
                    ImmutableVec((x1 - s.originX).toFloat(), (y1 - s.originY).toFloat()),
                )
                val area = ImmutableParallelogram.fromSegmentAndPadding(seg, radius.toFloat())
                if (s.stroke.shape.intersects(area, AffineTransform.IDENTITY)) hits += s
            }
        }
        return hits
    }

    /**
     * Strokes at least [threshold] inside the closed lasso polygon ([xs],[ys] in world units). Coverage is the share
     * of the stroke's input points inside the polygon (even–odd rule).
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
                    if (mask.contains(s.originX + pts[2 * i], s.originY + pts[2 * i + 1])) inside++
                }
                if (inside >= threshold * count) result += s
            }
        }
        return result
    }

    private fun chunkFor(x: Double, y: Double): Chunk {
        val cx = cellOf(x); val cy = cellOf(y)
        return chunks.getOrPut(key(cx, cy)) { Chunk(cx, cy) }
    }

    companion object {
        const val ChunkSize = 1024.0

        fun cellOf(v: Double): Int = floor(v / ChunkSize).toInt()
        fun key(cx: Int, cy: Int): Long = (cx.toLong() shl 32) or (cy.toLong() and 0xFFFFFFFFL)

        fun pointInPolygon(x: Double, y: Double, xs: DoubleArray, ys: DoubleArray, n: Int): Boolean {
            var inside = false
            var j = n - 1
            for (i in 0 until n) {
                if ((ys[i] > y) != (ys[j] > y) && x < (xs[j] - xs[i]) * (y - ys[i]) / (ys[j] - ys[i]) + xs[i]) inside = !inside
                j = i
            }
            return inside
        }
    }
}
