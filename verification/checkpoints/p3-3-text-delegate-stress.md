# Checkpoint P3.3.3–P3.3.4 — text drawing: delegate and stress

Recorded 2026-12-14 on top of `1998989c`, against the baseline `7ed9e393`
(see `../alignment.md`). Main has not moved since the baseline, so the
divergence ledger is empty.

## Design

Two shapes were open: a generic draw-scene seam (a use case that takes the
renderer and a sink port), or the existing `TreeRenderer` binding kept as it
is, with an already-owned, backend-local draw session inside the renderer.

The seam was rejected before any code was written:

- Its sink and use case each need six parameters (scope, tree, measurer,
  resolver, slot painter, ambient scale). Detekt allows five. The only way
  under the limit without a suppression or a baseline row is a frame object
  carrying the four opaque values, and that object would be a per-draw wrapper.
- The four opaque types are exactly the `TreeRenderer.draw` parameters, so the
  seam isolates nothing that the public interface does not already isolate.
- The sink has to be each rasterizer's own injected `TreeRenderer`. Assembly
  cannot bind it once, so the seam would be built per rasterizer.

What was tried is a backend-local session. `VektorRasterizer`, the
`TreeRenderer` interface, its Koin binding, the public constructors, the
platform layout code and `SlotSplice.kt` are untouched.

**Deviation from the named alternative.** That alternative asks for an
already-owned session. This change opens a new per-pass context instead: each
`ComposeCanvasRenderer.draw` builds a file-private `CanvasDrawSession`. The
session takes over the `PathTranslator` the pass already allocated, and
carries the borrowed `TextMeasurer?`, `FontResolver?` and `SlotPainter?`.
Nothing that existed before the pass is reused, so the pass now allocates one
more object than at HEAD.

`drawNode`, `drawContainer` and `withMask` take the session instead of four
separate values. The diff drops three `@Suppress("LongParameterList")`
annotations, and the forwarded `srgbGradients` flags are passed as named
arguments.

Hard limits:

- **One object per pass.** The session is built in `draw`, never per node, run
  or glyph. It adds no dispatch, collection or coroutine. A nested draw (a slot
  painter, or a pattern tile through `PatternBrush`) enters through `draw`, so
  it gets its own session.
- **Borrowed values stay borrowed.** Nothing keeps the session, or the
  callbacks it holds, after the pass returns.
- **Disjoint state covers path caches only.** The renderer-owned path caches
  are disjoint per pass. The borrowed measurer, resolver and painter are the
  caller's, and may be shared, the default measurer included. The class KDoc
  says so.
- **`null` and omitted measurers stay distinct.** `VektorRasterizer.draw`
  still resolves its default argument, and the renderer receives whatever the
  caller passed, `null` included.
- **`SlotPainter` is unchanged.** It is still called once per marker, as a
  compatibility callback.
- **No domain objects.** Glyph arrays never become domain objects.
- **No final-gate change.** The session is `private`, so it adds no internal
  declaration and no final-gate offender.

## Decision

On JVM, the only target the HEAD and candidate probe ran on, the delegation
meets the step's conditions:

- Behaviour, pixels, font lookups, measure calls and issue output match HEAD.
- E passes.
- A multi-process JVM probe found no new hot-loop allocation.

The iOS simulator and JS (render path) ran the candidate's common tests
only: frozen lookup counts, ink, repeatability, nested draws and the mask
slot. They did not compare pixels or measure counts against HEAD.

On an Android device (Samsung SM-S928B, Android 15, API 35) the render
common tests pass, and a temporary probe found the same lookup counts and
pixel digests on the candidate, `1998989c` and `7ed9e393`. The Compose device
run on the candidate fails ten tests, and the same ten failed with the same
messages on `7ed9e393` on that device, so they predate this step. Only API 35
ran; API 24–30 are unverified.

The targets that lack successful runtime verification are listed under
Per-target outcomes. This checkpoint makes no keep or reject decision for
them; the maintainer decides.

## HEAD and candidate comparison

A temporary JVM probe added a counter at the four `TextMeasurer.measure` call
sites in `TextLayoutHorizontal.kt`, `TextLayoutVertical.kt` and
`TextPathLayout.kt`, which are the only ones in `:vektor-render`. It drew each
fixture once with the default measurer and a counting resolver, then hashed
the pixels.

It ran twice: once with HEAD's `ComposeCanvasRenderer.kt` in place, and once
with the candidate. All other files were identical between the runs. The
counter and the probe were removed afterwards.

| Fixture | Measure calls (HEAD / candidate) | Resolver lookups (HEAD / candidate) | Pixel digest |
|---|---|---|---|
| horizontal (with a bold `tspan`) | 2 / 2 | 2 / 2 | Equal (`-900096759088221412`) |
| vertical | 8 / 8 | 8 / 8 | Equal (`6028276546783827866`) |
| `textPath` | 17 / 17 | 2 / 2 | Equal (`4520500426689481667`) |
| right to left | 1 / 1 | 1 / 1 | Equal (`8856628965071849829`) |
| missing font | 1 / 1 | 2 / 2 | Equal (`-2953017672520752766`) |
| outer pass with a nested null-measurer pass in a slot | 10 / 10 | not counted | Equal (`-6290465617962442425`) |
| masked text, with a slot marker in the mask content | 2 / 2 (painter called once) | not counted | Equal (`-900096759088221412`) |

The `textPath` row shows why resolver lookups alone do not count layouts. The
path layout measures the whole run and then each glyph, but resolves its style
only once.

Measure counts are JVM-only, and they are not pinned by a test: the counter
lived in production code only for the probe. `TextDrawSessionTest` pins the
resolver lookups.

## Allocation probe

A temporary JVM probe drew each fixture 3000 times to warm up, then measured
four rounds of 2000 draws, reading bytes per draw through `ThreadMXBean`. It
alternated four HEAD processes with four candidate processes. The probe has
since been deleted. All values are bytes per draw:

| Fixture | HEAD (4 processes) | Candidate (4 processes) |
|---|---|---|
| `groups` (30 nested `g` with opacity and transform) | 42320, 42320, 41600, 42320 | 41872, 41872, 41152, 41872 |
| `mask-filter` (10 groups with mask and blur) | 31392, 31392, 31392, 32592 | 31952, 31952, 30752, 30752 |
| `rtl` | 1704 (each) | 1736, 1664, 1664, 1824 |
| `horizontal` (last round) | 2726, 2658, 2715, 2656 | 2697, 2746, 2654, 2834 |

Observations, on JVM only:

- On `groups`, the candidate was 448 bytes lower in every pair.
- `mask-filter` and the text fixtures varied between processes, and the
  ranges overlap between HEAD and the candidate.
- An earlier single-process reading of `groups` (36560 at HEAD against 41152
  for the candidate) was not reproduced across processes.
- With escape analysis off, text fixtures were unchanged, `groups` moved from
  53640 to 55704 and `mask-filter` from 40480 to 41440 (one process each).

No cause is claimed for the per-process variation, and nothing here speaks
for Kotlin/Native or JS allocation.

## Tests

### `TextDrawSessionTest` (`:vektor-render`, `commonTest`)

It lives in `commonTest`, so it runs on JVM, the iOS simulator, JS and an
Android device. Two test-only `expect` functions in `TestPlatform.kt` adapt it
per target:

- `awaitSkiaRuntime()` waits for Skiko's `onWasmReady` on JS and Wasm, and
  does nothing elsewhere. Without it, the JS test bundle drew before the Skia
  runtime had loaded.
- `testTextMeasurer()` returns the rasterizer's default measurer on Skiko
  targets. On Android that default is `null`, so the Android actual builds a
  measurer from the instrumentation context. Every draw that does not pass an
  explicit `null` uses it.

1. **Frozen lookups.** Font lookups per draw match the counts measured on HEAD.
2. **Ink and repeatability.** Each fixture draws ink, and two draws of it are
   pixel-identical.
3. **Nested draw with a null measurer.** A draw nested in a slot painter keeps
   its own measurer:
   - The outer pass uses the default measurer. The nested pass passes an
     explicit `null` measurer, and the test first checks that this contrast is
     visible: the nested fixture draws ink with a measurer and none without.
   - The combined pixels must equal three sequential draws, and the painter
     must run once.
   - Outer lookups must match the outer draws run alone. With no measurer,
     the nested pass returns before font resolution, so its counter is zero on
     both sides. This test does not cover the nested resolver.
4. **Measured nested draw.** The nested pass keeps the default measurer and
   has its own resolver:
   - Nested lookups must reach the nested resolver: 2, the frozen `textPath`
     count, equal to the nested draw run alone.
   - Outer lookups must stay at the horizontal and vertical total (10), equal
     to the outer draws run alone.
   - The combined pixels must equal three sequential draws.
5. **Slot in mask content.** A slot marker inside mask content reaches the
   painter exactly once. The masked text keeps the pass's resolver and draws
   ink.

Two temporary mutations confirmed that tests 1, 3 and 5 catch the faults they
target. Both were reverted. They ran before test 4 existed.

| Mutation | Tests that failed |
|---|---|
| Mask content drawn without the painter | test 5 |
| A renderer that carries measurer and resolver over from earlier passes | tests 1, 3 and 5 |

### `SlotTextRunTest` (`:vektor-compose`, `commonTest`, composition)

A real `<text id="photo">` run is replaced by a slot, in each of five layouts:
horizontal (a plain `Label`, with no bold `tspan`), vertical, `textPath`,
right to left, and missing font. Placement is checked against the slot's
projected box from `VektorViewState.slotBounds`, not against the pixels it
paints.

- **Inside the box.** Every pixel whose centre lies more than 2 px inside the
  projected box is slot blue.
- **Away from the box.** Every pixel whose centre lies more than 2 px outside
  the box equals the template drawn without the run. The 2 px margin leaves
  antialiased box edges unchecked.
- **Sibling ink.** The area away from the box holds at least 20 px of sibling
  `Keep` ink.
- **Transparent control.** A slot with empty content must equal the template
  without the run on the whole canvas, so no ink of the replaced run can
  survive, inside the box or out.
- **Coverage guard.** The compared area must exceed a quarter of the canvas.
  An earlier version required half and failed, because the projected text
  boxes are large on a 100×100 canvas. The limiting fixture is right to left,
  whose box is `(-38, 38, 256 × 64)`, leaving 3600 of 10000 px compared.
  Horizontal and missing font compare 4112 px, vertical 6360 and `textPath`
  7800.

The projected box of the `textPath` run is `(-120, -20, 240 × 40)`, near the
origin rather than on the curve, so it first covered the sibling. The sibling
moved from `y="20"` to `y="33"`. That box comes from projection and splice,
which this step does not touch; it is recorded under Open.

## Per-target outcomes

| Target | What ran | Status |
|---|---|---|
| JVM | `:vektor-render:jvmTest` (404, with `TextDrawSessionTest`), `-Pcomposition :vektor-compose:jvmTest` (172, with `SlotTextRunTest`), samples, the probes above | Verified |
| iOS simulator arm64 | `:vektor-render:iosSimulatorArm64Test` (105, with `TextDrawSessionTest` 5/5), `-Pcomposition :vektor-compose:iosSimulatorArm64Test` (172, with `SlotTextRunTest` 5/5 and every slot suite) | Candidate tests pass. No HEAD comparison of pixels or measure counts; allocations not probed. |
| JS (Chrome headless) | `:vektor-render:jsBrowserTest` (104, with `TextDrawSessionTest` 4/4, ink included; run before test 4, the measured nested draw, was added, and not rerun) | Candidate tests pass on the render path. No HEAD comparison of pixels or measure counts. |
| JS, composition | `-Pcomposition :vektor-compose:jsBrowserTest`: 106 of 172 fail with `org_jetbrains_skia_Surface__1nMakeRasterN32Premul is not defined`, including all 5 `SlotTextRunTest` tests | Unverified. The browser test environment does not load the Skia runtime before Compose UI tests (the build-logic convention documents this). `runComposeUiTest` cannot await it the way the render test does. |
| Wasm | `:vektor-render` Wasm tests compile. `wasmJsBrowserTest` is disabled in `:vektor-render/build.gradle.kts` because its Karma runner cannot load Skiko. | Unverified, compile only |
| Wasm, composition | `-Pcomposition :vektor-compose:wasmJsBrowserTest`: Karma lost the browser ("Disconnected … ping timeout") after 98 non-slot tests. No slot test ran. | Unverified |
| Android device (SM-S928B, Android 15, API 35) | `-PandroidDeviceTests=true :vektor-render:connectedAndroidDeviceTest`: 105/105, with `TextDrawSessionTest` 5/5. A temporary probe drew each fixture and the measured nested draw, and printed lookups and a pixel hash, on the candidate, on 1998989c and on 7ed9e393 (each with the same test wiring). All three printed the same values. | Render path matches `1998989c` and `7ed9e393` on API 35 |
| Android device, composition | `-PandroidDeviceTests=true :vektor-compose:connectedAndroidDeviceTest`: 172 run, 10 fail, with `SlotTextRunTest` 5/5. 7ed9e393 with the same wiring ran 163 (it lacks `SlotTextRunTest` and 4 later tests) and fails the same 10 tests with the same messages, so they predate this step. This does not show what causes them on the device, and `1998989c` was not run: 2 `FontResolverCompositionTest` (nested image not re-rasterized), 2 `PointerDispatchTest` (caller padding, two pointers), 1 `SlotAnimationTest` and 1 `SlotTextTest` probe colour, 3 pixel tolerances in `SlotClipTest` and `SlotPaintOrderTest`, and 1 `SlotTextTest` constraint off by the device density. The first candidate run also had 4 `PointerDispatchTest` failures with "No compose hierarchies found". They passed on rerun. The screen stayed awake for every recorded run. | Characterized: same failures as `7ed9e393` |
| iOS device (arm64) | Compiles. No device run. | Unverified, compile only |

Device tests are opt-in. With `-PandroidDeviceTests=true`, `:vektor-render`
and `:vektor-compose` add an `androidDeviceTest` compilation that shares
`commonTest`. Without that value (absent or `false`) the build is unchanged:
`tasks --all` for both modules and a dry run of `assemble check` list the same
tasks as a clean `1998989c`. No publication is wired. The opt-in block:

- raises `minSdk` to 31 for the whole library in that run, because D8 rejects
  spaces in method names below that and the Android library DSL has no
  device-test `minSdk`. Release AARs must come from a separate build without
  the flag: with it, `bundleAndroidMainAar` fails with a message saying so;
- disables the Compose resources copy task for device tests, which has no
  output directory;
- adds the AndroidX test runner and JUnit extension. `:vektor-compose` also
  adds `ui-test-manifest`, which declares the activity `runComposeUiTest`
  launches.

D8 also rejects `=`, `+` and `'` in names at any API level. Twelve
Compose test names were reworded to avoid them, with no change to any test
body: 5 in `ComposeContentFitTest`, 5 in `ComputeOverlayTest` and 2 in
`LinkActivationCollectionTest`.

Running render's `commonTest` on iOS first needed one test-name fix. The test
named "a miss looks up, then projecting stores before it reports" in
`DocumentPreparationTest` has a comma, which Kotlin/Native rejects, so the
iOS test compilation failed before this step. The comma is dropped.

## Evidence

| Gate item | Evidence | Result |
|---|---|---|
| A | `apiCheck :vektor-konsist:test (67) :vektor-conformance:test (16)` | Green, no `.api` diff |
| C | `:vektor-render:jvmTest` (404) | Green |
| D | `-Pcomposition :vektor-compose:jvmTest (172) :vektor-samples:jvmTest (108)` | Green |
| S | `*SlotSpliceTest`, `*SlotGeometryTest`, `*SlotInputTest`, `*SlotRecompositionTest`, `*SlotsReferenceSpreadTest`, plus `*SlotTextRunTest` | Green |
| Formatting | `spotlessCheck`, run alone | Green |
| Platform compiles | `:vektor-render` and `:vektor-compose`: Android, iOS simulator arm64, JS, Wasm | Green |
| Non-JVM tests | see Per-target outcomes | As listed |
| Replay | `replay.sh compare` | PASS |
| E | `perf.sh`, baseline against this tree, run alone | PASS (exit 0), 16 workloads, 12 ABBA process pairs, one run |
| Final gate | `:vektor-konsist:finalGateTest` | Offender list identical before and after: 248 declarations in 8 packages (red at HEAD too) |

E ran before the KDoc rewording and the named `srgbGradients` arguments. Those
are the only production edits since, and neither changes compiled behaviour.

### Performance

| Workload | Time | p (time) | Alloc ratio | p (alloc) | Result |
|---|---|---|---|---|---|
| `raster/text-labels` | x1.0281 | 0.315 | x1.0034 | 0.089 | PASS |
| `raster/text-free-control` | x1.0259 | 0.080 | x0.9996 | 0.221 | PASS |
| `raster/nested-images` | x1.0076 | 0.221 | x1.0051 | 0.050 | PASS |
| `raster/synthetic-100` | x1.0105 | 0.378 | x0.9974 | 0.205 | PASS |
| `draw/synthetic-100` | x1.0009 | 0.257 | x0.9995 | 0.622 | PASS |
| other 11 workloads | x0.9894–x1.0086 | ≥ 0.29 | x0.9993–x1.0000 | ≥ 0.055 | PASS |

## Open

| Item | Status |
|---|---|
| Keep or reject on unverified targets | The maintainer decides. These targets lack successful runtime verification: Compose on JS ran and failed all five slot tests; Compose on Wasm timed out before them; Wasm render is disabled; the iOS device was compile-only; Android API 24–30 never ran (the device tests need API 31, and only API 35 ran). On API 35 the render path matches `1998989c` and `7ed9e393`, and Compose fails the same 10 tests as `7ed9e393` (listed under Per-target outcomes). |
| Group-heavy E workload | E has no workload of deeply nested groups. The JVM probe stands in for it. |
| Measure counts as a test | Measured once by the temporary probe; not pinned. Pinning them needs a counting seam at the layout call sites. |
| `textPath` slot box | The projected box of a `textPath` run sits near the origin, not on the curve. It comes from projection, unchanged by this step. |
| Android measurer source | Carried over from P3.3.1–P3.3.2, unchanged. |
