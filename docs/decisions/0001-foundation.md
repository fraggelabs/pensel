# 0001 – Foundation (phase 1a)

Date: 2026-11-18 · Status: accepted

## Toolchain
- AGP 9.5.1 with built-in Kotlin (no `kotlin-android` plugin), Kotlin 2.4.21, Gradle 9.6.0, JDK = Android Studio JBR 25,
  bytecode target 17. compileSdk/targetSdk 37, minSdk 29.
- Convention plugins in `build-logic/` (`pensel.android.application|library|compose`, `pensel.jvm.library`).
- `local.properties` must use forward slashes (`sdk.dir=C\:/Users/...`) – backslashes are property escapes.

## Pre-release dependencies (motivated)
- **Material3 1.5.0-rc01** over the BOM's 1.4.0 for Expressive APIs. Opt-ins live in `:core:designsystem` and the
  feature UI files that use `MaterialShapes`/tooltips. Upgrade to 1.5.0 stable when released.
- **androidx.ink 1.1.0-alpha11** for programmatic custom brushes (pencil, textured sketch) and future partial erase.
  Only `:core:engine` may depend on Ink. Fallback: 1.0.0 + StockBrushes, re-evaluated in spike B.

## Design system
- `PenselTheme` = `MaterialExpressiveTheme` + Dynamic Color (fallback: graphite/coral scheme) + `MotionScheme.expressive()`
  (standard scheme when the system animator scale is 0).
- Tokens: `Spacing`, `Radii`, `Elevation`, `Targets` (52 dp tool targets).
- `ExpandingPanelHost` / `ExpandingToolButton`: the button and its panel share bounds (`SharedTransitionLayout`
  + `sharedBounds`); the panel springs out of the button and back. One panel open at a time; outside tap and
  predictive back close it (back scales the panel with gesture progress).
- Tool icons are custom vectors (`PenselIcons`); generic UI glyphs use Material Symbols.
- Layout class is derived from the window width (600/840 dp), never the device type.

## Known limitations at end of 1a
- Projects live in memory (`InMemoryProjectRepository`) – lost on process death until phase 6.
- Canvas is a static procedural paper; camera, drawing, undo/redo arrive in phases 2–3 (undo/redo shown disabled).
- Debug APK is ~82 MB (Ink natives for all ABIs + extended icon set); release uses R8 shrinking – size to be checked in phase 7.
- Brush preview in the brush panel is a UI approximation; phase 5 renders a real Ink stroke.
