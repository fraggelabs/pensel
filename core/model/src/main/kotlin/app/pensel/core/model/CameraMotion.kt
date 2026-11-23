package app.pensel.core.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sin

/**
 * Rotation for one two-finger gesture, with a dead zone and right-angle detents.
 *
 * - Rotation does not start until the fingers have turned more than [startThreshold], so an ordinary pinch never
 *   tilts the page. The offset is fixed when rotation starts, so from then on the page follows the fingers
 *   continuously in both directions – also back through the starting angle.
 * - Near a multiple of [snapStep] (0°, 90°, …) the page sticks within ±[detent]. Outside the detent the page catches
 *   up gradually instead of jumping, so the mapping from finger angle to page angle has no steps anywhere.
 */
class RotationGesture(
    private val startRotation: Double,
    private val startThreshold: Double = Math.toRadians(10.0),
    private val detent: Double = Math.toRadians(6.0),
    private val snapStep: Double = PI / 2,
) {
    private var accumulated = 0.0
    private var offset = 0.0
    var rotating = false
        private set

    /** Adds the fingers' rotation since the last event and returns the page rotation the camera should have. */
    fun update(fingerDelta: Double): Double {
        accumulated += fingerDelta
        if (!rotating && abs(accumulated) > startThreshold) {
            rotating = true
            offset = sign(accumulated) * startThreshold
        }
        if (!rotating) return startRotation
        return snap(startRotation + accumulated - offset)
    }

    private fun snap(angle: Double): Double {
        val nearest = round(angle / snapStep) * snapStep
        val d = angle - nearest
        if (abs(d) <= detent) return Camera.normalizeAngle(nearest)
        // Stretch the free range so it reaches the half-way point continuously from the detent's edge.
        val half = snapStep / 2
        val stretched = (abs(d) - detent) * half / (half - detent)
        return Camera.normalizeAngle(nearest + sign(d) * stretched)
    }
}

/**
 * Exponentially decaying fling: velocity v(t) = v0·e^(−k·t), so the travelled distance approaches v0 / k.
 * [friction] k is per second. Units are whatever the velocity uses (screen pixels here).
 */
class FlingDecay(
    private val velocityX: Double,
    private val velocityY: Double,
    private val friction: Double = 4.0,
    /** Speed (units/s) below which the fling counts as finished. */
    private val stopSpeed: Double = 20.0,
) {
    val durationSeconds: Double = run {
        val v0 = kotlin.math.hypot(velocityX, velocityY)
        if (v0 <= stopSpeed) 0.0 else ln(v0 / stopSpeed) / friction
    }

    /** Offset travelled after [t] seconds (clamped to the fling's duration). */
    fun offsetX(t: Double): Double = velocityX * travelled(t)
    fun offsetY(t: Double): Double = velocityY * travelled(t)
    fun isFinished(t: Double): Boolean = t >= durationSeconds

    private fun travelled(t: Double): Double {
        val tt = t.coerceIn(0.0, durationSeconds)
        return (1 - exp(-friction * tt)) / friction
    }
}

/** Camera that shows the world rectangle with [paddingPx] screen pixels to spare on every side. */
fun Camera.fitting(
    minX: Double, minY: Double, maxX: Double, maxY: Double,
    paddingPx: Double,
    keepRotation: Boolean = true,
    maxZoom: Double = 1.0,
): Camera {
    val rot = if (keepRotation) rotation else 0.0
    val w = max(maxX - minX, 1e-6)
    val h = max(maxY - minY, 1e-6)
    // Size of the rectangle once rotated onto the screen.
    val cs = abs(cos(rot)); val sn = abs(sin(rot))
    val rotatedW = w * cs + h * sn
    val rotatedH = w * sn + h * cs
    val availW = max(viewportWidth - 2 * paddingPx, 1.0)
    val availH = max(viewportHeight - 2 * paddingPx, 1.0)
    val z = min(availW / (rotatedW * density), availH / (rotatedH * density))
    return copy(
        centerX = (minX + maxX) / 2,
        centerY = (minY + maxY) / 2,
        zoom = z.coerceIn(Camera.MinZoom, min(maxZoom, Camera.MaxZoom)),
        rotation = rot,
    )
}

/**
 * Camera between [from] (t = 0) and [to] (t = 1): zoom interpolates geometrically (equal steps feel equal),
 * rotation along the shorter arc, and the centre so that it moves at a steady speed *on screen*.
 */
fun interpolateCamera(from: Camera, to: Camera, t: Double): Camera {
    val zoom = from.zoom * exp(ln(to.zoom / from.zoom) * t)
    val dRot = Camera.normalizeAngle(to.rotation - from.rotation)
    // Centre: weight by inverse zoom so a zoom-out-and-pan does not race across the screen.
    val wFrom = 1 / from.zoom; val wTo = 1 / to.zoom
    val k = if (abs(wTo - wFrom) < 1e-12) t else (1 / zoom - wFrom) / (wTo - wFrom)
    val s = if (k.isFinite()) k.coerceIn(0.0, 1.0) else t
    return from.copy(
        centerX = from.centerX + (to.centerX - from.centerX) * s,
        centerY = from.centerY + (to.centerY - from.centerY) * s,
        zoom = zoom,
        rotation = Camera.normalizeAngle(from.rotation + dRot * t),
    )
}

/** Material "emphasized decelerate"-like easing for camera moves (fast start, gentle landing). */
fun easeOutCubic(t: Double): Double {
    val u = 1 - t.coerceIn(0.0, 1.0)
    return 1 - u * u * u
}
