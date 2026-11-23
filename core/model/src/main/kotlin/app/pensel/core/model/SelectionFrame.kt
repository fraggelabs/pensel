package app.pensel.core.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin

/**
 * The box around a selection: a rectangle in world units that turns and scales with the selection, so the
 * handles stay on the content after a rotation instead of growing into an ever larger axis-aligned box.
 */
data class SelectionFrame(
    val centerX: Double,
    val centerY: Double,
    val halfWidth: Double,
    val halfHeight: Double,
    /** Radians, same convention as [Camera.rotation]. */
    val angle: Double = 0.0,
) {
    /** Corner [index] (0 = top-left, 1 = top-right, 2 = bottom-right, 3 = bottom-left in the frame's own axes). */
    fun cornerX(index: Int): Double = centerX + localX(index) * cos(angle) - localY(index) * sin(angle)
    fun cornerY(index: Int): Double = centerY + localX(index) * sin(angle) + localY(index) * cos(angle)

    private fun localX(index: Int) = if (index == 0 || index == 3) -halfWidth else halfWidth
    private fun localY(index: Int) = if (index < 2) -halfHeight else halfHeight

    /** Point above the top edge's middle, [distance] world units out, where the rotation handle sits. */
    fun rotationHandleX(distance: Double): Double = centerX + (halfHeight + distance) * sin(angle)
    fun rotationHandleY(distance: Double): Double = centerY - (halfHeight + distance) * cos(angle)

    fun contains(x: Double, y: Double, margin: Double = 0.0): Boolean {
        val dx = x - centerX; val dy = y - centerY
        val lx = dx * cos(angle) + dy * sin(angle)
        val ly = -dx * sin(angle) + dy * cos(angle)
        return abs(lx) <= halfWidth + margin && abs(ly) <= halfHeight + margin
    }

    /** The frame after a similarity transform (move, uniform scale, rotation) of the world. */
    fun transformed(m: Affine2D): SelectionFrame {
        val s = m.uniformScale
        return SelectionFrame(
            centerX = m.mapX(centerX, centerY),
            centerY = m.mapY(centerX, centerY),
            halfWidth = halfWidth * s,
            halfHeight = halfHeight * s,
            angle = Camera.normalizeAngle(angle + atan2(m.b, m.a)),
        )
    }

    companion object {
        /** Upright frame around world bounds, grown by [padding] on every side. */
        fun around(minX: Double, minY: Double, maxX: Double, maxY: Double, padding: Double = 0.0) = SelectionFrame(
            centerX = (minX + maxX) / 2,
            centerY = (minY + maxY) / 2,
            halfWidth = max((maxX - minX) / 2, 0.0) + padding,
            halfHeight = max((maxY - minY) / 2, 0.0) + padding,
        )
    }
}

/**
 * Turns pointer movement on a selection handle into a world transform. All coordinates are world units; the
 * result maps the selection's state at gesture start to its state now (not an increment).
 */
object SelectionGestures {
    /** Smallest scale a corner drag may reach, so a selection never collapses to nothing. */
    const val MinScale = 0.05

    fun move(startX: Double, startY: Double, x: Double, y: Double): Affine2D = Affine2D.translation(x - startX, y - startY)

    /**
     * Uniform scale around the corner opposite [corner]. The factor is the pointer's progress along the diagonal,
     * so sideways jitter does not change the size.
     */
    fun scale(frame: SelectionFrame, corner: Int, startX: Double, startY: Double, x: Double, y: Double): Affine2D {
        val opposite = (corner + 2) % 4
        val px = frame.cornerX(opposite); val py = frame.cornerY(opposite)
        val sx = startX - px; val sy = startY - py
        val len2 = sx * sx + sy * sy
        if (len2 < 1e-12) return Affine2D.Identity
        val f = max(((x - px) * sx + (y - py) * sy) / len2, MinScale)
        return Affine2D.around(px, py, Affine2D.scaling(f))
    }

    /**
     * Rotation around the frame centre by the angle the pointer has swept. The frame's resulting angle snaps to
     * multiples of [snapStep] when within [snapWithin].
     */
    fun rotate(
        frame: SelectionFrame,
        startX: Double, startY: Double, x: Double, y: Double,
        snapStep: Double = PI / 4,
        snapWithin: Double = Math.toRadians(4.0),
    ): Affine2D {
        val cx = frame.centerX; val cy = frame.centerY
        var delta = Camera.normalizeAngle(atan2(y - cy, x - cx) - atan2(startY - cy, startX - cx))
        val result = frame.angle + delta
        val nearest = round(result / snapStep) * snapStep
        if (abs(result - nearest) <= snapWithin) delta = nearest - frame.angle
        return Affine2D.around(cx, cy, Affine2D.rotation(delta))
    }
}
