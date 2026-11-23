package app.pensel.core.engine

import app.pensel.core.model.UndoableCommand

/** Adds strokes (a finished pen stroke, pasted or generated content). */
internal class AddStrokes(private val document: SketchDocument, private val strokes: List<StrokeObject>) : UndoableCommand {
    override fun apply() = document.addAll(strokes)
    override fun revert() = document.removeAll(strokes)
}

/**
 * Removes strokes (an eraser gesture, deleting a selection, clearing the canvas). Undo puts each stroke back at
 * its original place in the stacking order, because the order is the stroke id.
 */
internal class RemoveStrokes(private val document: SketchDocument, private val strokes: List<StrokeObject>) : UndoableCommand {
    override fun apply() = document.removeAll(strokes)
    override fun revert() = document.addAll(strokes)
}
