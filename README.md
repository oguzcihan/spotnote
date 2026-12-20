<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/spotnote-logo-dark.svg">
    <img src="docs/brand/spotnote-logo.svg" alt="Spotnote" width="420">
  </picture>
</p>

<p align="center">
  <b>A free, open source PDF reader and handwriting notebook for Android tablets.</b><br>
  No account. No ads. No internet permission. Open it and write.
</p>

<p align="center">
  <a href="https://github.com/oguzcihan/spotnote/releases/latest"><img src="https://img.shields.io/github/v/release/oguzcihan/spotnote?label=Download%20APK&color=1E2A33" alt="Download the latest APK"></a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white" alt="Android 12 or newer">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose">
  <img src="https://img.shields.io/badge/login-not%20needed-F0533C" alt="No login needed">
</p>

![A PDF with highlights and handwriting, next to a handwritten notebook](docs/screenshots/split-view.png)

Spotnote is for anyone who studies with a tablet and a pen. Read a PDF, write on it, keep your notebook next to it, and export the result as a normal PDF. It is made as a public good: everyone can use it, read its code and improve it.

**[Download the latest APK](https://github.com/oguzcihan/spotnote/releases/latest)** and open it on your tablet. Android asks once to allow installing from your browser or file manager.

## Why Spotnote

- **No login, ever.** There is no account, no sign-up and no onboarding. The first launch opens a sample document you can write on.
- **Private, and you can check it.** The app does not request Android's `INTERNET` permission, so it cannot send your notes anywhere. Your documents and notes stay on your tablet.
- **Free for everyone.** No ads, no subscription, no locked features.
- **Made for the pen.** Low-latency ink with motion prediction, pressure and tilt, and palm rejection, so your hand can rest on the screen.
- **Your notes are not locked in.** Export a standard PDF with sharp vector ink, where the original text stays selectable. Back up the whole library to a single ZIP file.
- **No waiting.** The splash screen has no added delay. It goes away as soon as the app can draw.

## Features

### Write

<img src="docs/screenshots/pen-options.png" alt="Pen options: type, thickness, line type, stabilization and colors" width="800">

- Standard, fountain and premium pens, with up to 12 pens in the toolbar, each with its own color and size
- Solid, dashed and dotted lines, straight lines and stroke stabilization
- Highlighter, shapes, typed text boxes and lasso (move, recolor, duplicate)
- Hold the pen still to straighten a line or a shape
- Scribble over ink to erase it
- Tap with two fingers to undo and with three to redo

### Read

<img src="docs/screenshots/two-pages.png" alt="Two pages side by side, both annotated" width="800">

- One page or two pages side by side, turned horizontally or vertically
- Tabs, text search, outline, bookmarks, page thumbnails and a list of annotated pages
- Select printed text to highlight it, cover it with tape or turn it into a note

### Sticky notes on any part of a page

<img src="docs/screenshots/sticky-note.png" alt="A handwritten sticky note attached to a highlighted sentence" width="800">

Frame a part of a page and write a note about it. A marker on the page opens it again. When you export the PDF, each note becomes a page of its own, linked from its marker.

### Study with tape

<img src="docs/screenshots/tape-study.png" alt="Study mode: one answer revealed, two still covered" width="800">

Cover answers with tape, then reveal them one by one in study mode.

### Notes next to your document

- Open a notebook or a second PDF beside the one you read, or in a floating window
- Clip parts of a PDF into study cards that link back to the exact place
- Notebooks with blank, lined, grid, dotted and Cornell paper

### Easy on the eyes

<img src="docs/screenshots/night.png" alt="Dark theme with night pages" width="800">

Light and dark themes, plus night and sepia pages. Page colors only change the display, never your files.

### Keep things in order

<img src="docs/screenshots/library.png" alt="The library with document covers" width="800">

Folders, favorites, sorting, reading progress, and backup and restore.

## Pens and devices

Spotnote needs **Android 12 or newer** and is designed for tablets with an active pen. It is developed and tested on a Xiaomi Pad with HyperOS, where the Focus Pen Pro's barrel gestures and rotation are supported too. Other tablets and pens should work through Android's standard pen input. If yours does not, please [open an issue](https://github.com/oguzcihan/spotnote/issues).

## Build it yourself

You need JDK 17 or newer and the Android SDK (API 35).

```bash
git clone https://github.com/oguzcihan/spotnote.git && cd spotnote
./gradlew :app:assembleDebug                      # build the app
adb install -r app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest :core:domain:test     # run the tests
```

The tests run on your computer, no device needed.

## How it is built

| Module | What it does |
| --- | --- |
| `:core:domain` | Pure Kotlin: coordinates, stroke format, shape and scribble recognition, undo. No Android code. |
| `:core:data` | Room database, preferences, backup and restore |
| `:core:pdf` | PDF rendering, text search and vector export |
| `:app` | Jetpack Compose interface and the ink view |

All ink is stored in PDF points, so it stays in place at any zoom and in the exported file. [`spec.md`](spec.md) describes the design in detail.

## Contributing

Bug reports, ideas and pull requests are welcome. For a bug, please include your tablet, pen and Android version. Run the tests before you open a pull request, and add one for any behavior you change.

## Credits

Built with [androidx.ink](https://developer.android.com/jetpack/androidx/releases/ink), [Jetpack Compose](https://developer.android.com/compose) and [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android). Inspired by Flexcil. Spotnote is an independent project and is not affiliated with Flexcil or Xiaomi.
