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

- **`vektor-test-support`** — cross-module test helpers (Koin overrides,
  `TestColors`). Not published, excluded from quality gates.
- **`build-logic`** (included build) — one convention plugin,
  `convention.kmp-library`, declaring the common KMP target set.
- **`iosApp/`** is *deliberately not a Gradle module*: a plain Xcode project
  that links `:vektor-samples`'s framework (baseName `Vektor`) via the
  `:vektor-samples:embedAndSignAppleFrameworkForXcode` task in a Run Script
  build phase. Swift does `import Vektor` and calls
  `MainViewControllerKt.MainViewController()`. Note each library module also
  sets its own framework baseName (`VektorCore`, `VektorParser`, …) — the one
  Xcode consumes is `Vektor`.

### Package convention (ADR-0001)

Every module puts its **public entry points** at the short root package
`com.parsleyj.vektor` (so `parse`, `rasterize`, `Build` are one import away),
**module-level API** at `com.parsleyj.vektor.<module>.*`, and **private
implementation** in `com.parsleyj.vektor.<module>.internal`. The Gradle module
name (`vektor-build`, `vektor-parser`, …) intentionally does not match the
short-root package — when grepping, search by symbol, not by module-name-derived
package.

## The pipeline: SVG string → pixels

```
  SVG text
     │  parse()                              vektor-parser
     ▼
  SvgDocument  (immutable model)             vektor-core/model
     │  renderTree()                         vektor-core/projection
     ▼
  List<Renderable>  (render tree)            vektor-core/projection
     │  toCanvas(fit)
     ▼
  ComposeCanvasRenderer → pixels / PNG       vektor-render
     │
     ▼
  @Composable Vektor(...) / SvgPainter       vektor-compose
```

### 1. Parse — `vektor-parser`

Entry: `suspend fun parse(...)` in
`vektor-parser/src/commonMain/kotlin/com/parsleyj/vektor/Parse.kt`. Returns
`ParseResult(doc, issues)`.

Internals live in `com.parsleyj.vektor.parser.internal`:

- `SvgParser.kt` — pull-parser loop and dispatch.
- `ElementHandlers.kt` — one `parse*` handler per SVG element.
- `*Coercion.kt` (ten domain files: `NumberCoercion.kt`, `PaintCoercion.kt`,
  `FontCoercion.kt`, …) — string → typed value parsers (`parseSvgPaint`,
  `parseSvgLength`, …), grouped by attribute domain (#269).
- `CssStyleSheet.kt` — the `<style>` selector cascade (ADR-0011). Resolved **at
  parse time**: winning declarations merge into each node's `Style` /
  `transform` / geometry, and *no selectors survive into the model*.
- Conditional processing (`<switch>`, `requiredFeatures`, `systemLanguage`) also
  prunes at parse time (ADR-0012).
- `ParseContext.kt` — the parser's mutable state (viewport stack, issue list,
  CSS rules, pending conditionals) threaded through every handler.

The parser constructs nodes through `vektor-build`'s `Build` — that is why
parser depends on build.

### 2. The document model — `vektor-core/model`

`SvgDocument` (immutable; lazy `elementsById` index for `href`/`id` lookup) holds
a tree of `SvgNode` — a sealed hierarchy (`SvgStylable` / `SvgGraphic` /
`SvgContainer` → leaf data classes like `SvgRect`, `SvgPath`, `SvgLinearGradient`).
Key files: `SvgDocument.kt`, `SvgNode.kt`, `Shapes.kt`, `Text.kt`,
`Gradients.kt`, `Patterns.kt`.

All leaf constructors are `internal` — you *cannot* `SvgRect(...)` directly;
construction goes through `Build` (see the friend-path seam below). Each node
type exposes typed attribute **lenses** (`SvgCircle.R`, `SvgRect.Width`, …) used
by the pure edit API (`doc.set/get/append/remove/replace` in `vektor-build`'s
`SvgEdits.kt`, backed by `internal` copy kernels in `SvgDocument.kt`).

### 3. Projection — `vektor-core/projection`

Entry: `SvgDocument.renderTree(...)` in `projection/RenderTree.kt`. The engine is
`BasicShapesProjectGeometry` in `projection/ProjectGeometry.kt` (the largest and
densest file in core — see the audit epic). It:

- resolves CTMs and the style cascade to concrete values,
- expands `<use>` (`ExpandUses.kt`) and synthesizes `<marker>` instances
  (ADR-0016),
- resolves paints — one owner, `PaintProjection` in
  `paint/internal/PaintProjection.kt`: `resolvePaint(paint, currentColor, …)` is
  the single entry point (`resolveFill` / `resolveStroke` are its style-driven
  façades), and `url(#id)` server lookup — gradients/patterns/`solidColor` — plus
  the `<paint>` fallback grammar are file-private helpers beneath it,
- flattens text to positioned runs (`projection/internal/TextFlattening.kt`,
  incl. `<textPath>` arc-length placement, ADR-0015),
- projects filters / clips / masks
  (`projection/internal/{Filter,Clip,Mask}Projection.kt`, ADR-0014).

Output: `List<Renderable>` — the second sealed hierarchy to learn
(`projection/Renderable.kt`): `PathLike`, `Container`, `TextLike`, `ImageLike`,
plus effect specs (`RenderEffectSpec`, `FilterGraphSpec`). This is the
resolved "render command" form: no ids, no inheritance, no document lookups left.

`projection/ToCanvas.kt` applies the viewport fit (`viewBox` ×
`preserveAspectRatio`) as one affine. Projection results are cached
(`ProjectionCache.kt` in core; `DocumentProjectionCache.kt` / `PreparedSvg.kt`
in render).

### 4. Rasterize / draw — `vektor-render`

Entries at the short root: `rasterize(...)` / `rasterizeToPng(...)`
(`Rasterize.kt`), `rasterizeSvg(...)` (parse+rasterize folded), all suspend.
`render/PreparedSvg.kt` loads assets, calls `renderTree`, and wraps the result
for reuse.

Drawing: `render/SvgRenderer.kt` → `render/ComposeCanvasRenderer.kt` walks the
`Renderable` tree onto a Compose `DrawScope`. Platform-specific pieces are
expect/actual: effects (`RenderWithEffect.*`), masks (`RenderWithMask.*`),
gradient/pattern brushes, text measurement (`TextMeasure.*`), PNG encoding
(`internal/EncodeImage.*`).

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
> unfiltered (tracked in issues #197–#204). Do not assume Android matches the
> Skiko output for filters.

### 5. Compose — `vektor-compose`

`@Composable Vektor(...)` (`Vektor.kt`), `rememberSvgPainter`
(`SvgPainter.kt`), slot dispatch (`Slot.kt`, `SlotBox.kt`), issue surfacing
(`SvgIssues.kt`), `DebugOverlay.kt`.

## Cross-cutting mechanisms

Things that appear everywhere and must be learned once:

- **`NodeId`** (`core/model/NodeId.kt`) — a `value class` over `Long`, minted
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
  `internal` Koin container (`CoreKoin`, `ParserKoin`, `RenderKoin`); nothing
  resolves across module boundaries and Koin never appears in public API.
  Tests swap bindings via `vektor-test-support`.
- **The build DSL uses context parameters** (`context(scope: XScope)`), not
  extension receivers (ADR-0003). Every container builder has a "detached twin"
  on `Build` that returns the node un-appended, for use as edit payloads.

## Where does X live?

| Concern | Files |
|---|---|
| Element parsing | `vektor-parser/.../parser/internal/ElementHandlers.kt` |
| Attribute string → typed value | `vektor-parser/.../parser/internal/*Coercion.kt` (by domain: number, paint, font, text, clip, …) |
| CSS cascade | `vektor-parser/.../parser/internal/CssStyleSheet.kt` (ADR-0011) |
| Node types & lenses | `vektor-core/.../core/model/` (`SvgNode.kt`, `Shapes.kt`, …) |
| Style values & cascade semantics | `vektor-core/.../core/style/` (`Style.kt`, `CascadeStyle.kt`) |
| Paint resolution (gradients, patterns, fallback) | `vektor-core/.../core/paint/internal/PaintProjection.kt` — the one owner; entry point `PaintProjection.resolvePaint(…)`. Per-server-type lowering it calls: `paint/GradientResolution.kt`, `paint/PatternResolution.kt` (+ `internal/PatternProjection.kt`) |
| Path math | `vektor-core/.../core/path/` (`PathData.kt`, `ArcGeometry.kt`, `PathLength.kt`) |
| Projection engine | `vektor-core/.../core/projection/ProjectGeometry.kt` |
| Filters / clip / mask projection | `vektor-core/.../core/projection/internal/` |
| Text layout & flattening | `vektor-core/.../projection/internal/TextFlattening.kt`, `vektor-render/.../render/TextLayout.kt` |
| Drawing to canvas | `vektor-render/.../render/ComposeCanvasRenderer.kt` |
| Platform effects / brushes / encode | `vektor-render/src/{skikoMain,androidMain}/` |
| Compose integration & slots | `vektor-compose/.../compose/` |
| Construction & edit DSL | `vektor-build/.../Build.kt`, `SvgEdits.kt` |
| Demo catalog | `vektor-samples/.../samples/Catalog.kt` (run via `./gradlew :desktopApp:run`) |

## API surface & gates

- No `explicitApi()` mode and no binary-compatibility validator yet (pre-1.0;
  tracked in the audit epic). The public surface is governed by the ADR-0001
  package convention, `internal` visibility, and a **detekt gate** with two
  parts: every public symbol in library/samples modules must have KDoc, and a
  size/complexity ratchet (existing debt grandfathered in
  `config/detekt/baseline.xml`) stops new oversized units (`./gradlew detekt`).
- Formatting: spotless + ktlint (`./gradlew spotlessApply`).
- Full verification: `./gradlew check` — see
  [`docs/testing-map.md`](docs/testing-map.md) for what runs and which suite
  guards which kind of change.

## Decision log

Design decisions are recorded as ADRs in [`docs/adr/`](docs/adr/) (22 and
counting) and summarized per-feature in [`CONTEXT.md`](CONTEXT.md), the domain
glossary. When code contradicts an ADR, the ADR wins until superseded — update
it explicitly rather than drifting.
