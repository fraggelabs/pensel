![Pensel — Vector sketching · Infinite canvas](fastlane/metadata/android/en-US/images/featureGraphic.png)

# Pensel

Pensel is a free and open-source vector sketching app for Android, designed tablet-first (with low-latency stylus and S Pen support) while working smoothly on phones. Built with Kotlin, Jetpack Compose, Material 3 Expressive, and `androidx.ink`.

## Features
- **Infinite vector canvas** with smooth pan, zoom, and rotation.
- **Editable strokes:** every stroke stays a vector object that can be selected, moved, scaled, rotated, recoloured, or restyled at any time.
- **Multiple brushes & tools:** ink pen, pencil, marker, highlighter, lasso selection, eraser, eyedropper, and undo/redo history.
- **Layers:** reorder, rename, toggle visibility, and adjust opacity.
- **Paper & themes:** customizable paper tint and background pattern (dots, grid, plain), light/dark theme, seven contrast-checked accent colours, and optional Material You colours.
- **Image export:** export visible area, selection, or full canvas to PNG (including transparency) or JPEG.
- **Portable `.pensel` files & backups:** export/import individual editable `.pensel` drawings or full `.zip` sketchbook backups through Android's system file picker (works with local storage, Google Drive, Nextcloud, Syncthing, and any other installed provider).
- **Offline & private by design:** zero network permissions, zero trackers, zero proprietary SDKs.

## Building from source
Requires JDK 17+ and Android SDK (API 37).

```bash
./gradlew assembleDebug test lintDebug
./gradlew :app:assembleRelease
```

On Windows PowerShell with Android Studio's bundled JBR:
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDebug :app:assembleRelease test lintDebug
```

Architecture notes and design decisions live in [`docs/decisions/`](docs/decisions/).

## License
Pensel is licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`). See [LICENSE](LICENSE) for the full text.
