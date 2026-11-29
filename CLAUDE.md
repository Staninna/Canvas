# Canvas (droid fork)

This is a droid app: a long-lived personal fork of an open-source Android app, released as signed
APKs from GitHub. Use the `/droid` skill for branch, sync, signing and release work. It stays a
fork: upstream is synced regularly, so keep the fork's footprint in upstream files minimal.

- **Upstream:** https://github.com/sameerasw/canvas (default branch `main`, kept as a clean mirror)
- **Fork:** https://github.com/Staninna/Canvas, all work on `my-main` (every push to it releases)
- **Install mode:** replace (keeps upstream's application ID `com.sameerasw.canvas`; uninstall the
  original first)
- **Release build:** `:app:assembleRelease` → `app/build/outputs/apk/release/app-release-unsigned.apk`,
  signed in CI by `.github/workflows/release.yml`

## Build

    ./gradlew assembleDebug        # debug APK
    ./gradlew testDebugUnitTest    # unit tests
    ./gradlew assembleRelease      # minified (R8) release, run before pushing to my-main

## How the fork is laid out (sync-friendly)

The redesigned UI lives entirely in **`com.sameerasw.canvas.fork`**. Upstream files are left
byte-for-byte unchanged, except for these hooks:

| Upstream file | Fork change |
|---|---|
| `MainActivity.kt` | `setContent { ... }` calls `fork.ForkCanvasRoot(...)` instead of upstream's `CanvasApp` |
| `AndroidManifest.xml` | registers `.fork.settings.ForkSettingsActivity`; drops the Notes role (`LAUNCH_CAPTURE_CONTENT_ACTIVITY_FOR_NOTE`, the `CREATE_NOTE` filter, `showWhenLocked`/`turnScreenOn` on MainActivity). Upstream's notes code in MainActivity stays as dead code |
| `.gitignore` | un-ignores `gradle/wrapper/gradle-wrapper.jar` (needed by CI) |

Rules for fork work:
- New fork code goes under `fork/`, new fork strings in `res/values/strings_fork.xml`, new icons as
  new drawable files. Don't edit upstream files unless there's no other way, and if you must,
  keep it to a small, commented (`// fork:`) hunk and add it to the table above.
- Use only the public API of upstream classes (`CanvasViewModel`, `SettingsRepository`, models,
  `StrokeDrawer`, `BackgroundDrawer`, `TextDrawer`, export helpers). Don't change their signatures.
- Documents (projects, pages) are the fork's own: `ProjectDatabase` (Room, `canvas-fork-projects.db`)
  and `filesDir/photos/`. Upstream's `CanvasViewModel` is still created by MainActivity but only
  supplies blur state; its single canvas (upstream DB, row id 1) is read once, on
  first start, and copied into a "My canvas" project. Never write to upstream's canvas storage.
- Persisted fork classes (`PageContent`, `Measurement`, `PlacedImage`, `RotatedShape`, `Layer`, `TextLook`) are `@Keep`, give every
  field a default (so Gson uses the no-arg constructor) and store plain numbers, not Compose value
  classes.
- Animated sizes, paddings and corner radii must be clamped (`coerceAtLeast(0.dp)`) before they
  reach a modifier: bouncy springs overshoot below zero and Compose throws on negative values
  (this crashed the colour palette in v2.1-fork.3).
- Don't delete upstream files that the fork no longer uses: leaving them avoids modify/delete
  conflicts. They are dead code in the fork (R8 strips them from the release).
- Fork-only settings go in `ForkSettings` (own prefs file `canvas_fork_prefs`). Upstream settings
  are read from upstream's `canvas_prefs` through a change listener and written through
  `SettingsRepository`.

### Fork packages

- `fork/ForkCanvasRoot.kt`: entry point from MainActivity: theme, back stack (Home → Project →
  Page, saved across process death), startup migration/cleanup, saving the open page on pause.
- `fork/projects/`: the document store.
  - `ProjectDatabase.kt`: entities `ProjectEntity`, `PageEntity` (content JSON + first photo's
    file name, used for covers), `ProjectNotesEntity` (a project's notebook JSON, own table since
    version 2; `MIGRATION_1_2` only creates it), DAO. Schema changes need a version bump and a
    `Migration` (no destructive fallback: these are the user's documents). Deletes are soft (`deletedAt`) for undo;
    `ProjectRepository.startup()` purges them.
  - `ProjectRepository.kt`: all reads/writes; writes on one background lane in an app-wide scope.
    One-time legacy migration (`projects_migrated_v1` in `canvas_fork_prefs`).
  - `PageContent.kt`: `PageContent` (strokes, texts, measurements, images), `PlacedImage` (a photo
    and its world rectangle), `attachedTo`/`moveAttached` (drawings on a photo follow it),
    `placeNewImage`, `RotatedShape` (a rectangle/triangle drawn on a turned canvas: center, size,
    angle; drawn with upstream's `drawShape` inside a rotation), `Measurement`, `MeasureUnit`, `MeasureFormat` (parsing, formatting, length
    estimates), `toUpstreamModel` for `.canvas` export (first photo only). Pages saved before
    multiple photos have no `images`; `ProjectRepository.loadContent` turns `photoFile` into one.
  - `PhotoStore.kt`: imports photos (camera/picker) upright and capped at 2560 px into
    `filesDir/photos/` as `photo_<uuid>.jpg`; camera captures go through `cacheDir/camera/` + the
    FileProvider; photos no page refers to (row or content JSON) are deleted at startup.
- `fork/editor/EditorViewModel.kt`: the open page (photos, strokes, texts, measurements),
  undo/redo, debounced save, photo import/move/resize/remove. Replaces upstream's
  `CanvasViewModel` for document state.
- `fork/BackgroundStore.kt`: legacy; only used by the one-time migration to find old backgrounds.
- `fork/ForkSettings.kt`: settings as `StateFlow`s (incl. the measurement unit).
- `fork/ui/projects/`: `ProjectsHomeScreen` (project grid, search, pin), `ProjectScreen` (pages
  grid + Measurements tab + Notes tab, add page from camera/photos/blank, import `.canvas`), `PageThumbnail`
  (+ in-memory `ThumbnailCache`), `ProjectDialogs` (name dialog, action sheet, project tints).
- `fork/ui/CanvasApp.kt`: the page editor; tool state, dialogs, photo replace, share, wiring to
  `EditorViewModel`.
- `fork/ui/PageRenderer.kt`: draws a page (photos, strokes, text, measurements) for the canvas,
  thumbnails and the shared image; `renderPage` makes a cropped bitmap.
- `fork/ui/MeasureLabel.kt`: where a measurement's/line's label goes: `candidates` (along the
  line, then beside it on either side; upright on screen even on a turned canvas) and `layout`
  (each label takes its first spot that overlaps no other label and no line end). Label size is
  one per page (`PageRenderer.pageLabelSize`, a share of the photos' size), in page units, so
  labels zoom with the drawing. `PageRenderer.labelLayout` is the one layout used for drawing
  (lines first, labels on top), tapping and bounds.
- `fork/ui/SafeLaunch.kt`: start pickers/camera without crashing when no app handles them.
- `fork/projects/ProjectNotes.kt`: the project notebook (`ProjectNotes`: checklist of `CheckItem`,
  free text, `LogEntry` log) with pure edit helpers and `toText` for copy/share. Read with
  `ProjectRepository.notesNow` (latest save in this process wins over the database), written
  with `saveNotes`. UI: `fork/ui/projects/NotesTab.kt` (third tab of `ProjectScreen`).
- `fork/projects/Layers.kt`: per-page layers. `PageContent.layers` (bottom first; pages from before
  layers get one `Layer.DEFAULT`, id 0), `strokeLayers` (parallel to `strokes`, so any stroke
  list change must go through `plusStroke`/`minusStrokes` or keep it aligned), `textLayers`
  (text id → layer), `layer` on `Measurement`/`RotatedShape`, `photosHidden`/`photosLocked` (photos
  are their own bottom layer). `renderView()` is what gets drawn, shared and thumbnailed (visible
  layers, in layer order); `canEdit(ref)` gates selecting, erasing, moving and snapping. Hide/lock
  are not undo steps; add/rename/move/delete layer are. `EditorViewModel.activeLayer` is where new
  things go; `canAddToActive()` refuses (and bumps `drawBlocked`, shown as a message) when it is
  hidden or locked. UI: `fork/ui/chrome/LayersSheet.kt`, opened from the top bar.
- `fork/projects/TextLook.kt`: what upstream's `TextItem` can't hold: a text's turn (around its
  top-left x, y), font (hand-written / sans / serif / mono), bold, italic, underline,
  strike-through, line alignment and background (none / outline / label box), in
  `PageContent.textLooks` by text id (plain texts have no entry; the editor keeps it in
  `LayerMeta`, so it is part of undo). Text is drawn by the fork (`PageRenderer.drawText`, several
  lines allowed), not upstream's `TextDrawer`: laid out once at its page size with linear,
  unhinted metrics and drawn through a scaled canvas, so it zooms smoothly (re-measuring at
  `size * scale` snaps to pixel sizes and makes text jump while zooming; measurement labels use
  the same linear paint). Bold/italic are drawn by the paint so every font has them. `TextBounds`
  gives its turned box for hit-testing, the selection frame and share bounds. Text sizes in the
  UI (tool slider, text dialog) are how big it looks on screen at the current zoom (dp); the
  page stores `dp * density / viewport.scale`. `.canvas` export splits lines into separate texts and
  drops the look.
- `fork/projects/Items.kt`: `ItemRef`, `Similarity` (move/scale/turn), `transformItem` (a level
  rectangle/triangle that gets turned becomes a `RotatedShape`), `removeItem`, `duplicateItem`,
  `recolorItem`. `PageRenderer.hitItem`/`outlineOf` find and frame items.
- `fork/ui/chrome/SelectionBar.kt`: the actions bar for the selected item (edit, colour,
  duplicate, delete, done).
- `fork/ui/ForkTool.kt`: the fork's tool enum (upstream's tools, ARROW replaced by `LINE`, +
  `MEASURE`). `SHAPE` is not in `DockTools` (the user doesn't use it); its code stays so shapes
  already on pages draw, select and move. Lines are `Measurement`s with `kind = "line"` (optional label, optional arrowhead,
  no value, never listed as measurements); the line and measure tools share grabbing, end dots
  and end snapping (`snapTarget`).
- `fork/ui/CanvasSurface.kt`: drawing surface. One gesture detector: one finger/stylus uses the
  tool, two fingers pinch-zoom/pan, two/three-finger taps undo/redo, palm ignored while a stylus
  draws, eraser swipe = one undo step, measure tool: drag = new dimension line, tap = edit one,
  move tool: drag = pan, tap a photo = select it, drag it / its corner = move / resize it;
  measure tool: drag an end dot / the line = move that end / the whole measurement;
  select tool (hand): tap any item (`ItemRef`: stroke, text, measurement, turned shape, photo) to
  select it, drag inside its box / a corner / the turn handle = move / resize / turn (photos
  don't turn). Selection lives in `EditorViewModel` (cleared by edits, undo, redo). Two fingers
  also twist to turn the canvas (snaps to quarter turns); the page is drawn inside the turned
  frame, rectangles/triangles drawn while turned become `RotatedShape`s.
- `fork/ui/CanvasViewportState.kt`: zoom/pan/turn camera
  (screen = rotate(world * scale, rotation) + offset) with a "home" view (photos fitted between
  the toolbars, level) that tapping the zoom badge returns to. Use `toWorld`/`toScreen`/
  `toWorldDelta` for every conversion; never assume an unrotated mapping.
- `fork/ui/chrome/`: `ToolDock`, `CanvasTopBar`, `ToolOptionsPanel` (style, size, palette),
  `LayersSheet`.
- `fork/ui/dialogs/` (text, `MeasurementDialog`), `fork/ui/theme/` (`ForkTheme`, Material 3
  Expressive), `fork/settings/`.

## Sync checklist (after merging upstream into my-main)

Upstream changes to the files the fork replaced merge cleanly but **do not show up in the app**,
because the fork uses its own versions. After every sync, review upstream's diff for these files
and port anything relevant to the fork equivalent:

| Upstream file(s) | Fork equivalent |
|---|---|
| `MainActivity.kt` (`CanvasApp` composable, menu actions, share flow) | `fork/ui/CanvasApp.kt` |
| `ui/screens/DrawingCanvasScreen.kt` (gestures, rendering, new tools) | `fork/ui/CanvasSurface.kt` |
| `ui/components/bottomtoolbar/`, `toptoolbar/`, `panels/`, `ColorPicker.kt` | `fork/ui/chrome/` |
| `ui/components/dialogs/` | `fork/ui/dialogs/` |
| `CanvasViewModel.kt` document ops (strokes/texts/background, undo, invert, import) | `fork/editor/EditorViewModel.kt` |
| `data/` canvas storage, `CanvasModel` fields, `CanvasSharingHelper` format | `fork/projects/` (`PageContent`, legacy migration, `.canvas` import/export) |
| `ui/drawing/` (how strokes/text/backgrounds render, export helpers) | `fork/ui/PageRenderer.kt` (fork share no longer goes through `CropActivity`) |
| `SettingsActivity.kt` (new settings) | `fork/settings/ForkSettingsActivity.kt` (+ `ForkSettings` if the key is new) |
| `ui/theme/` | `fork/ui/theme/` |
| `model/ToolType.kt` (new tool or shape) | `ForkTool`, `DockTools`, `toolIcon`, `toolLabel` in `ToolDock.kt`, a section in `ToolOptionsPanel.kt`, handling in `CanvasSurface.kt` |
| `SettingsRepository.kt` (new/renamed keys) | key constants in `ForkSettings.kt` must match |
| `CanvasViewModel.kt` (blur API changes) | callers in `CanvasApp.kt` |

Then build debug and release and run the unit tests before pushing `my-main`.
