# 0008 – Refinement and QA, sync preparation (phase 7)

Date: 2026-11-23 · Status: proposed (awaiting review)

Verified on a **Galaxy Tab S9+ (SM-X810)** (debug, benchmark and profiling builds) and on the API 37 phone emulator
(`Medium_Phone_API_37.0`, 1080 × 2400, portrait and landscape).

## Decisions

### D1 – Sync preparation: ids unique across devices (in creation order)
- Stroke ids were 1, 2, 3 … per drawing. Two devices editing the same drawing before syncing would both create
  stroke 42, and the copies could not be merged.
- `ObjectIdGenerator`: an id is the time in milliseconds shifted left by 16 bits, with 16 random bits below.
  - Devices collide only if they create a stroke in the same millisecond *and* draw the same 16 random bits.
  - Ids still sort in creation order. The id is the stacking order, so drawing, batching and undo need no change.
  - Ids never go backwards. When the clock is behind the newest id seen (clock change, or synced objects from a
    device whose clock runs ahead), the next id steps a small random amount past it.
- Old sequential ids stay valid; new strokes sort above them. Unit tests cover strict increase within a
  millisecond, a clock going back, future ids, old ids, collision rate and threads.

### D2 – File format version 2: modification times and tombstones
- `modified` on objects and layers. Only layers that actually change or move get a new time.
- `tombstones (key, deleted_at)` for deleted strokes (`o:<id>`) and layers (`l:<id>`). Undo removes the tombstone.
  A full rewrite (after a failed save) tombstones whatever is gone.
- Version 1 files are upgraded in place on open (instrumented test with a real v1 file).
- Phase 8 can merge two copies object by object: the newer edit wins, and deletes are kept.
- Camera, background and active layer stay per device and are not meant to sync.

### D3 – Moving a stroke far away splits its batch
- An edited stroke goes back into the batch for its id range, to keep the stacking order. Moved far away, it
  stretched that batch's bounds and spoiled culling (open item in 0006).
- Now it gets a batch of its own between the two halves of the old one. The order is kept (instrumented test).

### D4 – Baseline profile
- `:baselineprofile` (a `com.android.test` module, self-instrumenting, UiAutomator) runs a whole session: start,
  gallery, new drawing, strokes, every panel, undo, back. The output is committed as `app/src/main/baseline-prof.txt`.
  AGP rewrites it through R8 for release builds (15 553 rules after rewriting).
- It runs against a new **`profiling`** build type (`app.pensel.profiling`). That build is release-like but not
  minified, so the class names in the profile are real, and it is a separate package. The module's debug variant is
  disabled, because a debug variant would install over `app.pensel` (the user's drawings).
- Regenerate with `./gradlew :baselineprofile:connectedProfilingAndroidTest` and copy
  `build/outputs/connected_android_test_additional_output/…/*-startup-prof.txt`.
- First panel opens after a cold start (benchmark build, same APK, three cold starts each):

  | | p90 | p99 | janky frames |
  |---|---|---|---|
  | compiled with the profile | 12–13 ms | 19–26 ms | 1.8–2.4 % |
  | no ahead-of-time compilation | 14–19 ms | 34–44 ms | 1.5–2.1 % |

- Cold start to first frame barely changed: 121–150 ms vs 132–143 ms.

### D5 – Phones and short windows
- **Window class:** Compact now also covers windows shorter than 560 dp. On a phone in landscape the vertical tool
  rail overflowed and covered the title.
- **Panels:**
  - Above or below its button, a panel only gets the room on its side, so it never covers its toolbar (content
    scrolls). On a phone the ⋯ panel used to cover the top bar.
  - Below 600 dp of window width, panels span the width like sheets.
  - Panels above the bottom toolbar get a grip: drag down to close. The grip is also a button for TalkBack.
- **Fix:** in the compact toolbar the selected brush lost its icon colour. Its indicator key was passed as a
  modifier, which the phase 6 colour fix did not see.
- **Brush preview:** very light colours (white …) are shown on a dark slate instead of paper.

### D6 – Accessibility check (Tab S9+, UI tree)
- Every control on the canvas has a Swedish or English label (tools also say how to open their settings) and its
  state (selected / expanded).
- The only unlabelled clickable area is the developer HUD, which is not in release builds.

## Memory (measured, not reduced)

Plan §8 aimed for under 250 MB PSS with 5 000 strokes. On this device that is not reachable as long as Ink's
front-buffered wet ink is used. Benchmark build, 10 000 strokes:

| Part | Size | What it is |
|---|---|---|
| EGL mtrack | 97 MB | window buffers (gallery alone: 78 MB) |
| Ink wet-ink buffers | 115 MB | six full-screen 2800 × 1752 HardwareBuffers (`dumpsys gfxinfo`) |
| Skia GPU cache | 127–243 MB | mostly scratch render targets (batch texture layers); 30–134 MB of it purgeable |
| Native heap | 150–180 MB | Ink stroke data, about 18 KB per stroke |
| Dalvik | 30–40 MB | |
| **Total PSS** | 530–880 MB | depends on zoom history (zooming out fills the GPU cache) |

- Tried and reverted: a texture budget for cached batches (1024 px each, 64 MB or 32 MB in total). After a pan and
  zoom cycle PSS was unchanged (877 vs 864 MB), because textures dropped from layers stay in Skia's cache up to its
  limit. Frame times were no better.
- What would help needs a different zoomed-out cache (one bitmap level of detail instead of many layers) or lighter
  meshes. Both are larger changes, left as open items.

## Open items
- Memory as above; the plan's target is unreachable at this screen size with Ink's wet ink.
- Split screen and freeform windows were checked through the window classes, but not on the device.
- Large font sizes and TalkBack were not tried on the device; only the UI tree was checked.
- Sync itself (phase 8): merging, conflicts, Drive.
- The ⋯ panel offers left- or right-handed in the compact layout, where it has no effect.
