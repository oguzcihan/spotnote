# Sticky Notes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Select a part of a PDF page and write on a sticky note that belongs to that part, with the pen.

**Architecture:** A `sticky_notes` row anchors a note to `(documentId, pageIndex, rect)`; its ink lives in `page_strokes` under `documentId = stickyId`, `pageIndex = 0`. One `StickyNoteSession` owns the open note and its undo history. The note is a second use of `PdfInkPageView` ("paper mode": fit to width, vertical scroll, no PDF) inside the existing `FloatingNotesWindow`; markers are Compose icons over each page.

**Tech Stack:** Kotlin, Jetpack Compose, Room, DataStore, androidx.ink 1.0.0, JUnit4 + Robolectric.

**Spec:** `docs/superpowers/specs/2026-12-20-sticky-notes-design.md`

## Global Constraints

- No new dependencies. `minSdk = 31`. `:core:domain` stays free of Android imports.
- UI copy is English: `Sticky note`, `To cards`, `Sticky notes`, `Rename`, `Delete`.
- `FXSK` stays at v1; `DrawingTool` is append-only and is not changed here.
- Room schema 4 → 5, additive migration only.
- The wet ink layer keeps its fixed screen-sized square layout (spec.md 3.10).
- Existing pages, cards, notebooks and PDF export behave as before. The 277 existing tests stay green.
- Sticky notes work in the MAIN pane only. In the NOTES pane Clip still creates a card directly.
- Colours: yellow (default), pink, blue, green, orange.
- Never uninstall `com.spotnote.tablet` or clear its data on the tablet: it holds the user's real notes. Every install needs the user's OK.

Test commands:
`./gradlew :core:domain:test --tests '<Class>'`, `./gradlew :core:data:testDebugUnitTest --tests '<Class>'`, `./gradlew :app:testDebugUnitTest --tests '<Class>'`. Full run: `./gradlew test`.

Commit steps apply only if the user agreed to commits (see Before Task 1). Stage files by path, never `git add -A`.

## Review Focus

1. Closing the note within 200 ms of the last stroke, while `PdfInkPageView` still holds it in `pendingAdded`: the stroke is kept and the new note is not discarded as empty (Task 5, Task 6).
2. Shrinking the window, or turning the tablet, after writing low on the paper: all ink stays reachable by scrolling and nothing moves on the paper (Task 2, Task 4).
3. Clipping a scanned page, or a frame holding only whitespace: the note is created with the title `Sticky · p. N`, no error message (Task 1, Task 5).
4. Deleting the document, or switching to another one, while its note is open: the note closes and later edits never land in the new document or leave orphan ink (Task 5).
5. A part at the page edge, a full-page part, or a zoomed page with the part partly off screen: the window opens fully inside the workspace (Task 1, Task 6).

## File Structure

| File | Responsibility |
|---|---|
| `core/domain/.../model/StickyNote.kt` (new) | `StickyNote`, `StickyColor` |
| `core/domain/.../sticky/StickyRules.kt` (new) | Pure rules: title, paper growth, window placement, marker stacking |
| `core/domain/.../geometry/PageViewportTransform.kt` | `PageFit.WIDTH` mode |
| `core/data/.../db/{Entities,Daos,SpotnoteDatabase}.kt` | Table, `StickyNoteDao`, migration, cascade |
| `core/data/.../repository/StickyNoteRepository.kt` (new) | Domain-facing storage |
| `app/.../ui/reader/{PdfInkPageView,PdfBitmapLayerView}.kt` | Paper mode |
| `app/.../ui/state/StickyNoteSession.kt` (new) | Open note, edits, history |
| `app/.../ui/sticky/StickyNoteWindow.kt` (new) | Window, header, menu, ink host |
| `app/.../ui/sticky/StickyPageOverlay.kt` (new) | Markers, part outline, clip menu on a page |
| `app/.../ui/reader/ReaderSidePanel.kt` | `Sticky notes` tab |

`...` is `src/main/kotlin/com/spotnote/<module package>`.

## Before Task 1

- [ ] Ask the user about version control. `main` has one commit and a large amount of uncommitted work in the same files this plan edits, so task commits would mix both. Proposal: create branch `sticky-notes`, commit the current work as one snapshot, then commit per task. If declined, skip every commit step.

---

### Task 0: Spike — a third wet ink layer on the tablet (throwaway)

**Files:** temporary edit of `app/.../ui/workspace/WorkspaceSplitScreen.kt` (`DocumentWorkspace`), reverted at the end.

- [ ] **Step 1:** Save a patch of the file's current state outside the repo (`git diff -- <file> > <scratchpad>/workspace-before-spike.patch`, plus a plain copy of the file).
- [ ] **Step 2:** After the `FloatingNotes` block, add a fixed 400×480 dp `FloatingNotesWindow` hosting an `IsolatedTouchView` with a `PdfInkPageView` bound to `("spike", 0, 300f, 360f)`, pen style from `uiState.activeStrokeStyle`, strokes kept in `remember` state only.
- [ ] **Step 3:** With the user's OK run `./gradlew :app:installDebug` (updates in place, keeps data).
- [ ] **Step 4:** The user opens a PDF plus floating notes and writes in all three. Pass: wet ink appears in the surface touched, the tip is aligned, no crash, writing in the PDF feels as before. Read `events/s` and `dispatch delay p95` in the pen test card with and without the spike window; do nothing else on the tablet or computer meanwhile.
- [ ] **Step 5:** Restore the file from the copy and confirm with `cmp`. **If the spike fails, stop and report**; the fallback to propose is hiding floating notes while a sticky is open.

---

### Task 1: Domain model and pure rules

**Files:**
- Create: `core/domain/src/main/kotlin/com/spotnote/core/domain/model/StickyNote.kt`, `core/domain/src/main/kotlin/com/spotnote/core/domain/sticky/StickyRules.kt`
- Test: `core/domain/src/test/kotlin/com/spotnote/core/domain/sticky/StickyRulesTest.kt`

**Interfaces — Produces:**
```kotlin
enum class StickyColor(val label: String, val paperArgb: Int, val lineArgb: Int, val markerArgb: Int) { YELLOW, PINK, BLUE, GREEN, ORANGE }
data class StickyNote(val stickyId: String, val documentId: String, val pageIndex: Int, val partRect: PdfRect,
    val title: String, val color: StickyColor = StickyColor.YELLOW,
    val paperHeightPt: Float = StickyPaper.INITIAL_HEIGHT_PT, val createdAtEpochMs: Long)

object StickyTitle { const val MAX_LENGTH = 40; fun from(partText: String?, pageIndex: Int): String }
object StickyPaper { const val WIDTH_PT = 300f; const val INITIAL_HEIGHT_PT = 360f; const val BOTTOM_MARGIN_PT = 60f; const val STEP_PT = 200f
    fun grownHeight(currentPt: Float, inkBottomPt: Float): Float
    fun displayHeight(storedPt: Float, viewportWidthPx: Float, viewportHeightPx: Float): Float }
object StickyPlacement { fun beside(part: FloatRect, width: Float, height: Float, areaWidth: Float, areaHeight: Float, gap: Float): FloatRect }
data class MarkerSpot(val stickyId: String, val x: Float, val y: Float)
object StickyMarkers { fun stack(wanted: List<MarkerSpot>, sizePx: Float): List<MarkerSpot> }
```
`FloatRect` is the existing class in `core.domain.layout`.

- [ ] **Step 1: Write the failing tests**
```kotlin
@Test fun titleIsTheFirstNonBlankLineCutAt40() {
    assertEquals("Part 2 Reading", StickyTitle.from("\n  Part 2   Reading \nAnswer the questions", 23))
    assertEquals(40, StickyTitle.from("x".repeat(90), 0).length)
}
@Test fun partWithoutTextIsNamedAfterItsPage() {
    for (text in listOf(null, "", " \n\t ")) assertEquals("Sticky · p. 24", StickyTitle.from(text, 23))
}
@Test fun paperGrowsInStepsAndNeverShrinks() {
    assertEquals(360f, StickyPaper.grownHeight(360f, 300f), 0f)
    assertEquals(560f, StickyPaper.grownHeight(360f, 301f), 0f)
    assertEquals(960f, StickyPaper.grownHeight(360f, 800f), 0f)   // 800 + 60 needs three steps
    assertEquals(960f, StickyPaper.grownHeight(960f, 0f), 0f)
}
@Test fun paperFillsAWindowTallerThanItself() {
    assertEquals(600f, StickyPaper.displayHeight(360f, 300f, 600f), 0.01f)
    assertEquals(960f, StickyPaper.displayHeight(960f, 300f, 600f), 0.01f)
}
@Test fun windowOpensOnTheRoomierSide() {
    val left = StickyPlacement.beside(FloatRect(50f, 100f, 300f, 200f), 400f, 480f, 1200f, 900f, 12f)
    assertEquals(FloatRect(362f, 100f, 400f, 480f), left)
    val right = StickyPlacement.beside(FloatRect(800f, 100f, 300f, 200f), 400f, 480f, 1200f, 900f, 12f)
    assertEquals(FloatRect(388f, 100f, 400f, 480f), right)
}
@Test fun windowStaysInsideForEdgeFullPageAndOffScreenParts() {
    for (part in listOf(FloatRect(0f, 850f, 100f, 50f), FloatRect(0f, 0f, 1200f, 900f), FloatRect(-900f, -700f, 1000f, 800f), FloatRect(1100f, 880f, 900f, 600f))) {
        val r = StickyPlacement.beside(part, 400f, 480f, 1200f, 900f, 12f)
        assertTrue("$part -> $r", r.left >= 0f && r.top >= 0f && r.right <= 1200f && r.bottom <= 900f)
    }
}
@Test fun overlappingMarkersStackDownwards() {
    val out = StickyMarkers.stack(listOf(MarkerSpot("a", 10f, 10f), MarkerSpot("b", 12f, 14f), MarkerSpot("c", 300f, 10f)), 30f)
    assertEquals(listOf(MarkerSpot("a", 10f, 10f), MarkerSpot("b", 12f, 40f), MarkerSpot("c", 300f, 10f)), out)
}
```
- [ ] **Step 2:** Run `StickyRulesTest`. Expected: compilation fails, types missing.
- [ ] **Step 3:** Implement. Titles collapse inner whitespace. `beside` aligns the top with the part, then clamps with `FloatingWindowBounds.clamp` (min 0). `stack` processes spots by `y`, then `x`, moving one down by `sizePx` from the marker it overlaps until free, and returns the input order.
- [ ] **Step 4:** Run `StickyRulesTest`. Expected: PASS.
- [ ] **Step 5:** Commit `Add sticky note model and layout rules`.

---

### Task 2: Fit-to-width viewport

**Files:**
- Modify: `core/domain/src/main/kotlin/com/spotnote/core/domain/geometry/PageViewportTransform.kt`
- Test: `core/domain/src/test/kotlin/com/spotnote/core/domain/geometry/PageViewportTransformTest.kt`

**Interfaces — Produces:** `enum class PageFit { PAGE, WIDTH }`; constructor parameter `fit: PageFit = PageFit.PAGE` (last); `val canPan: Boolean` (PAGE: `isZoomed`; WIDTH: content taller than viewport); `fun withPageHeight(heightPt: Float): PageViewportTransform`; `fun resizedTo(widthPx: Float, heightPx: Float): PageViewportTransform`.

- [ ] **Step 1: Write the failing tests**
```kotlin
private val paper = PageViewportTransform(300f, 900f, 600f, 800f, fit = PageFit.WIDTH)
@Test fun widthFitStartsAtTheTopAndScrollsOnlyVertically() {
    assertEquals(2f, paper.totalScale, 0f)
    assertEquals(0f to 0f, paper.pdfToViewPoint(PdfPoint(0f, 0f)))
    val down = paper.panBy(50f, -5000f)
    assertEquals(0f, down.translateXPx, 0f)
    assertEquals(800f - 1800f, down.translateYPx, 0f)
    assertEquals(0f, down.panBy(0f, 9999f).translateYPx, 0f)
}
@Test fun widthFitDoesNotZoom() = assertEquals(1f, paper.zoomAroundViewFocalPoint(10f, 10f, 3f).zoomScale, 0f)
@Test fun growingThePaperMovesNothing() {
    val scrolled = paper.panBy(0f, -300f)
    assertEquals(scrolled.pdfToViewPoint(PdfPoint(20f, 400f)), scrolled.withPageHeight(1100f).pdfToViewPoint(PdfPoint(20f, 400f)))
}
@Test fun resizingKeepsTheTopLineInPlaceAndTheBottomReachable() {
    val r = paper.panBy(0f, -400f).resizedTo(300f, 400f)          // top of the window showed y = 200 pt
    assertEquals(200f, r.viewToPdfPoint(0f, 0f).yPt, 0.01f)
    assertEquals(900f, r.panBy(0f, -9999f).viewToPdfPoint(0f, 400f).yPt, 0.01f)
}
@Test fun pageFitStillPansOnlyWhenZoomed() = assertFalse(PageViewportTransform(300f, 900f, 600f, 800f).canPan)
```
- [ ] **Step 2:** Run `PageViewportTransformTest`. Expected: compilation fails.
- [ ] **Step 3:** Implement. In WIDTH, `fitScale = viewportWidthPx / pageWidthPt`, base offsets are 0, and pan is clamped to `[min(0, viewportHeight - contentHeight), 0]` without overscroll. PAGE arithmetic is untouched.
- [ ] **Step 4:** Run `PageViewportTransformTest`. Expected: PASS, old cases included.
- [ ] **Step 5:** Commit `Add fit-to-width viewport mode`.

---

### Task 3: Storage

**Files:**
- Modify: `core/data/src/main/kotlin/com/spotnote/core/data/db/{Entities,Daos,SpotnoteDatabase}.kt`, `core/data/.../SpotnoteDataGraph.kt`, `app/src/main/kotlin/com/spotnote/SpotnoteApplication.kt`
- Create: `core/data/src/main/kotlin/com/spotnote/core/data/repository/StickyNoteRepository.kt`
- Test: `core/data/src/test/kotlin/com/spotnote/core/data/StickyNoteStorageRobolectricTest.kt` (new), `MigrationAndLibraryRobolectricTest.kt`, `LibraryBackupRobolectricTest.kt`

**Interfaces — Consumes:** `StickyNote`, `StickyColor`. **Produces:**
```kotlin
class StickyNoteRepository(private val dao: StickyNoteDao) {
    fun observe(documentId: String): Flow<List<StickyNote>>   // pageIndex, partTopPt, createdAtEpochMs
    suspend fun upsert(note: StickyNote)
    suspend fun setTitle(stickyId: String, title: String)
    suspend fun setColor(stickyId: String, color: StickyColor)
    suspend fun setPaperHeight(stickyId: String, heightPt: Float)
    suspend fun delete(stickyId: String)                      // note and ink, one transaction
    suspend fun deleteIfBlank(stickyId: String)               // only when it has no ink
}
val SpotnoteApplication.stickyNoteRepository: StickyNoteRepository   // member getter, like its siblings
val SpotnoteDatabase.Companion.MIGRATION_4_5: Migration
```
Table `sticky_notes`: `stickyId TEXT PK, documentId TEXT, pageIndex INTEGER, partLeftPt/partTopPt/partRightPt/partBottomPt REAL, title TEXT, color TEXT, paperHeightPt REAL, createdAtEpochMs INTEGER`, all `NOT NULL`; index `index_sticky_notes_documentId_pageIndex`. `color` is the enum name; an unknown name reads as `YELLOW`.

- [ ] **Step 1: Write the failing tests.** In the new class (in-memory Room): `noteRoundTripsAndUpdates`, `unknownColorReadsAsYellow`, and
```kotlin
@Test fun deletingADocumentDeletesItsNotesAndTheirInkOnly() = runTest {
    // doc-1 owns note n1 (ink s1), doc-2 owns note n2 (ink s2); doc-1 also has page ink p1
    documents.deleteDocument("doc-1")
    assertTrue(stickies.observe("doc-1").first().isEmpty())
    assertTrue(strokes.getAllDocumentStrokes("n1").isEmpty() && strokes.getAllDocumentStrokes("doc-1").isEmpty())
    assertEquals(listOf("s2"), strokes.getAllDocumentStrokes("n2").map { it.strokeId })
}
@Test fun blankNoteIsDiscardedButInkKeepsIt() = runTest {
    stickies.deleteIfBlank("n1"); stickies.deleteIfBlank("blank")
    assertEquals(listOf("n1"), stickies.observe("doc-1").first().map { it.stickyId })
}
```
Migration test: add `version4DatabaseGainsStickyNotesAndKeepsItsInk`, modelled on `version2DatabaseKeepsItsInkAndMetadata`. Backup test: seed one note with one stroke; after the round trip both are back (the stroke count in the manifest becomes 3).
- [ ] **Step 2:** Run the three classes. Expected: compilation fails.
- [ ] **Step 3:** Implement. `SPOTNOTE_SCHEMA_VERSION = 5`. `deleteDocumentCascade` deletes ink `WHERE documentId IN (SELECT stickyId FROM sticky_notes WHERE documentId = :documentId)`, then the notes, then what it deletes today. Add `MIGRATION_4_5` to `getInstance` and to every `addMigrations` call in the tests.
- [ ] **Step 4:** Run `./gradlew :core:data:testDebugUnitTest`. Expected: PASS.
- [ ] **Step 5:** Commit `Store sticky notes`.

---

### Task 4: Paper mode of the ink view

**Files:**
- Modify: `app/src/main/kotlin/com/spotnote/ui/reader/PdfInkPageView.kt`, `app/src/main/kotlin/com/spotnote/ui/reader/PdfBitmapLayerView.kt`
- Test: `app/src/test/kotlin/com/spotnote/StickyPaperViewRobolectricTest.kt`

**Interfaces — Consumes:** `PageFit`, `withPageHeight`, `resizedTo`, `canPan`. **Produces:**
```kotlin
data class PaperStyle(val fillArgb: Int, val lineArgb: Int, val lineSpacingPt: Float = 24f)   // PdfBitmapLayerView.kt
fun PdfInkPageView.setPaper(style: PaperStyle?)          // call before bindPage; null = ordinary page
fun PdfInkPageView.flushPendingEdits()                   // now public
var PdfInkPageView.onViewportChanged: ((PageViewportTransform) -> Unit)?   // from applyViewportTransformOnFrame
val DrawingTool.worksOnPaper: Boolean                    // PdfInkPageView.kt; false for EXCERPT_SELECT, TEXT_SELECT, TEXT_BOX, MASK
```

- [ ] **Step 1: Write the failing tests**, with the `P`/`send` helpers of `PdfInkPageViewInputRobolectricTest` (make them `internal` in a shared `InkViewTestEvents.kt` and use them from both). View 600×800 px, paper 300×900 pt:
  - `fingerScrollsPaperVertically`: a one-finger drag up by 200 px after slop changes `translateYPx` by -200 (±20) and leaves `translateXPx` at 0.
  - `growingPaperKeepsScrollAndInk`: scroll, `bindPage("n", 0, 300f, 1100f)`, transform offset unchanged and strokes still bound.
  - `resizingKeepsTheTopLine`: scroll to 200 pt, lay out at 300×400, `viewToPdfPoint(0f, 0f).yPt == 200f ± 0.5f`.
  - `readerToolsDoNothingOnPaper`: for each of the four tools a pen drag calls none of `onExcerptCaptured`, `onTextSelected`, `onTextBoxTapped`, `onStrokesEdited`.
  - `eraserWorksOnPaper`: a drag over a stroke reports it as removed.
  - `ordinaryPageStillResetsWhenItsSizeChanges`: without `setPaper`, `bindPage` with a new height returns to zoom 1.
- [ ] **Step 2:** Run the class. Expected: compilation fails.
- [ ] **Step 3:** Implement. Paper uses `PageFit.WIDTH`; `bindPage` with only a new height calls `withPageHeight`; `onSizeChanged` calls `resizedTo`. Replace `isZoomed` with `canPan` in `handleFingerTouch` and `panWithFingerCentroid`. An ignored tool returns at pen DOWN before `gestureTool` is set; the stylus eraser end always works. Paper is drawn with its own fill and ruled lines, without `PageTone`.
- [ ] **Step 4:** Run the class and `PdfInkPageViewInputRobolectricTest`, `FrameLockedMatrixSyncRobolectricTest`, `PaneTouchRobolectricTest`. Expected: PASS.
- [ ] **Step 5:** Commit `Let the ink view show a scrolling paper`.

---

### Task 5: Session, state and view model

**Files:**
- Create: `app/src/main/kotlin/com/spotnote/ui/state/StickyNoteSession.kt`
- Modify: `app/.../ui/state/{WorkspaceUiState,WorkspaceViewModel,DocumentSession}.kt`, `core/data/.../preferences/ToolPreferencesRepository.kt`
- Test: `app/src/test/kotlin/com/spotnote/StickyNotesRobolectricTest.kt` (setup as in `DocumentPanesRobolectricTest`)

**Interfaces — Consumes:** Tasks 1, 3, `worksOnPaper`. **Produces:**
```kotlin
data class PendingClip(val pageIndex: Int, val rectPt: PdfRect)            // DocumentPaneState.pendingClip, counts in hasSelection
data class OpenSticky(val note: StickyNote, val strokes: List<VectorStrokeRecord> = emptyList(),
    val undoRedoState: UndoRedoState = UndoRedoState(), val lassoStrokeIds: Set<String> = emptySet(),
    val isStylusEngaged: Boolean = false, val bounds: FloatingWindowFractions? = null)   // null until placed
// WorkspaceUiState: stickyNotes: List<StickyNote>, openSticky: OpenSticky?, isStickyFocused: Boolean,
//                   stickyWidthDp: Float = 400f, stickyHeightDp: Float = 480f
class StickyNoteSession(host: SessionHost, state: () -> WorkspaceUiState, update: ((WorkspaceUiState) -> WorkspaceUiState) -> Unit) {
    var inkFlusher: (() -> Unit)?                    // set by the window while its view exists
    fun create(documentId: String, pageIndex: Int, partRect: PdfRect, partText: String?)
    suspend fun open(stickyId: String); fun close()
    fun onStrokesEdited(stickyId: String, removed: List<VectorStrokeRecord>, added: List<VectorStrokeRecord>)
    fun undo(); fun redo()
    fun rename(title: String); fun setColor(color: StickyColor); fun delete()
    fun setBounds(bounds: FloatingWindowFractions); fun setStylusEngaged(engaged: Boolean)
    fun onLassoSelected(ids: Set<String>); fun deleteLasso(); fun recolorLasso(colorArgb: Int); fun duplicateLasso()
}
// WorkspaceViewModel: val stickies: StickyNoteSession
fun onClipFramed(pane: PaneId, pageIndex: Int, rectPt: PdfRect)   // MAIN: sets pendingClip; NOTES: captureExcerpt
fun clipToCards(); fun clipToSticky(); fun dismissClip(); fun selectionToSticky()
fun openSticky(stickyId: String, goToPart: Boolean); fun closeSticky(); fun focusSticky(); fun goToStickyPart()
```

- [ ] **Step 1: Write the failing tests**
  - `clipOffersAChoiceAndCreatesNothingYet`: after `onClipFramed(MAIN, …)` there are no cards and no stickies; `clipToCards()` then creates a card; `dismissClip()` creates nothing.
  - `clipInTheNotesPaneStillMakesACard`.
  - `clipToStickyOpensItWithThePen`: with `EXCERPT_SELECT` active, afterwards `openSticky != null`, `activeTool == PEN`, `pendingClip == null`.
  - `scannedPartGetsThePageName`: a page without words gives `Sticky · p. 1`, `statusMessage == null`.
  - `selectedTextNamesTheSticky`.
  - `inkReachesOnlyTheSticky`: `onStrokesEdited` stores under `stickyId`; `state.main.pageStrokesMap` is unchanged.
  - `undoFollowsTheStickyThenThePage`: ink in both; `focusSticky(); undo()` empties the sticky only; `focusPane(MAIN); undo()` empties the page only.
  - `closingFlushesTheLastStrokeAndKeepsTheNote`: `inkFlusher` delivers one stroke when called; after `closeSticky()` the note and stroke are stored.
  - `blankNewStickyIsDiscardedOnClose`; `olderStickyErasedBlankIsKept`: a note reopened from storage stays after its ink is erased and it is closed.
  - `openingAnotherStickyReplacesTheFirst`, `turningThePageKeepsItOpen`.
  - `switchingDocumentOrLibraryClosesIt`, `deletingTheDocumentWhileOpenLeavesNoInk`: an `onStrokesEdited` for the deleted note arriving afterwards stores nothing.
  - `lowInkGrowsThePaper`: ink bottom 500 pt gives `paperHeightPt == 560f`, stored too; undo does not shrink it.
  - `windowSizeIsRemembered`: 500×600 dp survives a new `WorkspaceViewModel`.
- [ ] **Step 2:** Run the class. Expected: compilation fails.
- [ ] **Step 3:** Implement `StickyNoteSession` with its own `UndoRedoCommandStack`, `PageCommand.ChangeStrokes(0, …)` and `host.persist`. `close()` calls `inkFlusher` first, then queues `deleteIfBlank` for a note created in this session. Edits for a note that is neither open nor in `stickyNotes` are dropped.
- [ ] **Step 4:** Implement the view model part:
  - Observe notes with `flatMapLatest` on the main `documentId`.
  - Close the sticky at the start of `openInMainPane`, and in `openLibrary`, `closeTab` of the active tab, `deleteDocument` and `confirmRestore`; call `inkFlusher` at the start of `backupLibrary`.
  - `undo`/`redo`/`undoRedoState` use the sticky when `isStickyFocused && openSticky != null`; `focusPane` clears `isStickyFocused` even when the pane is unchanged. `isStylusEngaged` includes the sticky. `clearSelections` also clears `pendingClip` and the sticky lasso.
  - Creating or opening switches to `PEN` when `!activeTool.worksOnPaper`.
  - Clip text: `app.pdfTextIndex.pageWords`, words whose centre is in the rect, grouped by `lineIndex`, joined with `\n`. The note opens at once under its page name; the text title replaces it only if the user has not renamed it.
  - `goToPart` uses `main.jumpToPage(page, partRect, zoomToRect = false)`.
  - Sizes: DataStore keys `sticky_width_dp`, `sticky_height_dp`, clamped to at least 280×320 dp.
- [ ] **Step 5:** Run the class and `DocumentPanesRobolectricTest`. Expected: PASS.
- [ ] **Step 6:** Commit `Add sticky note session`.

---

### Task 6: The sticky window

**Files:**
- Create: `app/src/main/kotlin/com/spotnote/ui/sticky/StickyNoteWindow.kt`
- Modify: `app/.../ui/notebook/FloatingNotesWindow.kt`, `app/.../ui/workspace/WorkspaceSplitScreen.kt`
- Test: `app/src/test/kotlin/com/spotnote/StickyWindowRobolectricTest.kt` (real `setContent`, as `FloatingNotesRobolectricTest`)

**Interfaces — Consumes:** Task 4 and 5. **Produces:** `@Composable fun StickyNoteWindow(uiState: WorkspaceUiState, viewModel: WorkspaceViewModel, tools: PagerTools, areaSize: IntSize, partInArea: FloatRect?)`. `FloatingNotesWindow` gains `headerColor: Color = HEADER_COLOR` and `pageColor: Color = MaterialColor.page`.

- [ ] **Step 1: Write the failing tests**
  - `windowOpensInsideTheWorkspaceBesideThePart`: for a part at the right edge, `openSticky.bounds` lies within 0..1 and left of the part.
  - `penWritesInTheWindowNotThePage`: the window hosts a `PdfInkPageView` bound to the `stickyId`, above the reader's.
  - `lastStrokeSurvivesAnImmediateClose`: put a stroke into the view's `pendingAdded` (reflection, as the overlay test does), `closeSticky()`, and the stroke is stored.
  - `backClosesTheStickyFirst`: back keeps the document open and closes the note.
  - `unknownPartPositionStillOpensTheWindow`: with `partInArea = null`, bounds are set to the default after 500 ms.
- [ ] **Step 2:** Run the class. Expected: compilation fails.
- [ ] **Step 3:** Implement.
  - Compose it in `DocumentWorkspace` after `FloatingNotes`, in the same inset box. Extract the `PagerTools` construction of `DocumentPane` into `uiState.pagerTools(systemDark)` and share it.
  - Bounds: `StickyPlacement.beside` with the stored dp size once `partInArea` is known, else `FloatingWindowFractions()` after 500 ms. A resize stores the size, a move does not.
  - Header: colour dot; `title · p. N`, tap = `goToStickyPart()`; `⋮` with Rename (dialog, blank is refused), five colour dots, Delete (confirm: `Delete this sticky note?` / `Its handwriting will be removed. The document is not changed.`); `✕`.
  - Body: `IsolatedTouchView` + `PdfInkPageView` with `setPaper`, page size `StickyPaper.WIDTH_PT × displayHeight(...)`, `setTone(PageTone.NONE)`, all pen settings as in `DocumentPage`, undo/redo gestures to the sticky session, and `LassoActions` in a `SelectionActionBar`.
  - Register `inkFlusher`, clear it on dispose; flush on `Lifecycle.Event.ON_STOP`. Any touch calls `focusSticky()` unless it is a finger while the pen is engaged.
  - `BackHandler`: an open sticky closes before selections and panels are handled, after full screen.
- [ ] **Step 4:** Run the class and `FloatingNotesRobolectricTest`. Expected: PASS.
- [ ] **Step 5:** Commit `Show sticky notes in a window`.

---

### Task 7: Markers, part outline and the clip menu

**Files:**
- Create: `app/src/main/kotlin/com/spotnote/ui/sticky/StickyPageOverlay.kt`
- Modify: `app/.../ui/reader/SinglePagePdfPager.kt`, `app/.../ui/components/SelectionActionBar.kt`, `app/.../ui/components/FlexIcons.kt`, `app/.../ui/workspace/WorkspaceSplitScreen.kt`
- Test: `app/src/test/kotlin/com/spotnote/StickyPageOverlayRobolectricTest.kt`

**Interfaces — Consumes:** `onViewportChanged`, `StickyMarkers.stack`, view model functions of Task 5. **Produces:**
```kotlin
class StickyPageModel(val notes: List<StickyNote>, val openNote: StickyNote?, val pendingClip: PendingClip?)
class StickyPageCallbacks(val onOpen: (stickyId: String) -> Unit, val onPartPositioned: (stickyId: String, rootPx: RectF) -> Unit,
    val onClipToSticky: () -> Unit, val onClipToCards: () -> Unit, val onDismissClip: () -> Unit)
@Composable fun StickyPageOverlay(pageIndex: Int, transform: PageViewportTransform?, model: StickyPageModel, callbacks: StickyPageCallbacks)
val FlexIcons.Sticky: ImageVector
```
`SinglePagePdfPager` gains `stickies: StickyPageModel? = null, stickyCallbacks: StickyPageCallbacks? = null`; only the MAIN pane passes them. `TextSelectionActions` gains `onStickyNote: (() -> Unit)? = null`, shown after `To notes` when set.

- [ ] **Step 1: Write the failing tests**
  - `markerSitsAtThePartCornerAndKeepsItsSizeWhenZoomed`: centre at the part's top right corner (±1 px) at zoom 1 and 2; 32 dp both times.
  - `tappingAMarkerWithThePenOpensTheNoteAndDrawsNothing`: dispatch a stylus tap through the activity; `openSticky` is set and the page has no stroke.
  - `outlineShowsOnlyForTheOpenNote`.
  - `clipMenuOffersStickyCardsAndDismiss`; `turningThePageDismissesTheClipMenu`.
  - `notesPaneShowsNoMarkers`.
  - `spreadShowsEachNoteOnItsOwnPage`.
- [ ] **Step 2:** Run the class. Expected: compilation fails.
- [ ] **Step 3:** Implement. `DocumentPage` wraps its view in a `Box` and draws the overlay above it, positioned in `offset {}` lambdas so that zooming does not recompose. Markers outside the visible page area are not shown. Markers are 32 dp buttons with the description `Sticky note: <title>`; the outline and other overlay content take no touches. `onPartPositioned` reports the visible part of the open note's rect; `DocumentWorkspace` converts it to its own coordinates for `partInArea`. Route `onExcerptCaptured` to `onClipFramed`.
- [ ] **Step 4:** Run the class plus `SpreadViewRobolectricTest`, `PaneTouchRobolectricTest`. Expected: PASS.
- [ ] **Step 5:** Commit `Mark parts with sticky notes on the page`.

---

### Task 8: `Sticky notes` tab

**Files:**
- Modify: `app/.../ui/state/WorkspaceUiState.kt` (`SidePanelTab.STICKIES("Sticky notes")`, last), `app/.../ui/reader/ReaderSidePanel.kt`, `app/.../ui/workspace/WorkspaceSplitScreen.kt`
- Test: `app/src/test/kotlin/com/spotnote/StickyWindowRobolectricTest.kt`

**Interfaces — Produces:** `ReaderSidePanel` gains `stickyNotes: List<StickyNote>?` (null hides the tab, as in the NOTES pane) and `onOpenSticky: (stickyId: String) -> Unit`.

- [ ] **Step 1: Write the failing tests**: `listShowsNotesInPageOrder` (notes on pages 3, 1, 1 appear as 1, 1, 3 with title and `p. N`); `choosingANoteGoesToItsPageAndOpensIt`; `notesPaneHasNoStickyTab`; `emptyListExplainsHowToAddOne`.
- [ ] **Step 2:** Run the class. Expected: FAIL.
- [ ] **Step 3:** Implement with `PanelRow` and `EmptyPanelMessage`: `No sticky notes yet` / `Frame a part of the page with Clip, then choose Sticky note.` Choosing calls `openSticky(id, goToPart = true)`.
- [ ] **Step 4:** Run the class. Expected: PASS.
- [ ] **Step 5:** Commit `List sticky notes in the page navigator`.

---

### Task 9: Documentation and the real tablet

**Files:** Modify `spec.md` (new section `3.17 Sticky Notes`; schema 5 in section 2; the new tab in the page navigator text; the Clip menu in 3.8).

- [ ] **Step 1:** Update `spec.md`.
- [ ] **Step 2:** Run `./gradlew test :app:assembleDebug`. Expected: BUILD SUCCESSFUL, no failures, at least the 277 earlier tests plus the new ones.
- [ ] **Step 3:** Ask the user to run **Back up** in the app first: this install migrates the real library to schema 5, and an older build can no longer open it. After their OK run `./gradlew :app:installDebug`.
- [ ] **Step 4:** With the user, on the tablet:
  - Existing documents, ink and cards are still there.
  - Clip a part of the Student Book, choose Sticky note, write to the bottom: the paper grows and no ink moves.
  - The pen tip is aligned in the note, also after resizing and after turning the tablet.
  - Turn the page while the note is open, keep writing, return by the title.
  - Close right after the last stroke, reopen: the stroke is there.
  - Book, floating notes and sticky open together: writing is as fluid as in Task 0.
  - Force-stop and restart the app: notes and ink are there.
- [ ] **Step 5:** Commit `Document sticky notes`. Report what was and was not checked on the device.
