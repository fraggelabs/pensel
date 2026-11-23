package app.pensel.core.model

import kotlin.math.PI
import kotlin.math.abs
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class CameraTest {
    private val base = Camera(viewportWidth = 2560.0, viewportHeight = 1600.0, density = 2.0)

    @Test
    fun centreMapsToViewportCentre() {
        val cam = base.copy(centerX = 120.0, centerY = -40.0, zoom = 3.0, rotation = 0.7)
        val m = cam.screenFromLocal()
        assertEquals(1280.0, m.mapX(120.0, -40.0), 1e-9)
        assertEquals(800.0, m.mapY(120.0, -40.0), 1e-9)
    }

    @Test
    fun inverseRoundTrips() {
        val cam = base.copy(centerX = 5.0, centerY = 9.0, zoom = 0.37, rotation = -2.1)
        val m = cam.screenFromLocal()
        val inv = m.inverse()
        val x = 1234.5; val y = -98.25
        val sx = m.mapX(x, y); val sy = m.mapY(x, y)
        assertEquals(x, inv.mapX(sx, sy), 1e-9)
        assertEquals(y, inv.mapY(sx, sy), 1e-9)
    }

    @Test
    fun gestureKeepsWorldPointUnderFingers() {
        val cam = base.copy(zoom = 1.5, rotation = 0.3)
        val wx = cam.screenToWorldX(700.0, 400.0)
        val wy = cam.screenToWorldY(700.0, 400.0)
        val moved = cam.transformed(700.0, 400.0, 900.0, 650.0, scaleBy = 2.5, rotateBy = PI / 5)
        val m = moved.screenFromLocal()
        assertEquals(900.0, m.mapX(wx, wy), 1e-6)
        assertEquals(650.0, m.mapY(wx, wy), 1e-6)
        assertEquals(3.75, moved.zoom, 1e-12)
    }

    @Test
    fun zoomIsClamped() {
        val tiny = base.transformed(0.0, 0.0, 0.0, 0.0, scaleBy = 1e-9)
        val huge = base.transformed(0.0, 0.0, 0.0, 0.0, scaleBy = 1e9)
        assertEquals(Camera.MinZoom, tiny.zoom, 0.0)
        assertEquals(Camera.MaxZoom, huge.zoom, 0.0)
    }

    @Test
    fun floatingOriginKeepsSubPixelPrecisionFarFromOrigin() {
        // Camera and content 10^7 world units away, zoomed in to the max.
        val far = 1e7 + 0.123
        val cam = base.copy(centerX = far, centerY = -far, zoom = Camera.MaxZoom)
        val local = cam.screenFromLocal(originX = far, originY = -far)
        val values = FloatArray(9)
        local.toMatrixValues(values)
        // A point 1.5 local units right of the origin, mapped with FLOAT math as the GPU would.
        val sx = values[0] * 1.5f + values[1] * 0f + values[2]
        val expected = 1280.0 + 1.5 * cam.scale
        assertTrue("float error ${abs(sx - expected)} px", abs(sx - expected) < 0.01)
    }

    @Test
    fun visibleBoundsContainViewportCorners() {
        val cam = base.copy(centerX = 10.0, centerY = 20.0, zoom = 0.5, rotation = 0.9)
        val out = DoubleArray(4)
        cam.visibleWorldBounds(out)
        val inv = cam.localFromScreen()
        for ((sx, sy) in listOf(0.0 to 0.0, 2560.0 to 0.0, 0.0 to 1600.0, 2560.0 to 1600.0)) {
            val x = inv.mapX(sx, sy); val y = inv.mapY(sx, sy)
            assertTrue(x >= out[0] - 1e-9 && x <= out[2] + 1e-9 && y >= out[1] - 1e-9 && y <= out[3] + 1e-9)
        }
    }
}
