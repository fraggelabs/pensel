# Pensel

Android vector sketching app, tablet first (Galaxy Tab S9+ with S Pen), phones fully supported. Kotlin, Compose,
Material 3 Expressive, androidx.ink. Package `app.pensel`. Decisions and measurements: `docs/decisions/0001–0008`
(read the relevant one before changing an area).

## Modules
| Module | Contents |
|---|---|
| `:app` | `MainActivity`, Navigation3 (gallery ↔ canvas), `AppContainer` (manual DI), theme root |
| `:core:model` | Pure Kotlin/JVM: camera and affine maths, `CommandHistory`, tools and brush specs, document records, `ObjectIdGenerator`, `AutosaveScheduler`, `ExportPlanner`. Fast JVM tests |
| `:core:engine` | Everything Ink: `SketchView`/`DryInkView` (input, rendering), `SketchDocument` (layers → batches), commands, `BrushCatalog`, `DocumentCodec`, `SketchRasterizer` |
| `:core:storage` | `ProjectStorage` (gallery index + one SQLite file per drawing), `DocumentFile` (format, migrations, recovery), `AppSettings` (DataStore) |
| `:core:billing` | Pensel Pro (decision 0011): `ProManager` (Play Billing, one-time product `pensel_pro`, cached answer, debug developer switch). Sync and the Pro accents gate on `unlocked` |
| `:core:sync` | Google Drive sync (decision 0010): `SyncEngine` (one pass: upload, download, merge, deletes), `DriveRemoteStore` (REST v3, app folder), `DriveAuth` (`AuthorizationClient`), `SyncManager` + `SyncWorker` (WorkManager, status). The merge decision itself is `SyncMerge` in `:core:model`; applying it is `DocumentFile.mergeFrom` |
| `:core:designsystem` | Tokens, `PenselTheme`, `ToolGroup`, `ExpandingToolButton`/panels, `ChoiceGroup`, theme picker |
| `:feature:gallery`, `:feature:canvas` | Screens and ViewModels |
| `:baselineprofile` | Baseline profile generator (runs against the `profiling` build type) |

Dependencies point `feature → engine/storage → model`; features talk to storage through model interfaces
(`ProjectRepository`, `DocumentStore`, `SettingsStore`).

## Rules
- **Ink only in `:core:engine`.** All androidx.ink versions are the same (catalog `ink`).
- **Every document change goes through a command** (`CommandHistory.execute`) – that is what undo, change
  tracking and autosave rely on. `SketchDocument` is main-thread only.
- **No allocations or I/O in the draw path** (`DryInkView.onDraw`, `drawStrokes`). Measure frame times with the
  benchmark build before and after rendering changes.
- **Stroke ids are the stacking order** and come from `document.newId()` (unique across devices, sync-ready). Never
  invent ids.
- **The main thread never touches the disk.** All file operations go through `ProjectStorage`'s single ordered queue.
  Changing the file format means a new `DocumentFile.Version` plus a migration and a test that opens the old format.
  Never overwrite or delete a file you cannot read – move it aside.
- **UI chrome:** new toolbars are `ToolGroup`s (shapes, padding and the selection indicator come for free). There is
  one selection/accent colour, `SelectionColors`. Tracks behind choices use `TrackColors`. Panels become sheets
  below 600 dp and get a drag handle. Check new UI in light **and** dark theme, and at phone size.
- **Artwork colours are never derived from the UI theme.** The paper is always light.
- **Strings** in English (`values/`) and Swedish (`values-sv/`).

## Build and test
The JDK is the one bundled with Android Studio (none on PATH):
```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
./gradlew assembleDebug test lintDebug                      # what CI runs
./gradlew assembleBenchmark                                 # app.pensel.benchmark: release-like + dev HUD, for measurements
./gradlew :app:bundleRelease                               # Play upload (AAB), signed with the upload key in keystore.properties (local, never committed)
```
- **Instrumented tests:** run them on the tablet, not in CI:
  `ANDROID_SERIAL=<device> ./gradlew :core:storage:connectedDebugAndroidTest :core:sync:connectedDebugAndroidTest :core:engine:connectedDebugAndroidTest`.
- **Baseline profile:**
  1. Run `./gradlew :baselineprofile:connectedProfilingAndroidTest`.
  2. Copy `baselineprofile/build/outputs/connected_android_test_additional_output/…/*-startup-prof.txt` to
     `app/src/main/baseline-prof.txt`.
- **App packages:**
  - `app.pensel` (debug) holds the user's real drawings. Never uninstall it or clear its data.
  - `.benchmark` and `.profiling` are for measurements and generated content.
- **Device work over adb:** check the foreground app first (`dumpsys activity activities | grep topResumedActivity`).
  Shut down the emulator right after use.

## Process
- One branch and one PR per phase or topic. Never push to main; the user merges ("Squash and merge"). CI must be green.
- The PR description is a Swedish status table: Implementerat / Automattestat / Verifierat på emulator /
  Verifierat på Galaxy Tab S9+ / Ej verifierat. Never report a test or measurement that was not run.
- Decisions go in English in `docs/decisions/NNNN-*.md`.
- Talk to the user in Swedish.
