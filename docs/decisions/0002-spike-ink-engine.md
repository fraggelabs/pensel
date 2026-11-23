# 0002 – Spike: Ink drawing engine (phase 1b)

Date: 2026-11-23 · Status: proposed (awaiting review before phase 2)

Spike code lives in `:core:engine` (`SketchView`, `DryInkView`, `SketchDocument`, `BrushCatalog`) plus a debug-only
measurement HUD in `:feature:canvas`. All numbers below were measured on a **Galaxy Tab S9+ (SM-X810, Android 16,
120 Hz, 1752×2800)** with a **debug build**, unless stated otherwise.

## Decisions

### D1 – Keep Ink 1.1.0-alpha11
- Wet ink (`InProgressStrokesView`), stroke generation and the custom pencil/sketch families work on device.
  Pressure and tilt were confirmed with the S Pen; tilt only affects the pencil by design.
- Only public API is used. `BrushFamily.builder()` replaces the restricted constructor. Forcing the path renderer
  (`CanvasStrokeRenderer.create(Boolean, …)`) needs `@InkInternalOnlyApi` + `RestrictedApi`, so it is not used.
- Fallback to 1.0.0 is not needed.

### D2 – Chunked RenderNodes with texture layers when zoomed out
- World split into **1024-unit chunks** (was 2048); each chunk is one `RenderNode`, replayed under the camera matrix.
- Ink issues **one draw call per stroke**. With 5 000 strokes on screen this cost ~21 ms RenderThread + ~18 ms GPU
  per frame (p50 78 ms, ~46 fps). Chunks whose recording is ≤ 2048 px per side are therefore drawn through a
  **compositing layer** (`setUseCompositingLayer`), so a zoomed-out chunk costs one textured quad.
- Scale refreshes (zoom drift > √2) are limited per frame by time (4 ms) **and** by a stroke budget (300), because
  re-rasterising a layer happens on the RenderThread where the UI-thread clock cannot see it.
- Chunks are drawn only if their camera-mapped bounds touch the view (the world AABB of a rotated view is larger).
- The canvas view votes 120 Hz (`View.requestedFrameRate`, API 35+); otherwise Android's adaptive refresh may run
  ordinary views at 60/90 Hz.

### D3 – Recordings can be discarded by HWUI and must be re-checked
- HWUI frees a `RenderNode`'s display list when the node is not drawn in a frame (for example when it is panned or
  rotated off-screen). Drawing it later shows nothing. This caused the "empty chunks" seen during testing: those
  chunks had 1 288-byte display lists against ~75 000 for full ones, although they were full when recorded.
- Rule: before drawing a chunk, check `hasDisplayList()`; if it is gone, record again immediately. This happens
  ~100 times per 8 s benchmark at 20k strokes, with no visible cost. **The phase-3 renderer must keep this rule.**

### D4 – Lasso and eraser
- Eraser: bounding-box pre-filter + exact Ink mesh test (`intersects` with a parallelogram) – 0.1 ms per move.
- Lasso: input points are cached per stroke as a `FloatArray` (one JNI read per point is too slow), and
  `PolygonMask` (`:core:model`, JVM-tested) answers point-in-polygon from a 128×128 grid built by scanline, with
  exact tests only in boundary cells.

## Measurements (Tab S9+, debug build)

Scripted benchmark "Mät 8 s": zoom 1 → 1/12 → 1 (log space), rotation ±0.6 rad, circular pan.
`p50/p95` = FrameMetrics TOTAL_DURATION (vsync → frame complete; overlaps between frames, so values above 8.3 ms do
not by themselves mean missed frames). Jank = `dumpsys gfxinfo` "Janky frames".

| Strokes | Before (1b start) | After |
|---|---|---|
| 5 000 | p50 78 ms, p95 85 ms, ~46 fps, 72 % janky | p50 11 ms, p95 19 ms, 0.4 % janky |
| 10 000 | – | p50 12 ms, p95 21 ms, 0.7 % janky |
| 20 000 | – | p50 14–15 ms, p95 22–24 ms, 0.6 % janky |

- Frame rate during the benchmark: ~96 fps on average. The last 120 frames of a run had a steady 8.3 ms interval,
  so the rate only drops in the most zoomed-out part.
- GPU p95: 4 ms.
- Lasso (37-point polygon): 5k strokes 45–60 ms, 20k strokes ~150 ms (was 1.8 s). Eraser: 0.1 ms.
- Synthetic generation: 5k strokes in ~2.3 s on a background thread.

**Against the plan's targets (§8):** pan/zoom p95 < 8.3 ms at 5k is **not met** by the TOTAL_DURATION metric,
while dropped-frame jank is under 1 %. Lasso < 20 ms at 10k is **not met** in the debug build. Debug builds run
cold loops mostly interpreted, so both must be re-measured with a release/benchmark build (Macrobenchmark,
phase 7) before further optimisation.

## Open items for phase 2/3
- Re-measure with a non-debuggable build and Macrobenchmark `FrameTimingMetric`.
- LOD for very zoomed-out views (< 5 %): many tiny layers; consider a merged overview layer.
- Lasso: test stroke bounding boxes against the mask before testing every point.
- Compose sometimes sets the window to 30 Hz (`FrameInterval=33 ms` in a Davey log) while idle; check that drawing
  always gets 120 Hz.
- The spike document is lost on rotation or when leaving the canvas; there is no redo. Both are expected for a spike.
- Not yet verified by hand: hover cursor, side-button eraser, palm rejection, pinch/rotate feel, wet→dry hand-off
  without flicker, and how the textured brushes look.
