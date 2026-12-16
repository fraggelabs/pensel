# 0013 – Distribution via GitHub Releases and Obtainium

Supersedes the F-Droid publishing target in [0012](0012-foss-and-fdroid.md); all FOSS, license (`GPL-3.0-or-later`), zero-permission, and `.pensel`/`.zip` backup decisions from 0012 remain in effect.

## D1 – Direct distribution through GitHub Releases + Obtainium
- Pensel is distributed directly from **GitHub Releases** (`https://github.com/fraggelabs/pensel/releases`) and installed/updated via **Obtainium**, rather than submitting to F-Droid's `fdroiddata` build pipeline.
- Release builds are produced automatically by `.github/workflows/release.yml` whenever a `v*` git tag (matching `versionName` in `app/build.gradle.kts`) is pushed.
- Each release attaches a signed APK (`pensel-vX.Y.Z.apk`) verified with `apksigner verify` and its SHA-256 checksum (`pensel-vX.Y.Z.apk.sha256`).
- Signing uses the developer's RSA-4096 keystore stored exclusively in encrypted GitHub Actions Secrets (`SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`) and never committed to git.

## D2 – Clean FOSS build kept intact
- `dependenciesInfo { includeInApk = false; includeInBundle = false }` stays enabled in `app/build.gradle.kts` so distributed APKs never include Google Play's encrypted dependency metadata block.
- F-Droid's `fastlane/` directory and `docs/setup/f-droid.md` are removed; README graphics and screenshots live under `docs/images/`.
- `README.md` provides a 1-click Obtainium redirect badge (`apps.obtainium.imranr.dev/redirect`) alongside a direct GitHub Releases link.
