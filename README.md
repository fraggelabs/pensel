<p align="center">
  <img src="fastlane/metadata/android/en-US/images/featureGraphic.png" alt="Pensel — Vector sketching · Infinite canvas" width="100%" />
</p>

<p align="center">
  <img src="https://img.shields.io/badge/License-GPL--3.0--or--later-80F0A0?style=flat-square&labelColor=1E1038" alt="GPL-3.0-or-later" />
  <img src="https://img.shields.io/badge/Android-10%2B-FFE047?style=flat-square&labelColor=1E1038" alt="Android 10+" />
  <img src="https://img.shields.io/badge/Permissions-None-9D76FF?style=flat-square&labelColor=1E1038" alt="Zero Permissions" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20%C2%B7%20androidx.ink-80F0A0?style=flat-square&labelColor=1E1038" alt="Kotlin · Jetpack Compose · androidx.ink" />
</p>

<p align="center">
  <strong>Pensel</strong> is a free and open-source vector sketching app for Android — designed tablet-first with low-latency stylus and S Pen support, while working smoothly on phones.
</p>

---

## Screenshots

### Tablet (Light & Dark)
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/tenInchScreenshots/1.png" alt="Tablet canvas (light)" width="24%" />
  <img src="fastlane/metadata/android/en-US/images/tenInchScreenshots/2.png" alt="Tablet colour picker" width="24%" />
  <img src="fastlane/metadata/android/en-US/images/tenInchScreenshots/5.png" alt="Tablet canvas (dark)" width="24%" />
  <img src="fastlane/metadata/android/en-US/images/tenInchScreenshots/6.png" alt="Tablet canvas options" width="24%" />
</p>

### Phone (Dark)
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" alt="Phone canvas" width="24%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" alt="Phone colour sheet" width="24%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" alt="Phone gallery" width="24%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" alt="Phone theme and accents" width="24%" />
</p>

---

## Features
- **Infinite vector canvas** with smooth pan, zoom, and rotation.
- **Every stroke stays editable:** select with lasso, move, scale, rotate, recolour, or restyle anytime.
- **Brushes & tools:** ink pen, pencil, fineliner, highlighter, sketch brush, eraser, eyedropper, and full undo/redo history.
- **Layers:** add, reorder, rename, toggle visibility, and adjust opacity.
- **Custom paper & themes:** paper tint and background patterns (dots, grid, lined, plain), light/dark theme, seven contrast-checked accent colours, and optional Material You colours.
- **Image export:** export visible view, selection, or full drawing to PNG (including transparency) or JPEG.
- **Portable `.pensel` files & `.zip` backups:** export and import individual editable drawings or full sketchbook backups through Android's system file picker (works with local storage, Google Drive, Nextcloud, Syncthing, and any other installed provider).

## Privacy & Offline by Design
- **Zero permissions:** not even `INTERNET` — your drawings never leave your device unless you explicitly export them.
- **Zero proprietary SDKs:** no Google Play Services, no Play Billing, no analytics, no trackers.
- **Open, portable format:** each drawing is a self-contained SQLite `.pensel` file with automatic WAL-checkpointed backups and crash recovery.

## Building from Source
Requires **JDK 17+** and the **Android SDK (API 37)**.

```bash
./gradlew assembleDebug :app:assembleRelease test lintDebug
```

On Windows PowerShell (with Android Studio's bundled JBR):
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDebug :app:assembleRelease test lintDebug
```

## Architecture
Pensel is modularized into `:app`, `:core:model`, `:core:engine` (`androidx.ink`), `:core:storage`, `:core:designsystem`, `:feature:gallery`, and `:feature:canvas`. Design decisions and performance measurements are documented in [`docs/decisions/`](docs/decisions/).

## License
Licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`). See [LICENSE](LICENSE) for details.
