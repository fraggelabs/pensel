package app.pensel.core.model

/**
 * One reversible change to a document. [apply] and [revert] must be exact inverses so that any sequence of
 * undo/redo returns to the same state.
 */
interface UndoableCommand {
    fun apply()
    fun revert()

    /**
     * Absorbs [next] into this command if both describe one continuous edit (for example dragging a slider).
     * Returns true when merged; [next] is then not recorded on its own.
     */
    fun mergeWith(next: UndoableCommand): Boolean = false
}

/**
 * Linear undo/redo stack (plan §2.7). Keeps the newest [limit] steps; a new command after an undo discards the
 * redo branch. Not thread-safe: use it from the thread that owns the document.
 */
class CommandHistory(private val limit: Int = DefaultLimit) {
    private val done = ArrayDeque<UndoableCommand>()
    private val undone = ArrayDeque<UndoableCommand>()

    /** Called after every change of [canUndo]/[canRedo] or the stacks' contents. */
    var onChange: () -> Unit = {}

    val canUndo: Boolean get() = done.isNotEmpty()
    val canRedo: Boolean get() = undone.isNotEmpty()
    val undoSize: Int get() = done.size
    val redoSize: Int get() = undone.size

    /** Applies [command] and records it. */
    fun execute(command: UndoableCommand) {
        command.apply()
        record(command)
    }

    /** Records a command whose effect has already been applied (for edits made live during a gesture). */
    fun record(command: UndoableCommand) {
        undone.clear()
        val last = done.lastOrNull()
        if (last == null || !last.mergeWith(command)) {
            done.addLast(command)
            while (done.size > limit) done.removeFirst()
        }
        onChange()
    }

    fun undo(): Boolean {
        val command = done.removeLastOrNull() ?: return false
        command.revert()
        undone.addLast(command)
        onChange()
        return true
    }

    fun redo(): Boolean {
        val command = undone.removeLastOrNull() ?: return false
        command.apply()
        done.addLast(command)
        onChange()
        return true
    }

    fun clear() {
        done.clear(); undone.clear()
        onChange()
    }

    companion object {
        const val DefaultLimit = 200
    }
}
