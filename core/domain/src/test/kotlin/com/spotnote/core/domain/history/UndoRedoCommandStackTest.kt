package com.spotnote.core.domain.history

import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.StrokeSample
import com.spotnote.core.domain.model.StrokeStyle
import com.spotnote.core.domain.model.VectorStrokeRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoRedoCommandStackTest {

    private fun sampleStroke(id: String): VectorStrokeRecord {
        val samples = listOf(StrokeSample(10f, 20f, 0.5f, 0f, 0f, 0L))
        return VectorStrokeRecord(
            strokeId = id,
            documentId = "doc-1",
            pageIndex = 0,
            style = StrokeStyle(DrawingTool.PEN, 0xFF000000.toInt(), 2f),
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, 2f),
            samples = samples,
            createdAtEpochMs = 1L,
            zIndex = 1L,
        )
    }

    @Test
    fun undoRedoAndBranchTruncationBehaveDeterministically() {
        val stack = UndoRedoCommandStack(maxDepth = 3)
        val c1 = PageCommand.ChangeStrokes(0, removed = emptyList(), added = listOf(sampleStroke("s1")))
        val c2 = PageCommand.ChangeStrokes(0, removed = emptyList(), added = listOf(sampleStroke("s2")))
        val c3 = PageCommand.ChangeStrokes(0, removed = emptyList(), added = listOf(sampleStroke("s3")))
        val c4 = PageCommand.ChangeStrokes(0, removed = emptyList(), added = listOf(sampleStroke("s4")))

        stack.record(c1)
        stack.record(c2)
        stack.record(c3)
        stack.record(c4)

        assertEquals(3, stack.state.value.undoDepth)
        assertTrue(stack.canUndo)
        assertFalse(stack.canRedo)

        assertEquals(c4, stack.undo())
        assertEquals(c3, stack.undo())
        assertTrue(stack.canRedo)

        assertEquals(c3, stack.redo())
        assertEquals(1, stack.state.value.redoDepth)

        // New mutation clears redo branch.
        val c5 = PageCommand.ChangeStrokes(0, removed = emptyList(), added = listOf(sampleStroke("s5")))
        stack.record(c5)
        assertFalse(stack.canRedo)
        assertNull(stack.redo())

        // Oldest command (c1) was evicted at maxDepth = 3.
        assertEquals(c5, stack.undo())
        assertEquals(c3, stack.undo())
        assertEquals(c2, stack.undo())
        assertNull(stack.undo())
    }
}
