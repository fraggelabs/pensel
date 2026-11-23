package app.pensel.core.model

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Fast point-in-polygon (even–odd rule) for many queries against one polygon, e.g. lasso selection.
 *
 * The polygon's bounding box is divided into [grid]×[grid] cells. Cells crossed by an edge are marked
 * "boundary" and answered exactly; every other cell is wholly inside or outside, which is decided once from
 * its centre. Most queries are therefore a single array lookup instead of a loop over all edges.
 */
class PolygonMask(private val xs: DoubleArray, private val ys: DoubleArray, private val n: Int, private val grid: Int = 128) {
    private val minX: Double
    private val minY: Double
    private val maxX: Double
    private val maxY: Double
    private val cellW: Double
    private val cellH: Double
    /** 0 = outside, 1 = inside, 2 = boundary (exact test needed). */
    private val cells = ByteArray(grid * grid)

    init {
        require(n >= 3) { "A polygon needs at least 3 points" }
        var x0 = Double.POSITIVE_INFINITY; var y0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY; var y1 = Double.NEGATIVE_INFINITY
        for (i in 0 until n) { x0 = min(x0, xs[i]); x1 = max(x1, xs[i]); y0 = min(y0, ys[i]); y1 = max(y1, ys[i]) }
        minX = x0; minY = y0; maxX = x1; maxY = y1
        cellW = max((x1 - x0) / grid, 1e-9)
        cellH = max((y1 - y0) / grid, 1e-9)
        markBoundaryCells()
        // Scanline fill through the cell centres: one pass over the edges per row instead of one per cell.
        val crossings = DoubleArray(n)
        for (cy in 0 until grid) {
            val y = minY + (cy + 0.5) * cellH
            var m = 0
            var j = n - 1
            for (i in 0 until n) {
                if ((ys[i] > y) != (ys[j] > y)) crossings[m++] = (xs[j] - xs[i]) * (y - ys[i]) / (ys[j] - ys[i]) + xs[i]
                j = i
            }
            crossings.sort(0, m)
            var c = 0
            for (cx in 0 until grid) {
                val x = minX + (cx + 0.5) * cellW
                while (c < m && crossings[c] <= x) c++
                val k = cy * grid + cx
                if (cells[k] != 2.toByte()) cells[k] = (c and 1).toByte()
            }
        }
    }

    fun contains(x: Double, y: Double): Boolean {
        if (x < minX || x > maxX || y < minY || y > maxY) return false
        val cx = min(((x - minX) / cellW).toInt(), grid - 1)
        val cy = min(((y - minY) / cellH).toInt(), grid - 1)
        return when (cells[cy * grid + cx].toInt()) {
            0 -> false
            1 -> true
            else -> exact(x, y)
        }
    }

    /** Marks every cell an edge passes through, plus a one-cell margin against rounding at cell borders. */
    private fun markBoundaryCells() {
        var j = n - 1
        for (i in 0 until n) {
            val ax = (xs[j] - minX) / cellW; val ay = (ys[j] - minY) / cellH
            val bx = (xs[i] - minX) / cellW; val by = (ys[i] - minY) / cellH
            // Sample the segment at < half-cell steps; the margin below covers anything in between.
            val steps = (max(abs(bx - ax), abs(by - ay)) * 2).toInt() + 1
            for (s in 0..steps) {
                val t = s.toDouble() / steps
                val cx = floor(ax + (bx - ax) * t).toInt()
                val cy = floor(ay + (by - ay) * t).toInt()
                for (dy in -1..1) for (dx in -1..1) {
                    val gx = cx + dx; val gy = cy + dy
                    if (gx in 0 until grid && gy in 0 until grid) cells[gy * grid + gx] = 2
                }
            }
            j = i
        }
    }

    private fun exact(x: Double, y: Double): Boolean {
        var inside = false
        var j = n - 1
        for (i in 0 until n) {
            if ((ys[i] > y) != (ys[j] > y) && x < (xs[j] - xs[i]) * (y - ys[i]) / (ys[j] - ys[i]) + xs[i]) inside = !inside
            j = i
        }
        return inside
    }
}
