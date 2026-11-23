package app.pensel.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandHistoryTest {
    /** Document = a list of ints; each command appends or removes one value. */
    private val doc = ArrayList<Int>()

    private inner class Append(val value: Int) : UndoableCommand {
        override fun apply() { doc += value }
        override fun revert() { doc.removeAt(doc.lastIndex) }
    }

    /** Merges consecutive sets of the same "slider" into one step. */
    private inner class SetLast(val from: Int, var to: Int) : UndoableCommand {
        override fun apply() { doc[doc.lastIndex] = to }
        override fun revert() { doc[doc.lastIndex] = from }
        override fun mergeWith(next: UndoableCommand): Boolean {
            if (next !is SetLast) return false
            to = next.to
            return true
        }
    }

    @Test
    fun undoRedoRoundTrip() {
        val h = CommandHistory()
        h.execute(Append(1)); h.execute(Append(2)); h.execute(Append(3))
        assertTrue(h.undo()); assertTrue(h.undo())
        assertEquals(listOf(1), doc)
        assertTrue(h.redo())
        assertEquals(listOf(1, 2), doc)
        assertTrue(h.canUndo); assertTrue(h.canRedo)
    }

    @Test
    fun newCommandDropsRedoBranch() {
        val h = CommandHistory()
        h.execute(Append(1)); h.execute(Append(2))
        h.undo()
        h.execute(Append(9))
        assertFalse(h.canRedo)
        assertFalse(h.redo())
        assertEquals(listOf(1, 9), doc)
    }

    @Test
    fun limitDropsOldestSteps() {
        val h = CommandHistory(limit = 3)
        repeat(5) { h.execute(Append(it)) }
        assertEquals(3, h.undoSize)
        while (h.undo()) Unit
        // The two oldest steps can no longer be undone.
        assertEquals(listOf(0, 1), doc)
    }

    @Test
    fun recordDoesNotApplyAgain() {
        val h = CommandHistory()
        val c = Append(5)
        c.apply()
        h.record(c)
        assertEquals(listOf(5), doc)
        h.undo()
        assertEquals(emptyList<Int>(), doc)
    }

    @Test
    fun continuousEditsMergeIntoOneStep() {
        val h = CommandHistory()
        h.execute(Append(0))
        h.execute(SetLast(0, 10)); h.execute(SetLast(10, 20)); h.execute(SetLast(20, 30))
        assertEquals(2, h.undoSize)
        h.undo()
        assertEquals(listOf(0), doc)
        h.redo()
        assertEquals(listOf(30), doc)
    }

    @Test
    fun undoOnEmptyHistoryIsHarmless() {
        val h = CommandHistory()
        var changes = 0
        h.onChange = { changes++ }
        assertFalse(h.undo()); assertFalse(h.redo())
        assertEquals(0, changes)
    }
}

class BrushSpecTest {
    @Test
    fun sizeIsInWorldUnitsAndOpacityInAlpha() {
        val settings = BrushSettings(size = 8f, opacity = 0.5f, smoothing = 0.3f, pressureEnabled = true)
        val spec = BrushSpec.of(BrushKind.InkPen, settings, ArtColor(0xFF112233.toInt()), zoom = 2f)
        assertEquals(4f, spec.size)
        assertEquals(0x80112233.toInt(), spec.argb)
        assertTrue(spec.pressureEnabled)
    }

    @Test
    fun pressureIsOffForBrushesWithoutPressure() {
        val settings = BrushSettings.defaultFor(BrushKind.Marker).copy(pressureEnabled = true)
        assertFalse(BrushSpec.of(BrushKind.Marker, settings, ArtColor(0), zoom = 1f).pressureEnabled)
    }
}
