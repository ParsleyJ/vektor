# Checkpoint P3.2 — render preparation

Recorded 2026-12-14 on top of `3acedc83`, against the baseline `7ed9e393`
(see `../alignment.md`). Main has not moved since the baseline, so the
divergence ledger is empty.

## What changed

Three slices moved the preparation half of `vektor-render` behind the role
packages. Drawing stays synchronous and outside them.

| Slice | Piece | Location | Role |
|---|---|---|---|
| Projection cache | `DocumentProjectionCache`, `DocProjectionKey` | `render.internal.domain` | Port. Get and put by document identity, resolver token and viewport, with the per-entry font check. |
| | `InMemoryDocumentProjectionCache` | `render.internal.outbound` | The bounded LRU, moved unchanged. `RenderKoin` binds one process-lifetime instance. |
| Effects and masks | `EffectTriage`, effect layer geometry | `render.internal.domain` | The empty-graph, in-error `feConvolveMatrix` and disabled pass-through checks, once instead of three times. |
| | Effect, mask and filter-lowering drawing | `render.internal.outbound` | Platform drawing, moved unchanged. `AndroidEffectPlan` stayed in the root package here to keep the API dump stable; P5.2 moved it to `render.internal.domain` (D1 in `p5-2-design.md`). |
| Preparation | `ReuseProjection` | `render.internal.domain` | Synchronous use case: cache get under the caller's key and font resolver, and the dropped-effect diagnosis on a hit. Returns `null` on a miss and allocates nothing of its own. |
| | `ProjectDocument` | `render.internal.domain` | Synchronous use case: projection, the cache put on a miss (through an optional `ProjectionStore`), then the dropped-effect diagnosis. Serves the `rasterize` miss, `prepareSvg` and `prepareSvgUnloaded`. |
| | `TreeProjector`, `DroppedEffectReporter`, `ProjectionStore` | `render.internal.domain` | Ports for the two steps that need code outside the domain (`VektorPipeline.renderTree`, whose constructor is not open to fakes, and the platform's `reportDroppedEffectPrimitives`), and the miss-only store argument. |
| | `PipelineTreeProjector`, `PlatformDroppedEffectReporter` | `render.internal.outbound` | Adapters for projection and the diagnosis. The projector is built once per rasterizer. |
| | `svgAwareDecoder`, `nestedSvgRasterizer` | `render` (in `RenderKoin.kt`) | Composition-root wiring that joins the inbound decoder with the outbound nested-SVG adapters. |
| | `renderPreparationModule` | `RenderKoin` | Two stateless `single`s holding only the dropped-effect reporter, looked up once as `RenderKoin.reuseProjection` and `RenderKoin.projectDocument`. |
| | `VektorRasterizer.rasterize`, `prepareSvg`, `prepareSvgUnloaded` | public, signatures unchanged | `rasterize` builds the key, calls `reuseProjection`, and only on a miss builds the SVG-aware decoder, calls the public `loadAssets` and calls `projectDocument` with a store. `prepareSvg` loads the same way and projects without a store; `prepareSvgUnloaded` projects the unloaded document without a store, staying synchronous. |
| Use-case bindings | `LoadAssets`, `ResolveNestedSvg`, `ReuseProjection`, `ProjectDocument` | `CoreKoin`, `RenderKoin` | Each is a stateless `single`, looked up once into a container field. Per-call values are passed to `invoke`, so no `rasterize`, decode or asset load resolves anything from Koin. |

## Evidence

| Gate item | Evidence | Result |
|---|---|---|
| Public ABI | `./gradlew apiCheck` | Unchanged, no `.api` diff |
| Edge and shape enforcement | `:vektor-konsist:test` | Green, no new baseline rows, exemptions or suppressions |
| Conformance traceability | `:vektor-conformance:test` | Green |
| JVM tests | `:vektor-render:jvmTest` (390 tests), including `PreparationCharacterizationTest` (written and green before the move), `DocumentPreparationTest` (plain fakes for both use cases), the module-graph tests (one binding, one instance, per-call values reaching their own call), `DocumentProjectionCachePortTest`, `EffectTriageTest`, `ImageLoadingCharacterizationTest`, `EffectDegradationSkikoTest`; `:vektor-core:jvmTest` (1062 tests) | Green |
| Compose and samples | `-Pcomposition :vektor-compose:jvmTest :vektor-samples:jvmTest` | Green |
| Platform compiles | `:vektor-core` and `:vektor-render`: JVM, Android, iOS simulator arm64, JS, Wasm | Green |
| Formatting | `spotlessCheck` | Green |
| Behavioural replay (JVM) | `replay.sh compare` against the oracle sealed from the baseline | PASS, 6 cases |
| Role-package layout | `:vektor-konsist:finalGateTest` | Fails as expected with 8 packages, the same 8 as before this slice |
| JVM performance | `perf.sh`, 16 workloads, 12 ABBA process pairs | PASS on time and bytes per op; `raster/nested-images` alloc x1.0062 (p 0.026) (see below) |

### Performance

Baseline `7ed9e393`, candidate this tree on `3acedc83`. Every workload passes
on time and on bytes per op:

| Workload | Time | Alloc ratio | p (alloc) | Result |
|---|---|---|---|---|
| `raster/nested-images` | x1.0131 | x1.0062 | 0.02593 | PASS |
| `raster/text-labels` | x0.9806 | x1.0031 | 0.48870 | PASS |
| `raster/synthetic-100` | x0.9990 | x0.9986 | 0.74314 | PASS |
| `raster/text-free-control` | x1.0578 | x0.9976 | 0.51130 | PASS |
| `project/render-tree-100` | x0.9811 | x1.0000 | 0.04437 | PASS |
| other 11 workloads | x0.9940–x1.0522 | x0.9964–x1.0000 | ≥ 0.50 | PASS |

Each JVM process lands in one of two allocation modes for all workloads at
once; in the high mode `project/render-tree-100` allocates 105,668 bytes per op
against 100,820 in the low mode, on both sides. The mode is a coin flip per
process: in this run the baseline landed high 7 times in 12 and the candidate
8 times in 12 (earlier runs: 7 to 6, 3 to 9, and 6 to 8 in a 12-pair survey).
`render-tree` has no excess within a mode.

Within a mode, `nested-images` is about 13 to 20 KB per op (0.7 to 1.1 %)
above the baseline in this run (high mode +13.1 KB over 7 and 8 processes, low
mode +20.5 KB over 5 and 4). The run before the asset-read fix measured
+10.6 KB. That stays below the test's reach while the modes are roughly
balanced; a run where the candidate lands high much more often than the
baseline can still fail.

A class histogram (`gcClassHistogram`, EpsilonGC, 3,000 warm-up ops, 200
measured) gives the source. The excess over the baseline per op was reduced
from +28.4 KB to +11.9 KB with JIT. Before the asset read was restored to
abort its source it stood at +8.4 KB; plain `first()` would have made it
+20.5 KB. These changes reduced it:

- The asset read aborts the source after its first emission, as `first()`
  does, with one collector and one abort per read. The abort is a
  `CancellationException` that skips its stack trace on the JVM and Android,
  as kotlinx's own flow abort does outside debug mode. Only the abort the
  collector threw counts as its own, and an empty source throws
  `NoSuchElementException`.
- `LoadAssets.invoke` and `ResolveNestedSvg.invoke` are `suspend inline`, so
  they no longer allocate a frame or a continuation, and the codec's rejection
  exceptions lose their extra backtrace chunk.
- The asset source's flow is a plain `Flow` rather than a `flow {}` builder.
- The nested rasterizer port takes the width and height as two `Int`s, so
  `PixelSize` is gone.
- One nested-SVG parser port is built per rasterizer and shared by every
  decoder.
- The SVG-aware decoder builds its rasterizer port on the first rejected
  payload.

These are left, each one for a reason:

| Remaining allocation | Why it stays |
|---|---|
| `VektorNestedSvgRasterizer.rasterize` frame | A port adapter. It wraps the key after the public suspend `rasterize`, and the domain cannot see `RasterizeResult`. |
| Parser `parse` frame, lambda copy, `NestedParse.Parsed` | The parser adapter's shape is fixed by the K-15 boundary check, and `VektorParser.parse` is public suspend. Its non-suspend core is private. |
| `ResolverAssetSource`, its `Read` flow and collect frame, `AssetRead.Found`, `FirstRead` and its abort | The asset source is an outbound Flow port (ADR-0035), and a read must stop the source at its first emission. |
| `DecoderImageCodec` | The `ImageCodec` port is kept by an earlier ruling, because codecs are ports. |
| `ProjectionStore` | Folding it into `ProjectDocument.invoke` would go over the parameter limit. |
| `ImagesKt$loadAssets$1` grows by 32 B | The inlined `LoadAssets` parameters spill into the caller's continuation. The non-inline form costs a frame and a 104 B continuation instead. |

## Assessment

`VektorRasterizer` no longer holds the preparation steps. The cache lookup, the
projection, the optional store and the dropped-effect report sit in two use
cases tested with plain fakes, in the same issue order. The use cases forward
the font flag; `VektorRasterizer` still picks the decoder and reads its
`decodedSvg` flag, and the characterization test pins the public behaviour on every path:
issue order, cache calls on hit and miss, nested-SVG stores, the decoder
override, and the `PreparedSvg` fields of `prepareSvg` and
`prepareSvgUnloaded`.

## Open

| Item | Status |
|---|---|
| Raster allocation | `perf.sh` passes. About 13–20 KB per op of in-mode excess remains on `nested-images`: the port adapters listed under Performance, kept by the role rules. A run with a lopsided mode split could still fail. |
| `render.internal` | `EncodeImage.kt` keeps `render.internal` on the final-gate list; moving it would shorten the list by one. |
| Non-JVM replay, device and browser runs | Final-gate items, as at P0–P1 |

## Decision

Passed. Ready to merge once reviewed.
