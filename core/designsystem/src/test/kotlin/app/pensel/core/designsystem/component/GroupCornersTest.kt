package app.pensel.core.designsystem.component

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

/** A vertical bar 52 wide with three 52×52 items spaced 2 apart; inner radius 16, outer (concentric) 28. */
class GroupCornersTest {
    private val width = 52f
    private val height = 52f * 3 + 2f * 2
    private val inner = 16f
    private val outer = 28f

    private fun item(i: Int) = Rect(0f, i * 54f, 52f, i * 54f + 52f)

    @Test
    fun firstItemTakesTheBarsRoundingAtTheTopOnly() {
        val c = groupCorners(item(0), width, height, inner, outer)
        // Top corners follow the bar's end (clamped to half the item: a half-circle), bottom corners are normal.
        assertEquals(26f, c[0], 1e-4f); assertEquals(26f, c[1], 1e-4f)
        assertEquals(inner, c[2], 1e-4f); assertEquals(inner, c[3], 1e-4f)
    }

    @Test
    fun middleItemIsAPlainRoundedSquare() {
        val c = groupCorners(item(1), width, height, inner, outer)
        c.forEach { assertEquals(inner, it, 1e-4f) }
    }

    @Test
    fun lastItemTakesTheBarsRoundingAtTheBottom() {
        val c = groupCorners(item(2), width, height, inner, outer)
        assertEquals(inner, c[0], 1e-4f); assertEquals(inner, c[1], 1e-4f)
        assertEquals(26f, c[2], 1e-4f); assertEquals(26f, c[3], 1e-4f)
    }

    @Test
    fun slidingIndicatorBlendsBetweenTheTwo() {
        // Halfway into the inner radius from the top edge: halfway between inner and the concentric radius.
        val c = groupCorners(Rect(0f, 8f, 52f, 60f), width, height, inner, outer)
        assertEquals((inner + outer) / 2, c[0], 1e-4f)
    }
}
