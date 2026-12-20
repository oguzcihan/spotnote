# Movable Sticky Markers and PDF Export Plan

**Goal:** Move a sticky marker on its page, and carry handwritten sticky notes in the exported PDF.

**Spec:** `docs/superpowers/specs/2026-12-20-sticky-move-export-design.md`

## Global Constraints
- Work on `main`, commit by path, leave the foreign change in `FlexIcons.kt` alone.
- Room 5 -> 6 is additive; no existing row changes. `FXSK` stays v1.
- No tablet install without the user's approval.

## Review Focus
1. A resting hand must not move a marker.
2. A marker dropped outside the page stays reachable.
3. Rotated pages: the icon is where the marker is.
4. The last stroke, still held by the view, is in the export.
5. Links already in the source PDF survive.

### Task 1: Place of the marker
- [ ] Tests: `StickyRulesTest`, `StickyNoteStorageRobolectricTest`, `version5DatabaseKeepsItsStickyNotes`
- [ ] `StickyNote.markerAt: PdfPoint?`, `StickyNote.markerPoint`, `StickyMarkers.insidePage(point, pageWidthPt, pageHeightPt)`
- [ ] `sticky_notes.markerXPt/markerYPt REAL`, `MIGRATION_5_6`, `StickyNoteRepository.setMarker`, `getNotes`

### Task 2: Dragging
- [ ] Tests: drag steps in `StickyPageOverlayRobolectricTest`, `movedMarkerIsRemembered`
- [ ] `StickyPageCallbacks.onMove(stickyId, PdfPoint)`, `StickyNoteSession.moveMarker`, `WorkspaceViewModel.moveStickyMarker`

### Task 3: Export
- [ ] Tests: `stickyNotesBecomeLinkedPages`, `exportCarriesTheStickyNotes`
- [ ] `StickySheet(note, strokes)`, `PdfBoxVectorFlattener.flatten(..., stickies)`, wiring in `exportFlattenedPdf`
- [ ] `spec.md`, full suite, look at a rendered export
