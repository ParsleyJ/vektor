# Checkpoint P3.3.5 — text: decide extraction

Candidate `dcadd03a`, which carries P3.3.1–P3.3.2
(`p3-3-text-characterize-bind.md`) and P3.3.3–P3.3.4
(`p3-3-text-delegate-stress.md`). No code changes in this step.

## What is on the table

Two small changes are in the tree:

1. **Binding.** `HeadlessTextMeasurement` (`render/internal/outbound`), one
   stateless Koin `single` looked up once as
   `RenderKoin.headlessTextMeasurement`. `VektorRasterizer.rasterize` and the
   default argument of `VektorRasterizer.draw` call it instead of
   `platformTextMeasurer()` directly.
2. **Per-pass session.** `ComposeCanvasRenderer.draw` opens a file-private
   `CanvasDrawSession` that owns the pass's `PathTranslator` and borrows the
   measurer, font resolver and slot painter. `drawNode`, `drawContainer` and
   `withMask` take it instead of four values.

The larger boundary, a generic draw-scene use case with a sink port, was
rejected in P3.3.3 before any code was written (see that
checkpoint's Design section).

## Review

| Check | Result |
|---|---|
| A (`apiCheck :vektor-konsist:test :vektor-conformance:test`) | Green on `dcadd03a`. Public API unchanged since `7ed9e393`. |
| B, C, D | Green on `dcadd03a` as part of F. |
| E (perf, JVM) | PASS strict at both text checkpoints, every workload, text workloads included (tables in the two earlier checkpoints). |
| F (`check -Pcomposition`) | Green on `dcadd03a` except `:vektor-compose:jsBrowserTest` (106 of 172) and `:vektor-samples:jsBrowserTest` (9 of 108). All 115 failures are `org_jetbrains_skia_Surface__1nMakeRasterN32Premul is not defined`, the documented browser Skiko/Karma environment failure, and they fail the same way without these changes. |
| S (slot suites) | Green on JVM. `SlotTextRunTest` replaces a real text run with a slot through `Vektor` in five layouts; it passed 5/5 on JVM, the iOS simulator and Android API 35, and failed all five on Compose JS (the browser environment failure). On API 35 the Compose run fails ten other tests, slot tests among them, that fail the same way on `7ed9e393`. |
| Final gate | No new offender. `HeadlessTextMeasurement` is a new top-level internal declaration, but it sits in an outbound role package; the session is `private`. Still red on pre-existing offenders (248 declarations in eight packages, measured at the delegation step). |
| Inward edges | `HeadlessTextMeasurement` is used in main code only by `RenderKoin` and `VektorRasterizer`. `CanvasDrawSession` is file-private. No edge points from domain code to either. |
| Targets | Compared with the baseline: JVM (pixels, lookups, measure counts, perf) and Android API 35 render (lookups, pixel digests). Candidate tests only, no comparison: iOS simulator, JS render. Unverified: Wasm render and compose, Compose on JS, iOS device, Android API 24–34 (only API 35 ran). These go to the target-evidence pass before the candidate merges to main. |

## Coupling

- The binding moves the choice of headless measurer out of two call sites in
  `VektorRasterizer` into one Koin binding. It does not yet give tests a
  substitution point: the facade reads it from `RenderKoin`.
- The session removes three `@Suppress("LongParameterList")` annotations and
  turns four parameters threaded through every recursive draw call into one.
  It adds one object per draw pass and nothing per node, run or glyph.
- Neither change touches `TreeRenderer`, its binding, the platform layout
  code, `SlotSplice.kt`, `SlotPainter` or any public signature.

## Decision

Retain both changes. Each hides a small piece of complexity (where the
headless measurer comes from; what one draw pass carries) without changing a
contract, and no regression was observed in the comparisons performed
above.

Do not extract text further. `TreeRenderer.draw` takes six parameters: the
scope, the tree and four opaque values (measurer, font resolver, slot
painter, ambient scale). A domain use case or sink port would forward the
same six, so it would isolate nothing the public interface does not already
isolate, and it would need a per-draw frame object to stay within detekt's
five-parameter limit. (The draw session bundles the `PathTranslator` and
three of those values, not the scale.) The alternative
boundary stays `TreeRenderer` itself; expanding past it needs a new reason
(for example a second renderer backend), not this refactor.

## Open

| Item | Status |
|---|---|
| Unverified targets | Covered by the target-evidence pass before main. |
| Measure counts as a test | Still measured once by a probe, not pinned. Pinning needs a counting seam at the layout call sites; not added. |
| Measurer substitution in tests | The binding does not expose one; add only if a test needs the Android branch on JVM. |
