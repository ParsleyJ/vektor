# VeKTor Architecture

How an SVG string becomes pixels, which module owns each stage, and the
cross-cutting mechanisms you must know before modifying the library. Read this
first; then [`docs/adding-a-feature.md`](docs/adding-a-feature.md) for the
change-by-change recipe and [`docs/testing-map.md`](docs/testing-map.md) for
which test suite guards what.

## Modules

A strict layered DAG — each module depends only on the ones above it. No cycles.

```
vektor-core      the heart: document model, geometry, paint/style, projection
   ↑
vektor-build     construction + edit DSL (Build, document{}, edit lenses)
   ↑
vektor-parser    SVG text → SvgDocument (CSS cascade, conditional processing)
   ↑
vektor-render    projection cache + rasterization (Compose canvas / Skiko / Android)
   ↑
vektor-compose   @Composable Vektor(...), SvgPainter, slot dispatch
   ↑
vektor-samples   the shared demo App() — one Compose app, all targets
   ↑
androidApp / desktopApp / webApp     thin platform hosts for App()
```

Supporting pieces:

- **`vektor-conformance`** — JVM tooling for requirement-to-test traceability.
- **`vektor-konsist`** — JVM tests enforcing code structure and module boundaries.
- **`vektor-test-support`** — cross-module test helpers: the `svgDoc { … }` fixture DSL (`SvgDocFixtures.kt`,
  prefer it over hand-rolling `Build.document { svg { … } }`),
  `IssueRecorder`, `NodeQueries`, the float/renderable assertions, and
  `TestColors`. Not published, excluded from quality gates.
- **`build-logic`** (included build) — the `convention.kmp-library` convention
  plugin declaring the common KMP target set, plus `build-twins-ksp`, the
  build-time KSP processor generating the build DSL twins; `:vektor-build`
  consumes it via a `ksp(...)` coordinate substituted by the included build.
- **`iosApp/`** is *deliberately not a Gradle module*: a plain Xcode project
  that links `:vektor-samples`'s framework (baseName `Vektor`) via the
  `:vektor-samples:embedAndSignAppleFrameworkForXcode` task in a Run Script
  build phase. Swift does `import Vektor` and calls
  `MainViewControllerKt.MainViewController()`. Note each library module also
  sets its own framework baseName (`VektorCore`, `VektorParser`, …) — the one
  Xcode consumes is `Vektor`.

### Package convention (ADR-0001)

Every module puts its **public entry points** at the short root package
`com.parsleyj.vektor` (so `VektorParser`, `VektorRasterizer`, `Build` are one import away),
**module-level API** at `com.parsleyj.vektor.<module>.*`, and **private
implementation** in per-area `internal` packages. Inside these, ADR-0035 groups
pure rules and use cases in `domain`, caller adapters in `inbound`, I/O and
platform adapters in `outbound`, and Koin wiring in `di`. Dependencies point
inward: inbound → domain ← outbound. The Gradle module
name (`vektor-build`, `vektor-parser`, …) intentionally does not match the
short-root package — when grepping, search by symbol, not by module-name-derived
package.

| Module | Current internal role packages |
|---|---|
| `vektor-core` | `core.internal.{domain,outbound,di}`; area internals: `geometry`, `model`, `path`, `style` and `projection` use `domain`; `paint` uses `domain` and `inbound`; `writer` uses `inbound`; `projection` also uses `outbound` on web |
| `vektor-build` | `build.internal.inbound` |
| `vektor-parser` | `parser.internal.{domain,inbound,di}` |
| `vektor-render` | `render.internal.{domain,inbound,outbound,di}` |
| `vektor-compose` | `compose.internal.{domain,inbound}` |

## The pipeline: SVG string → pixels

```
  SVG text
     │  VektorParser.parse()                 vektor-parser
     ▼
  SvgDocument  (immutable model)             see §2
     │  VektorPipeline.renderTree()          vektor-core
     ▼
  List<Renderable>  (render tree)            see §3
     │  VektorPipeline.toCanvas(tree, fit)
     ▼
  ComposeCanvasRenderer → pixels / PNG       vektor-render
     │
     ▼
  @Composable Vektor(...) / SvgPainter       vektor-compose
```

### 1. Parse — `vektor-parser`

Entry: `suspend fun parse(...)` of class `VektorParser` (called as
`VektorParser.parse(...)` through its `Default` companion) in
`vektor-parser/src/commonMain/kotlin/com/parsleyj/vektor/VektorParser.kt`. Returns
`ParseResult(doc, issues)`.

Internals live in `com.parsleyj.vektor.parser.internal.inbound.svg` (one inbound
adapter, ADR-0035) and its subpackages `xml`, `css`, `handlers` and `coercion`; the
passes over the parsed model are in `com.parsleyj.vektor.parser.internal.domain`:

- `SvgParser.kt` (root) — pull-parser loop and dispatch.
- `handlers/ElementHandlers.kt` — the element-dispatch *table* only (`ElementHandler`,
  `elementHandlers`). The `parse*` bodies live in per-family siblings:
  `ContainerHandlers.kt`, `ShapeHandlers.kt`, `TextHandlers.kt`,
  `DefinitionalHandlers.kt`, `ReferenceHandlers.kt`,
  `GradientPatternHandlers.kt`, `MetadataHandlers.kt`, and the
  `Filter*Handlers.kt` set.
- `coercion/*Coercion.kt` (`NumberCoercion.kt`, `PaintCoercion.kt`,
  `FontCoercion.kt`, …) — string → typed value parsers (`parseSvgPaint`,
  `parseSvgLength`, …), grouped by attribute domain.
- `css/CssStyleSheet.kt` / `CssSelectorModel.kt` / `CssCascade.kt` — the `<style>`
  selector cascade (ADR-0011), split into stylesheet+selector parsing,
  the selector model, and specificity/matching/merge respectively; the
  node-level and `filter:`-function property paths sit in
  `CssNodeLevelProperties.kt` and `CssFilterFunctions.kt`. Resolved **at parse
  time**: winning declarations merge into each node's `Style` / `transform` /
  geometry, and *no selectors survive into the model*.
- Conditional processing (`<switch>`, `requiredFeatures`, `systemLanguage`) also
  prunes at parse time (ADR-0012; `ConditionalProcessing.kt` in the domain package).
- `handlers/ParseContext.kt` — the parser's mutable state (viewport stack, issue list,
  CSS rules, conditional attrs) threaded through every handler.

The parser constructs nodes through `vektor-build`'s `Build` — that is why
parser depends on build.

### 2. The [document model](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/model/)

`SvgDocument` (immutable; lazy `elementsById` index for `href`/`id` lookup) holds
a tree of `SvgNode` — a sealed hierarchy (`SvgStylable` / `SvgGraphic` /
`SvgContainer` → leaf data classes like `SvgRect`, `SvgPath`, `SvgLinearGradient`).
Key files: `SvgDocument.kt`, `SvgNode.kt`, `Shapes.kt`, `Text.kt`,
`Gradients.kt`, `Patterns.kt`.

All leaf constructors are `internal` — you *cannot* `SvgRect(...)` directly;
construction goes through `Build` (see the friend-path seam below). Each node
type exposes typed attribute **lenses** (`SvgCircle.R`, `SvgRect.Width`, …) used
by the pure edit API (`doc.set/get/append/remove/replace` in `vektor-build`'s
`SvgEdits.kt`, plus `doc.move` and its reorder wrappers in `SvgReorder.kt`,
backed by the `internal` copy kernels in `model/internal/domain/`:
`DocumentAttributeEdits.kt` and `DocumentEdits.kt`).

### 3. [Projection](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/projection/)

Paths in this section are relative to [core](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/)
unless marked otherwise. Within a group of sibling files, only the first
path includes the directory.

Entry: `VektorPipeline.renderTree(document, ...)` in `VektorPipeline.kt` (class
`VektorPipeline`, called through its `Default` companion or an injected
instance). `pipeline.intrinsicBounds(document)` measures that same instance's
projected content in viewBox space, without slots or viewport culling. The
engine is `BasicShapesProjectGeometry` in
`projection/internal/domain/ProjectGeometry.kt`, which owns only the *walk*: the
memo cache, the recursion, and the node-type dispatch. Every per-concern
lowering was split out into stateless collaborators that take a
`ProjectionScope` (the `ctx` + `parentCtm` + `visited` + recursion back-edge
bundle, `projection/internal/domain/ProjectionScope.kt`): the file-level
`projectText` in `projection/internal/domain/ProjectGeometry.kt` and the
siblings in `projection/internal/domain/`: `ShapeProjection.kt` (the seven shape
leaves), `ImageProjection.kt`, `ContainerProjection.kt`, `EffectWrapping.kt`
(the clip/filter/mask/marker wrap tail) and `TransformPivot.kt`. The
memo-key/cull machinery lives in `projection/internal/domain/DefsEpoch.kt` and
`projection/internal/domain/ViewportCulling.kt`. Every collaborator that needs
to re-enter the walk (clip-path children, mask children, `feImage` fragments,
`<marker>` bodies) does so through the single seam `ProjectionScope.lower`
rather than holding a reference to the projector — see its KDoc for the
Rendered-vs-ClipSilhouette rule. Together they:

- resolve CTMs and the style cascade to concrete values,
- expand `<use>` (`projection/internal/domain/ExpandUses.kt`) and synthesize
  `<marker>` instances (ADR-0016),
- resolve paints — one owner, `PaintProjection` in
  `paint/internal/domain/PaintProjection.kt`: `projectPaint(paint, currentColor, …)` is
  the single entry point (`projectFill` / `projectStroke` are its style-driven
  façades), and `url(#id)` server lookup — gradients/patterns/`solidColor` — plus
  the `<paint>` fallback grammar are file-private helpers beneath it,
- flatten text to positioned runs (`projection/internal/domain/TextFlattening.kt`,
  incl. `<textPath>` arc-length placement, ADR-0015),
- project filters / clips / masks
  (`projection/internal/domain/{Filter,Clip,Mask}Projection.kt`, ADR-0014; the
  filter side is itself split into `FilterProjection.kt` — the entry object and
  its region/padding policy — plus `FilterGraphBuilder.kt`,
  `FilterPrimitiveLowering.kt`, `FilterRegion.kt` and
  `FilterTransferTables.kt`).

Output: `List<Renderable>` — the second sealed hierarchy to learn. The root
interface and `withCtm` live in `projection/Renderable.kt`; the variants are in
sibling files: `PathLike` / `Container` / `ImageLike` in
`ShapeRenderables.kt`, `TextLike` in `TextRenderables.kt`, `SlotMarker` in
`SlotRenderables.kt`, the clip/mask definitions in `ClipAndMask.kt`, and the
effect specs (`RenderEffectSpec`, `FilterGraphSpec`) in `FilterSpec.kt`. This is
the resolved "render command" form: no ids, no inheritance, no document lookups
left.

Pointer hit testing is `hitTest` / `hitTestAll` in `projection/HitTest.kt`
(ADR-0032): it walks the same tree in reverse z-order and reports the leaf's
`NodeId`.

Every call site that walks this tree (slot/link collection, the debug
overlay, mask-content-aware effect scanning, …) shares one traversal seam —
`walk` / `anyNode` / `forEachNode` in `projection/Renderable.kt`
— instead of hand-rolling the recursion per site.

`projection/internal/domain/ToCanvas.kt` applies the viewport fit (`viewBox` ×
`preserveAspectRatio`) as one affine. Projection results are cached
(`projection/internal/domain/ProjectionCache.kt` in core;
`internal/outbound/DocumentProjectionBindings.kt` / `PreparedSvg.kt` in
[render](vektor-render/src/commonMain/kotlin/com/parsleyj/vektor/render/)).

### 4. Rasterize / draw — `vektor-render`

Entries are methods of `VektorRasterizer` (`VektorRasterizer.kt`, at the short
root): `rasterize(...)` / `rasterizeToPng(...)`, `rasterizeSvg(...)`
(parse+rasterize folded), all suspend. Preparation runs through two
synchronous use cases in `render/internal/domain`. `rasterize` alone first
calls `ReuseProjection`, which looks the tree up in the document projection
cache and reports dropped effects on a hit. `rasterize` and `prepareSvg(...)`
share `ProjectDocument`, which calls `renderTree` on the loaded (or, for
`prepareSvgUnloaded`, unloaded) document, stores the tree on a `rasterize`
miss and reports dropped effects.
Assets load in between through the public `loadAssets`. A resolver or decoder
that throws leaves its image out with a warning. `rasterize` then stores no
tree, so the next call loads again; `LoadFailures` in `render/internal/outbound`
tells it so. `prepareSvg` wraps the result in `render/PreparedSvg.kt` for reuse.

Drawing: `PreparedSvg.draw` / `PreparedSvg.drawCanvasTree` → the injected `TreeRenderer`
(`render/internal/outbound/ComposeCanvasRenderer.kt`) walks the
`Renderable` tree onto a Compose `DrawScope`. Platform-specific pieces are
expect/actual in `render/internal/outbound`: effects (`RenderWithEffect.*`),
masks (`RenderWithMask.*`), gradient/pattern brushes (`GradientBrush.*`,
`PatternBrush.*`), image decoding (`ImageDecoding.*`), text measurement
(`TextMeasure.*`), PNG encoding (`EncodeImage.*`), dropped-effect reports
(`EffectDegradation.*`).

**The `skikoMain` source set** is this module's one custom KMP wrinkle: an
intermediate source set grouping every Skiko-backed target (JVM, JS, WasmJs,
iOS) so Skiko `actual`s are written once; Android alone has its own `actual`s
under `androidMain` (native `Bitmap`, avoiding a Bitmap↔Skia round-trip).
`skikoMain` is declared as a template group inside
`applyDefaultHierarchyTemplate { … }` rather than as hand-wired `dependsOn`
edges — this is load-bearing: under Kotlin 2.4.0 / Compose-MP 1.11.1,
customizing the source-set graph any other way stops the default hierarchy
template from being applied, which orphans `iosMain` from
`iosArm64Main`/`iosSimulatorArm64Main`. **Re-check this block on every Kotlin or
Compose-MP bump** — a newer toolchain may make the explicit template redundant.
The wrinkle is deliberately module-local: keep it out of the convention plugin.

> ⚠️ Known parity gap: the Android effect path
> (`RenderWithEffect.android.kt`) is still largely TODO stubs that render
> unfiltered (see `docs/filters.md`). Do not assume Android matches the
> Skiko output for filters.

### 5. Compose — `vektor-compose`

`@Composable Vektor(...)` (`Vektor.kt`), `rememberSvgPainter`
(`SvgPainter.kt`), slots (`Slot.kt`; `SlotBox.kt`, `SlotHost.kt` and `SlotInput.kt` under
`internal/inbound/`), issue surfacing (`SvgIssues.kt`), the debug overlay (`DebugOverlay.kt`; its
drawing in `internal/inbound/DebugOverlay.kt`). Opt-in pointer dispatch (`onPointerEvent`, event
types in `SvgPointer.kt`, dispatch in `internal/inbound/SvgPointer.kt`, ADR-0033) converts pointer
input to document space and hit-tests the same `prepared.tree`.

## Cross-cutting mechanisms

Things that appear everywhere and must be learned once:

- **[`NodeId`](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/model/NodeId.kt)** — a `value class` over `Long`, minted
  from an atomic counter. Nodes are addressed by `NodeId` internally;
  SVG-`id`-string lookup goes through the document's lazy `elementsById`.
- **Immutable document + `Build` + friend paths** — all mutation is
  copy-on-write through edit lenses; `vektor-build/build.gradle.kts` wires
  per-target *friend-path compiler flags* so `vektor-build` may call
  `vektor-core` `internal` symbols (node constructors, edit kernels) without
  widening them to `public`. Flags differ per target: `-Xfriend-paths` (JVM /
  Android jar), `-Xfriend-modules` (JS / WasmJs klib), `-friend-modules`
  (Native klib); paths are pre-resolved to `String`s for configuration-cache
  compatibility. A benign `w: libraries in -friend-modules not included in
  -library` warning on Native targets is expected. If you add a module that
  needs the same reach into core, copy this seam — do not make core internals
  public.
- **The issue channel** (`core/Issues.kt`) — `SvgIssue` + `IssueSink`: parse
  and render report recoverable problems as data (never exceptions), surfaced
  via `ParseResult.issues` and Compose's `SvgIssues.kt`.
- **Two sealed hierarchies** — the document model (`SvgNode` tree) and the
  render tree (`Renderable`). Projection is the total function between them.
  House rule: exhaustive `when` with no `else`, so adding a subtype breaks
  every branch site at compile time — that is intentional.
- **Per-module Koin isolation (ADR-0002)** — each module owns a private
  `internal` Koin container (`CoreKoin`, `ParserKoin`, `RenderKoin`) in its
  `<area>.internal.di` role package (ADR-0035); nothing
  resolves across module boundaries and Koin never appears in public API.
  Parser, core and render each expose one public class (`VektorParser`,
  `VektorPipeline`, `VektorRasterizer`) with constructor-injected
  collaborators, and tests pass Mokkery mocks (ADR-0030).
- **The build DSL uses context parameters** (`context(scope: XScope)`), not
  extension receivers (ADR-0003). Every container builder has a "detached twin"
  on `Build` that returns the node un-appended, for use as edit payloads.

## Where does X live?

| Concern | Files |
|---|---|
| Element parsing | [ElementHandlers.kt](vektor-parser/src/commonMain/kotlin/com/parsleyj/vektor/parser/internal/inbound/svg/handlers/ElementHandlers.kt) (dispatch table) + the per-family `*Handlers.kt` siblings (the `parse*` bodies) |
| Attribute string → typed value | [Parser coercion](vektor-parser/src/commonMain/kotlin/com/parsleyj/vektor/parser/internal/inbound/svg/coercion/): `*Coercion.kt` (by domain: number, paint, font, text, clip, …) |
| CSS cascade | [Parser CSS](vektor-parser/src/commonMain/kotlin/com/parsleyj/vektor/parser/internal/inbound/svg/css/): `CssStyleSheet.kt` (stylesheet + selector parsing), `CssSelectorModel.kt`, `MediaConditions.kt` (`@media` and `<style media>`), `CssCascade.kt` (specificity, matching, merge) (ADR-0011) |
| Node types & lenses | [Model](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/model/) (`SvgNode.kt`, `Shapes.kt`, …) |
| Style values & cascade semantics | [Style](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/style/) (`Style.kt`; the cascade is `internal/domain/CascadeStyle.kt`) |
| Paint resolution (gradients, patterns, fallback) | [PaintProjection.kt](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/paint/internal/domain/PaintProjection.kt) — entry point `PaintProjection.projectPaint(…)`. See also `GradientResolution.kt` and `PatternResolution.kt`. |
| Path math | [Path](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/path/) (`PathData.kt`, `ArcGeometry.kt`, `PathLength.kt`) |
| Projection engine | [ProjectGeometry.kt](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/projection/internal/domain/ProjectGeometry.kt) (the walk and `projectText`) + [projection internals](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/projection/internal/domain/) (`ShapeProjection.kt`, `ImageProjection.kt`, `ContainerProjection.kt`, `EffectWrapping.kt`) |
| Projection memo key & viewport cull | [ProjectionCache.kt](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/projection/internal/domain/ProjectionCache.kt), `DefsEpoch.kt`, `ViewportCulling.kt` |
| Filters / clip / mask projection | [Projection internals](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/projection/internal/domain/) |
| Text layout & flattening | [TextFlattening.kt](vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/projection/internal/domain/TextFlattening.kt) and [renderer](vektor-render/src/commonMain/kotlin/com/parsleyj/vektor/render/internal/outbound/) (`TextLayoutHorizontal.kt`, `TextLayoutVertical.kt`, `TextPathLayout.kt`) |
| Drawing to canvas | [ComposeCanvasRenderer.kt](vektor-render/src/commonMain/kotlin/com/parsleyj/vektor/render/internal/outbound/ComposeCanvasRenderer.kt) |
| Platform effects / brushes / encode | `vektor-render/src/{skikoMain,androidMain}/` |
| Compose integration & slots | [Compose](vektor-compose/src/commonMain/kotlin/com/parsleyj/vektor/compose/) |
| Construction & edit DSL | [Build.kt](vektor-build/src/commonMain/kotlin/com/parsleyj/vektor/Build.kt), [SvgEdits.kt](vektor-build/src/commonMain/kotlin/com/parsleyj/vektor/SvgEdits.kt) |
| Demo catalog | [Catalog.kt](vektor-samples/src/commonMain/kotlin/com/parsleyj/vektor/samples/Catalog.kt) (run via `./gradlew :desktopApp:run`) |

## API surface & gates

- **`explicitApi()` (strict) is on** for every module applying
  `convention.kmp-library` — `:vektor-core`, `:vektor-build`, `:vektor-parser`,
  `:vektor-render`, `:vektor-compose`, `:vektor-samples`,
  `:vektor-test-support`. The compiler rejects any main-source declaration
  without an explicit visibility modifier, and any public function/property
  without an explicit return type. **Convention: write `public`.**
  The earlier house style of leaving intentionally-public declarations
  unmarked is repealed — an unmarked declaration is now a compile error, so
  `public` is a deliberate signature, and `internal` is what implementation
  detail must say. Test source sets are unaffected.
- **Binary-compatibility validator** — the five library modules
  (`:vektor-core`, `:vektor-build`, `:vektor-parser`, `:vektor-render`,
  `:vektor-compose`) each commit their public ABI under `<module>/api/`:
  `jvm/<module>.api` (JVM ABI) and `<module>.klib.api` (the merged
  Kotlin/Native + JS/Wasm klib ABI). `./gradlew apiCheck` fails when the
  compiled surface drifts from the dump and runs as part of `check`;
  `./gradlew apiDump` regenerates the dumps, and the regenerated files are
  committed with the change that caused them. An added or removed public
  declaration is therefore a reviewable line in the diff, not an invisible
  side effect. `:vektor-samples` and `:vektor-test-support` are not published
  and carry no dump — they get the compiler gate but not the ABI gate.
  Known gap: the AGP `androidLibrary` target is not picked up by
  binary-compatibility-validator 0.18.0, so the Android ABI is covered only
  indirectly (via the shared `commonMain` surface in the JVM and klib dumps).
- The layout side of the surface is still governed by the ADR-0001 package
  convention (public entry points at the short root, implementation in the
  nested module package, private implementation in `.internal`), plus the
  **detekt gate**: every public symbol in library/samples modules must have
  KDoc, and a size/complexity ratchet (existing debt grandfathered in
  `config/detekt/baseline.xml`) stops new oversized units (`./gradlew detekt`).
- Formatting: spotless + ktlint (`./gradlew spotlessApply`). ktlint's official
  style has no redundant-visibility rule, so explicit `public` and the
  formatter coexist without configuration.
- Full verification: `./gradlew check` — see
  [`docs/testing-map.md`](docs/testing-map.md) for what runs and which suite
  guards which kind of change.

## Decision log

Design decisions are recorded as ADRs in [`docs/adr/`](docs/adr/) and
summarized per-feature in [`CONTEXT.md`](CONTEXT.md), the domain
glossary. When code contradicts an ADR, the ADR wins until superseded — update
it explicitly rather than drifting.
