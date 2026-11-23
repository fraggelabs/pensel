# 0003 – Infinite canvas: gestures, camera animation and sessions (phase 2)

Date: 2026-11-23 · Status: proposed (awaiting review)

Measurements were taken on a **Galaxy Tab S9+ (SM-X810, Android 16, 120 Hz, 1752×2800)**. The performance numbers
come from the new **benchmark build** (release-like, see D5); everything else was checked on a debug build.

## Decisions

### D1 – Rotation has a dead zone and continuous right-angle detents
- A two-finger gesture does not rotate the page until the fingers have turned **10°**, so an ordinary pinch never
  tilts it. The 10° offset is **fixed when rotation starts**. An earlier version subtracted it with the sign of
  the current total, which jumped ~20° when the fingers turned back past the start angle. That jump was found in
  hand testing and fixed; unit tests now cover it.
- Near 0°/90°/180°/270° the page sticks within **±6°**. Outside the detent the free range is stretched so the
  page catches up gradually: finger angle → page angle has **no steps**, so leaving a detent never jumps.
- Pan and zoom always follow the focal point (the midpoint of the fingers). The world point under it stays put.
- Pure logic lives in `:core:model` (`RotationGesture`) and is unit tested.

### D2 – Fling uses exponential decay
- On lift, the release velocity is estimated from the last 80 ms of the focal point (samples older than 40 ms
  before lift count as "stopped"). The fling only starts above 250 dp/s.
- `FlingDecay`: v(t) = v₀·e^(−4t), stops below 10 dp/s. Distance ≈ v₀ / 4.
- A two-finger tap (undo) never flings. Any new touch cancels a running fling or animation.

### D3 – Animated view commands
- `fitToContent()` (48 dp padding, max zoom 200 %), `resetView()` (100 %, upright, same centre) and
  `resetRotation()` animate over 320 ms with ease-out cubic.
- Interpolation: zoom is geometric, rotation takes the shortest arc, and the centre is weighted by inverse zoom
  so the content does not swing out of view while zooming out and back in.
- UI: a zoom chip in a bottom corner (opposite the tool rail; next to the back button on phones). It shows the zoom
  and a needle toward the page's "up" when rotated. Tap → 100 % and upright; tap again at home → fit. The ⋯ menu has
  a *View* section with the same three commands.

### D4 – The drawing session outlives the view
- `SketchSession` (document, last camera, finger-draws mode) is kept per project id by `SketchSessions` and
  attached to a new `SketchView` after rotation or when the canvas is reopened. In memory only; the project file
  arrives in phase 6.
- On size change the camera keeps its centre, zoom and rotation and only the viewport is updated.

### D5 – A benchmark build type for measurements
- `benchmark` = release settings (R8, no debuggable) signed with the debug key, package `app.pensel.benchmark`,
  launcher name **"Pensel Bench"** so it is not mixed up with the debug app on the device.
- The measurement HUD is shown in every non-release build through `LocalCanvasDevTools`, not via `isDebuggable`.

### D6 – Proposed frame metric: missed frames, not p95 total duration
- `TOTAL_DURATION` p95 stays at 19–27 ms even in the release-like build while the device delivers ~96 fps and
  under 1 % janky frames. Frames are pipelined, so total duration overlaps between frames and overstates the cost.
- Proposal: the targets in plan §8 for pan/zoom become **janky frames < 1 %** (gfxinfo) plus the p50 frame time.
  The p95 numbers stay in reports for comparison.

## Measurements (benchmark build, 8 s scripted pan/zoom)

| Strokes | p50 | p95 | Janky frames |
|---|---|---|---|
| 5 000 | 10.7 ms | 19.3 ms | 0.61 % |
| 10 000 | 11.3 ms | 20.1 ms | 0.37 % |
| 20 000 | 17.7 ms | 27.4 ms | 0.99 % |

Lasso over all strokes: 15–25 ms at 10 000 (target 20 ms), 37 ms at 20 000.

## Open items
- Rotation snapping and fling friction were tuned by hand on one device; revisit with more users.
- Compact (phone) layout and mouse panning are implemented but not tested on hardware.
- Idle refresh rate (should drop when nothing moves) was not observed.
