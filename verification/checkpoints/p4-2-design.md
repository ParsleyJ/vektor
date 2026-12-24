# Checkpoint P4.2 — pipeline, projection cache, cascade, filter graph: design

Recorded 2026-12-16 on top of `a647f721`, against the baseline `7ed9e393`. No
code changes yet. This note lists what the move covers, the tests that pin
its behaviour, the slices and the open choices.

Scope, all in `vektor-core`:

- the projection pipeline: the public `VektorPipeline` (stays where it is) and
  its stages `ExpandUses`, `CascadeStyle`, `ProjectGeometry` and `ToCanvas`;
- the per-subtree `ProjectionCache`, its key axes and the incremental
  projection around it (defs epoch, viewport culling);
- the style cascade (`CascadeStyle` and its two implementations);
- `FilterGraphBuilder` and the rest of the non-role package
  `core.projection.internal`, which holds the projection lowerings, the filter
  graph included.

## Inventory

On `a647f721`, `:vektor-konsist:finalGateTest` fails two checks:

- 217 top-level `internal` declarations sit in packages that have no
  `internal` segment;
- 8 non-role packages have one: `core.geometry.internal`, `core.internal`,
  `core.paint.internal`, `core.path.internal`, `core.projection.internal`,
  `core.writer.internal`, `parser.internal`, `render.internal`.

Declarations inside `core.projection.internal` count only toward the second
check. In scope: 23 declarations of the first check, and 1 package of the
second.

| Group | File (package `core.projection` unless noted) | Declarations |
|---|---|---|
| Stage 1, use expansion | `ExpandUses.kt` | `ExpandUses` :79, `InliningExpandUses` :117, `reidentNode` :561, `substituteContextPaint` :598, `Style.foldUseLayer` :717 |
| Stage 2, cascade | `core/style/CascadeStyle.kt` (package `core.style`) | `CascadeStyle` :65, `IdentityCascadeStyle` :98, `InheritingCascadeStyle` :136 |
| Stage 3, projection | `ProjectGeometry.kt` | `ProjectGeometry` :70, `BasicShapesProjectGeometry` :128 |
| Stage 4, canvas fit | `ToCanvas.kt` | `ToCanvas` :18, `RootFitToCanvas` :34, `IdentityToCanvas` :45 |
| Projection scope and context | `ProjectionScope.kt`, `ProjectionContext.kt`, `ProjectionMode.kt`, `ReferenceResolution.kt` | `NodeLowering` :25, `ProjectionScope` :58, `ProjectionContext` :13, `ProjectionMode` :10, `ReferenceResolution` :11 |
| Cache and its key axes | `ProjectionCache.kt`, `DefsEpoch.kt`, `ViewportCulling.kt` | `ProjectionCache` :44, `ProjectionKey` :188, `ViewportBucket` :216, `computeDefsEpochForDoc` :46, `ViewportCulling` :57 |
| Lowerings, filter graph included | `core/projection/internal/` (17 files, package `core.projection.internal`) | `FilterGraphBuilder.kt` (`buildGraph` :37, called from `FilterProjection.kt:138,156`), `FilterPrimitiveLowering`, `FilterProjection`, `FilterRegion`, `FilterTransferTables`, `ClipProjection`, `MaskProjection`, `MarkerProjection`, `ContainerProjection`, `ShapeProjection`, `ImageProjection`, `EffectWrapping`, `TextFlattening`, `TransformPivot`, `HitTesting`, `HitClip`, `PointInPath` |

`VektorPipeline` (`core/VektorPipeline.kt`) is public, has an `internal`
constructor, and is not on the final-gate list. It does not move. Only its
imports change.

- `renderTree` (:80–89) is the one place that encodes the stage order:
  expandUses → cascadeStyle → projectGeometry.
- `companion object Default` (:136–141) gets its four stages from
  `CoreKoin.koin` once, when the object is initialized.

The filter IR (`FilterSpec.kt`, `FilterGraphSpec` :36) is public and stays.

Who uses them (main code; tests listed separately):

| Declaration | Code references |
|---|---|
| `ExpandUses`, `InliningExpandUses` | `VektorPipeline`, `CoreKoin.kt:33`. `ProjectGeometry.kt`, `EffectWrapping`, `MarkerProjection` and `PatternProjection` refer to them in code or KDoc. `model/Patterns.kt:74` and `parser/internal/ContainerHandlers.kt:37,111,316` mention them in KDoc and comments only. |
| `reidentNode`, `substituteContextPaint` | `MarkerProjection` |
| `foldUseLayer` | `ExpandUses`; `StyleProps.kt` (KDoc) |
| `CascadeStyle` | `VektorPipeline`, `CoreKoin.kt:34`. KDoc links in public `Style.kt:678` and in `StyleProps.kt:43,577`. KDoc in `ExpandUses.kt:75` and `ProjectGeometry.kt`. |
| `InheritingCascadeStyle` | `CoreKoin.kt:34`, `PaintProjection`, `ContainerProjection`, `ProjectGeometry` |
| `IdentityCascadeStyle` | `ContainerProjection` |
| `ProjectGeometry`, `BasicShapesProjectGeometry` | `VektorPipeline`, `CoreKoin.kt:41`. Projection files and lowerings refer to them in code and KDoc. |
| `ToCanvas`, `RootFitToCanvas` | `VektorPipeline`, `CoreKoin.kt:60`. KDoc only in `render/ComposeCanvasRenderer.kt:78`. |
| `ProjectionCache` | `CoreKoin.kt:40`, `ProjectGeometry.kt:128`, `ProjectionScope`, `ViewportCulling`. KDoc only in `render/internal/outbound/DocumentProjectionBindings.kt:14`. |
| `ProjectionKey`, `ViewportBucket`, `computeDefsEpochForDoc`, `ViewportCulling` | `ProjectGeometry.kt:159,165,206`, `ProjectionContext`, `DefsEpoch`. `ShapeProjection` uses `ViewportCulling`. KDoc in `VektorPipeline`. |
| `ProjectionScope`, `NodeLowering`, `ProjectionMode`, `ProjectionContext` | `ProjectGeometry.kt:140,264` and most lowerings in `core.projection.internal` |
| `ReferenceResolution` | `PaintProjection`, `MarkerProjection`, `ContainerProjection` |
| `core.projection.internal` helpers | Public `HitTest.kt:6–11` imports `containerAccepts`, `imageHits`, `inverseOrNull`, `pathHits`, `slotHits` and `textHits`. `PatternProjection.kt:415`, `SvgNode.kt:377` and `ComposeCanvasRenderer.kt:384` refer to the package in KDoc only. |

No platform source set refers to any of these declarations: core, render and
compose `androidMain`, `iosMain`, `jvmMain` and `webMain` were checked. Outside
`vektor-core`, the only references are in KDoc.

Tests:

- 39 core `commonTest` files in package `core.projection` and 23 in
  `core.style` use these declarations without imports. They need imports after
  the move.
- The 15 test files in package `core.projection.internal` change their
  package together with S1. `ProjectionTestScope.kt` is a test helper there and
  uses `ProjectionContext`, `ViewportCulling` and `computeDefsEpochForDoc`.
- `parser/OverflowProjectionTest` (parser `commonTest`) imports
  `InliningExpandUses`.
- The Konsist tests `StructureChecks.kt` and `ReadabilityChecks.kt` name these
  declarations by FQN or path. See the next table.

Manifest, baseline and Konsist rows:

| Source | Rows | Effect of a move |
|---|---|---|
| `config/konsist/edges.tsv` | None. Every cross-module row is `vektor-build` → core model kernels (rows 12–22). | No edge rows touched. |
| `config/detekt/baseline.xml` | `CascadeStyle.kt:InheritingCascadeStyle$…cascadeNode` and `…resolveStyle` (rows 7, 8, 48, 49). `FilterPrimitiveLowering.kt` (21, 56), `FilterProjection.kt` (22), `FilterRegion.kt` (23). | IDs are keyed by file and class name, not package. Unchanged if each file moves whole under its own name. |
| K-11, `StructureChecks.kt:26–35` | `publishedInvokeSignatures` lists the FQNs of `ExpandUses.invoke`, `ProjectGeometry.invoke`, `ToCanvas.invoke` (:31–33) and `core.style.CascadeStyle.invoke` (:34). | These are `fun interface`s, so `isUseCaseInvoke` (:82) does not exempt them. The FQN strings must follow the move in the same commit, or K-11 reports `custom-operation`. |
| K-07, `ReadabilityChecks.kt` | :67, data-table path `core/projection/internal/FilterTransferTables.kt`. :274, inline-diagnostic path `core/projection/ExpandUses.kt`. | The path follows the file. No path is added and none is left behind. |

Nearby declarations on the final-gate list that are out of scope:

| Declarations | Why out | Later owner |
|---|---|---|
| `StyleProps.kt` (54: `StyleProp` :26, the `*Prop` rows :59–559, `presentationProps` :582, `StyleAccumulator` :652), `SvgInitialValues` (`Style.kt:726`), `resolved` (`ResolvedStyle.kt:182`) | This is the style model, not the cascade stage. The public `Style.kt`, `ExpandUses`, `writer/internal/StyleWriting.kt`, the parser test `StylePropertyLinkageTest` and the Konsist `CORE_STYLE_PROPS_PATH` rule (`ReadabilityChecks.kt:47`) share it. | No phase is named for it. See D5. |
| `SlotSplice` (public file in `core.projection`) | Scene and slot ownership | P4.4 |
| paint: `GradientResolution.kt` (5), `resolvePattern`, `Color.kt` (2). path: `PathBounds.kt` (3), `flattenedChords`. `PERCENT_SCALE`. | Paint, path and geometry kernels, and the non-role packages `core.paint.internal`, `core.path.internal`, `core.geometry.internal` | No phase is named for them |
| `SvgNode.kt` rewriters (5), `attribute` | Node model | The node-model step left open at P4.1 |
| `core.writer.internal`, `parser.internal` | Writer and parser internals | P4.3 |
| `render.internal`, `MAX_QUALITY`, `documentFit` | Render | Not this phase |
| compose declarations | Compose | P5.1 |

## Hot paths

`renderTree` runs on every frame whose document or viewport changed, so
everything below must stay as it is:

- **Stage lookups.** `VektorPipeline.Default` reads the four stages from Koin
  once (:136–141). A moved stage must stay a constructor-injected value. No
  lookup may enter `renderTree`, `intrinsicBounds` or `toCanvas`.
- **Projection walk.** `BasicShapesProjectGeometry.project` (`ProjectGeometry.kt:189–209`)
  builds one `ProjectionKey` and one non-inline `compute` lambda per node on
  the uncached walk. `projectNode` allocates one `ProjectionScope` per node
  (:264). `lowering` is created once per projector (:140). The move adds no
  wrapper, use case object or extra interface hop per node. The cache stays a
  concrete final class unless D1 says otherwise.
- **Cache.** `getOrComputeNullable` (`ProjectionCache.kt:98–119`) takes the
  atomicfu lock twice on a miss and once on a hit. Lock, LRU re-insert, cached
  `null`s, `maxEntries = 0` and the three key axes (post-cascade subtree value,
  defs epoch, viewport bucket) must not change. `kotlinx.atomicfu` is allowed
  in domain.
- **Cascade.** `InheritingCascadeStyle` (`CascadeStyle.kt:136`) recurses
  through `cascadeNode` (:156) with the `private inline` `cascadeContainer`
  (:361) and `cascadeLeaf` (:385). `resolveStyle` (:407) allocates one
  `StyleAccumulator` per node (:411). `SvgDocument.fromRoot` runs only when
  something changed (:147); otherwise the input keeps its identity, and the
  per-subtree cache depends on that. Keep both functions `inline` and keep the
  class in one file. Splitting it across files would turn private inline
  helpers into `internal` ones.
- **Stage 1.** `InliningExpandUses` runs over the whole document each frame
  and returns the input when no `<use>` is present.

Each file moves whole and its bodies do not change, so none of these costs
should change.

## Tests and gaps

| Behaviour | Pinned by |
|---|---|
| Stage order: a raw `<use>` reaching projection warns and renders nothing; `renderTree` never trips that warning | `StageOrderContractTest` :28, :44 |
| Cached projection equals a no-memo reference (`ProjectionCache(maxEntries = 0)`): plain, after a geometry `set` (`r`), with gradient fill, with `clip-path` | `IncrementalProjectionTest` :110, :128, :149, :194 |
| Reuse: unchanged sibling and nested container `Renderable`s are `===` after re-projection | `IncrementalProjectionTest` :296, :350; `DataCacheTest` :66 |
| Miss count after a leaf edit is bounded by spine depth (100 vs 1000 siblings) | `IncrementalProjectionTest` :524, :564 (:214 and :253 are named `SKIP -`); `DataCacheTest` :47 |
| Defs epoch: gradient and clip definition edits invalidate referencing subtrees; `data-*` edits do not bump it, transform edits do | `IncrementalProjectionTest` :407, :477; `DataCacheTest` :33, :40, :83 |
| Viewport culling: off-canvas leaves are culled, straddling leaves and stroke halos are not, scroll-back across buckets with the same cache | `ViewportCulledProjectionTest` :129, :176, :211, :283, :356, :396 |
| Visibility: hidden shapes still project, keep bounds and feed the container bbox; a visible child of a hidden group stays visible | `VisibilityProjectionTest` :42, :62, :88, :139 (fresh projector each time) |
| `withCtm` copies keep every other field | `RenderableWithCtmTest` |
| Cascade rules | 23 `*CascadeTest` files in `core.style`, `CascadeStyleTest` |
| Filter graph | `FilterGraphResolutionTest`, `Fe*ProjectionTest`, `FilterProjectionTest` |
| Whole pipeline through public API | replay `DocumentCases` and `SlotCases`; the S group (`SlotSpliceTest`, `SlotGeometryTest`, `SlotInputTest`, `SlotRecompositionTest`, `SlotsReferenceSpreadTest`) |

The cache key leaves out the parent CTM, and two projection inputs depend on
it:

- `ShapeProjection.kt:281` passes `scope.parentCtm` to
  `PaintProjection.projectStroke`. `nonScalingStrokeWidth` divides the stroke
  width by `√|det(parentCtm)|` for `vector-effect: non-scaling-stroke`
  (`PaintProjection.kt:184,352–368`).
- Under a `Cell` bucket, `projectUncached` culls on
  `ViewportCulling.isCulled(node, parentCtm, bucket)` (`ProjectGeometry.kt:232–240`,
  `ViewportCulling.kt:94–98`).

`Renderable.ctm` itself is node-local (`ProjectGeometry.kt:308–313`,
`ShapeProjection.kt:286`), so plain geometry is unaffected. The risk is this:
an ancestor's `transform` changes while the leaf subtree stays value-equal.
The ancestor misses, but the leaf then hits an entry that was computed under
the old parent CTM. That entry can hold a stale non-scaling stroke width, or a
stale culled `null` or kept node. This was found by reading the code. No test
covers it and I have not reproduced it.

Write these tests first, green on the unmoved code (slice S0, core
`commonTest`). Each one warms one `BasicShapesProjectGeometry(cache)` over
`InliningExpandUses` and `InheritingCascadeStyle`, edits through the public
`set`, re-projects with the same cache, and compares against
`ProjectionCache(maxEntries = 0)` on the edited document. That comparison is
the stale-geometry check.

1. **Stroke-only edits.**
   - Change `stroke-width`, then the `stroke` paint, on one leaf.
   - Change `stroke-width` on a parent group, so the child changes only after
     the cascade.
   - Under a `Cell` viewport, grow the stroke of a leaf whose geometry is
     outside the bucket until its halo crosses the edge.

   Assert:
   - the edited leaf matches the reference and differs from its pre-edit
     value;
   - its siblings are `===` the pre-edit renderables;
   - the miss count is at most the spine depth.
2. **Visibility changes.** Toggle `visibility` hidden ↔ visible on a group
   and on one leaf, and `display` none ↔ inline on a group. Assert:
   - the `visible` flags and the pruning match the reference;
   - the container bbox keeps hidden children;
   - untouched siblings are reused.
3. **Child CTM changes.**
   - Change one child's `transform`. Assert the new local `ctm`, siblings
     `===`, and equality with the reference.
   - Change a parent's `transform` and leave a child unchanged. The child
     has `vector-effect: non-scaling-stroke` in one case, and in another sits
     under a `Cell` viewport where the new parent transform moves it in or
     out of view. Assert equality with the reference.

   The second part is the case described above. If it fails on `a647f721`,
   see D2.
4. **Stage-order rollback probe.** Run each existing `StageOrderContractTest`
   case and the gap tests through `VektorPipeline.renderTree` (public API),
   then through a directly built `VektorPipeline(…)` with the same stages.
   Both must give equal trees. This pins that `Default`'s Koin wiring and the
   constructor agree after the imports change.

## Slices

Targets: `com.parsleyj.vektor.core.projection.internal.domain` for the
projection stages, their helpers, the cache and the lowerings, and
`com.parsleyj.vektor.core.style.internal.domain` for the cascade. Both mirror
the public subpackage, as P4.1 did with `core.model.internal.domain`.

- Nothing becomes a new use case or port. The four stages are already
  `fun interface`s with Koin-bound implementations, and they keep that shape.
- The cache stays a concrete class (D1).
- Each file moves whole under its own name, with unchanged bodies, so the
  detekt per-file limits (10 functions per file and class) and the baseline
  IDs do not change.
- `CoreKoin.kt:6–14` changes only its imports.
- The domain packages import only `core.*` public and domain packages,
  `kotlin.*`, `kotlinx.collections.immutable` and `kotlinx.atomicfu`. None of
  those is a banned prefix.

| # | Slice | Kind | What moves where | Rows touched | Final gate after (decl. / pkg.) | Rollback seam |
|---|---|---|---|---|---|---|
| S0 | Characterization | delicate (behavioural test design) | Gaps 1–4 above. Main sources unchanged. | none | 217 / 8 | Test-only commit |
| S1 | Lowerings and filter graph | mechanical | All 17 files of `core.projection.internal` → `core.projection.internal.domain`, same file names, `FilterGraphBuilder.kt` included. The 15 test files in that package move with them. Imports change in `HitTest.kt:6–11`, `ProjectGeometry.kt`, `ViewportCulling.kt`, `ExpandUses.kt`, `PatternProjection.kt` and the cascade tests that import the package. KDoc FQNs change in `SvgNode.kt:377` and `ComposeCanvasRenderer.kt:384`. | K-07 `ReadabilityChecks.kt:67` (`FilterTransferTables.kt` path). Baseline rows 21–23 and 56 unchanged. | 217 / 7 | Revert one commit |
| S2 | Projection scope and context | mechanical | `ProjectionScope.kt` (`NodeLowering`, `ProjectionScope`), `ProjectionContext.kt`, `ProjectionMode.kt`, `ReferenceResolution.kt` → `core.projection.internal.domain`. Imports in `ProjectGeometry.kt`, the lowerings, `PaintProjection`, `ProjectionTestScope` and tests. | none | 212 / 7 | Revert one commit |
| S3 | Cache provider | delicate | `ProjectionCache.kt` (`ProjectionCache`, `ProjectionKey`, `ViewportBucket`), `DefsEpoch.kt`, `ViewportCulling.kt` → `core.projection.internal.domain`. `CoreKoin.kt:40` keeps `single { ProjectionCache() }` with only its import changed. Bodies, lock, eviction, cached `null`s, key axes and `misses`/`resetMisses` stay as they are. | none | 207 / 7 | Revert one commit. This restores the cache provider on its own, with stages and stage order unchanged. |
| S4 | Stages and stage order | delicate | `ExpandUses.kt` (5), `ProjectGeometry.kt` (2, `KAPPA` companion kept), `ToCanvas.kt` (3) → `core.projection.internal.domain`. `VektorPipeline.kt` and `CoreKoin.kt:33,41,60` change only their imports, and `renderTree` stays line-for-line as it is. Test imports change, `OverflowProjectionTest` in parser included. | K-11 `StructureChecks.kt:31–33` (FQNs; `PROJECTION_PACKAGE` :26 gets a domain value or the rows are spelled out). K-07 `ReadabilityChecks.kt:274` (`ExpandUses.kt` path). | 197 / 7 | Revert the one commit. Code, the K-11 FQNs and the K-07 path change together. Stage order is restored on its own, and S3 can stay in place. |
| S5 | Cascade | mechanical (delicate only if inlining changes, which it must not) | `CascadeStyle.kt` (3, private `mergeGenericRow` included) → `core.style.internal.domain/CascadeStyle.kt`. Imports in `VektorPipeline.kt`, `CoreKoin.kt:13–14,34`, `PaintProjection`, `ContainerProjection`, `ProjectGeometry` and 36 tests. KDoc links in public `Style.kt:678` and `StyleProps.kt:43,577` get qualified links. | K-11 `StructureChecks.kt:34`. Baseline rows 7, 8, 48 and 49 unchanged (same file and class). | 194 / 7 | Revert one commit |

### Final-gate progression

From 217 declarations and 8 packages on `a647f721`: S1 → 217 / 7, S2 → 212 / 7,
S3 → 207 / 7, S4 → 197 / 7, S5 → 194 / 7. The new packages are role packages.
`core.projection` keeps only public declarations, and `core.style` keeps the
style model (D5).

### Per-slice evidence

| Group | Checks |
|---|---|
| API and Konsist | `apiCheck` with no `.api` diff; `:vektor-konsist:test` (role rules, K-07, K-11, no new exemptions or baseline rows); `:vektor-conformance:test` |
| JVM tests | `:vektor-core:jvmTest` (`StageOrderContractTest`, `IncrementalProjectionTest`, `DataCacheTest`, `ViewportCulledProjectionTest`, `VisibilityProjectionTest`, the S0 tests); `:vektor-build:jvmTest`; `:vektor-parser:jvmTest` |
| Render | `:vektor-render:jvmTest`, then a focused rerun of `*TextLayoutTest`, `*TextPathPlacementTest` and `*FontResolverRenderTest` |
| Slot set, after S3 and S4 | `:vektor-core:jvmTest --tests '*SlotSpliceTest'`; `-Pcomposition :vektor-compose:jvmTest --tests '*SlotGeometryTest' '*SlotInputTest' '*SlotRecompositionTest'`; `-Pcomposition :vektor-samples:jvmTest --tests '*SlotsReferenceSpreadTest'` |
| Platform compiles, core | JVM, Android, iOS simulator arm64, JS, Wasm |
| Formatting | `spotlessCheck` |
| Replay | `replay.sh compare` (`DocumentCases`, `SlotCases`) |
| Gate and performance | The final-gate count. `perf.sh` (16 workloads, ABBA pairs, as in `p3-3-text-delegate-stress.md`) after S3, S4 and S5, reading `project/render-tree-100`, `draw/synthetic-100` and `raster/synthetic-100`. |
| Last slice | `./gradlew check -Pcomposition` |

## Performance

`project/render-tree-100` (`verification/consumers/perf/.../Workloads.kt:133`)
calls `VektorPipeline.renderTree` on one unchanged document. After the first
call every subtree hits the cache. The workload therefore times expansion, the
cascade's identity path and cache hits, but not the miss path after an edit.

Decision (D3 = A): add a non-gating diagnostic microbenchmark, run before S0
and after S5. It builds against both layouts because it uses only public API:
`Build`/`svgDoc`, the public `set` on `NodeId`, and `VektorPipeline.renderTree`.
It runs on the JVM, with warm-up and the median of N rounds. Cases:

- the same document, re-rendered (all hits);
- a leaf geometry `set`, then `renderTree` (spine misses);
- a stroke-only `set` on a leaf;
- a `fill` `set` on the root group, which re-cascades every node and makes
  every subtree miss;
- a viewport pan inside one bucket, then a pan across buckets.

It reports ns per frame for each case and does not gate. A move-only change
should leave every case within noise. A regression on the miss cases alone
points at S3. One on the restyle case alone points at S5.

## Decisions for the maintainer

| # | Question | Options | Recommendation |
|---|---|---|---|
| D1 | Shape of `ProjectionCache` | A: move the concrete class into `core.projection.internal.domain` unchanged. B: a `ProjectionCache` port in domain plus an `InMemoryProjectionCache` in `core.projection.internal.outbound`, bound in `CoreKoin`, mirroring render's `DocumentProjectionCache` (`render/internal/domain/DocumentProjectionContracts.kt`, `render/internal/outbound/DocumentProjectionBindings.kt`). That adds an interface call per node, and the test spies (`misses`, `resetMisses`) would have to sit on the port or the tests would have to cast. | A. The code has no port shape today, `kotlinx.atomicfu` is allowed in domain, and the cache is on the per-node path. B can follow as its own change if a second cache implementation appears. |
| D2 | What to do if S0 gap 3 (unchanged child, changed parent CTM) fails on the unmoved code | A: fix it in a separate commit before S1. For example, add the parent CTM's uniform scale to `ProjectionKey` when a non-scaling stroke is present, and the bucket-space parent CTM when culling is on. Or bypass the cache for those nodes. B: pin the current behaviour in S0 as known, move as planned, and fix later. C: leave that case out of S0. | A. Moves must preserve behaviour, and the stale-geometry check needs a correct reference. The fix changes the key axes, so it should not share a commit with S3. |
| D3 | Perf coverage | A: the non-gating public-API microbenchmark above, plus `perf.sh` as listed. B: add a gated `project/edit-*` workload. That reopens the frozen workload policy (16 workloads) and needs a new pilot. | A. Same reasoning as P4.1 D2: the slices move code without changing it. |
| D4 | Where the cascade goes | A: `core.style.internal.domain`, mirroring its public subpackage. B: `core.projection.internal.domain`, so all four stages share one package. | A. It follows ADR-0001 §3 as P4.1 D3 did, and keeps style rules next to the style model. |
| D5 | The style model (`StyleProps.kt` with 54 declarations, `SvgInitialValues`, `resolved`) | A: out of scope, left for a style-model step, since the public `Style.kt`, the writer, `ExpandUses` and a parser test share it. B: add it as S6 → `core.style.internal.domain`. That brings the gate to 138 and also moves `CORE_STYLE_PROPS_PATH` (`ReadabilityChecks.kt:47`) and the writer's imports. | A. It is not the cascade stage, and it touches the writer, which is outside this scope. |
| D6 | Scope of S1 | A: move all 17 files of `core.projection.internal`, closing the package (8 → 7). B: move only the five filter files. That leaves the non-role package open and gains nothing on the gate. C: leave the package to a later step. | A. It is one mechanical package rename with no edge or baseline rows. |

## Open

| Item | Status |
|---|---|
| Parent-CTM axis missing from `ProjectionKey` | Reproduced and fixed on main before S1 (D2 = A): the key gained `parentCtm` and `rootViewBox`, with three regression tests; main was merged into the candidate before the first move. |
| `IncrementalProjectionTest` :214 and :253 are named `SKIP -` but are not annotated as ignored | They run today; leave as they are |
| Non-JVM replay, device and browser runs | Final-gate items, as at P0–P1 |

## Outcome

All six slices landed as pure package moves; no body, visibility, Koin binding
or public API changed (`apiCheck` clean at every slice).

| Slice | Final gate | Notes |
|---|---|---|
| S0 | 217 / 8 | Stroke-only, visibility and pipeline-edit projection tests added; parent-CTM tests came from the main fix |
| S1 | 217 / 7 | `core.projection.internal` closed into `core.projection.internal.domain` |
| S2 | 212 / 7 | Projection scope and context |
| S3 | 207 / 7 | Cache provider, defs epoch, viewport culling |
| S4 | 197 / 7 | `ExpandUses`, `ProjectGeometry`, `ToCanvas`; K-11 and K-07 rows follow the files |
| S5 | 194 / 7 | Cascade into `core.style.internal.domain`; detekt baseline rows unchanged |

Every slice passed gate 1 (final gate excepted), replay, both negative
controls, the slot set and the render focus tests; `check -Pcomposition`
failed only on the known JS browser tests. A Compose `PointerDispatchTest`
failure seen once at S1 passed three reruns (mouse-wheel scroll-stop flake).

Performance, JVM, against the pre-move baseline `64c71e95`:

- `perf.sh` after S3 was UNSTABLE under heavy machine load (no workload with
  p < 0.2, allocations identical). After S5, on a quieter machine, 15 of 16
  workloads PASS and `raster/text-labels` is UNSTABLE (wide spread, p = 0.28);
  `project/render-tree-100`, `draw/synthetic-100` and `raster/synthetic-100`
  PASS at x0.99–x1.00.
- `verification/edit-bench.sh`, base and candidate alternated twice: every case
  stays within run-to-run noise (about 5 % on the same tree).

Finding outside this scope: every edit-bench case costs about the same as the
all-hits re-render (about 100 µs for 100 nodes), so at this size the per-frame
cost is not in the projection misses. Expansion and the cascade, which run on
every `renderTree` call, are the likely cost; not profiled.
