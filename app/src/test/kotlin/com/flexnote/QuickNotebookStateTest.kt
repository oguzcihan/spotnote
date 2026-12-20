package com.flexnote

import com.flexnote.core.domain.layout.NotesPresentation
import com.flexnote.core.domain.model.DocumentRecord
import com.flexnote.ui.state.DocumentPaneState
import com.flexnote.ui.state.NotesMode
import com.flexnote.ui.state.WorkspaceUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickNotebookStateTest {

    private fun record(isNotebook: Boolean) = DocumentRecord(
        documentId = "note",
        uriString = "content://note",
        displayName = "Note",
        pageCount = 1,
        updatedAtEpochMs = 0,
        isNotebook = isNotebook,
    )

    private fun state(presentation: NotesPresentation, isNotebook: Boolean) = WorkspaceUiState(
        isSplitViewEnabled = true,
        notesPresentation = presentation,
        workspaceWidthDp = 900f,
        notesMode = NotesMode.DOCUMENT,
        notes = DocumentPaneState(document = record(isNotebook)),
    )

    @Test
    fun floatingQuickNotesNeverShowAPairedPdf() {
        val floatingPdf = state(NotesPresentation.FLOATING, isNotebook = false)
        assertTrue(floatingPdf.needsQuickNotebook)
        assertFalse(floatingPdf.isNoteDocumentVisible)
    }

    @Test
    fun aNotebookFloatsAndAPairedPdfStillDocks() {
        val floatingNotebook = state(NotesPresentation.FLOATING, isNotebook = true)
        assertFalse(floatingNotebook.needsQuickNotebook)
        assertTrue(floatingNotebook.isNoteDocumentVisible)
        val dockedPdf = state(NotesPresentation.DOCKED, isNotebook = false)
        assertFalse(dockedPdf.needsQuickNotebook)
        assertTrue(dockedPdf.isNoteDocumentVisible)
    }
}
