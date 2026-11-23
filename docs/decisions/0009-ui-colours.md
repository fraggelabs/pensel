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
