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

/** A new, empty layer at [index]. */
internal class AddLayer(private val document: SketchDocument, private val layer: Layer, private val index: Int) : UndoableCommand {
    override fun apply() = document.addLayer(layer, index)
    override fun revert() { document.removeLayer(layer) }
}

/** Deletes a layer with everything on it; undo brings it back in the same place. */
internal class RemoveLayer(private val document: SketchDocument, private val layer: Layer) : UndoableCommand {
    private var index = -1
    override fun apply() { index = document.removeLayer(layer) }
    override fun revert() = document.addLayer(layer, index)
}

internal class MoveLayer(private val document: SketchDocument, private val layer: Layer, private val from: Int, private val to: Int) : UndoableCommand {
    override fun apply() = document.moveLayer(layer, to)
    override fun revert() = document.moveLayer(layer, from)
}

/** Name, visibility and opacity of a layer. An opacity-slider session merges into one step via [mergeKey]. */
internal class LayerProps(
    private val document: SketchDocument,
    private val layer: Layer,
    private val before: Props,
    private var after: Props,
    private val mergeKey: Any? = null,
) : UndoableCommand {
    data class Props(val name: String?, val visible: Boolean, val opacity: Float)

    override fun apply() = document.setLayerProps(layer, after.name, after.visible, after.opacity)
    override fun revert() = document.setLayerProps(layer, before.name, before.visible, before.opacity)

    override fun mergeWith(next: UndoableCommand): Boolean {
        if (mergeKey == null || next !is LayerProps || next.mergeKey !== mergeKey || next.layer !== layer) return false
        after = next.after
        return true
    }
}
