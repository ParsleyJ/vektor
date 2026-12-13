# VeKTor ownership map (draft)

Revision: `5217aff3e9d73c4e50f4b3d00abccef82530e36a`.
Method: static reading of the Gradle scripts, source trees and committed API dumps at that revision. No Gradle task was run. Line numbers refer to files at that revision.
This is an inventory of the codebase as it is; it proposes no target design.

## 1. Module edges

`settings.gradle.kts:36-48` includes 13 projects. `build-logic` is an included build (`settings.gradle.kts:5`). The Xcode project `iosApp/` is not a Gradle module; it links the `vektor-samples` framework and hosts `MainViewController` from `vektor-samples/src/iosMain`.

### 1.1 Declared project dependencies

One row per declaration. "Test" in the configuration column means the edge exists only from a test source set.

| # | Consumer | Provider | Configuration | Source set | Declared at |
| --- | --- | --- | --- | --- | --- |
| 1 | vektor-core | vektor-test-support | implementation (test) | commonTest | `vektor-core/build.gradle.kts:39` |
| 2 | vektor-core | vektor-build | implementation (test) | commonTest | `vektor-core/build.gradle.kts:40` |
| 3 | vektor-build | vektor-core | api | commonMain | `vektor-build/build.gradle.kts:38` |
| 4 | vektor-build | vektor-test-support | implementation (test) | commonTest | `vektor-build/build.gradle.kts:44` |
| 5 | vektor-build | vektor-build-ksp | ksp (`kspCommonMainMetadata`) | commonMain (KSP-generated sources) | `vektor-build/build.gradle.kts:224` |
| 6 | vektor-parser | vektor-core | implementation | commonMain | `vektor-parser/build.gradle.kts:23` |
| 7 | vektor-parser | vektor-build | implementation | commonMain | `vektor-parser/build.gradle.kts:24` |
| 8 | vektor-parser | vektor-test-support | implementation (test) | commonTest | `vektor-parser/build.gradle.kts:33` |
| 9 | vektor-render | vektor-core | api | commonMain | `vektor-render/build.gradle.kts:48` |
| 10 | vektor-render | vektor-parser | api | commonMain | `vektor-render/build.gradle.kts:57` |
| 11 | vektor-render | vektor-test-support | implementation (test) | commonTest | `vektor-render/build.gradle.kts:73` |
| 12 | vektor-render | vektor-build | implementation (test) | commonTest | `vektor-render/build.gradle.kts:74` |
| 13 | vektor-render | vektor-build | implementation (test) | jvmTest | `vektor-render/build.gradle.kts:77` |
| 14 | vektor-render | vektor-parser | implementation (test) | jvmTest | `vektor-render/build.gradle.kts:88` |
| 15 | vektor-compose | vektor-render | api | commonMain | `vektor-compose/build.gradle.kts:23` |
| 16 | vektor-compose | vektor-test-support | implementation (test) | commonTest | `vektor-compose/build.gradle.kts:32` |
| 17 | vektor-compose | vektor-build | implementation (test) | commonTest | `vektor-compose/build.gradle.kts:33` |
| 18 | vektor-samples | vektor-compose | implementation | commonMain | `vektor-samples/build.gradle.kts:25` |
| 19 | vektor-samples | vektor-build | implementation | commonMain | `vektor-samples/build.gradle.kts:26` |
| 20 | vektor-test-support | vektor-core | api | commonMain | `vektor-test-support/build.gradle.kts:33` |
| 21 | vektor-test-support | vektor-build | api | commonMain | `vektor-test-support/build.gradle.kts:43` |
| 22 | androidApp | vektor-samples | implementation | main (`src/main`) | `androidApp/build.gradle.kts:15` |
| 23 | desktopApp | vektor-samples | implementation | main (`src/main`) | `desktopApp/build.gradle.kts:10` |
| 24 | webApp | vektor-samples | implementation | commonMain | `webApp/build.gradle.kts:23` |

Non-project dependencies are omitted. `vektor-conformance` and `vektor-konsist` declare only external dependencies (`vektor-conformance/build.gradle.kts:14-19`, `vektor-konsist/build.gradle.kts:9-13`).

Main-configuration graph, ignoring test edges: `vektor-test-support → {vektor-core, vektor-build}`, `vektor-build → vektor-core`, `vektor-parser → {vektor-core, vektor-build}`, `vektor-render → {vektor-core, vektor-parser}`, `vektor-compose → vektor-render`, `vektor-samples → {vektor-compose, vektor-build}`, `{androidApp, desktopApp, webApp} → vektor-samples`.

### 1.2 Plugin edges

| Consumer | Provider | Edge | Declared at |
| --- | --- | --- | --- |
| every module | build-logic included build | plugin classpath | `settings.gradle.kts:5` |
| vektor-core | `convention.kmp-library` | plugin application | `vektor-core/build.gradle.kts:4` |
| vektor-build | `convention.kmp-library` | plugin application | `vektor-build/build.gradle.kts:13` |
| vektor-parser | `convention.kmp-library` | plugin application | `vektor-parser/build.gradle.kts:4` |
| vektor-render | `convention.kmp-library` | plugin application | `vektor-render/build.gradle.kts:5` |
| vektor-compose | `convention.kmp-library` | plugin application | `vektor-compose/build.gradle.kts:4` |
| vektor-samples | `convention.kmp-library` | plugin application | `vektor-samples/build.gradle.kts:4` |
| vektor-test-support | `convention.kmp-library` | plugin application | `vektor-test-support/build.gradle.kts:12` |

The convention plugin is defined at `build-logic/src/main/kotlin/convention.kmp-library.gradle.kts`. It supplies the shared target set (`iosArm64`, `iosSimulatorArm64`, `jvm`, `js`, `wasmJs`, `androidLibrary`; lines 44-87), `explicitApi()` (line 52), the composition-test filter (lines 100-108) and the per-module Analysis-API detekt tasks (lines 138-195).

### 1.3 Compiler friend-path wiring

All in `vektor-build/build.gradle.kts`; every row grants `vektor-build` access to `vektor-core` internals. Wired by `configureFriendPath` (lines 86-98) inside `afterEvaluate` (lines 100-218).

| Consumer compilation (source set) | Provider artifact | Flag | Declared at |
| --- | --- | --- | --- |
| `compileKotlinJvm` (jvmMain) | `vektor-core` `jvmJar` | `-Xfriend-paths` | `vektor-build/build.gradle.kts:105-117` |
| `compileKotlinMetadata` (commonMain) | `vektor-core` `allMetadataJar` | `-Xfriend-paths` | `vektor-build/build.gradle.kts:121-133` |
| `compileKotlinJs` (jsMain) | `vektor-core` `compileKotlinJs` output klib | `-Xfriend-modules` | `vektor-build/build.gradle.kts:137-149` |
| `compileKotlinWasmJs` (wasmJsMain) | `vektor-core` `compileKotlinWasmJs` output klib | `-Xfriend-modules` | `vektor-build/build.gradle.kts:152-164` |
| `compileKotlinIosArm64` (iosMain) | `vektor-core` `compileKotlinIosArm64` output klib | `-friend-modules` | `vektor-build/build.gradle.kts:167-179` |
| `compileKotlinIosSimulatorArm64` (iosMain) | `vektor-core` `compileKotlinIosSimulatorArm64` output klib | `-friend-modules` | `vektor-build/build.gradle.kts:182-195` |
| `compileAndroidMain` (androidMain) | `vektor-core` `bundleAndroidMainClassesToCompileJar` output | `-Xfriend-paths` | `vektor-build/build.gradle.kts:205-217` |

`evaluationDependsOn(":vektor-core")` at `vektor-build/build.gradle.kts:19` makes those core tasks resolvable at configuration time.

### 1.4 Task and file-input edges

| Consumer | Provider / input | Kind | Declared at |
| --- | --- | --- | --- |
| `vektor-build` Kotlin compilation, KSP (other than metadata), detekt, sources jars | `kspCommonMainKotlinMetadata` | task dependency | `vektor-build/build.gradle.kts:226-230` |
| root `check` | `spotlessCheck` | task dependency | `build.gradle.kts:221` |
| root `check` | `:vektor-konsist:check` | task dependency | `build.gradle.kts:222` |
| root `check` | `:{vektor-core,vektor-build,vektor-parser,vektor-render,vektor-compose}:apiCheck` | task dependency | `build.gradle.kts:186-193, 223` |
| root `check` | every convention module's `detekt` (and its `detektMain*` tasks) | task dependency | `build.gradle.kts:224-230`, `convention.kmp-library.gradle.kts:182-195` |
| `vektor-konsist` test | source trees of 13 scanned modules; `config/konsist/K-*.txt` | task inputs | `vektor-konsist/build.gradle.kts:15-19, 30-33` |
| `vektor-conformance` test (runtime) | `docs/conformance/svg11/*.toml`; every module's test sources | file-system reads | `vektor-conformance/src/main/kotlin/com/parsleyj/vektor/conformance/CatalogLoader.kt:62`, `CoverageScanner.kt:110` |
| detekt (root, KDoc + complexity) | every `convention.kmp-library` module's `src/*Main` except `vektor-test-support` | source input | `build.gradle.kts:110-130` |
| detekt (per module, Analysis-API) | module compilation classpath | task input | `convention.kmp-library.gradle.kts:138-195` |

## 2. Packages per module

"Public API" means the package contributes declarations to the committed `api/*.api` dumps; visibility was read from the `public`/`internal` modifiers in `*Main` sources and cross-checked against the dumps. Test source sets are not listed.

### vektor-core (`api/vektor-core.klib.api`, `api/jvm/...`)

| Package | Source sets | Description | Surface |
| --- | --- | --- | --- |
| `com.parsleyj.vektor.core` | commonMain | Pipeline facade (`VektorPipeline`), asset/image loading (`loadAssets`, `AssetResolver`, `ImageDecoder`, `ImageRef`), issues, SVG serialization entry (`SvgWriter`), a11y accessors, `CoreKoin` | Public API plus internal Koin container |
| `core.geometry` | commonMain | Geometry value types: `Point`, `Rect`, `Size`, `Length`, `Affine`, `PreserveAspectRatio`, viewBox fit | Public API |
| `core.geometry.internal` | commonMain | Float comparison/math helpers | Internal |
| `core.internal` | commonMain | SVG vocabulary constants (`SvgVocabulary`) | Internal |
| `core.model` | commonMain | Sealed `SvgNode` hierarchy, `SvgDocument`, `NodeId`, `Attribute`, text, gradients, patterns, a11y nodes, pages, view, solidColor, id index | Public API plus internal members |
| `core.paint` | commonMain | `Paint`, `ResolvedPaint`, `Color`, gradient and pattern resolution | Public API plus internal members |
| `core.paint.internal` | commonMain | CSS color parsing, named colors, paint and pattern projection | Internal |
| `core.path` | commonMain | `PathData`, path bounds, length, arc geometry, marker vertices | Public API plus internal members |
| `core.path.internal` | commonMain | Shape geometry builders | Internal |
| `core.projection` | commonMain | `Renderable` model, projection walk/scope/context/mode, `ProjectionCache`, defs epoch, viewport culling, `ExpandUses`, hit test, `SlotSplice`, `ToCanvas` | Public API plus internal members |
| `core.projection.internal` | commonMain | Per-concern projections (shape, image, text, container, clip, mask, filter, marker, effects) | Internal |
| `core.style` | commonMain | `Style` model, property descriptor table, cascade, resolved style, style value types | Public API plus internal members |
| `core.writer.internal` | commonMain | SVG serialization helpers | Internal |

### vektor-build (`api/vektor-build.klib.api`)

| Package | Source sets | Description | Surface |
| --- | --- | --- | --- |
| `com.parsleyj.vektor` | commonMain | `Build` factory object, viewport helpers, edit lenses (`set`, `get`, `append`, `remove`, `replace`) and reorder (`move`, `bringToFront`, …) | Public API |
| `com.parsleyj.vektor.build` | commonMain | DSL scopes (`DocumentScope`, `ContainerScope`, `TextScope`, `GradientScope`, `PathScope`, `StyleScope`, `TransformScope`) and attribute builders; receives KSP-generated twins under `build/generated/ksp` | Public API plus internal members |

### vektor-parser (`api/vektor-parser.klib.api`)

| Package | Source sets | Description | Surface |
| --- | --- | --- | --- |
| `com.parsleyj.vektor` | commonMain | `VektorParser` facade class | Public API |
| `com.parsleyj.vektor.parser` | commonMain | `CssPolicy`, `UnknownPolicy`, `ParseResult`, `unsupportedFeatures`, `ParserKoin` | Public API plus internal container |
| `com.parsleyj.vektor.parser.internal` | commonMain | XML pull cursor, SVG admission, element handlers, coercions, CSS cascade, source map | Internal |

### vektor-render (`api/vektor-render.klib.api`)

| Package | Source sets | Description | Surface |
| --- | --- | --- | --- |
| `com.parsleyj.vektor` | commonMain | `VektorRasterizer` facade, `FontResolver`, `ImageFormat`, `RasterizeResult`, bitmap `encode` extension | Public API plus internal members |
| `com.parsleyj.vektor.render` | commonMain, androidMain, skikoMain | `TreeRenderer`/`SlotPainter`, `PreparedSvg`, canvas drawing, text layout/drawing, effects, masks, brushes, decoders, `DocumentProjectionCache`, `RenderKoin` | Public interfaces plus internal implementation |
| `com.parsleyj.vektor.render.internal` | commonMain (expect), androidMain / skikoMain (actuals) | Platform image-encode hook | Internal |

### vektor-compose (`api/vektor-compose.klib.api`)

| Package | Source sets | Description | Surface |
| --- | --- | --- | --- |
| `com.parsleyj.vektor.compose` | commonMain | `Vektor` composables, `rememberSvgPainter`, `VektorViewState`, slot DSL and host, link/input overlays, pointer handling, observable issues, instrumentation | Public API plus internal implementation |

### vektor-samples (no api dump)

| Package | Source sets | Description | Surface |
| --- | --- | --- | --- |
| `com.parsleyj.vektor.samples` | commonMain, iosMain, jsMain, jvmMain, wasmJsMain, androidMain | Demo app (`App`), catalog, screens, per-demo math and SVG sources, platform entry point (`MainViewController` on iOS) | Mostly internal; `App()` is the shared entry point |
| `com.parsleyj.vektor.samples.slots` | commonMain and platform mains | Slot demos, probes and platform heap readers | Internal |

### vektor-test-support (no api dump)

| Package | Source sets | Description | Surface |
| --- | --- | --- | --- |
| `com.parsleyj.vektor.testsupport` | commonMain | Test fixtures (`svgDoc`), float assertions, `IssueRecorder`, node queries, renderable assertions, `TestColors` | Public (test-only module) |

### vektor-build-ksp (no api dump; build-time only)

| Package | Source sets | Description | Surface |
| --- | --- | --- | --- |
| `com.parsleyj.vektor.buildksp` | `src/main` (JVM) | KSP processor generating the Build DSL twins | Public `BuildTwinsProcessorProvider`; internal processor |

Hosts: `androidApp` (`com.parsleyj.vektor`, `MainActivity`, `src/main`), `desktopApp` (`com.parsleyj.vektor`, `main`, `src/main`), `webApp` (`com.parsleyj.vektor`, `main`, `src/webMain`), `iosApp` (Xcode project using the `Vektor` framework from vektor-samples).

## 3. Invariants

"State" names mutable state only; a class with no mutable fields is marked stateless. Cross-references `§4` point at the mutable-state inventory.

### 3.1 Document model and edits

| Invariant | Owner | Callers | State | Invalidation | Tests | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| A document is an immutable value: every edit returns a new `SvgDocument`, and untouched subtrees stay reference-equal | `SvgDocument` (`vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/model/SvgDocument.kt:29`), edit kernels at 467-668 | `vektor-build` edit/reorder lenses; `SvgParser.applyCssCascade`; `loadAssets` | None mutable; `parentOf`/`childIndexOf` are `PersistentMap`s, `svgIdLazy` is a `Lazy` | No invalidation: a new instance carries the new value | `SvgDocumentTest`, `SvgDocumentBoundsTest`, `SvgReorderTest`, `DataAttributeEditTest` | Structural sharing is the contract the Compose per-slot memo relies on. |
| `parentOf` and `childIndexOf` stay consistent with the tree across set/append/remove/replace/move | same kernels (`SvgDocument.kt:467-668`, `rebuildRoot` at 720) | `SvgEdits.kt`, `SvgReorder.kt` | Persistent maps carried forward or patched per edit | Any structural edit rebuilds the affected ancestor path and patches the indices | `SvgDocumentTest`, `SvgReorderTest` | `moveInternal` detaches then inserts, patching sibling indices (626-668). |
| The SVG-id index is first-occurrence-wins and is carried over only when an edit cannot re-point an id | `SvgIdIndex` (`model/SvgIdIndex.kt:13-58`); stored in `SvgDocument.svgIdLazy` (34) | `nodeIdForSvgId` (493), `getElementById` (81), typed accessors (90-380) | `Lazy<Map<String, NodeId>>`, built once per document | Rebuilt when removed/added id sequences differ; remapped when they match | `SvgIdIndexCarryTest`, `ElementIndexTest` | Duplicated ids are author error; the first in document order wins. |
| Attribute reads/edits are type-checked against the node before touching it | `Attribute.narrow` (`model/Attribute.kt`), used by `setAttrInternal` (467) and `getAttrInternal` (503) | `vektor-build` `set`/`get` (`SvgEdits.kt:29,41,57,73`) | None | n/a | `TypedByIdAccessorsTest`, `SvgNodeTest` | A mismatch throws `IllegalArgumentException`, not `ClassCastException`. |
| DSL construction yields a document with exactly one root and freshly minted node ids, equivalent to handwritten factories | `Build` (`vektor-build/.../Build.kt:105`), scopes in `build/BuildDsl.kt` | `vektor-samples`, `vektor-test-support` fixtures, parser tests | Builder-local mutable scopes (§4) | Scope lists are consumed when `Build.document` runs (`Build.kt:643,657`) | `BuildTest`, `BuildDslParityTest`, `DetachedFragmentBuildersTest`, `BuildSourceGuardTest` | Generated twins come from `BuildTwinsProcessor`. |
| Reorder operations keep sibling order and index arithmetic correct | `SvgReorder.kt:18-73` | Samples/editor code | None | n/a | `SvgReorderTest` | A no-op target returns the same document (line 69-71). |

### 3.2 Parsing and admission

| Invariant | Owner | Callers | State | Invalidation | Tests | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| Parse runs five stages in fixed order: XML scan, tree build, CSS cascade, conditional pruning, document wrap | `SvgParser.parse` (`vektor-parser/.../internal/SvgParser.kt:102-130`) | `VektorParser.parse` (`VektorParser.kt:57`) | Per-call `ParseContext` (§4) | n/a (one context per parse) | `ParseTest`, `CssCascadeStagesTest`, `ConditionalPruneTest`, `SwitchCollapseTest` | Conditional pruning must run after CSS and before `Build.document`. |
| The XML cursor advances monotonically and entity expansion is bounded | `XmlPull` (`XmlPull.kt:59-108`) | `SvgParser`, element handlers | Mutable cursor fields and `expansionBudget` (§4) | n/a (one cursor per parse) | `XmlPullEntityTest`, `SourceMapTest` | Budget is shared by declaration and use to bound amplification. |
| Issues accumulate in emission order; lenient mode returns a partial document, strict mode throws on the first error | `ParseContext` issue buffer, `SvgParser.finalize` (140-151) | `VektorParser.parse`, `VektorRasterizer.rasterizeSvg` | Issue list per parse (§4) | n/a | `ParseTest`, `UnsupportedFeaturesTest` | Strict throw is `IllegalArgumentException` with the first error's location. |
| CSS is resolved at parse time onto node style/transform/geometry; `CssPolicy.None` disables it | `CssCascade.matchAndMerge` (`CssCascade.kt:234`), `SvgParser.applyCssCascade` (180) | `SvgParser.parse` | `StyleCascadeFolder`/`SpecificityAccumulator` scratch objects (§4) | n/a | `CssCascadeStagesTest`, `CssStyleBlockParseTest`, `CssAttributeOperatorSelectorTest` | No selectors survive into `SvgDocument`. |
| `<switch>` and conditional attributes are resolved after cascade and before document construction | `parser/internal/ConditionalProcessing.kt` | `SvgParser.parse` (128) | None | n/a | `ConditionalEvaluatorTest`, `ConditionalPruneTest` | Root failure yields an empty document. |

### 3.3 Projection pipeline and caches

| Invariant | Owner | Callers | State | Invalidation | Tests | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| The canonical stage order is ExpandUses → CascadeStyle → ProjectGeometry, encoded only in `renderTree` | `VektorPipeline.renderTree` (`vektor-core/.../VektorPipeline.kt:79-88`) | Render, Compose, samples | None | n/a | `StageOrderContractTest` | Stages are bound in Koin but their order is not. |
| The subtree memo key is (post-cascade node value, defs epoch, viewport bucket); cached nulls are real entries; capacity is bounded LRU | `ProjectionCache` (`projection/ProjectionCache.kt:44-151`), key at 188 | `BasicShapesProjectGeometry.project` (`ProjectGeometry.kt:189-210`) | `map`, `lock`, `missCount` (§4) | Key change or LRU eviction | `IncrementalProjectionTest`, `DataCacheTest` | Default capacity 16 384 (149); `0` disables. |
| The defs epoch changes whenever a definition node changes, so a value-equal referencing subtree misses; over-invalidation is allowed | `DefsEpoch.kt:46-137` (`computeDefsEpochForDoc`, `DefsEpochAccumulator`) | `ProjectGeometry.invoke` (159) | Accumulator `combined` (§4) | Recomputed per projection call | `DataCacheTest`, `IncrementalProjectionTest`, `PatternPaintSitesTest` | Epoch is a polynomial hash walk of the document. |
| A viewport bucket is a superset of the raw viewport, so culling over-includes and never serves a stale culled null | `ViewportCulling.bucketFor`/`isCulled` (`ViewportCulling.kt:70,92`) | `ProjectGeometry.invoke` (165) and `projectUncached` (222-242) | None | Different bucket = different key | `ViewportCulledProjectionTest` | The accumulated `parentCtm` is used only for the cull test and never stored on a `Renderable`. |
| Reference resolution is cycle-guarded by the visited-id set; clip children bypass memo, cull and effect wraps | `NodeLowering`/`ProjectionScope.lower` (`ProjectionScope.kt:25,105`), `ProjectionMode` | `ClipProjection`, `MaskProjection`, `FilterProjection`, marker expansion | `visited: Set<String>` per call | n/a | `ClipResolutionTest`, `ClipResolutionUnitTest` | Two modes: `Rendered` re-enters the full entry, `ClipSilhouette` re-enters `projectNode` directly. |
| `display:none` prunes the node and its whole subtree before projection | `ProjectGeometry.projectNode` (261-263) | `renderTree` | None | n/a | `DisplayNoneProjectionTest`, `DisplayNoneExpandUsesTest` | Applies only to `SvgStylable`. |
| Every leaf reads a fully resolved style, falling back to SVG initial values if the cascade did not run | `InheritingCascadeStyle` (`style/CascadeStyle.kt:136`), `ResolvedStyle` | `VektorPipeline.renderTree`, leaf projections | None | n/a | `CascadeStyleTest`, `PresentationPropertyCascadeTest`, `ResolvedStyleTest` | Fallback is stage-isolation safety, not the normal path. |
| Hit testing decides point-in-shape by fill rule and clip, in node-local space | `HitTest.kt`, `projection/internal/HitTesting.kt`, `PointInPath.kt` | Compose input targets | None | n/a | `HitTestTest`, `HitTestCoverageTest`, `PointInPathTest` | |

### 3.4 Slot splice

| Invariant | Owner | Callers | State | Invalidation | Tests | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| A replacement slot turns its element into an envelope that keeps the element's clip, mask, opacity, blend and filter, with the marker inside | `spliceSlots` (`projection/SlotSplice.kt:101`), `MarkerInsertion` (141), `rewriteTarget` (210) | `SlotHostState.update` (Compose) | Pass accumulators (§4) | Recomputed per `spliceSlots` call | `SlotSpliceTest`, `SlotsReferenceSpreadTest`, `SlotGeometryTest` | A successful group replacement consumes the subtree instead of inserting into descendants. |
| The replacement box is `pathTightBounds(path) ?: node.bounds`; `elementBoxes` stores that same local box per marker | `SlotSplice.kt:210-315, 539` | `SlotHost` measurement and geometry queries | None | n/a | `SlotSpliceTest` (`replace_uses_geometry_box_without_stroke`, `replace_group_uses_children_geometry_box_without_stroke`), `SlotsReferenceSpreadTest` | Stroke is not added; stored bounds are only the fallback. |
| Group geometry is the union of each child's local rectangle mapped by that child's CTM, empty results dropped; the group's own transform is not applied twice | `geometryBox` (`SlotSplice.kt:539`) | `MarkerInsertion` | None | n/a | `SlotSpliceTest`, `SlotsReferenceSpreadTest` | `ImageLike` contributes `dst`, `TextLike` `localBounds`, `SlotMarker` nothing. |
| Marker paint order, frames and clip chains come from one paint walk | `PaintWalk` (`SlotSplice.kt:474-535`) | `spliceSlots` | `frames`, `paintIndex`, `clipChains`, `chain` (§4) | n/a per call | `SlotPaintOrderTest`, `SlotClipTest` | Result is the immutable `SplicedTree` (`SlotSplice.kt:65`). |
| Unclipped slots lift ancestor clips onto sibling content unless a filter blocks it; masks, opacity and blend never lift | `ClipLifter` (`SlotSplice.kt:328`) | `spliceSlots` | `unliftable` set (§4) | n/a per call | `SlotSpliceTest`, `SlotClipTest` | Blocked markers surface in `SplicedTree.unliftableClips`. |

### 3.5 Assets and images

| Invariant | Owner | Callers | State | Invalidation | Tests | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| Asset loading walks the document in order, resolves each unresolved href once through resolver then decoder, and leaves failures unresolved with one warning each | `loadAssets` (`core/Images.kt:273-372`) | `VektorRasterizer.rasterize` (178), `prepareSvg` (443), Compose prepare | None (local lists) | n/a per call | `ImageAssetsTest`, `PatternImageTileRenderTest`, `ImageRenderTest` | Pattern tiles and feImage primitives are written back through the owning node's lens (355-370). |
| Nested SVG-in-image decoding is recursion-guarded by content hash plus depth 4, and records whether it rasterized an SVG | `SvgAwareImageDecoder` (`vektor-render/.../SvgImageDecoding.kt:40-115`) | `rasterize`, `prepareSvg`, `DefaultImageDecoder` path | `seen` set per decoder chain; `decodedSvg` `@Volatile` (§4) | A new decoder instance per nested level with `seen + hash` (110) | `SvgImageDecodingTest` | Intrinsic size falls back width/height → viewBox → 100×100. |
| An `<image>` reference is `Unresolved` until loaded, and renderers draw only keys they recognize | `ImageRef` (`Images.kt:47-98`), `ComposeCanvasRenderer.drawImage` (`136`) | Projection, renderer | None | The loaded document is a new immutable value | `ImageRenderTest`, `ImageAssetsTest` | Unknown `CustomKey` paints nothing (lenient contract). |
| `AssetResolver` returns nullable bytes from a suspending call; chaining is first non-null | `AssetResolver` (`Images.kt:106-112`), `DataUriAssetResolver` (159) | Render/Compose callers | None | n/a | `ImageAssetsTest` | `data:` URIs decode base64 and percent-encoded forms. |

### 3.6 Rasterization and text

| Invariant | Owner | Callers | State | Invalidation | Tests | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| The whole-document projection cache is keyed by document reference, resolver token and viewport value, with a per-entry font check and bounded LRU | `DocumentProjectionCache` (`vektor-render/.../DocumentProjectionCache.kt:52-178`), key at 167 | `VektorRasterizer.rasterize` (166-182) | `map`, `lock`, `missCount` (§4) | Key mismatch, font-resolver mismatch on font-dependent entries, LRU eviction | `DocumentProjectionCacheTest`, `DocumentProjectionCacheUnitTest` | Default capacity 64 (142); a mutation in place returns the stale entry. |
| Path translation is confined to one draw pass, LRU-bounded, and cached `Path` instances are shared and must not be mutated | `PathTranslator` (`render/PathTranslator.kt:42-65`), allocated in `ComposeCanvasRenderer.draw` (73) | `ComposeCanvasRenderer` draw helpers | `cache` map (§4) | Per-draw lifetime; eviction above capacity | `PathTranslatorTest`, `PathTranslatorCacheTest`, `PathTranslatorConcurrencyTest`, `RendererPerDrawCacheTest` | Never share an instance across renders. |
| The headless text measurer is platform-specific: Skiko shares one lazy measurer, Android returns null and text is skipped with a warning | `platformTextMeasurer` (`render/TextMeasure.kt:21`; skiko actual 8-16; Android actual 9) | `VektorRasterizer.rasterize`, `draw` | Skiko `sharedMeasurer` lazy (§4) | None (process lifetime) | `TextRenderTest`, `TextLayoutTest`, `HeadlessJvmRasterizeTest` | Compose supplies `rememberTextMeasurer()` instead. |
| Font matching walks the declared family list in order: resolver hit, generic keyword, then default; all-miss named runs warn once | `matchFontFamily` (`FontMatching.kt:85`), `parseFontFamilyList` (67), `reportUnresolvedFonts` (111), `FontResolver` (`FontResolver.kt:13`) | Text layout and drawing | `FamilyList` scanner fields (§4) | n/a per call | `FontMatchingTest`, `FontResolverRenderTest`, `FontResolverCompositionTest` | Without a resolver, named entries are skipped until the first generic. |
| In `rasterizeSvg`, parse issues are replayed before render issues and are not double-reported | `VektorRasterizer.rasterizeSvg` (`VektorRasterizer.kt:322-352`) | Public callers | None | n/a | `RasterizeSvgTest` | Parse issues go directly to `onIssue` (338), not through `IssueCollector`. |
| A `Renderable`'s `ctm` is node-local and nested containers accumulate by composition; text bounds are glyph-less estimates | `ComposeCanvasRenderer.draw` (65-117), `projectText` (`ProjectGeometry.kt:450-488`) | Render and Compose draw | None | n/a | `RenderableBoundsTest`, `TextRenderTest` | Core cannot measure glyphs; the renderer owns real text metrics. |
| Bitmap output geometry is derived from size × density minus padding, and an over-large padding warns and draws nothing | `computeOutputGeometry` (`VektorRasterizer.kt:546`), `rasterize` (156-165) | Public rasterize entries | None | n/a | `DensityPaddingRasterizeTest` | |

### 3.7 Compose display, slots and input

| Invariant | Owner | Callers | State | Invalidation | Tests | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| The slot splice is reused only when canvas tree identity, fit, splice request and layers all match; otherwise it is recomputed and published | `SlotHostState.update` (`vektor-compose/.../SlotHost.kt:95-119`) | `SlotHost` layout, template draw | `published`, `declared`, `lastTree`, `lastRequest`, `last` (§4) | Any of the four inputs changes | `SlotRecompositionTest`, `SlotGeometryTest`, `SlotAnimationTest`, `SlotLifecycleTest` | Undeclaring resets `declared` on dispose (152-154). Content-only slot changes do not re-splice the template. |
| Slot hit shapes are memoized per marker and rebuilt when the clip chain or template box changes; entries are retained only for declared markers | `SlotHitShapes` (`SlotInput.kt:63-101`) | `SlotHost` layout | `shapes` map (§4) | Chain/box mismatch in `shapeFor` (72-95); `retain` (98) after declaration changes | `SlotInputTest`, `SlotClipTest`, `SlotDispatchTest` | Under `SlotClipping.None` the shape is the box rectangle. |
| Slot pose prefers explicit geometry over the element default, needs a published frame, and maps box space to screen | `slotPose` (`SlotHost.kt:420`), `VektorViewState.slotBounds`/`slotTransform` (`VektorViewState.kt:67,73`) | `VektorViewState` queries, slot layout | None | Published frame or fit change | `SlotGeometryTest`, `SlotsReferenceSpreadTest` | Missing frame prevents placement. |
| Pointer capture is per pointer id, and the child painted on top receives a change first | `PointerCapture` (`SvgPointer.kt:99-130`), `hitZIndex` (`SlotInput.kt:132`) | `svgPointerInput`, slot/tap boxes | `capturedNodes` map (§4) | Down/up/cancel; capture is released on up/cancel | `PointerCaptureTest`, `PointerDispatchTest`, `PointerConsumptionTest`, `SlotInputTest` | An unconsumed change falls to the box below. |
| The issue sink is snapshot-backed so reading it in composition subscribes to later reports | `SvgIssues` (`SvgIssues.kt:44-62`), `rememberSvgIssues` (75) | `Vektor(onIssue = issues::report)` | `backing` snapshot list (§4) | Appends and `clear` | `SvgIssuesTest`, `RememberSvgIssuesTest` | Outside a snapshot scope it still accumulates but does not drive recomposition. |
| The prepared document is an async `produceState` seeded with the unloaded projection; the font resolver joins the keys only once a load depended on it | `producePreparedSvg` (`PreparedSvgState.kt:46-76`) | `Vektor` | `stamp` remembered `MutableState` (§5) | Document, asset resolver or (conditional) font key changes | `RememberSvgPainterTest`, `RememberSvgPainterCompositionTest`, `PreparedSvgTest` | The unloaded seed is projected on every composition of the function. |

### 3.8 DI containers

| Invariant | Owner | Callers | State | Invalidation | Tests | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| Each processing module owns one isolated Koin container; bindings live only in module declarations and are never resolved across modules | `CoreKoin` (`CoreKoin.kt:69`), `ParserKoin` (`ParserKoin.kt:28`), `RenderKoin` (`RenderKoin.kt:36`) | `VektorPipeline.Default`, `VektorParser.Default`, `VektorRasterizer.Default` | Koin singletons, including the two projection caches (§4) | Process lifetime; no `startKoin` | `CoreModuleGraphTest`, `ParserModuleGraphTest`, `ParserBindingTest`, `RenderModuleGraphTest` | Containers are `internal object`s; Koin never appears in the public API. |

## 4. Mutable state

Every production field-level `var`, mutable collection, lock or cache outside a function body, grouped by owning class. Local `var`s and lambda captures are excluded. `remember`-held state inside composable bodies is excluded by scope (see §5). "Per call" means the instance lives only for one operation.

### vektor-core

| Owner (file:line) | Members (file:line) | Kind | Lifetime |
| --- | --- | --- | --- |
| SVG node id counter (`model/NodeId.kt:9`) | `nodeIdCounter: AtomicLong` | atomic counter | Process-wide; mints `NodeId`s (`NodeId.kt:36`) |
| `SharedFields` (`paint/GradientResolution.kt:259`) | `units`, `gradientTransform`, `spread`, `stops` (260-263) | vars | Per gradient href-chain resolution |
| `GradientChainAccumulator` (`paint/GradientResolution.kt:294`) | `x1`, `y1`, `x2`, `y2`, `cx`, `cy`, `r`, `fx`, `fy`, `fr` (296-307), `shared`, `startIsLinear`, `first` (310-312) | vars + nested accumulator | Per gradient resolution |
| `PatternChainAccumulator` (`paint/PatternResolution.kt:147`) | `tile`, `x`, `y`, `width`, `height`, `patternUnits`, `patternContentUnits`, `patternTransform` (148-155) | vars | Per pattern resolution |
| `MarkerWalkAccumulator` (`path/MarkerVertices.kt:170`) | `vertices` (171), `cx`, `cy` (174-175), `sx`, `sy` (178-179), `subpathStartIndex` (182), `hasPending` (185), `pendingX`, `pendingY`, `pendingInX`, `pendingInY`, `pendingOutX`, `pendingOutY` (186-191) | mutable list + vars | Per marker-vertex walk |
| `BoundsAccumulator` (`path/PathBounds.kt:403`) | `minX`, `minY`, `maxX`, `maxY`, `any` (404-408) | vars | Per bounds walk |
| `FlattenedPath` (`path/PathLength.kt:160`) | `chords` (161), `firstMoveX`, `firstMoveY`, `hasMove` (162-164) | mutable list + vars | Per path-length computation |
| `MiterAccumulator` (`path/internal/ShapeGeometry.kt:205`) | `minX`, `minY`, `maxX`, `maxY` (208-211) | vars | Per miter bounds computation |
| `JoinWalker` (`path/internal/ShapeGeometry.kt:240`) | `cx`, `cy`, `sx`, `sy` (241-244), `prevTangentX`, `prevTangentY`, `hasPrevTangent` (247-249) | vars | Per path join walk |
| `DefsEpochAccumulator` (`projection/DefsEpoch.kt:59`) | `combined` (60) | var | Per document epoch computation |
| `ProjectionCache` (`projection/ProjectionCache.kt:44`) | `map: LinkedHashMap` (62), `lock: SynchronizedObject` (69), `missCount` (72) | cache + lock + counter | Koin `single` in `CoreKoin` (`CoreKoin.kt:38`); process-wide, shared across documents |
| `MarkerInsertion` (`projection/SlotSplice.kt:141`) | `resolved` (145), `elementBoxes` (146), `replace`, `below`, `above`, `topOf` (148-151), `top` (152), `targets`, `consumed` (153-154) | mutable collections | Per `spliceSlots` call |
| `ClipLifter` (`projection/SlotSplice.kt:328`) | `unliftable` (331) | mutable set | Per splice |
| `PaintWalk` (`projection/SlotSplice.kt:474`) | `frames`, `paintIndex`, `clipChains` (478-480), `chain` (482) | mutable maps/list | Per splice |
| `StyleAccumulator` (`style/StyleProps.kt:652`) | 51 `var`s, one per `Style` field (653-703) | vars | Per cascade merge / `<use>` fold; scratch instance |

### vektor-build

| Owner (file:line) | Members (file:line) | Kind | Lifetime |
| --- | --- | --- | --- |
| `DocumentScope` (`build/BuildDsl.kt:39`) | `root` (40) | var | One DSL block |
| `ContainerScope` (`build/BuildDsl.kt:92`) | `children` (93) | mutable list | One DSL block |
| `TextScope` (`build/BuildDsl.kt:132`) | `runs` (133) | mutable list | One DSL block |
| `GradientScope` (`build/BuildDsl.kt:179`) | `stops` (180) | mutable list | One DSL block |
| `PathScope` (`build/PathBuild.kt:33`) | `commands` (34) | mutable list | One DSL block |
| `TransformScope` (`build/TransformBuild.kt:11`) | `current: Affine` (12) | var | One DSL block |
| `StyleScope` (`build/StyleBuild.kt:24`) | `current: Style` (25) | var | One DSL block |

### vektor-parser

| Owner (file:line) | Members (file:line) | Kind | Lifetime |
| --- | --- | --- | --- |
| `CharCursor` (`parser/internal/CharCursor.kt`) | `i` (22) | var | Per parse |
| `SpecificityAccumulator` (`parser/internal/CssCascade.kt:52`) | `ids`, `classes`, `types` (53-55) | vars | Per selector |
| `StyleCascadeFolder` (`parser/internal/CssCascade.kt:315`) | `acc: Style` (316) | var | Per element cascade |
| `SelectorScanner` (`parser/internal/CssStyleSheet.kt:392`) | `pos` (395) | var | Per compound selector |
| `StopStyleAccumulator` (`parser/internal/GradientPatternHandlers.kt:270`) | `color`, `opacity` (271-272) | vars | Per `<stop>` |
| `SolidColorStyleAccumulator` (`parser/internal/GradientPatternHandlers.kt:344`) | `color`, `opacity` (345-346) | vars | Per `<solidColor>` |
| `ParseContext` (`parser/internal/ParseContext.kt:82`) | `issues` (96), `capturedCssRules` (115), `capturedMatchKeys` (116), `cssSourceOrder` (135), `capturedConditionals` (146), `capturedDataAttrs` (147), `capturedSwitchGroups` (148) | mutable collections + var | One per `SvgParser` instance (per document) |
| `XmlPull` (`parser/internal/XmlPull.kt:59`) | `eventReader` (62), `event` (63), `name` (65), `text` (67), `selfClose` (75), `eventOffset` (82), `attrList` (93), `pos` (96), `entities` (98), `doctypeSeen` (100), `expansionBudget` (108) | vars + collections | Per parse |

### vektor-render

| Owner (file:line) | Members (file:line) | Kind | Lifetime |
| --- | --- | --- | --- |
| `DocumentProjectionCache` (`render/DocumentProjectionCache.kt:52`) | `map: LinkedHashMap` (55), `lock: SynchronizedObject` (56), `missCount` (57) | cache + lock + counter | Koin `single` in `RenderKoin` (`RenderKoin.kt:25`); process-wide |
| `FamilyList` (`render/FontMatching.kt:31`) | `quote` (34), `start` (35), `names` (36) | vars + mutable list | Per font-family string |
| `PathTranslator` (`render/PathTranslator.kt:42`) | `cache: LinkedHashMap` (43) | cache | One per draw pass (`ComposeCanvasRenderer.draw:73`) |
| `SvgAwareImageDecoder` (`render/SvgImageDecoding.kt:40`) | `decodedSvg` (`@Volatile`, 52-53) | var | Per decoder chain created for one load |
| `GroupExtent` (`render/TextLayoutHorizontal.kt:137`) | `endX`, `count`, `lastIndex` (140-142) | vars | Per textLength group |
| `PenAccumulator` (`render/TextLayoutHorizontal.kt:228`) | `penX`, `penY` (231-232), `chunks` (233) | vars + mutable list | Per horizontal text layout |
| `VerticalPenAccumulator` (`render/TextLayoutVertical.kt:85`) | `penX`, `penY` (88-89), `chunks` (90) | vars + mutable list | Per vertical text layout |
| `GlyphWalker` (`render/TextPathLayout.kt:160`) | `cursor` (163), `glyphs` (165) | var + mutable list | Per textPath placement |
| `IssueCollector` (`VektorRasterizer.kt:690`) | `collected` (693) | mutable list | Per `rasterize` call |
| process-wide measurer (`skikoMain/render/TextMeasure.skiko.kt:8`) | `sharedMeasurer: TextMeasurer?` (`by lazy`) | lazy singleton | Process-wide on Skiko targets |

### vektor-compose

| Owner (file:line) | Members (file:line) | Kind | Lifetime |
| --- | --- | --- | --- |
| `SlotHostState` (`compose/SlotHost.kt:76`) | `published` (78, `mutableStateOf`), `declared` (82, `mutableStateOf`), `hitShapes` (85), `lastTree` (87), `lastRequest` (88), `last` (89) | snapshot states + memo fields | One per `VektorViewState`/`Vektor` composition |
| `SlotIssueReporter` (`compose/SlotHost.kt:212`) | `reported` (215) | mutable set | Per composition of `Vektor` |
| `SlotHitShapes` (`compose/SlotInput.kt:63`) | `shapes: MutableMap` (64) | cache | Per `SlotHostState` |
| `SvgIssues` (`compose/SvgIssues.kt:44`) | `backing: SnapshotStateList` (45) | snapshot list | Caller-held handle (`rememberSvgIssues`) |
| `VektorInstrumentation` (`compose/VektorInstrumentation.kt:11`) | `templateDraws` (13), `projections` (17), `splices` (21) | counters | Per composition-local instance |
| `VektorViewState` (`compose/VektorViewState.kt:34`) | `viewTransform` (40, `mutableStateOf`), `fit` (43, `mutableStateOf`), `slotHost` (46) | snapshot states + host | Caller-held (`rememberVektorViewState`) |
| `PointerCapture` (`compose/SvgPointer.kt:99`) | `capturedNodes: MutableMap` (100) | mutable map | Per pointer-input node |

### vektor-samples

| Owner (file:line) | Members (file:line) | Kind | Lifetime |
| --- | --- | --- | --- |
| `Counter` (`samples/slots/SlotProbes.kt:24`) | `value` (25) | var | Demo-only; one per composition |
| `FrameStats` (`samples/slots/SlotProbes.kt:45`) | `fps` (46, `mutableIntStateOf`) | snapshot state | Demo-only; one per composition |

### vektor-test-support and vektor-build-ksp

| Owner (file:line) | Members (file:line) | Kind | Lifetime |
| --- | --- | --- | --- |
| `IssueRecorder` (`testsupport/IssueRecorder.kt:28`) | `collected` (28) | mutable list | Test-only |
| `BuildTwinsProcessor` (`buildksp/BuildTwinsProcessor.kt:63`) | `done` (67) | var | One KSP round set |

## 5. Open questions

1. **`remember`-held Compose state is outside the agreed scope (mutable state held outside function bodies).** It nonetheless survives recomposition: `Vektor.kt:280-282` (`flashStarts`, `prevSnapshot`, `nowNanosState`), `PreparedSvgState.kt:52` (`stamp`), `Vektor.kt:240` (`rememberTextMeasurer()`), and the demo states in `vektor-samples`. Should the final map count it as owned mutable state? The current draft lists it only here.
2. **`produceState` replacement semantics.** `producePreparedSvg` (`PreparedSvgState.kt:62-75`) keeps one state across key changes. Reading alone does not establish whether a cancelled load can still assign `value` after cancellation; this needs a runtime characterization (A → B → A with a delayed first A) before any claim is recorded.
3. **Koin singletons as state owners.** `ProjectionCache` and `DocumentProjectionCache` are process-wide singletons inside `CoreKoin`/`RenderKoin`. They are listed under their classes in §4; whether the container itself should also appear as an owner is a bookkeeping choice for the reviewer.
4. **`webApp/src/webMain`** holds the browser `main`, but no Gradle configuration names a `webMain` source set (`webApp/build.gradle.kts` only declares `commonMain` dependencies and the `js`/`wasmJs` targets). Whether that file is compiled is not determinable from the build scripts.
5. **`skikoMain`** is a custom intermediate source set (`vektor-render/build.gradle.kts:34-44`) whose files end in `Main`; §2 and §4 treat it as a main source set. Confirm that is the intended reading.
6. **Scratch accumulators.** Many §4 entries (`StyleAccumulator`, the pen walks, `MarkerInsertion`, …) are per-call scratch objects whose mutability never escapes one operation. They are listed for completeness; the reviewer may want a separate "confined scratch" category from genuinely shared state (caches, snapshot states, counters).
7. **`SvgAwareImageDecoder.decodedSvg`** is read after decoding to decide cache font dependence (`VektorRasterizer.kt:180`); it is the only `@Volatile` field in the render path. Whether that is sufficient under concurrent loads is a concurrency question, not settled here.
8. **Samples and test-support modules** are included in §2/§4 because they declare main source sets; they are not shipped libraries. The reviewer may choose to drop them.
9. **`vektor-conformance` and `vektor-konsist`** are JVM-only tooling modules with no `*Main/kotlin` library packages; they appear only in §1.4. Confirm that is acceptable for §2.
