# 0005 – Object editing: selection, transforms and restyling (phase 4)

Date: 2026-11-23 · Status: proposed (awaiting review)

Verified on a **Galaxy Tab S9+ (SM-X810)** with a debug build: through adb (taps and one-finger drags), and by
hand with the S Pen and fingers.

## Decisions

### D1 – Transforms are stored, not baked
- A stroke is `origin + transform · local`. `transform` is an `Affine2D` (double precision, linear part plus a
  small translation). Moving, scaling and rotating create a new `StrokeObject` with the same id, a moved origin and
  `transform = m.linear · transform`. The origin travels with the content, so the transform never holds large
  translations, which keeps float precision when drawing.
- Drawing builds `scale · translate(origin − chunk origin) · transform` in double precision. Hit testing maps the
  eraser segment into stroke-local space with the inverse transform, and the radius is divided by the uniform scale.
  Lasso maps each local point to the world.
- Scaling a stroke scales its line width too, like any vector object. The width action (D4) changes the brush size
  separately.

### D2 – Selection with the lasso tool
- A tap (less than 20 dp of movement) selects the topmost stroke within 10 dp. Freehand lasso or **rectangle**
  (drawn in screen space) select by coverage (mostly / fully inside, from 0004).
- A `SelectionFrame` (centre, half-size, angle) is an upright box around the selection that then turns and scales
  with it, so the handles stay on the content after a rotation.
- Handles (24 dp touch radius): corners scale uniformly around the opposite corner. The factor is the pointer's
  progress along the diagonal, so sideways jitter does not count, and it never goes below 5 %. A rotation handle
  32 dp above the top edge rotates around the centre and snaps to 45° steps within 4°. Dragging inside the frame
  moves. A finger on the selection moves it even when fingers otherwise navigate. A second finger ends the edit
  and starts navigation.
- Gesture maths lives in `:core:model` (`SelectionFrame`, `SelectionGestures`) and is unit tested.

### D3 – Live dragging without re-recording chunks
- At drag start the selected strokes leave the document and are recorded once into a separate `RenderNode`.
  During the drag only its matrix changes. On release the transformed objects go back in, and one `ReplaceStrokes`
  command is recorded. A drag that moved less than half a pixel changes nothing and records nothing.

### D4 – Action bar and restyling
- A floating bar sits above the selection, or below it when there is no room, and hides during a drag. It has
  Duplicate, Colour, Width and Delete.
- **Duplicate** copies with new ids, 24 dp down-right, keeps the relative order, and selects the copies.
- **Colour** swaps the RGB and keeps each stroke's own opacity: `stroke.copy(brush.copyWithColorIntArgb(...))`.
  It also becomes the current drawing colour.
- **Width** sets ¼×–4× of the width when the slider session started (logarithmic). Meshes are regenerated from the
  original input via `stroke.copy(brush.copy(size = ...))`. One slider session, which ends when the panel closes,
  is one undo step, through `ReplaceStrokes` merging with a session key.
- The `BrushSpec` stored per stroke is updated with each change.

## Measurements (debug build)
- Tap selection: 1.1 ms with 3 strokes. Rectangle selection: 19 ms with 4 strokes in the debug build; most of that
  is building the polygon mask. Selection at 10 000 strokes was measured in phase 1b (15–25 ms in the benchmark
  build) and is unchanged in principle.

## Open items
- **Z-order across chunks** (from 0004) is still open. Moved strokes keep their id and so their order within a
  chunk, but strokes in different chunks still overlap in chunk order. Phase 5 (layers) reworks the rendering
  order.
- Width changes regenerate every selected mesh on the main thread per slider step. This is fine for typical
  selections; large selections (thousands of strokes) may stutter while dragging the slider.
- Two-finger transform of a selection (pinch on the selection) is not implemented. Two fingers always navigate.
- The selection is kept by the view, not the session, so it is dropped on device rotation.
