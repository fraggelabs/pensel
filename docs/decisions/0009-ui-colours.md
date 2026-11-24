# 0009 – Pensel's own colours by default, system colours as an option

Date: 2026-11-23 · Status: proposed (awaiting review)

## Decision
- **Default:** the UI uses Pensel's own palette: turquoise accent (changed from coral at the user's request), slate and sage secondaries, warm graphite neutrals in dark theme and a pure white background with neutral (untinted) greys in light theme, so the warm paper of the drawings always stands out; sketch cards also get a hairline edge
  (`Color.kt`). Before this, Android 12+ always used Material You colours, so the app looked different on every
  device and its contrast was not under our control. On the Tab S9+ (black wallpaper) the Samsung palette made it
  blue.
- **Option:** **System colours** (Material You, from the wallpaper or the device's colour palette), in ⋯ → Färger and
  in the gallery's theme menu. (Earlier a note said the contrast may vary; it was removed in phase 9 so panels keep their size.) On Android 10–11, which has no Material You, the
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
- Four presets (`PaperColors`): off-white (default `#FBF8F3`), white, toned (mid grey `#C9C5BE`, for dark lines with white highlights) and dark (graphite `#2E2C29`, not pure black). Black and kraft paper were left out; they could come back as Pro extras or a custom paper colour. The choice is stored
  in the project file (`meta.paper`) and used by the canvas, export (non-transparent) and thumbnails.
- On dark paper the dot, grid and line patterns turn light, and so do the system bar icons over the canvas.
- Brush previews are drawn on the drawing's paper. If the ink colour is too close to the paper, it is shown on a
  contrasting slate.
- Background pattern and paper colour now live in the in-memory session too. Before this, reopening a drawing that
  was still in memory reset the background pattern to dots.

## Default accent: light turquoise
- Light theme `#149A8D` with dark text (`#00201D`, 4.9:1). It is the lightest turquoise that still has 3:1 against
  the panels (`#F0F0F2`), which sliders and switches need; anything lighter fails one of the two.
- Dark theme `#5EE0D2` with dark text (`#003733`, 8.2:1; 10:1 against the panels).
- Coral, slate and sage stay in the palette for future accent choices.
- Colour swatches (palette, paper) no longer get Material's tonal-elevation tint; the white swatch had turned mint
  inside the panel.

## Pro accents (phase 9, decision 0011)
Six extra accents, each a full checked scheme: indigo, petrol, forest, violet, amber (dark text), graphite. No red
(it clashes with the error colour) and no pure yellow (it fails contrast).

## Panel edge
- Panels and floating chrome use `surfaceContainer`, which is close to two of the papers: light theme `#F0F0F2` on
  off-white `#FBF8F3` is about 1.07:1 (white paper 1.13:1), dark theme `#221F1D` on dark paper `#2E2C29` about
  1.18:1. Every other theme/paper pair has clear contrast. On dark paper the shadow barely shows.
- All floating chrome (toolbars, top bar, zoom chip) and panels get a 1 dp `outlineVariant` edge in both themes
  (`chromeBorder()`), the same edge as the sketch cards in the gallery.
- The ⋯ panel shows the chosen paper's name right after its heading ("Paper · Off-white"), because off-white and white
  are hard to tell apart by the swatch alone.
