# 0012 – Pure FOSS release, `.pensel` file export/import and F-Droid

Phase 10. Supersedes decisions [0010](0010-drive-sync.md) (Google Drive sync) and [0011](0011-pro-and-release.md) (Pensel Pro / Play Billing).

## D1 – License and pure FOSS distribution
- Pensel is licensed under **GPL-3.0-or-later** (`LICENSE` at repository root) and targets official **F-Droid** distribution.
- Both proprietary Google dependencies (`com.android.billingclient:billing-ktx` in `:core:billing` and `com.google.android.gms:play-services-auth` in `:core:sync`) are removed along with their modules.
- All seven contrast-checked accent colours (turquoise, indigo, petrol, forest, violet, amber, graphite) are free and unlocked for everyone.
- Removing `:core:sync` also removes `android.permission.INTERNET` from the merged manifest: Pensel has **zero network permissions** and no F-Droid anti-features.

## D2 – Portable `.pensel` export/import and `.zip` sketchbook backup
- Replacing background Google Drive sync, users can manually export and import editable `.pensel` drawings as well as full `.zip` sketchbook backups through Android's Storage Access Framework (`CreateDocument` / `OpenDocument`).
- Because SAF delegates storage selection to the OS file picker, users can save and load drawings directly in Google Drive, Nextcloud, Syncthing folders, USB drives, or local storage with zero permissions and zero proprietary SDKs.
- **Format:** a single exported `.pensel` file is the exact SQLite file (`document.pensel`) after `PRAGMA wal_checkpoint(TRUNCATE)`. A sketchbook backup is a standard `.zip` archive containing `<id>/document.pensel` (and `<id>/thumbnail.png` when present).
- **Safety:**
  - All storage operations run on `ProjectStorage`'s single ordered queue; the main thread never touches disk.
  - Imported `.pensel` files are validated before installation (`DocumentFile.validateFile`: SQLite header, schema version `1..Version`, required `meta`/`layers`/`objects` tables) and then checked with `PRAGMA quick_check` via `DocumentFile.read()`.
  - ZIP extraction enforces canonical-path checks (Zip Slip protection) and a 512 MB size cap.
  - Imports always allocate a fresh `ProjectId` and never overwrite or delete existing drawings.
- **Storage v2 preserved:** `DocumentFile` v2, `GalleryIndex` and `SyncMerge` remain compatible with existing drawings on disk so no migration or data loss occurs.

## D3 – F-Droid build configuration and metadata
- `app/build.gradle.kts` sets `dependenciesInfo { includeInApk = false; includeInBundle = false }` so AGP omits Google Play's encrypted dependency metadata block (required by `fdroid scanner`).
- F-Droid builds and signs the release APK from source using git tags (`v1.0.0`, `versionCode = 1`). Local optional signing via git-ignored `keystore.properties` stays supported for local release testing, while CI and F-Droid build unsigned release APKs.
- Store listing metadata, changelogs, and a 512×512 PNG app icon live under `fastlane/metadata/android/` (`en-US` and `sv-SE`).
- CI builds `:app:assembleRelease` alongside `assembleDebug test lintDebug` so F-Droid's release build target (including R8) is verified on every PR.
