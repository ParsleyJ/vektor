# Checkpoint P3.3.1–P3.3.2 — text measurement: characterize and bind

Recorded 2026-12-14 on top of `81edf0f4`, against the baseline `7ed9e393`
(see `../alignment.md`). Main has not moved since the baseline, so the
divergence ledger is empty. Draw delegation is not part of this step.

## Frozen outcomes

The characterization tests were written and green on the unchanged tree
before the binding moved anything, and stay green after it.

| Outcome | Target | Evidence | Status |
|---|---|---|---|
| `platformTextMeasurer()` returns one shared, non-null measurer across calls | Skiko (JVM) | `TextMeasurementCharacterizationTest` | Verified |
| The shared measurer defaults to density 1, font scale 1, left to right | Skiko (JVM) | same | Verified |
| `VektorRasterizer.draw` hands the renderer the shared measurer when the argument is omitted, `null` when it is `null`, and the caller's own instance when one is given | Skiko (JVM) | same, with a recording `TreeRenderer` | Verified |
| Two rasterizers share the default measurer | Skiko (JVM) | same | Verified |
| Each `rasterize` draws once, with the shared measurer and that call's own `FontResolver`: one rasterizer and document with two resolvers and then none record the first, the second, then `null` | Skiko (JVM) | same | Verified |
| `rasterize` of a text document reports no headless warning where a measurer exists; with a resolver missing a named family it reports exactly that font miss | Skiko (JVM) | same | Verified |
| Text draws no ink with a `null` measurer, and ink with the default one | Skiko (JVM) | same | Verified |
| The `Vektor` composable draws text ink | Skiko (JVM, Compose test) | `TextMeasurerCompositionTest` | Verified on JVM (ink only) |
| The `Vektor` composable passes its composition measurer (`rememberTextMeasurer()`), not the headless one, to both draw paths | All | Code only (`Vektor.kt`, the `rememberTextMeasurer()` call and the two `drawCanvasTree` calls) | Unverified: ink cannot tell the two measurers apart on Skiko. Drawing passes density and direction explicitly, so only the measurer's font-family resolver differs, and `FontFamily.Resolver` is sealed, so a test cannot install a recording one |
| `platformTextMeasurer()` is `null` on Android | Android | Code only (`TextMeasure.android.kt`), compiled | Unverified: `:vektor-render` has no Android test source set |
| Headless `rasterize` with text and no measurer reports one warning, after projection and before drawing, and skips the font-miss check entirely; its text is `no headless TextMeasurer on this platform; text elements are skipped (the Vektor composable renders them via rememberTextMeasurer)` | Android, and Skiko when construction fails | Code only (`VektorRasterizer.rasterize`) | Unverified: no test pins its wording or order. Only a `null` measurer takes this branch: Android always, Skiko only after a construction failure, and neither can be produced in a test |
| A failing measurer construction yields `null` (`runCatching` in the lazy), which then takes the same `null` branch as Android: the headless warning, no font-miss check, text skipped | Skiko | Code only | Unverified: no fault can be injected into the platform font resolver |
| The same shared lazy measurer on iOS, JS and Wasm | Skiko (non-JVM) | Same `skikoMain` source as JVM, compiled | Unverified by a run: tests are kept on JVM, where the pixel and Compose harnesses run |

## Binding

`render/internal/outbound/TextMeasurementBindings.kt` holds an internal
`fun interface HeadlessTextMeasurement` with one method, `measurer()`; it sits
in an outbound role package because it returns a Compose type, and a
top-level internal declaration in `render` would add a final-gate offender. `renderModule` binds one stateless `single`
over `::platformTextMeasurer`; `RenderKoin.headlessTextMeasurement` looks it up
once. `VektorRasterizer.rasterize` and the default argument of
`VektorRasterizer.draw` call it instead of `platformTextMeasurer()` directly.
`TextMeasurementModuleGraphTest` checks one binding, one instance, and that it
serves the shared measurer, in a fresh container and in `RenderKoin`.

Kept. It changes neither the measurer's scope nor its construction timing:

- The measurer is still asked for on each call, so the Skiko measurer is built
  lazily on first use, still shared, and still `null` when construction fails.
  Looking a `TextMeasurer?` up as a Koin value would have built it when
  `RenderKoin` starts; that form was not used.
- `RenderKoin` already starts before any public draw: the rasterizer
  constructor is internal, and `VektorRasterizer.Default` is built from
  `RenderKoin`. Only an internally constructed rasterizer (tests) can now start
  `RenderKoin` on its first default-argument draw on Kotlin/Native or JS.
- Construction, the public constructors, the `platformTextMeasurer()`
  declaration and the `FontResolver` path are unchanged; the resolver reaches
  the renderer as the caller's instance.
- Nothing is resolved from Koin per call.

The binding adds no substitution point of its own yet: the facade reads it
from `RenderKoin`, so tests still cannot take the Android branch on JVM.

## Evidence

| Gate item | Evidence | Result |
|---|---|---|
| Public ABI | `./gradlew apiCheck` | Unchanged, no `.api` diff |
| Edge and shape enforcement | `:vektor-konsist:test` (67) | Green, no new baseline rows, exemptions or suppressions |
| Conformance traceability | `:vektor-conformance:test` (16) | Green |
| JVM tests | `:vektor-render:jvmTest` (399), `:vektor-core:jvmTest` (1066, not touched) | Green |
| Compose | `-Pcomposition :vektor-compose:jvmTest` (167) | Green |
| Platform compiles | `:vektor-render` and `:vektor-compose`: Android, iOS simulator arm64, JS, Wasm | Green |
| Formatting | `spotlessCheck` | Green |
| JVM performance | `perf.sh`, baseline against this tree | PASS (exit 0), 16 workloads, 12 ABBA process pairs, one run |

### Performance

Baseline `7ed9e393`, candidate this tree on `81edf0f4`. Every workload passes
on time and on bytes per op:

| Workload | Time | p (time) | Alloc ratio | p (alloc) | Result |
|---|---|---|---|---|---|
| `raster/text-labels` | x1.0157 | 0.080 | x0.9988 | 0.743 | PASS |
| `raster/text-free-control` | x1.0303 | 0.121 | x0.9972 | 0.867 | PASS |
| `raster/nested-images` | x1.0110 | 0.276 | x1.0058 | 0.146 | PASS |
| `raster/synthetic-100` | x1.0068 | 0.399 | x0.9943 | 0.601 | PASS |
| `draw/synthetic-100` | x1.0045 | 0.072 | x0.9996 | 0.811 | PASS |
| other 11 workloads | x0.9858–x1.0080 | ≥ 0.13 | x0.9997–x1.0000 | ≥ 0.15 | PASS |

## Open

| Item | Status |
|---|---|
| Android null default and headless warning | No Android test source set in `:vektor-render`; covered by code reading and compilation only. A device or host test would close it. |
| Skiko construction failure | Not injectable; code reading only. |
| Composition measurer source | Not pinned by a test (see Frozen outcomes). An Android composition test would show it, since text draws there only through the composition measurer. |
| Draw delegation | Next step; this step leaves `TreeRenderer` and `ComposeCanvasRenderer` untouched. |

## Decision

Passed. The binding is kept.
