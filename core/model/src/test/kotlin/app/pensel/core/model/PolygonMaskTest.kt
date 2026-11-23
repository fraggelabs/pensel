package app.pensel.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class PolygonMaskTest {
    private fun bruteForce(x: Double, y: Double, xs: DoubleArray, ys: DoubleArray, n: Int): Boolean {
        var inside = false
        var j = n - 1
        for (i in 0 until n) {
            if ((ys[i] > y) != (ys[j] > y) && x < (xs[j] - xs[i]) * (y - ys[i]) / (ys[j] - ys[i]) + xs[i]) inside = !inside
            j = i
        }
        return inside
    }

    @Test
    fun matchesBruteForceOnAWobblyLasso() {
        val rnd = Random(7)
        val n = 300
        val xs = DoubleArray(n); val ys = DoubleArray(n)
        for (i in 0 until n) {
            val a = 2 * PI * i / n
            val r = 1000 + 400 * sin(a * 7) + rnd.nextDouble() * 50
            xs[i] = 5_000_000 + r * cos(a); ys[i] = -3_000_000 + r * sin(a)
        }
        val mask = PolygonMask(xs, ys, n)
        repeat(200_000) {
            val x = 5_000_000 + (rnd.nextDouble() - 0.5) * 3200
            val y = -3_000_000 + (rnd.nextDouble() - 0.5) * 3200
            assertEquals("($x, $y)", bruteForce(x, y, xs, ys, n), mask.contains(x, y))
        }
    }

    @Test
    fun selfIntersectingFigureEightUsesEvenOdd() {
        // Bow-tie: two triangles meeting at the centre.
        val xs = doubleArrayOf(0.0, 10.0, 10.0, 0.0)
        val ys = doubleArrayOf(0.0, 10.0, 0.0, 10.0)
        val mask = PolygonMask(xs, ys, 4)
        assertTrue(mask.contains(9.0, 5.0))
        assertTrue(mask.contains(1.0, 5.0))
        assertFalse(mask.contains(5.0, 1.0))
        assertFalse(mask.contains(50.0, 5.0))
    }
}
