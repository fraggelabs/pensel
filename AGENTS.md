# Pensel

Free and open-source (`GPL-3.0-or-later`) Android vector sketching app, tablet first (Galaxy Tab S9+ with S Pen), phones
fully supported. Kotlin, Compose, Material 3 Expressive, androidx.ink. Package `app.pensel`. Decisions and measurements:
`docs/decisions/0001–0013` (read the relevant one before changing an area).

## Modules
| Module | Contents |
|---|---|
| `:app` | `MainActivity`, Navigation3 (gallery ↔ canvas), `AppContainer` (manual DI), `GalleryBackupBinding` (SAF `.pensel`/`.zip`), theme root |
| `:core:model` | Pure Kotlin/JVM: camera and affine maths, `CommandHistory`, tools and brush specs, document records, `ObjectIdGenerator`, `AutosaveScheduler`, `ExportPlanner`, `SyncMerge`. Fast JVM tests |
| `:core:engine` | Everything Ink: `SketchView`/`DryInkView` (input, rendering), `SketchDocument` (layers → batches), commands, `BrushCatalog`, `DocumentCodec`, `SketchRasterizer` |
| `:core:storage` | `ProjectStorage` (gallery index + one SQLite file per drawing + `.pensel`/`.zip` export & import), `DocumentFile` (format, migrations, validation, recovery), `AppSettings` (DataStore) |
| `:core:designsystem` | Tokens, `PenselTheme`, `ToolGroup`, `ExpandingToolButton`/panels, `ChoiceGroup`, theme picker (7 free accent colours) |
| `:feature:gallery`, `:feature:canvas` | Screens and ViewModels |
| `:baselineprofile` | Baseline profile generator (runs against the `profiling` build type) |

Dependencies point `feature → engine/storage → model`; features talk to storage through model interfaces
(`ProjectRepository`, `DocumentStore`, `SettingsStore`).

## Rules
- **Pure FOSS / GitHub Releases & Obtainium (decisions 0012–0013):** Never add proprietary dependencies (Play Services,
  Play Billing, Firebase, trackers) or network permissions without an explicit decision. Keep
  `dependenciesInfo { includeInApk = false; includeInBundle = false }` in `:app`. Releases are built and signed
  automatically on `v*` git tags by `.github/workflows/release.yml`.
- **Ink only in `:core:engine`.** All androidx.ink versions are the same (catalog `ink`).
- **Every document change goes through a command** (`CommandHistory.execute`) – that is what undo, change
  tracking and autosave rely on. `SketchDocument` is main-thread only.
- **No allocations or I/O in the draw path** (`DryInkView.onDraw`, `drawStrokes`). Measure frame times with the
  benchmark build before and after rendering changes.
- **Stroke ids are the stacking order** and come from `document.newId()` (unique across devices). Never invent ids.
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
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDebug :app:assembleRelease test lintDebug  # what CI runs
.\gradlew.bat assembleBenchmark                                  # app.pensel.benchmark: release-like + dev HUD, for measurements
```
(In Git Bash / POSIX shells: `export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"` and `./gradlew ...`.)

- **Instrumented tests:** run them on the tablet, not in CI:
  `$env:ANDROID_SERIAL="<device>"; .\gradlew.bat :core:storage:connectedDebugAndroidTest :core:engine:connectedDebugAndroidTest`
- **Baseline profile:**
  1. Run `.\gradlew.bat :baselineprofile:connectedProfilingAndroidTest`.
  2. Copy `baselineprofile/build/outputs/connected_android_test_additional_output/…/*-startup-prof.txt` to
     `app/src/main/baseline-prof.txt`.
- **App packages:**
  - `app.pensel` (debug) holds the user's real drawings. Never uninstall it or clear its data.
  - `.benchmark` and `.profiling` are for measurements and generated content.
- **Device work over adb:** check the foreground app first (`adb shell dumpsys activity activities | Select-String topResumedActivity`).
  Shut down the emulator right after use.

## Process
- One branch and one PR per phase or topic. Never push to main; the user merges ("Squash and merge"). CI must be green.
- The PR description is a Swedish status table: Implementerat / Automattestat / Verifierat på emulator /
  Verifierat på Galaxy Tab S9+ / Ej verifierat. Never report a test or measurement that was not run.
- Decisions go in English in `docs/decisions/NNNN-*.md`.
- Talk to the user in Swedish.
