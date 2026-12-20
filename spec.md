# FlexNote — Technical Specification (`spec.md`)

## 1. Product Vision & Target Hardware
FlexNote is a modular, offline-first Android tablet PDF reader and active-stylus study notebook inspired by Flexcil.
- **Target hardware:** 120Hz Android tablets (specifically **Xiaomi Pad 7 / HyperOS**, `minSdk = 31`, `targetSdk = 35`, `compileSdk = 35`).
- **Storage guarantee:** 100% local-first via Android Storage Access Framework (SAF), Room SQLite, and DataStore Preferences. Zero vendor-locked cloud SDKs (no GMS/HMS/Samsung Cloud).

## 2. Module Architecture (DDD / Clean Layering)
- `:core:domain` (`kotlin-jvm`): Pure Kotlin domain models, coordinate math, spatial hit-testing, stylus disambiguation, multi-finger tap detection, undo/redo command stack, deterministic `FXSK` v1 stroke serialization, and stylus shortcut state machine. **Zero Android or `androidx.ink` JNI dependencies** so host JVM tests run reliably on macOS Apple Silicon (`aarch64`).
- `:core:data` (`android-library`): Room database, schema 5 (`documents`, `page_strokes`, `notebooks`, `note_blocks`, `sticky_notes` and the page extras), DataStore stylus preferences repository, and SAF persistable URI helpers.
- `:core:pdf` (`android-library`): Thread-safe `PdfBoxInitializer`, `PdfRendererEngine` (serialized via `Mutex` with `LruCache` and memory-trim handling), `SamplePdfGenerator`, `PdfBoxVectorFlattener` (lossless vector PDF export), and `PdfExcerptExtractor` (`PDFTextStripperByArea` + 2x region PNG snapshot).
- `:app` (`android-application`): Jetpack Compose tablet shell hosting `SinglePagePdfPager`, `WorkspaceSplitScreen`, `StudyNotebookPane`, `StylusSettingsPanel`, `FloatingQuickToolPill`, and custom `AndroidView` `PdfInkPageView` integrating `androidx.ink:1.0.0` + `MotionEventPredictor`.

## 3. Core Engineering Invariants

### 3.1 Canonical Coordinate System
- All persisted stroke samples, bounding boxes, and excerpt backlink rectangles use **unscaled, rotation-normalized 72-DPI PDF page points** with a top-left origin (`0..pageWidthPt`, `0..pageHeightPt`).
- `PageViewportTransform` provides exact analytical forward (`pdfToViewMatrix`) and inverse (`viewToPdfMatrix`) affine transforms across fit-center scaling, pinch-zoom (`1.0x..5.0x`), pan offsets, and PDF `/Rotate` (`0`, `90`, `180`, `270`).

### 3.2 Frame-Locked Pinch-to-Zoom & Ink Matrix Sync
- During pinch-to-zoom and pan, `PdfInkPageView.applyViewportTransformOnFrame(transform)` updates:
  1. `PdfBitmapLayerView` draw matrix,
  2. `DryStrokesCanvasView` (`CanvasStrokeRenderer`) matrix,
  3. `ExcerptOverlayView` marquee projection matrix, and
  4. `InProgressStrokesView`'s `motionEventToWorldTransform` matrix
  **synchronously within the same UI frame** so stylus tip alignment never drifts when zoomed (`zoomScale > 1.01f`).

### 3.3 120Hz Input Separation & Palm Rejection
- `TOOL_TYPE_STYLUS` / `TOOL_TYPE_ERASER` route exclusively to annotation/excerpt tools.
- `TOOL_TYPE_FINGER` routes exclusively to navigation (single-finger page swipe at `zoom <= 1.01f`, pinch-zoom, zoomed pan, two-finger tap Undo, three-finger tap Redo).
- Palm rejection enforces: active stylus contact blocking, hover blocking, `180ms` post-lift cooldown, immediate cancellation of in-flight finger gestures upon stylus arrival, and configurable `touchMajorPx` rejection.
- `HorizontalPager` enforces `PagerSnapDistance.atMost(1)` (single-page horizontal snapping — never an accidental wide two-page spread).

### 3.4 Broad-Phase Spatial Hit-Testing (`O(n)` AABB Pre-Filter)
- `StrokeSpatialHitTester` applies an `O(n)` axis-aligned bounding-box (`PdfRect.intersects` / `RectF.intersects`) pre-filter against persisted stroke bounding boxes before running narrow-phase segment-to-polyline distance checks for eraser and marquee/lasso selection.

### 3.5 Deterministic `FXSK` v1 Binary Stroke Format
- Header: 4-byte magic `0x4658534B` (`"FXSK"`), `uint8` version `1`.
- Body: length-prefixed UTF-8 `strokeId` and `documentId`, `pageIndex`, `zIndex`, `createdAtEpochMs`, `tool` ordinal, `colorArgb`, IEEE-754 canonicalized (`-0.0f -> +0.0f`) `sizePt`, `opacity`, bounding box `(left, top, right, bottom)`, `sampleCount`, packed sample records `(xPt, yPt, pressure, tiltRadians, orientationRadians, elapsedMillis)`.
- Footer: big-endian `CRC32` checksum over all preceding bytes.

### 3.6 PDFBox-Android Initialization & Cold-Start Font Cache
- `PdfBoxInitializer.ensureInitialized(context)` wraps `PDFBoxResourceLoader.init(context.applicationContext)` in a thread-safe double-checked lock and is invoked in `FlexNoteApplication.onCreate()` and guarded before every `PDDocument.load` or `PDFTextStripperByArea` call.
- **Cold-start font/glyph cache behavior:** On first invocation that touches font metrics, PdfBox-Android scans bundled/system fonts and persists a font metadata cache to `context.cacheDir/.pdfbox.cache`. Subsequent launches read that cache directly, eliminating repeated font parsing latency. Clearing app cache regenerates `.pdfbox.cache` lazily on the next PDFBox operation.

### 3.7 Lossless Vector PDF Export
- `PdfBoxVectorFlattener` loads source PDFs via `PDDocument.load(...)` and appends vector Bezier strokes via `PDPageContentStream(..., AppendMode.APPEND, compress = true, resetContext = true)`.
- Transforms canonical top-left post-rotation coordinates into each page's raw `/CropBox` bottom-left PDF user space (supporting `0°`, `90°`, `180°`, `270°` rotations).
- Uses `PDExtendedGraphicsState` with `BlendMode.MULTIPLY` and alpha for Highlighter strokes so original underlying PDF text remains sharp, dark, and selectable.

### 3.8 Split-View Study Notebook & Excerpt Backlinks
- `NoteBlock` stores user commentary, optional cropped PNG snapshot (`filesDir/excerpts/<blockId>.png`), optional extracted text quote (`PDFTextStripperByArea`), and optional `ExcerptBacklink(documentId, documentTitle, pageIndex, rectPt)`.
- Clip in the document being read keeps the framed area on the page and asks: **Sticky note** (3.17), **To cards**, or dismiss. In the notes pane Clip creates a card at once.
- Tapping a backlink badge jumps to `documentId` / `pageIndex`, centers the viewport on `rectPt`, and animates a highlight pulse.
- The second pane holds either the cards or a second document: a notebook created there, an existing one, or any PDF whose tab is dropped on it. `DocumentSession` owns everything that belongs to one open document; `WorkspaceViewModel` has two of them (`main`, `notes`). The same document is never open in both.
- Tabs are dragged after a long press. Dropping on the left, top, right or bottom half opens that document there; dropping the main document's own tab moves it to that side; dropping outside the pages cancels. The side is kept in `ToolPreferences`, the pairing in `documents.noteDocumentId` (Room v3).
- Floating notes: the notes are shown `DOCKED` (split view) or `FLOATING` (a card of ~45% × 55%, right-middle, over a full-size reader that keeps its page spread). The Notes button opens the last used presentation; the pane header's float icon and the window's expand icon switch, ✕ closes. Floating is offered only in workspaces ≥ 600 dp wide (otherwise docked; the choice is kept). The 40 dp dark header drags the card, the bottom-right grip resizes it (min 280×320 dp, clamped inside the workspace; `FloatingWindowBounds`, pure, in `:core:domain`). Header: expand, pages grid (page navigator of the notebook), title ⌄ (other notebook / new notebook / study cards / detach), ✕. Presentation and bounds (fractions of the workspace) are in `ToolPreferences`. The card swallows all touches, so the reader below never sees them.
- Z-order: androidx.ink's `InProgressStrokesView` draws wet ink in a `SurfaceView` with `setZOrderOnTop(true)`, i.e. above all Compose content. The card's own page view is composed after the reader's, so its wet-ink surface is above the reader's; reader ink can only appear over the card when a stroke started outside it and is dragged in (the reader keeps that pointer until lift).
- The X in the pane header or the Notes button closes the split. The pairing stays, so Notes brings the same document back.
- `SplitLayout` is one layout for all four sides. A row/column switch would recreate the page views and their native ink surfaces.
- Undo, bookmark, search and the side panel act on the pane touched last (marked by a line). `IsolatedTouchView` keeps a hand resting on one pane from taking pen strokes in the other. Export covers the main document only.
- Go to page: a search query naming a page (`12`, `p12`, `page 12`, `sayfa 12`; parsed by `PageNumberQuery`) offers "Go to page N" at the top of the results and Enter opens it, without the usual jump to the first text hit; the text hits stay on the arrows. Tapping the `N / total` page indicator opens the page navigator's Pages tab with its page field focused ("1 – N" + Go); Ctrl+F opens the Search tab. Numbers are 1-based page positions, not printed PDF page labels.

### 3.9 Stylus Hardware Shortcuts & OEM/HyperOS Fallbacks
- Configurable actions (`SWITCH_TO_ERASER`, `SWITCH_TO_LAST_TOOL`, `UNDO`, `CAPTURE_EXCERPT`, `NONE`) for `BUTTON_STYLUS_PRIMARY`, `BUTTON_STYLUS_SECONDARY`, and user-captured OEM `KeyEvent` keycodes (supporting Xiaomi Focus Pen / Smart Pen firmware quirks).
- Supports **Hold-for-Eraser or Hover-Click Toggle** mode plus automatic `TOOL_TYPE_ERASER` tail-end switching.
- Offers eraser, last tool, undo and redo in the top bar, and in full screen in a toggleable `FloatingQuickToolPill`, plus live Stylus Telemetry & Key Capture diagnostics for ROMs that suppress barrel button events.

#### Pen input pipeline (Xiaomi Focus Pen Pro)
- Stylus `ACTION_DOWN` calls `requestUnbufferedDispatch(event)` (not for hover: the API only takes source classes, which would include fingers), never for fingers. Per-event work is trimmed to match: telemetry only while the pen test panel is open (<= 10 Hz), engagement reported on change, pointer arrays of `premiumCopyOf`/`fountainCopyOf` reused, and finished strokes reach `onStrokesEdited` (state, Room, thumbnails) only 200 ms after the pen lifts (or before any other edit, undo, page change, detach).
- `FLAG_CANCELED` (API 33+): a stylus lift with it cancels the stroke/gesture (`PenInputRouting.isCanceledLift`); a finger lift with it is no tap, chord or double tap.
- Pressure calibration (pen settings panel): `PressureCalibrator` (p5/p95 of a normal writing sample, `PressureHistogram`) stores the 95th percentile as `calibrated_full_pressure` (clamped 0.15..1.0, DataStore). Premium and fountain pens use it as the raw pressure of full weight; sensitivity scales it; uncalibrated keeps the fixed 0.65..0.25 curve.
- `FocusPenBridge`: active only if registration, posture and gesture commands all return 0 (codes logged, tag `FocusPenBridge`, shown in the pen test card); `FocusPenPosture` only takes joystick events of a pen device (name, virtual or stylus source; never a gamepad). Connected in `onStart`/`onStop`.
- Haptics (`CONTEXT_CLICK`): shape snap, scribble erase, lasso close, pen-button tool switch / consumed pen key. Display: highest refresh mode at the current resolution, granted rate shown.
- Pen test card (2 Hz, only while open): events/s, samples/s, longest sample gap, dispatch delay p50/p95, prediction horizon and empty rate, pressure p50/p95/max, canceled lifts, palm rejections by reason, bridge state, refresh rate, pen battery.

### 3.10 Wet Ink Layer Lifecycle
- `InProgressStrokesView` keeps a fixed, screen-sized square layout and is detached while the device rotates. Never let it resize with the page: `androidx.ink` 1.0.0 then crashes the RenderThread.
- Committed strokes are drawn on a canvas that already carries the PDF-to-view matrix.

### 3.11 Editing Model
- Every edit is a `(removed, added)` pair handled by `WorkspaceViewModel`, which updates the screen, undo history and Room in that order.
- `DrawingTool` is append-only because `FXSK` stores its ordinal.
- Pen contact outside the page is ignored and ink is clipped to the page, matching the exported PDF.

### 3.11a Scribble to Erase
- Pen, premium pen and fountain pen strokes (not highlighter, shape, tape) are checked in `PdfInkPageView.onStrokesFinished` with the pure `ScribbleEraseDetector` (`:core:domain`); a hit erases the covered strokes as ONE `onStrokesEdited(removed, emptyList())` edit (single undo step) and the scribble is not stored.
- Conservative heuristic (PDF points): >= 12 samples, principal axis (PCA) extent >= 20 pt, duration <= 1.5 s (when timestamps exist), >= 4 direction reversals where each leg is >= max(6 pt, 40% of the extent), path length / bbox diagonal >= 3, cross-axis extent <= 40% of axis extent, every leg within 35 degrees of the axis and overlapping >= 60% of the previous leg.
- Coverage: bbox broad phase (`RectF.intersects`), then a stroke is erased only if >= 60% of its length lies inside the scribble bbox (+4 pt). Nothing covered means the scribble stays as ordinary ink.
- Setting "Scribble to erase" (default ON, `StylusShortcutConfig.scribbleToErase`, DataStore key `scribble_to_erase`) in the pen & stylus settings panel; OFF means scribbles are plain ink.

### 3.12 Premium Pen & Xiaomi Focus Pen Pro
- `PREMIUM_PEN` is an ink style of the Pen tool: a flat nib whose width follows pressure, tilt and barrel rotation. `PremiumNib` holds its shape for the ink brush, the fallback painter and the PDF export alike.
- Pressure curve, tilt switch and nib angle are resolved while writing (`PremiumPenInput`). In `FXSK` samples of this tool, `pressure` is curve-corrected and `orientationRadians` is the nib direction, so the format stays at v1 and later setting changes never alter old ink.
- `FocusPenBridge` registers with the on-device HyperOS Pencil Engine only while the activity is resumed. It enables rotation (joystick events, `AXIS_LTRIGGER`, in turns) and the barrel gestures (key codes 194 to 197). Without the service the pen still writes with pressure and tilt.
- The nib preview below a hovering pen is optional (`showHoverPreview`) and off by default.

### 3.13 Fountain Pen
- `FOUNTAIN_PEN` is a round nib that swells with pressure, thins with writing speed and tapers at both stroke ends. `FountainNib` holds its shape for the ink brush, the clip painter and the PDF export.
- Speed (in screen dp, so zoom does not matter) and sensitivity are resolved into `pressure` while writing (`FountainPenInput`); `tiltRadians` carries the tip sharpness. The format stays at `FXSK` v1.
- The tapers come from distance to the stroke ends, so a stroke cut by the partial eraser gets new ends.

### 3.14 Pen Case
- The Pen tool holds a list of up to 12 `PenPreset`s, shown side by side in the top bar as upright tip illustrations (cone for standard pens, nib for fountain pens, nib with a spark for premium pens) whose ink area has the pen colour, with the width (e.g. 0.5, 1) below. Each pen keeps its own color, size and nib settings. Tap takes a pen (there is no separate Pen tool button), tap on the pen in hand opens its options, `+` adds one. The last pen can not be removed.
- Shapes and typed text have their own color and size, so they never change a pen.
- Pen options (`PenOptionsCard`, `OptionsPopup`: a 390 dp card with a caret under the pen; marker, shapes and text use `ToolOptionsCard`): pen type tips (changes the pen's type), thickness (stepper 0.1 pt + slider + live preview), Straight line, Line type (solid / dashed / dotted), Stabilization (0–100 %, 10 % steps), collapsible Advanced (fountain / premium nib settings), colours on three swipeable pages (basic, more, hue + shades), Recent colors (last 8, `RecentColors`, DataStore `recent_colors`), Delete (not the last pen) and "Pen and stylus settings".
- `PenPreset` also stores `lineStyle`, `straightLine`, `stabilization` (encoded as fields 11–13; older 8/10-field entries decode with defaults). Straight line and dashes are baked when the stroke finishes (`PdfInkPageView.onStrokesFinished`): the wet stroke is freehand, the stored stroke is `StraightStroke.from` (first to last point, mean pressure); `StrokeDashing.split` then cuts it along its arc length (dash 3x width, gap 2x; dot 1x, gap 1.5x width) into separate strokes added in the same pending batch, i.e. ONE undo step. Straight line replaces hold-to-snap shape recognition and scribble erase for that pen.
- Stabilization is applied at capture, to the copied pen events (`PenStabilization` in `PremiumMotionEvents.kt`, `StrokeStabilizer` in `:core:domain`: time-based exponential average, time constant 0–50 ms; first sample kept, the lift sample is the raw position). Wet ink and stored samples are therefore identical (D009).

### 3.14 Appearance & Top Bar
- `ThemeMode` (System default, Light, Dark) lives in `AppearancePreferences`, a SharedPreferences file read synchronously, so the first frame, the window background (`values-night`, `windowBackgroundArgb`) and the status bar icons already match. Only the chrome turns dark; PDF pages, thumbnails, covers and clips stay paper-white. The active pen tip is raised 3 dp on a `secondaryContainer` background.
- Top bar (Flexcil-style, two compact rows, `surface` background, 1 dp `outlineVariant` hairline under each, no shadow). All icons are one thin-line family (`FlexIcons`: 24 viewport, 1.6 stroke, round caps/joins, tinted by the theme); only pen/marker tips are coloured. Icon buttons show their name on long press or pen hover; the active one sits on a `secondaryContainer` rounded square.
- Row 1 (52 dp, tools, icon only): Library (back arrow), Pages panel | centred cluster: pen presets, `+`, marker (chisel tip, 6–32 pt width below) | Eraser | Select, Clip, Lasso | Shape, Tape, Text (40 dp targets, 24 dp icons) | Undo, Redo, `⋮`. The cluster scrolls with a 16 dp edge fade only when many pens overflow. Tapping the selected Select/Clip/Lasso switches back to the previous tool; the selected marker, eraser (stroke/partial, size), shape and text tool open their colour/size popup instead; the selected Tape opens Hide all tapes / Reveal all tapes / Study tapes….
- Row 2 (36 dp, tabs): text tabs of equal width (120–240 dp, scrolling when many) separated by 16 dp hairlines, each with a 16 dp ✕ (32 dp target); the active tab has onSurface semibold text and a 3 dp rounded primary underline. Long press drags a tab into a split; released in place it opens "Close tab". At the right: Bookmark (filled when bookmarked), Notes side by side, Full screen (36 dp) and "N ⌄", which lists all open tabs (tap to switch, ✕ to close).
- The `⋮` menus (reader and library) hold export, pen settings, backup/restore and one Appearance row: a segmented Auto / Light / Dark control.
- The page indicator pill fades out 1.5 s after the last page change, returns on the next change and is only tappable (Go to page) while visible. The page jump row reads "Go to page N … of total". The page navigator is docked on the right edge of the focused pane (min(360 dp, 45% of the pane)): centred title "Page navigator" with ✕, then an icon tab row (Search, Pages, Outline, Bookmarks, Annotated pages and, for the document being read, Sticky notes; active = primary tint + 3 dp underline). Search holds the field, hit count with previous/next and a list of hits (page + snippet, match emphasised, tap = jump and make active); closing the panel ends the search. Pages has the page field + Go and one column of thumbnails with an "N ⌄" chip menu (Add/Remove bookmark) and an accent border on the current page. Annotated lists pages with ink, highlights or text boxes (derived from the loaded pane state, no query).
- Library (Flexcil-style, `ui/library/`): a 280 dp left rail (a `ModalNavigationDrawer` opened by a menu button below 840 dp width) with search, Documents / Folders, a Recent / Favourites tab over the 8 newest documents (tiny covers) and a Settings row (Back up, Restore, Appearance). The Documents page has a top bar with a filter dropdown (All / PDFs / Notebooks / Favourites), a sort menu (Recent / Name A–Z / Size), a list/grid toggle and select mode; filter, sort and list mode persist in `ToolPreferencesRepository.libraryViewPrefs`. Grid cards: cover with a favourite star toggle, name without `.pdf` (2 lines) + ⌄ menu (Favourite, Rename, Move, Remove), "82.9 MB · 2026-12-19" (size hidden when unknown), "p. 47 / 169" and a 3 dp progress bar; list mode shows rows. The Folders page lists the virtual folder names with document counts; a folder opens the Documents page filtered to it, with a "Folders" back chip. Select mode (button or long-press) shows checkboxes and a bottom bar: Favourite/Unfavourite, Move, Remove (confirm), Cancel. A bottom-right FAB offers Import PDF / New notebook. File sizes are back-filled once per start (IO) and refreshed when a document is opened. Sort/filter/folder logic is pure (`LibraryModel.kt`, unit-tested).

### Tape and study mode
- Tape is a stroke with `DrawingTool.MASK` (drawn tape, or `TextMarkup.TAPE` over selected text). Reveal state is viewing state only (`DocumentPaneState.revealedTapeIds`): never stored, never an undo step, and every tape is covered again when the document is opened. Tapping a tape toggles it.
- Hide all / Reveal all (Tape popup) and Study tapes… (Tape popup and `⋮`) act on the pane touched last; a document without tape shows "No tapes in this document".
- Study tapes hides every tape and shows a floating bottom-centre control: Hide again, `n / total`, Reveal next, Reveal all, Exit (exit covers all tapes). Reveal next opens the first hidden tape in reading order (page, top, left; pure `TapeQuizSession` in `:core:domain`), jumps to its page and pulses it without changing the zoom. Tapping a tape directly still toggles it and updates the counter.

### 3.15 Back Up & Restore
- **Archive (`flexnote-backup`, format 1):** one ZIP written to a SAF location. `manifest.json` (format id and version, createdAt, app versionName/Code, Room schema version, document and stroke counts, `sources`, `skippedDocuments`), `db/flexnote.db` (`VACUUM INTO` snapshot, so no torn WAL copy), `datastore/{tool,stylus}_preferences.preferences_pb`, `prefs/appearance.xml`, `files/{excerpts,notebooks,covers,samples,documents}/...` and `sources/<documentId>.pdf` for every document whose PDF is not already under those directories. Imported PDFs are copied because a SAF permission does not survive a reinstall; a PDF that can no longer be read is listed in `skippedDocuments` and only its annotations are saved. Everything is streamed; manifest parsing, entry-name checks and safety-backup retention are pure Kotlin in `:core:domain` (`backup` package), file work is in `:core:data` (`LibraryBackup`, `RestoreApplier`).
- **Validation first:** a picked archive is copied to the cache, then its manifest, format id, format version, schema version (not newer than the app's) and every entry name (no `..`, absolute paths, backslashes, drive letters) are checked, and the user confirms in a dialog showing document count and date. A rejected file changes nothing.
- **Apply:** `confirmRestore` writes `filesDir/backups/before-restore-<timestamp>.zip` (newest 3 kept), extracts into `filesDir/restore-staging` (the database is `quick_check`ed; copied PDFs become `filesDir/documents/<documentId>.pdf` and their `documents.uriString` is rewritten to that file; absolute app paths are re-based), writes the `READY` marker last and restarts the process. `RestoreApplier.applyIfStaged` runs first in `FlexNoteApplication.onCreate`, before Room, DataStore or SharedPreferences open a file: every replaced path (including `-wal`/`-shm`) is renamed into `restore-rollback`, the staged copy renamed in, and everything is moved back on failure. A crash half way resumes on the next start. The outcome is shown once as a status message.
- **Document ids:** a restored PDF keeps its id but has a new URI, so `FlexNoteApplication.resolveDocumentId` looks the URI up before deriving the id from it.

### 3.16 View Settings & Customizable Toolbar
- `ViewSettings` and `ToolbarLayout` (`:core:domain`) are persisted by `ToolPreferencesRepository` and mirrored into `WorkspaceUiState` (`viewSettings`, `toolbarLayout`). The top-bar button "View settings" (row 1, before `⋮`) opens `ViewSettingsPopup`: Document (scroll direction, page layout, first page alone, page colour), Pen (Customize toolbar, pressure width, hold to straighten, tape answer popup) and Appearance (Auto/Light/Dark, no longer in `⋮`).
- Honoured now: `toolbarLayout`, theme, and in the reader: scroll axis, page colour, pressure width, hold to straighten and tape answer popup. Page layout (spread) and cover alone are honoured too (below).
- **Scroll direction:** Vertical swaps `HorizontalPager` for `VerticalPager` in `SinglePagePdfPager`; still one page per snap, zoom, page badge and focus requests unchanged. True continuous scroll stays deferred (D008).
- **Two-page spread:** `PageLayout.SPREAD` shows one pager item per `SpreadLayout` spread: a `Row` of two independent `DocumentPage`s (own `PdfInkPageView`, own frame-locked zoom, no cross-page zoom); a lone page (cover with "First page alone", last odd page) is centred at half width. The pager still respects `ScrollAxis`. `beyondViewportPageCount` is 0 in spread mode (live page views are doubled, so no preloading); each page renders at half the pane width.
  - **Fallback to single** (`SpreadPolicy.effectiveLayout`, `:core:domain`): the NOTES pane never spreads; split view on; pane narrower than 900 dp; in portrait, page width (half the pane) under 380 dp (implied by the 900 dp rule, kept as a guard). The pager is re-keyed on layout change, restarting at the page of the session.
  - **`currentPageIndex` rule:** in spread mode it is the *left page of the visible spread* (`SpreadPolicy.representativePage`), set by `onPageChanged`. Bookmark toggle and last-page persistence therefore act on the left page. `jumpToPage`/`PageFocusRequest`/search/bookmarks/tape study scroll to the spread containing the page; backlink highlights still run on the exact page. Badge: "12–13 / 169" (`SpreadPolicy.badgeText`).
  - **Zoom:** `zoomedPages` in the pager tracks each visible page; `isCurrentPageZoomed` is true while either is zoomed, which disables pager swipes. Leaving a spread resets zoom of both views.
  - Thumbnails, Pages tab and export are unchanged.
  - **Decisions:** this partially supersedes D008 (vertical/multi-page deferred): spread is implemented; true continuous scroll stays deferred.
- **Page colour:** `PageTone(tint, systemDark)` (`:core:domain`, AUTO = Night when the app theme is dark). Normal = as rendered; Night = invert + 180 degree hue rotation; Sepia = warm multiply. The page bitmap and detail tile get a `ColorMatrixColorFilter` on `PdfBitmapLayerView.bitmapPaint` (no re-render) and paper fill/border follow. Ink is never filtered (the wet layer is front-buffered): the display colour is mapped in `InkStrokeMapper.toBrush`/`toInkStroke` for wet and dry strokes and in `AnnotationPainter` for text boxes; tape stays opaque in its mapped colour; Sepia leaves ink alone. A tone change rebuilds the dry stroke cache and text layouts. Mapping is display only: stored colours, thumbnails, covers, clips and PDF export are untouched. This supersedes D013's "pages always stay paper-white" whenever the user selects a page colour (Normal still keeps white pages in dark mode).
- **Pressure width off:** the standard Pen (not premium or fountain, which are pressure pens by design) records a constant pressure 0.5 at capture (`constantPressureCopyOf`), so stored samples reflect it (D009: no resampling).
- **Hold to straighten:** Pen, premium, fountain and highlighter feed `HoldToSnapDetector` while writing (a re-armed timer covers a motionless pen). When it fires the device clicks; on lift the stroke goes through `ShapeRecognizer` as the Shape tool does (`StrokeEditing.withSamples`); if nothing is recognised the raw stroke stays. Shape always recognises.
- **Tape answer popup:** when on, tapping a hidden tape that covers PDF text (`DocumentSession.coveredText`, words under the tape line, no schema change) shows "Answer: ..." with a Reveal button above it (auto-hides after 6 s or on the next tap/page change). Off, or no text under the tape: reveal at once. A multi-line tape is one stroke per line, so each shows its own line.
- `ToolbarCustomizePage` (page inside the popup): pen-slot stepper 1–12, shown tools (red minus hides, long-press drag handle reorders, committed on lift), hidden tools (green plus), eraser cannot be hidden, Reset to default. Pure edits live in `ToolbarEdit`. The bar shows the first `penSlots` pens plus the pen in hand; the rest sit behind a `+N` chip (menu).

### 3.17 Sticky Notes
- A sticky note is a handwritten note on one part of a page of the document being read (PDF or notebook). It is created from Clip or from the text selection bar, opens at once with the pen in hand, and is named after the first printed line of its part (40 characters) or `Sticky · p. N` where there is no text.
- **Storage:** `sticky_notes` (Room v5, `MIGRATION_4_5`, additive) holds the anchor `(documentId, pageIndex, part rect)`, title, colour name and paper height. The ink is in `page_strokes` with `documentId = stickyId` and `pageIndex = 0`; `FXSK` is unchanged. Deleting a document deletes the ink of its notes first, then the notes, in the same transaction. Backups contain both tables. Sticky notes are not exported to PDF.
- **Session:** `StickyNoteSession` holds the one open note with its own undo history. Undo and redo go to the note while it was touched last (`isStickyFocused`). It stays open when the page is turned and closes with its document, the library and Back (after full screen and the stylus settings, before selections and panels). A new note closed without ink is discarded. `PdfInkPageView` holds finished strokes back for 200 ms, so closing, backing up and `ON_STOP` call `inkFlusher` first.
- **Paper:** the window hosts a `PdfInkPageView` in paper mode (`setPaper`): `PageFit.WIDTH` fits 300 pt to the window, finger drags scroll vertically, there is no zoom and no PDF, and Clip, text selection, text box and tape do nothing. The paper grows in 200 pt steps once ink comes within 60 pt of the bottom, after the stroke is reported, and never shrinks; growing keeps the scroll position. Paper keeps its own colour under Night and Sepia.
- **Window:** `StickyNoteWindow` uses `FloatingNotesWindow`, above the floating notes. It opens beside the visible part on the side with more room (`StickyPlacement`), or in the default place when the part is not on screen within 500 ms. Only the size is remembered (`ToolPreferences`, at least 280×320 dp).
- **On the page:** `StickyPageOverlay` places a 32 dp marker at the top right corner of every part, at any zoom; overlapping markers stack downwards. The viewport is read while placing and drawing, so zooming recomposes nothing. Only the part of the open note is outlined.

## 4. Phased Roadmap
- **Slice 0 (Done):** SDK 35 provisioning, Gradle 8.13 multi-module bootstrap, `spec.md`, DeveloperVault notes.
- **Milestone 1:** Input disambiguation, palm rejection, single-page horizontal snap pager, frame-locked zoom/ink matrix sync, undo/redo command stack.
- **Milestone 2:** Canonical coordinate binding, deterministic `FXSK` v1 Room storage, `PdfBoxInitializer`, `PdfRendererEngine`, `PdfBoxVectorFlattener`.
- **Milestone 3:** Split-view notebook UI, marquee excerpt capture (`PDFTextStripperByArea` + PNG crop), tappable source backlink navigation with highlight pulse.
- **Milestone 4:** Configurable stylus button/OEM keycode resolver, live telemetry settings sheet, floating quick-tool fallback pill.
- **Milestone 5 (Done):** Library with notebooks and templates, tabs, page/outline/bookmark panel, in-document search, text selection and markup, lasso move/recolor/duplicate, partial eraser, shapes, masking tape, text boxes.
- **Phase 2 (Post-MVP):** Pressure-calibrated brush curve editor, library-wide search index (SQLite FTS5), audio notes, page reordering, and optional encrypted backup archive export (`.flexnote`).
