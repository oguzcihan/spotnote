package com.spotnote.core.domain.history

import com.spotnote.core.domain.model.TextBoxRecord
import com.spotnote.core.domain.model.VectorStrokeRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Reversible page edit. Undo removes the added items and restores the removed ones; an item
 * present on both sides with the same ID is an in-place modification.
 */
sealed interface PageCommand {
    val pageIndex: Int

    data class ChangeStrokes(
        override val pageIndex: Int,
        val removed: List<VectorStrokeRecord>,
        val added: List<VectorStrokeRecord>,
    ) : PageCommand

    data class ChangeTextBoxes(
        override val pageIndex: Int,
        val removed: List<TextBoxRecord>,
        val added: List<TextBoxRecord>,
    ) : PageCommand
}

data class UndoRedoState(
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val undoDepth: Int = 0,
    val redoDepth: Int = 0,
)

/**
 * Bounded per-document Undo/Redo command stack supporting instant UI reactivity via [state].
 */
class UndoRedoCommandStack(
    private val maxDepth: Int = DEFAULT_MAX_DEPTH,
) {
    init {
        require(maxDepth > 0) { "maxDepth must be positive" }
    }

    private val undoDeque = ArrayDeque<PageCommand>()
    private val redoDeque = ArrayDeque<PageCommand>()

    private val _state = MutableStateFlow(UndoRedoState())
    val state: StateFlow<UndoRedoState> = _state.asStateFlow()

    val canUndo: Boolean get() = undoDeque.isNotEmpty()
    val canRedo: Boolean get() = redoDeque.isNotEmpty()

    fun record(command: PageCommand) {
        undoDeque.addLast(command)
        while (undoDeque.size > maxDepth) {
            undoDeque.removeFirst()
        }
        redoDeque.clear()
        publishState()
    }

    fun undo(): PageCommand? {
        val command = undoDeque.removeLastOrNull() ?: return null
        redoDeque.addLast(command)
        publishState()
        return command
    }

    fun redo(): PageCommand? {
        val command = redoDeque.removeLastOrNull() ?: return null
        undoDeque.addLast(command)
        publishState()
        return command
    }

    fun clear() {
        undoDeque.clear()
        redoDeque.clear()
        publishState()
    }

    private fun publishState() {
        _state.value = UndoRedoState(
            canUndo = undoDeque.isNotEmpty(),
            canRedo = redoDeque.isNotEmpty(),
            undoDepth = undoDeque.size,
            redoDepth = redoDeque.size,
        )
    }

    companion object {
        const val DEFAULT_MAX_DEPTH = 100
    }
}
