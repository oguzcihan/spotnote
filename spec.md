# FlexNote — Technical Specification (`spec.md`)

## 1. Product Vision & Target Hardware
FlexNote is a modular, offline-first Android tablet PDF reader and active-stylus study notebook inspired by Flexcil.
- **Target hardware:** 120Hz Android tablets (specifically **Xiaomi Pad 7 / HyperOS**, `minSdk = 31`, `targetSdk = 35`, `compileSdk = 35`).
- **Storage guarantee:** 100% local-first via Android Storage Access Framework (SAF), Room SQLite, and DataStore Preferences. Zero vendor-locked cloud SDKs (no GMS/HMS/Samsung Cloud).

## 2. Module Architecture (DDD / Clean Layering)
- `:core:domain` (`kotlin-jvm`): Pure Kotlin domain models, coordinate math, spatial hit-testing, stylus disambiguation, multi-finger tap detection, undo/redo command stack, deterministic `FXSK` v1 stroke serialization, and stylus shortcut state machine. **Zero Android or `androidx.ink` JNI dependencies** so host JVM tests run reliably on macOS Apple Silicon (`aarch64`).
- `:core:data` (`android-library`): Room database (`documents`, `page_strokes`, `notebooks`, `note_blocks`), DataStore stylus preferences repository, and SAF persistable URI helpers.
- `:core:pdf` (`android-library`): Thread-safe `PdfBoxInitializer`, `PdfRendererEngine` (serialized via `Mutex` with `LruCache` and memory-trim handling), `SamplePdfGenerator`, `PdfBoxVectorFlattener` (lossless vector PDF export), and `PdfExcerptExtractor` (`PDFTextStripperByArea` + 2x region PNG snapshot).
- `:app` (`android-application`): Jetpack Compose tablet shell hosting `SinglePagePdfPager`, `WorkspaceSplitScreen`, `StudyNotebookPane`, `StylusShortcutSettingsSheet`, `FloatingQuickToolPill`, and custom `AndroidView` `PdfInkPageView` integrating `androidx.ink:1.0.0` + `MotionEventPredictor`.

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
- Tapping a backlink badge jumps to `documentId` / `pageIndex`, centers the viewport on `rectPt`, and animates a highlight pulse.

### 3.9 Stylus Hardware Shortcuts & OEM/HyperOS Fallbacks
- Configurable actions (`SWITCH_TO_ERASER`, `SWITCH_TO_LAST_TOOL`, `UNDO`, `CAPTURE_EXCERPT`, `NONE`) for `BUTTON_STYLUS_PRIMARY`, `BUTTON_STYLUS_SECONDARY`, and user-captured OEM `KeyEvent` keycodes (supporting Xiaomi Focus Pen / Smart Pen firmware quirks).
- Supports **Hold-for-Eraser or Hover-Click Toggle** mode plus automatic `TOOL_TYPE_ERASER` tail-end switching.
- Provides a toggleable, edge-docked `FloatingQuickToolPill` and live Stylus Telemetry & Key Capture diagnostics for ROMs that suppress barrel button events.

## 4. Phased Roadmap
- **Slice 0 (Done):** SDK 35 provisioning, Gradle 8.13 multi-module bootstrap, `spec.md`, DeveloperVault notes.
- **Milestone 1:** Input disambiguation, palm rejection, single-page horizontal snap pager, frame-locked zoom/ink matrix sync, undo/redo command stack.
- **Milestone 2:** Canonical coordinate binding, deterministic `FXSK` v1 Room storage, `PdfBoxInitializer`, `PdfRendererEngine`, `PdfBoxVectorFlattener`.
- **Milestone 3:** Split-view notebook UI, marquee excerpt capture (`PDFTextStripperByArea` + PNG crop), tappable source backlink navigation with highlight pulse.
- **Milestone 4:** Configurable stylus button/OEM keycode resolver, live telemetry settings sheet, floating quick-tool fallback pill.
- **Phase 2 (Post-MVP):** Pressure-calibrated brush curve editor, page thumbnails drawer, multi-document tabs, full-text local search index (SQLite FTS5), PDF outline/TOC navigation, lasso stroke move/recolor, and optional encrypted backup archive export (`.flexnote`).
