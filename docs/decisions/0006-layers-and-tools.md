# 0006 – Layers, stacking order, colour tools and one chrome system (phase 5)

Date: 2026-11-23 · Status: proposed (awaiting review)

Verified on a **Galaxy Tab S9+ (SM-X810)**: through adb in the debug and benchmark builds, and by hand with the
S Pen and fingers.

## Decisions

### D1 – Strokes are batched in stacking order, not by grid cell
- The spatial grid of the spike drew each cell's strokes before the next cell, so overlapping strokes in different
  cells could appear in the wrong order (open item in 0004/0005).
- Now each layer holds **batches**: runs of strokes that are consecutive in id (= stacking) order, at most 256
  strokes and 1024 world units across. A batch is still one cached `RenderNode` (with the zoomed-out texture
  layer, D2/D3 of 0002) and is culled by its bounds. Batches are drawn in order, so the stacking is always right.
- A stroke restored by undo, or an edited object with the same id, goes back into the batch whose id range it falls
  in. That batch may then grow past the limits, which costs culling, not correctness.
- Synthetic benchmark content hands out ids cell by cell (as a person drawing one area at a time would). Random
  order would make almost every stroke a batch of its own.

### D2 – Layers live in the document
- `SketchDocument.layers` (bottom to top). Each `StrokeObject` has a `layer`. A layer has a number (default name
  "Layer N"), an optional custom name, visibility and opacity. Layer state moved from the view model to the
  session, together with the active layer.
- Commands: `AddLayer`, `RemoveLayer` (keeps its strokes for undo), `MoveLayer` and `LayerProps`. An
  opacity-slider session merges into one undo step. Drawing on a hidden layer shows it first, as an undoable step.
- Rendering: a layer with opacity < 1 is composed with `saveLayerAlpha`, so its own strokes do not show through
  each other. Hidden layers are skipped by drawing, hit testing, lasso and "fit to content".
- Eraser, selection and eyedropper act on all visible layers. Tap selection picks the topmost stroke (highest
  layer, then highest id).

### D3 – Colour picker and eyedropper
- A saturation/brightness square and a hue bar keep their own HSV state, so the hue survives grey and black. The
  colour updates live while dragging and joins the recent colours only when the finger lifts. There is also a hex
  field.
- The eyedropper picks the colour of the topmost stroke under the tap (its brush colour, opaque) instead of reading
  pixels. That is exact for translucent and textured strokes and needs no screen capture.

### D4 – Brush previews are drawn by Ink
- `BrushPreview` (in `:core:engine`) renders a sample stroke with the real brush family, with pressure that rises and
  falls and a slight tilt. Texture, pressure response and smoothing look exactly as on the canvas.

### D5 – Pen button and finger mode
- What holding the S Pen button does is a setting in ⋯: erase, select, eyedropper or off.
- "Draw with finger" is a switch in ⋯. Once the user chooses, a stylus touch no longer switches fingers to
  navigation automatically.

### D6 – The window asks for 120 Hz
- Since Android 15 the system picks the refresh rate per frame. Ordinary Compose animation counts as "normal",
  which is 60 Hz on the Tab S9+ (`frameRateCategoryRate normal=60, high=90`), so panels and the indicator ran at
  half the panel's rate.
- `MainActivity` sets `preferredDisplayModeId` to the fastest mode. Measured in the debug build over six panel
  open/close cycles: 549 frames before, 1,049 after, with `renderFrameRate` 120. Cost: the display stays at 120 Hz
  while Pensel is in front.
- Remaining: about two slow UI frames each time a panel opens (composing its content). In the benchmark build the
  median is 8 ms, p95 12 ms and 2.4 % janky frames. A baseline profile (phase 7) should help.

### D7 – One chrome system: `ToolGroup`, `groupItemShape`, one selection colour
- `ChromeMetrics` (corner 36 dp, inner padding 8 dp, gap 2 dp) and `ToolGroup`: every toolbar is a group with the
  same container, padding and travelling selection indicator. An open panel's button borrows the indicator, which
  falls back to the selected tool when the panel closes.
- `groupItemShape(key)`: a button's shape follows its place in the group. It is a normal rounded square inside the
  group and concentric with the bar where it meets the bar's ends. The same corner function (`groupCorners`, unit
  tested) drives the indicator, hover, ripple, clip and panel morph, so they always match. New buttons get it by
  being placed in a `ToolGroup`.
- `ChoiceGroup` replaces Material segmented buttons with a rounded track and the same sliding indicator, 4 dp inside
  the track.
- `SelectionColors` (`primary`/`onPrimary`) is the one colour for anything selected, open or active.

## Measurements (benchmark build, 8 s scripted pan/zoom, batches instead of grid cells)

| Strokes | Batches | p50 | p95 | Janky frames |
|---|---|---|---|---|
| 10 000 | 324 | 13.8 ms | 21.7 ms | 0.49 % |
| 20 000 | 647 | 16.1–16.3 ms | 23.7–27.7 ms | 0.75–2.25 % (higher run right after generating) |

Phase 2 (grid cells) for comparison: 10 000 at 11.3 / 20.1 ms and 0.37 %, 20 000 at 17.7 / 27.4 ms and 0.99 %.
The correct stacking order costs little.

## Open items
- Hover cannot be injected via adb; the S Pen hover shapes were checked by hand only.
- Strokes moved far from their batch widen that batch's bounds (less effective culling). Re-batching on large moves
  could fix that.
- Slow first frame when a panel opens (see D6).
- Layer thumbnails and drag-to-reorder are not implemented; layers move with up/down buttons.
