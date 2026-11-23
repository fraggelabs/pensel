package app.pensel.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class SelectionFrameTest {
    private val eps = 1e-9
    private val deg = PI / 180
    private val frame = SelectionFrame.around(0.0, 0.0, 100.0, 50.0)

    @Test
    fun cornersOfUprightFrame() {
        assertEquals(0.0, frame.cornerX(0), eps); assertEquals(0.0, frame.cornerY(0), eps)
        assertEquals(100.0, frame.cornerX(2), eps); assertEquals(50.0, frame.cornerY(2), eps)
        assertEquals(-10.0, frame.rotationHandleY(10.0), eps) // 10 units above the top edge (y = 0)
    }

    @Test
    fun containsRespectsRotation() {
        val turned = frame.transformed(Affine2D.around(50.0, 25.0, Affine2D.rotation(PI / 2)))
        // Now 50 wide and 100 tall around the same centre.
        assertTrue(turned.contains(50.0, 70.0))
        assertFalse(turned.contains(95.0, 25.0))
    }

    @Test
    fun moveTranslatesFrame() {
        val moved = frame.transformed(SelectionGestures.move(10.0, 10.0, 40.0, -10.0))
        assertEquals(80.0, moved.centerX, eps); assertEquals(5.0, moved.centerY, eps)
    }

    @Test
    fun cornerScaleKeepsOppositeCornerFixed() {
        // Drag the bottom-right corner (2) from (100,50) to (200,100): twice the size, top-left stays.
        val m = SelectionGestures.scale(frame, corner = 2, startX = 100.0, startY = 50.0, x = 200.0, y = 100.0)
        val scaled = frame.transformed(m)
        assertEquals(0.0, scaled.cornerX(0), eps); assertEquals(0.0, scaled.cornerY(0), eps)
        assertEquals(100.0, scaled.halfWidth, eps)
    }

    @Test
    fun cornerScaleIgnoresSidewaysJitterAndClamps() {
        val m = SelectionGestures.scale(frame, corner = 2, startX = 100.0, startY = 50.0, x = -500.0, y = -500.0)
        assertEquals(SelectionGestures.MinScale, m.uniformScale, eps)
    }

    @Test
    fun rotateTurnsAroundCentreAndSnaps() {
        // Pointer starts straight above the centre and sweeps ~43° clockwise on screen → snaps to 45°.
        val c = frame.centerX to frame.centerY
        val r = 100.0
        val a = -PI / 2 + 43 * deg
        val m = SelectionGestures.rotate(frame, c.first, c.second - r, c.first + r * kotlin.math.cos(a), c.second + r * kotlin.math.sin(a))
        val turned = frame.transformed(m)
        assertEquals(45 * deg, turned.angle, eps)
        assertEquals(frame.centerX, turned.centerX, eps)
        // 30° is outside the snap window and stays as it is.
        val b = -PI / 2 + 30 * deg
        val free = frame.transformed(SelectionGestures.rotate(frame, c.first, c.second - r, c.first + r * kotlin.math.cos(b), c.second + r * kotlin.math.sin(b)))
        assertEquals(30 * deg, free.angle, 1e-6)
    }
}
