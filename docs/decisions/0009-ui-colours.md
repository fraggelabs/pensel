# 0009 – Pensel's own colours by default, system colours as an option

Date: 2026-11-23 · Status: proposed (awaiting review)

## Decision
- **Default:** the UI uses Pensel's own palette: coral accent, slate and sage secondaries, warm graphite neutrals in dark theme and a pure white background with neutral (untinted) greys in light theme, so the warm paper of the drawings always stands out; sketch cards also get a hairline edge
  (`Color.kt`). Before this, Android 12+ always used Material You colours, so the app looked different on every
  device and its contrast was not under our control. On the Tab S9+ (black wallpaper) the Samsung palette made it
  blue.
- **Option:** **System colours** (Material You, from the wallpaper or the device's colour palette), in ⋯ → Färger and
  in the gallery's theme menu. A note says the contrast may vary. On Android 10–11, which has no Material You, the
  option is hidden.
- Kept in DataStore (`colors`) and read before the first frame, like the theme mode (`ColorSource`, `ThemeChoice`).

## Checked on the Tab S9+
- Light: white on coral `#A23E2A` (contrast about 6:1). Tracks and the gallery button are distinct.
- Dark: dark coral text on light coral `#FFB4A2` (about 8:1). Tracks are visible against the panels.

## Later
- Extra accent palettes as a Pro feature (phase 9) plug in here as more `ColorSource` values.

## Naming
- The default colour source is called **Standard** in the UI (in the gallery menu: "Standardfärger"). It is not
  called "Pensel colours".

## One accent colour
- The palette defines coral, slate and sage, but the UI uses one accent (coral, `SelectionColors`) for everything
  selected, open or active, plus neutrals and Material's `error` red.
- A second accent would compete with the artwork's own colours and would need its own meaning to learn. Pro accents
  (phase 9) replace the one accent.

## Paper colour (per drawing)
- Six presets: off-white (default `#FBF8F3`), white, grey, kraft, dark, black (`PaperColors`). The choice is stored
  in the project file (`meta.paper`) and used by the canvas, export (non-transparent) and thumbnails.
- On dark paper the dot, grid and line patterns turn light, and so do the system bar icons over the canvas.
- Brush previews are drawn on the drawing's paper. If the ink colour is too close to the paper, it is shown on a
  contrasting slate.
- Background pattern and paper colour now live in the in-memory session too. Before this, reopening a drawing that
  was still in memory reset the background pattern to dots.
