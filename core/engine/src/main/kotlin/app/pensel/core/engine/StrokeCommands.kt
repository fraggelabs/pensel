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

/**
 * Swaps objects for edited versions with the same ids (move, scale, rotate, colour, width). Because the ids stay,
 * the stacking order does too.
 *
 * With a [mergeKey], a following replacement with the same key of exactly this command's result (the next step of
 * one width-slider session) is folded into this one, so the whole session undoes in one step.
 */
internal class ReplaceStrokes(
    private val document: SketchDocument,
    private val before: List<StrokeObject>,
    private var after: List<StrokeObject>,
    private val mergeKey: Any? = null,
) : UndoableCommand {
    override fun apply() { document.removeAll(before); document.addAll(after) }
    override fun revert() { document.removeAll(after); document.addAll(before) }

    override fun mergeWith(next: UndoableCommand): Boolean {
        if (mergeKey == null || next !is ReplaceStrokes || next.mergeKey !== mergeKey) return false
        if (next.before.size != after.size || next.before.indices.any { next.before[it] !== after[it] }) return false
        after = next.after
        return true
    }
}
