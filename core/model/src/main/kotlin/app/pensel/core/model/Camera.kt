package app.pensel.core.model

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 2D affine transform in double precision: `x' = a·x + c·y + tx`, `y' = b·x + d·y + ty`
 * (same layout as Android's Matrix MSCALE_X=a, MSKEW_X=c, MTRANS_X=tx, MSKEW_Y=b, MSCALE_Y=d, MTRANS_Y=ty).
 */
data class Affine2D(
    val a: Double = 1.0,
    val b: Double = 0.0,
    val c: Double = 0.0,
    val d: Double = 1.0,
    val tx: Double = 0.0,
    val ty: Double = 0.0,
) {
    fun mapX(x: Double, y: Double): Double = a * x + c * y + tx
    fun mapY(x: Double, y: Double): Double = b * x + d * y + ty

    fun inverse(): Affine2D {
        val det = a * d - b * c
        require(det != 0.0) { "Singular transform" }
        val ia = d / det
        val ib = -b / det
        val ic = -c / det
        val id = a / det
        return Affine2D(ia, ib, ic, id, -(ia * tx + ic * ty), -(ib * tx + id * ty))
    }

    /** this ∘ other (apply [other] first). */
    operator fun times(other: Affine2D): Affine2D = Affine2D(
        a = a * other.a + c * other.b,
        b = b * other.a + d * other.b,
        c = a * other.c + c * other.d,
        d = b * other.c + d * other.d,
        tx = a * other.tx + c * other.ty + tx,
        ty = b * other.tx + d * other.ty + ty,
    )

    /** Row-major 3×3 values as Android's `Matrix.setValues` expects. */
    fun toMatrixValues(out: FloatArray) {
        out[0] = a.toFloat(); out[1] = c.toFloat(); out[2] = tx.toFloat()
        out[3] = b.toFloat(); out[4] = d.toFloat(); out[5] = ty.toFloat()
        out[6] = 0f; out[7] = 0f; out[8] = 1f
    }

    /** Linear part only (no translation). */
    val linear: Affine2D get() = copy(tx = 0.0, ty = 0.0)

    /** Uniform scale factor of a similarity transform (rotation + uniform scale). */
    val uniformScale: Double get() = kotlin.math.sqrt(kotlin.math.abs(a * d - b * c))

    companion object {
        val Identity = Affine2D()
        fun translation(x: Double, y: Double) = Affine2D(tx = x, ty = y)
        fun scaling(s: Double) = Affine2D(a = s, d = s)
        fun rotation(radians: Double): Affine2D {
            val cs = cos(radians); val sn = sin(radians)
            return Affine2D(a = cs, b = sn, c = -sn, d = cs)
        }

        /** [m] applied around the pivot ([px], [py]) instead of the origin. */
        fun around(px: Double, py: Double, m: Affine2D): Affine2D = translation(px, py) * m * translation(-px, -py)
    }
}

/**
 * Viewport onto the infinite canvas. World coordinates are doubles; everything handed to Float APIs is first made
 * relative to a nearby local origin ("floating origin"), so precision does not degrade far from (0, 0).
 *
 * Screen = R(rotation) · (density · zoom) · (world − center) + viewport / 2
 */
data class Camera(
    val centerX: Double = 0.0,
    val centerY: Double = 0.0,
    /** 1.0 = 100 %. */
    val zoom: Double = 1.0,
    /** Radians, counter-clockwise in screen space (y down → visually clockwise). */
    val rotation: Double = 0.0,
    val viewportWidth: Double = 1.0,
    val viewportHeight: Double = 1.0,
    /** Screen pixels per world unit at 100 % (the display density, so 1 world unit = 1 dp). */
    val density: Double = 1.0,
) {
    val scale: Double get() = density * zoom

    /**
     * Screen ← local, where local = world − (originX, originY). Computed so that the large origin and the large
     * camera centre cancel in double precision before anything becomes a float.
     */
    fun screenFromLocal(originX: Double = 0.0, originY: Double = 0.0): Affine2D {
        val s = scale
        val cs = cos(rotation) * s
        val sn = sin(rotation) * s
        val dx = originX - centerX
        val dy = originY - centerY
        return Affine2D(
            a = cs, b = sn, c = -sn, d = cs,
            tx = viewportWidth / 2 + cs * dx - sn * dy,
            ty = viewportHeight / 2 + sn * dx + cs * dy,
        )
    }

    fun localFromScreen(originX: Double = 0.0, originY: Double = 0.0): Affine2D = screenFromLocal(originX, originY).inverse()

    fun screenToWorldX(sx: Double, sy: Double): Double = localFromScreen().let { it.mapX(sx, sy) }
    fun screenToWorldY(sx: Double, sy: Double): Double = localFromScreen().let { it.mapY(sx, sy) }

    /**
     * Applies one step of a multi-touch gesture: the world point under [fromX],[fromY] ends up under [toX],[toY],
     * with the zoom multiplied by [scaleBy] and the view rotated by [rotateBy] radians around that point.
     */
    fun transformed(
        fromX: Double, fromY: Double,
        toX: Double, toY: Double,
        scaleBy: Double = 1.0,
        rotateBy: Double = 0.0,
    ): Camera {
        val inv = localFromScreen()
        val wx = inv.mapX(fromX, fromY)
        val wy = inv.mapY(fromX, fromY)
        val newZoom = (zoom * scaleBy).coerceIn(MinZoom, MaxZoom)
        val newRotation = normalizeAngle(rotation + rotateBy)
        // Solve for the centre that puts (wx, wy) at (toX, toY).
        val s = density * newZoom
        val vx = toX - viewportWidth / 2
        val vy = toY - viewportHeight / 2
        val cs = cos(newRotation)
        val sn = sin(newRotation)
        // (world − centre) = R⁻¹ · v / s
        val lx = (cs * vx + sn * vy) / s
        val ly = (-sn * vx + cs * vy) / s
        return copy(
            centerX = (wx - lx).coerceIn(-WorldLimit, WorldLimit),
            centerY = (wy - ly).coerceIn(-WorldLimit, WorldLimit),
            zoom = newZoom,
            rotation = newRotation,
        )
    }

    /** Axis-aligned world bounds of the visible viewport (accounts for rotation). [out] = minX, minY, maxX, maxY. */
    fun visibleWorldBounds(out: DoubleArray, margin: Double = 0.0) {
        val inv = localFromScreen()
        var minX = Double.POSITIVE_INFINITY; var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY; var maxY = Double.NEGATIVE_INFINITY
        for (i in 0 until 4) {
            val sx = if (i and 1 == 0) -margin else viewportWidth + margin
            val sy = if (i and 2 == 0) -margin else viewportHeight + margin
            val x = inv.mapX(sx, sy); val y = inv.mapY(sx, sy)
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
        }
        out[0] = minX; out[1] = minY; out[2] = maxX; out[3] = maxY
    }

    companion object {
        const val MinZoom = 0.02
        const val MaxZoom = 64.0
        const val WorldLimit = 1e8

        fun normalizeAngle(a: Double): Double = atan2(sin(a), cos(a))

        /** Angle and distance helpers for two-pointer gestures. */
        fun angle(x1: Double, y1: Double, x2: Double, y2: Double): Double = atan2(y2 - y1, x2 - x1)
        fun distance(x1: Double, y1: Double, x2: Double, y2: Double): Double = hypot(x2 - x1, y2 - y1)
    }
}
