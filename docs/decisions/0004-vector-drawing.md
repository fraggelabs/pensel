# 0004 – Vector drawing: commands, brush specs and tool settings (phase 3)

Date: 2026-11-23 · Status: proposed (awaiting review)

Verified on a **Galaxy Tab S9+ (SM-X810)** with a debug build: through adb (taps and one-finger swipes), and by
hand with the S Pen and fingers.

## Decisions

### D1 – Every document change is a command
- `CommandHistory` in `:core:model` keeps a linear undo/redo stack of `UndoableCommand`s, limited to **200
  steps**. A new command after an undo drops the redo branch. Commands may merge with the previous one (for
  future slider edits). Unit tested.
- Engine commands: `AddStrokes` and `RemoveStrokes`. One finished pen stroke, one **whole eraser gesture**,
  deleting a lasso selection and clearing the canvas are each one step. The eraser removes strokes live and
  records the gesture with `history.record(...)` when the pen lifts, so nothing is applied twice.
- The history lives in `SketchSession`, so it survives rotation and leaving the canvas. Like the document, it is
  in memory only. Undo history is not saved between app runs in v1 (plan §2.7).
- Input: undo with the button, a two-finger tap or Ctrl+Z. Redo with the button, a three-finger tap,
  Ctrl+Shift+Z or Ctrl+Y. Both taps use the same 250 ms / 20 dp limits. A longer limit for three fingers was
  tried and reverted after hand testing showed it was not needed.

### D2 – Stacking order is the stroke id
- Strokes are kept sorted by id in the document and in each chunk, with a fast path for appending. A stroke
  restored by undo goes back under the strokes drawn after it.

### D3 – Each stroke stores a `BrushSpec`
- `BrushSpec(kind, size in world units, ARGB with opacity, smoothing, pressureEnabled)` is stored with the stroke.
  This lets phase 4 restyle strokes (colour, width, brush) by regenerating the mesh from the raw input.

### D4 – Brush settings now act on the stroke itself
- **Smoothing** sets Ink's `SlidingWindowModel` window (4–64 ms in 10 steps), using public API via
  `BrushFamily.toBuilder().setInputModel(...)`. Before, the slider only changed the mesh tolerance.
- **Pressure** can be switched off. The ink pen is now a custom family (pressure → size, a short taper at the
  start), so its pressure behaviour can be left out like the pencil's and the sketch brush's. The fineliner and
  highlighter never react to pressure, so their panels hide the switch.
- Families are cached per (brush, pressure, smoothing step).

### D5 – Tool settings open from the tool itself
- Tap a tool to select it. Tap the selected tool again, or long-press any tool, to open its settings in the
  expanding panel. The separate brush-settings button is gone. General settings stay in ⋯.
- The eraser has a size (6–120 dp). The lasso selects strokes that are *mostly* (≥ 50 % of input points) or
  *fully* inside.
- The selected tool uses the theme's `primary` colour with an `onPrimary` icon. `secondaryContainer` was too close
  to the toolbar colour with dynamic colour.

## Open items
- **Z-order across chunks:** chunks are drawn one after another, so strokes in different chunks overlap in chunk
  order, not stroke order. This needs a fix when layers and selection transforms arrive (phase 4/5).
- Input arbitration still lives in `SketchView`. Extracting an `InputRouter` (plan §1.2) is left for when the
  selection tools need it.
- `SketchDocument` ordering is not unit tested, because Ink's `Stroke` needs native code. It was checked by hand
  (erase → undo restores the stroke in place). An instrumented test is a candidate for phase 4.
- Layers are still UI-only. Strokes do not belong to a layer yet (phase 5).
