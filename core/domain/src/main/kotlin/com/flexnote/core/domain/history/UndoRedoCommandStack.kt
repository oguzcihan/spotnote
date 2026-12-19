package com.flexnote.core.domain.history

import com.flexnote.core.domain.model.VectorStrokeRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Reversible stroke mutation command scoped to a single PDF document.
 */
sealed interface StrokeCommand {
    val pageIndex: Int

    data class AddStroke(val stroke: VectorStrokeRecord) : StrokeCommand {
        override val pageIndex: Int get() = stroke.pageIndex
    }

    data class RemoveStrokes(
        override val pageIndex: Int,
        val strokes: List<VectorStrokeRecord>,
    ) : StrokeCommand

    data class ReplacePageStrokes(
        override val pageIndex: Int,
        val before: List<VectorStrokeRecord>,
        val after: List<VectorStrokeRecord>,
    ) : StrokeCommand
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

    private val undoDeque = ArrayDeque<StrokeCommand>()
    private val redoDeque = ArrayDeque<StrokeCommand>()

    private val _state = MutableStateFlow(UndoRedoState())
    val state: StateFlow<UndoRedoState> = _state.asStateFlow()

    val canUndo: Boolean get() = undoDeque.isNotEmpty()
    val canRedo: Boolean get() = redoDeque.isNotEmpty()

    fun record(command: StrokeCommand) {
        undoDeque.addLast(command)
        while (undoDeque.size > maxDepth) {
            undoDeque.removeFirst()
        }
        redoDeque.clear()
        publishState()
    }

    fun undo(): StrokeCommand? {
        val command = undoDeque.removeLastOrNull() ?: return null
        redoDeque.addLast(command)
        publishState()
        return command
    }

    fun redo(): StrokeCommand? {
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
