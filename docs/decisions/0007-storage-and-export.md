# 0007 – Project files, autosave, recovery and image export (phase 6)

Date: 2026-11-23 · Status: proposed (awaiting review)

Verified on a **Galaxy Tab S9+ (SM-X810)** through adb, in the debug and benchmark builds, with instrumented tests
and by driving the app (drawing, killing the process, reopening, exporting).

## Decisions

### D1 – One SQLite file per drawing, written incrementally
- `files/projects/<uuid>/document.pensel` holds tables `meta` (key/value: name, camera, background, active layer),
  `layers` and `objects` (one row per stroke: origin, transform, brush spec as JSON, Ink epsilon, encoded pen
  input). `kind`, `group_id`, `blend_mode` and `locked` are reserved for later object types, groups and layer modes.
- Only the pen input is stored (`StrokeInputBatch.encode`, Ink's compact format). Meshes are regenerated on load
  from the brush spec, so a reopened drawing stays fully editable: colour, width and brush can still change.
  Ink's encoding rounds positions to about 0.003 world units and times to 1 ms, which is invisible.
- `SketchDocument` records which strokes changed since the last save (latest object, or removed) and whether the
  layers changed. A save is one transaction that touches only those rows. A crash mid-save leaves the previous
  state, because SQLite rolls the transaction back.
- The schema version is SQLite's `user_version`. A file from a newer app version is treated as unreadable and kept
  as it is, never overwritten.
- **No Room** (a change from plan §2.9): two small, fixed schemas, explicit SQL, and every write already goes
  through one place (D2). That needs no annotation processing, and the file format stays visible in one file
  (`DocumentFile`).

### D2 – One storage thread, strictly in order
- `ProjectStorage` runs every file operation (save, load, thumbnail, backup, duplicate, delete, rename) on one
  storage thread, in the order it was requested. The position in the queue is fixed when the call is made.
- This gives simple guarantees. A load sees every save requested before it. A save or thumbnail arriving after a
  delete never recreates the folder. A duplicate copies a file that nobody is writing.
- The main thread only collects the changed objects (references). Encoding pen data and SQL run on the storage
  thread.

### D3 – Autosave: 1.5 s after the last change, at most 10 s, and right away on stop
- `AutosaveScheduler` (pure Kotlin, unit tested with virtual time) saves 1.5 s after the last change. During
  continuous drawing it still saves at least every 10 s.
- The app going to the background (`ON_STOP`) and the canvas closing both save at once. The final save runs in the
  app scope, so it outlives the ViewModel.
- A failed save marks the whole drawing for a full rewrite on the next attempt and shows a message. Nothing is lost
  while the app keeps running.
- Worst case: a hard kill in the foreground loses up to the last 1.5–10 s of work.

### D4 – Recovery
- **Reopen after a crash or kill:** the open drawing is kept in DataStore (`open_project`) and cleared when the
  user goes back to the gallery. A cold start with it set opens the gallery with the drawing on top, after checking
  that the drawing still exists. Camera position and active layer are stored in the file.
- **Damaged file:** every load runs `PRAGMA quick_check`. If the file fails it or cannot be opened, it is moved
  aside (`document.damaged-<time>.pensel`) and the backup is opened, with a message.
- **Backup:** after each clean open, a copy is taken (checkpoint, then an atomic copy to `document.backup`). That
  works on API 29, where `VACUUM INTO` does not exist.
- **No usable backup:** the drawing starts empty and the damaged file stays where the user's data can be recovered
  by hand.
- Android's default handler deletes a corrupt database. Pensel's handler does nothing, so recovery stays in Pensel's
  hands.
- **Damaged strokes:** single strokes that fail to decode are skipped with a message, and the repaired drawing is
  written back.
- **Lost gallery index:** `gallery.db` is only an index. On start, project folders without an entry are listed
  again with the name stored in their file, and entries without a folder are dropped.

### D5 – Gallery
- `gallery.db` holds name, dates, stroke and layer counts and a thumbnail version for each drawing. Rename, duplicate
  (copies the file and thumbnail) and delete (the undo snackbar keeps working) go through the storage queue.
- Sorting by last edited, newest or name is remembered in DataStore.
- Thumbnails are rendered when the canvas closes or the app stops, if the content changed. They are 480×360 PNGs,
  written atomically, and the version bump makes the gallery reload them. Tiny drawings are drawn at no more than
  2 px per world unit and get more paper instead.

### D6 – Image export
- PNG or JPEG. Area: visible (what is on screen, rotation included), the selection, or everything. Size 1×, 2× or 4×
  (1× = 100 % zoom on this screen). Transparent background for PNG only.
- The dialog shows the exact pixel size. `ExportPlanner` is pure and unit tested, so the size shown is the size
  written. Content exports get 16 world units of margin.
- Memory cap (risk R7): the bitmap must fit in a third of the free heap, and never more than 64 MP. Larger exports
  are scaled down to fit, with a warning in the dialog and in the message afterwards.
- `SketchRasterizer` draws a snapshot (immutable stroke references, taken on the main thread) with the same Ink
  renderer on a software canvas, on a background thread. Textured brushes (pencil, sketch) look the same as on
  screen. The paper pattern (dots, grid) is never exported.
- Saved through MediaStore to `Pictures/Pensel`, which needs no permission. Sharing writes a cache file and hands
  it to the share sheet through a `FileProvider`.

### D7 – Tool preferences
- Brush settings, tool settings, colour, recent colours, last brush, handedness and export options are kept in
  DataStore as JSON. They are saved when the app stops or the canvas closes. Brushes added later keep their
  defaults.

### D8 – Theme setting
- System, Light or Dark, chosen in ⋯ on the canvas or with the theme button in the gallery bar, and kept in
  DataStore. It is read before the first frame, so the app never flashes in the wrong theme. The ThemeMode support in
  `PenselTheme` existed since phase 1a, but there was no way to choose a theme until now.
- The system bar icons follow the app theme, not the system one. Over the canvas they stay dark, because the paper
  is always light.
- Fix found while testing in light theme: a selected tool whose indicator was borrowed by an open panel kept its
  white "selected" icon colour and vanished on the light bar. Items now use the selection colour only while the
  group's indicator is actually on them.

## Measurements (Tab S9+)

| What | Debug build | Benchmark build |
|---|---|---|
| Open 5 000 synthetic strokes (to data ready) | – | 778 / 781 ms (read 62, meshes 709, document 7) |
| Open 10 000 synthetic strokes | 2 051 ms (read 360, meshes 1 635) | 1 500 ms (read 92, meshes 1 394) |
| Storage only: save / load 5 000 records (instrumented test) | 416 / 224 ms | – |
| Export 4× of 5 strokes (4699 × 5099 px), render | 17 ms | – |

- Meshes are regenerated in parallel on all cores. Before that, 10 000 strokes took 5.9 s in the debug build.
- Target (plan §8): under 1 s for 5 000 strokes. Met in the benchmark build, measured to "data ready"; the first
  frame comes after that.

## Open items
- Undo history is not saved (as planned for v1).
- PSS was 647 MB with 10 000 strokes open (benchmark build). That comes from the render caches, not storage, and is
  for the memory review in phase 7.
- Thumbnails only refresh when the canvas closes or the app stops, not while drawing.
- Export runs on a software canvas. Very large textured exports were not timed.
- A file format for sharing drawings (`.pensel` zip) is not implemented.
- The size of exports at 64 MP was not tried on the device.
