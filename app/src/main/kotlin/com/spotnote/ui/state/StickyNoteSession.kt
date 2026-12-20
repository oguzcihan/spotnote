package com.spotnote.ui.state

import com.spotnote.core.domain.geometry.StrokeEditing
import com.spotnote.core.domain.history.PageCommand
import com.spotnote.core.domain.history.UndoRedoCommandStack
import com.spotnote.core.domain.layout.FloatingWindowFractions
import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.model.PdfRect
import com.spotnote.core.domain.model.StickyColor
import com.spotnote.core.domain.model.StickyNote
import com.spotnote.core.domain.model.VectorStrokeRecord
import com.spotnote.core.domain.sticky.StickyPaper
import com.spotnote.core.domain.sticky.StickyTitle
import java.util.UUID

/**
 * The open sticky note with its ink and undo history. At most one note is open.
 *
 * Its ink is stored like that of a one-page document whose id is the id of the note, so it can
 * never reach the page the note hangs on.
 */
class StickyNoteSession(
    private val host: SessionHost,
    private val state: () -> WorkspaceUiState,
    private val update: ((WorkspaceUiState) -> WorkspaceUiState) -> Unit,
) {
    private val app get() = host.app
    private val undoStack = UndoRedoCommandStack(maxDepth = 100)

    /** Created since it was opened: discarded on closing when nothing was written. */
    private var isNew = false

    /** Notes that are gone. Ink the view reports late must not outlive them. */
    private val goneIds = HashSet<String>()

    /** Set by the window while its ink view exists: reports strokes the view still holds back. */
    var inkFlusher: (() -> Unit)? = null

    private val open: OpenSticky? get() = state().openSticky

    private fun updateOpen(change: (OpenSticky) -> OpenSticky) =
        update { s -> s.openSticky?.let { s.copy(openSticky = change(it)) } ?: s }

    // --- Opening & closing ---

    /** Creates a note for a part of a page and opens it. */
    fun create(documentId: String, pageIndex: Int, partRect: PdfRect, partText: String?) {
        close()
        val note = StickyNote(
            stickyId = UUID.randomUUID().toString(),
            documentId = documentId,
            pageIndex = pageIndex,
            partRect = partRect,
            title = StickyTitle.from(partText, pageIndex),
            createdAtEpochMs = System.currentTimeMillis(),
        )
        isNew = true
        update { it.copy(openSticky = OpenSticky(note), isStickyFocused = true) }
        host.persist { app.stickyNoteRepository.upsert(note) }
    }

    /** Opens a stored note of the document being read; does nothing when that changed meanwhile. */
    suspend fun open(stickyId: String) {
        if (open?.note?.stickyId == stickyId) return
        // The note may have been closed a moment ago, with its last strokes still being saved.
        host.awaitWrites()
        val strokes = app.strokeRepository.getAllDocumentStrokes(stickyId)
        val current = state()
        val note = current.stickyNotes.firstOrNull { it.stickyId == stickyId && it.stickyId !in goneIds } ?: return
        if (current.isLibraryOpen || current.main.document?.documentId != note.documentId) return
        close()
        // The height is saved after the ink, so it may lag behind; ink below the paper could not be reached.
        val inkBottom = strokes.maxOfOrNull { it.boundingBoxPt.bottomPt } ?: 0f
        val paper = note.copy(paperHeightPt = StickyPaper.grownHeight(note.paperHeightPt, inkBottom))
        update { it.copy(openSticky = OpenSticky(paper, strokes), isStickyFocused = true) }
    }

    fun flushInk() {
        inkFlusher?.invoke()
    }

    fun close() {
        if (open == null) return
        flushInk()
        val closing = open ?: return
        val id = closing.note.stickyId
        if (isNew && closing.strokes.isEmpty()) {
            goneIds += id
            host.persist { app.stickyNoteRepository.deleteIfBlank(id) }
        }
        forgetOpen()
    }

    private fun forgetOpen() {
        isNew = false
        undoStack.clear()
        update { it.copy(openSticky = null, isStickyFocused = false) }
    }

    /** Deletes the open note with its ink. */
    fun delete() {
        val id = open?.note?.stickyId ?: return
        goneIds += id
        forgetOpen()
        host.persist { app.stickyNoteRepository.delete(id) }
    }

    /** The document is being deleted, and its notes with it. */
    fun onDocumentDeleted(documentId: String) {
        if (open?.note?.documentId == documentId) close()
        state().stickyNotes.filter { it.documentId == documentId }.forEach { goneIds += it.stickyId }
    }

    // --- Ink & history ---

    fun onStrokesEdited(stickyId: String, removed: List<VectorStrokeRecord>, added: List<VectorStrokeRecord>) {
        if (removed.isEmpty() && added.isEmpty()) return
        if (stickyId in goneIds) return
        if (open?.note?.stickyId == stickyId) {
            val command = PageCommand.ChangeStrokes(PAGE, removed, added)
            undoStack.record(command)
            apply(command)
        } else if (state().stickyNotes.any { it.stickyId == stickyId }) {
            // Reported after closing: keep the ink, there is nothing on screen to change.
            host.persist { app.strokeRepository.replaceStrokes(removed.map { it.strokeId }, added) }
        }
    }

    fun undo() {
        // Otherwise an older stroke would go, and the waiting one would then end the redo history.
        flushInk()
        val command = undoStack.undo() as? PageCommand.ChangeStrokes ?: return
        onLassoSelected(emptySet())
        apply(command.copy(removed = command.added, added = command.removed))
    }

    fun redo() {
        flushInk()
        val command = undoStack.redo() as? PageCommand.ChangeStrokes ?: return
        onLassoSelected(emptySet())
        apply(command)
    }

    private fun apply(command: PageCommand.ChangeStrokes) {
        val before = open?.note ?: return
        val removedIds = command.removed.map { it.strokeId }
        val removedSet = removedIds.toSet()
        val inkBottom = command.added.maxOfOrNull { it.boundingBoxPt.bottomPt } ?: 0f
        val height = StickyPaper.grownHeight(before.paperHeightPt, inkBottom)
        updateOpen { sticky ->
            sticky.copy(
                note = sticky.note.copy(paperHeightPt = height),
                strokes = (sticky.strokes.filterNot { it.strokeId in removedSet } + command.added)
                    .sortedWith(compareBy({ it.zIndex }, { it.createdAtEpochMs })),
                undoRedoState = undoStack.state.value,
            )
        }
        host.persist {
            app.strokeRepository.replaceStrokes(removedIds, command.added)
            if (height != before.paperHeightPt) app.stickyNoteRepository.setPaperHeight(before.stickyId, height)
        }
    }

    fun setStylusEngaged(engaged: Boolean) =
        updateOpen { if (it.isStylusEngaged == engaged) it else it.copy(isStylusEngaged = engaged) }

    // --- Name, colour, place ---

    fun rename(title: String) {
        val trimmed = title.trim()
        if (trimmed.isNotEmpty()) open?.let { setTitle(it.note.stickyId, trimmed) }
    }

    /** Names the note after the text of its part, unless it already got another name. */
    fun suggestTitle(stickyId: String, partText: String) {
        val current = state()
        val note = current.openSticky?.note?.takeIf { it.stickyId == stickyId }
            ?: current.stickyNotes.firstOrNull { it.stickyId == stickyId } ?: return
        val pageName = StickyTitle.from(null, note.pageIndex)
        val title = StickyTitle.from(partText, note.pageIndex)
        if (note.title == pageName && title != pageName) setTitle(stickyId, title)
    }

    private fun setTitle(stickyId: String, title: String) {
        updateOpen { if (it.note.stickyId == stickyId) it.copy(note = it.note.copy(title = title)) else it }
        host.persist { app.stickyNoteRepository.setTitle(stickyId, title) }
    }

    fun setColor(color: StickyColor) {
        val id = open?.note?.stickyId ?: return
        updateOpen { it.copy(note = it.note.copy(color = color)) }
        host.persist { app.stickyNoteRepository.setColor(id, color) }
    }

    /** Moves the marker on its page. The part of the note stays where it is. */
    fun moveMarker(stickyId: String, centre: PdfPoint) {
        if (stickyId in goneIds) return
        // At once, so that the marker does not jump back until the stored note arrives.
        update { s -> s.copy(stickyNotes = s.stickyNotes.map { if (it.stickyId == stickyId) it.copy(markerAt = centre) else it }) }
        updateOpen { if (it.note.stickyId == stickyId) it.copy(note = it.note.copy(markerAt = centre)) else it }
        host.persist { app.stickyNoteRepository.setMarker(stickyId, centre) }
    }

    fun setBounds(bounds: FloatingWindowFractions) =
        updateOpen { if (it.bounds == bounds) it else it.copy(bounds = bounds) }

    // --- Lasso ---

    fun onLassoSelected(ids: Set<String>) =
        updateOpen { if (it.lassoStrokeIds == ids) it else it.copy(lassoStrokeIds = ids) }

    private fun editLasso(edit: (OpenSticky, List<VectorStrokeRecord>) -> Unit) {
        val sticky = open ?: return
        val strokes = sticky.strokes.filter { it.strokeId in sticky.lassoStrokeIds }
        if (strokes.isNotEmpty()) edit(sticky, strokes)
    }

    fun deleteLasso() = editLasso { sticky, strokes ->
        onLassoSelected(emptySet())
        onStrokesEdited(sticky.note.stickyId, strokes, emptyList())
    }

    fun recolorLasso(colorArgb: Int) = editLasso { sticky, strokes ->
        onStrokesEdited(sticky.note.stickyId, strokes, strokes.map { it.copy(style = it.style.copy(colorArgb = colorArgb)) })
    }

    fun duplicateLasso() = editLasso { sticky, strokes ->
        val firstZ = sticky.strokes.maxOf { it.zIndex } + 1L
        val copies = strokes.mapIndexed { i, stroke ->
            StrokeEditing.translate(stroke, DUPLICATE_OFFSET_PT, DUPLICATE_OFFSET_PT)
                .copy(strokeId = UUID.randomUUID().toString(), zIndex = firstZ + i)
        }
        onStrokesEdited(sticky.note.stickyId, emptyList(), copies)
        onLassoSelected(copies.map { it.strokeId }.toSet())
    }

    private companion object {
        /** A note is a single sheet. */
        const val PAGE = 0
        const val DUPLICATE_OFFSET_PT = 14f
    }
}
