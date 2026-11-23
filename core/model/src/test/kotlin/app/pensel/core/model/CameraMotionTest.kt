package app.pensel.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class CameraMotionTest {
    private val deg = PI / 180

    // ------------------------------------------------------------------------------------- rotation gesture

    @Test
    fun smallTwistsDoNotRotate() {
        val g = RotationGesture(startRotation = 0.0)
        repeat(9) { assertEquals(0.0, g.update(1 * deg), 1e-12) }
        assertFalse(g.rotating)
    }

    @Test
    fun rotationStartsWithoutJumpAfterThreshold() {
        val g = RotationGesture(startRotation = 0.0, detent = 0.0)
        g.update(10 * deg)
        val r = g.update(5 * deg) // 15° total, 10° dead zone
        assertTrue(g.rotating)
        assertEquals(5 * deg, r, 1e-9)
    }

    @Test
    fun snapsToRightAnglesWithinDetent() {
        val g = RotationGesture(startRotation = 0.0)
        // 10° dead zone + 85° = 85° → within 6° of 90°.
        assertEquals(PI / 2, g.update(95 * deg), 1e-9)
        // 10° + 45° = 45° → exactly half-way, unaffected by the detents.
        val g2 = RotationGesture(startRotation = 0.0)
        assertEquals(45 * deg, g2.update(55 * deg), 1e-9)
    }

    @Test
    fun rotationIsContinuousBackThroughTheStart() {
        val g = RotationGesture(startRotation = 0.0, detent = 0.0)
        g.update(15 * deg) // rotating, page at 5°
        var prev = 5 * deg
        // Turn the fingers back to −30°: the page must follow in small steps, never jump.
        repeat(45) {
            val r = g.update(-1 * deg)
            assertTrue("jump at step $it: ${Math.toDegrees(prev)}° → ${Math.toDegrees(r)}°", abs(r - prev) < 1.5 * deg)
            prev = r
        }
        assertEquals(-40 * deg, prev, 1e-9)
    }

    @Test
    fun leavingADetentDoesNotJump() {
        val g = RotationGesture(startRotation = 0.0, startThreshold = 0.0)
        var prev = g.update(0.0)
        repeat(900) {
            val r = g.update(0.1 * deg)
            assertTrue("jump at ${it * 0.1}°", abs(r - prev) < 0.2 * deg)
            prev = r
        }
    }

    @Test
    fun snapsBackToZeroFromARotatedStart() {
        val g = RotationGesture(startRotation = 30 * deg)
        // −10° dead zone, then −28° → 2°, inside the detent → 0.
        assertEquals(0.0, g.update(-38 * deg), 1e-9)
    }

    // ----------------------------------------------------------------------------------------------- fling

    @Test
    fun flingTravelsTowardsVelocityOverFriction() {
        val f = FlingDecay(velocityX = 4000.0, velocityY = 0.0, friction = 4.0, stopSpeed = 20.0)
        assertTrue(f.durationSeconds > 1.0)
        assertEquals(0.0, f.offsetX(0.0), 1e-9)
        val end = f.offsetX(f.durationSeconds)
        assertTrue(end < 1000.0 && end > 990.0)
        // Monotonic and stops changing after the end.
        assertTrue(f.offsetX(0.1) < f.offsetX(0.2))
        assertEquals(end, f.offsetX(f.durationSeconds + 5), 1e-9)
        assertTrue(f.isFinished(f.durationSeconds))
    }

    @Test
    fun slowReleaseDoesNotFling() {
        val f = FlingDecay(velocityX = 10.0, velocityY = 5.0)
        assertEquals(0.0, f.durationSeconds, 0.0)
        assertEquals(0.0, f.offsetX(1.0), 0.0)
    }

    // ------------------------------------------------------------------------------------------------- fit

    private val screen = Camera(viewportWidth = 1000.0, viewportHeight = 500.0, density = 2.0)

    @Test
    fun fitCentresAndScalesToTheLimitingSide() {
        val c = screen.fitting(0.0, 0.0, 400.0, 100.0, paddingPx = 50.0, maxZoom = 10.0)
        assertEquals(200.0, c.centerX, 1e-9)
        assertEquals(50.0, c.centerY, 1e-9)
        // Width limits: (1000 − 100) / (400 · 2) = 1.125; height would allow (500 − 100) / 200 = 2.
        assertEquals(1.125, c.zoom, 1e-9)
        val m = c.screenFromLocal()
        assertEquals(50.0, m.mapX(0.0, 50.0), 1e-6)
        assertEquals(950.0, m.mapX(400.0, 50.0), 1e-6)
    }

    @Test
    fun fitAccountsForRotation() {
        val rotated = screen.copy(rotation = PI / 2).fitting(0.0, 0.0, 400.0, 100.0, paddingPx = 0.0, maxZoom = 10.0)
        // Rotated 90°, the 400-wide drawing stands upright: height limits, 500 / (400 · 2).
        assertEquals(0.625, rotated.zoom, 1e-9)
    }

    @Test
    fun fitNeverZoomsPastMaxZoom() {
        val c = screen.fitting(0.0, 0.0, 1.0, 1.0, paddingPx = 0.0)
        assertEquals(1.0, c.zoom, 0.0)
    }

    // ----------------------------------------------------------------------------------------- interpolate

    @Test
    fun interpolationHitsBothEnds() {
        val a = screen.copy(centerX = -500.0, zoom = 0.1, rotation = 170 * deg)
        val b = screen.copy(centerX = 300.0, centerY = 40.0, zoom = 4.0, rotation = -170 * deg)
        val start = interpolateCamera(a, b, 0.0)
        val end = interpolateCamera(a, b, 1.0)
        assertEquals(a.centerX, start.centerX, 1e-9); assertEquals(a.zoom, start.zoom, 1e-12)
        assertEquals(b.centerX, end.centerX, 1e-9); assertEquals(b.centerY, end.centerY, 1e-9)
        assertEquals(b.zoom, end.zoom, 1e-9)
        assertEquals(0.0, Camera.normalizeAngle(end.rotation - b.rotation), 1e-9)
    }

    @Test
    fun interpolationTakesTheShortArcAndGeometricZoom() {
        val a = screen.copy(zoom = 0.5, rotation = 170 * deg)
        val b = screen.copy(zoom = 2.0, rotation = -170 * deg)
        val mid = interpolateCamera(a, b, 0.5)
        assertEquals(1.0, mid.zoom, 1e-9)
        // Halfway along the 20° arc through 180°.
        assertEquals(0.0, Camera.normalizeAngle(mid.rotation - PI), 1e-9)
    }

    @Test
    fun easingIsMonotonicFromZeroToOne() {
        assertEquals(0.0, easeOutCubic(0.0), 0.0)
        assertEquals(1.0, easeOutCubic(1.0), 0.0)
        var last = 0.0
        for (i in 1..100) { val v = easeOutCubic(i / 100.0); assertTrue(v >= last); last = v }
    }
}
