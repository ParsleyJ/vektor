# VeKTor — Domain Context

The project glossary and cross-cutting facts that the engineering skills should
read before exploring the codebase. See `docs/agents/domain.md` for how this file
is consumed. PRDs and issues live as GitHub issues in `ParsleyJ/vektor-svg`.

## Code organization

`vektor-core` is organized into subpackages — `geometry`, `model`, `paint`,
`style`, `projection`, `path` — with cross-cutting entry/utility code (`Build`,
`Issues`, `Images`, `A11y`, `CoreKoin`) flat at the module root, and
implementation in per-area `.internal` packages. Each module puts its **public
entry points** at the short root `com.parsleyj.vektor.*`, **implementation** in
`com.parsleyj.vektor.<module>.*`, and **private** code in
`com.parsleyj.vektor.<module>.internal`. The full layout rule, the file-naming
rule, and the rationale are recorded in **ADR-0001**; the per-module Koin DI
isolation in **ADR-0002** (`docs/adr/`).

## Platform / build topology

VeKTor's premise is **zero platform-specific demo code**: a single Compose
`App()` in `:vektor-samples` (`commonMain`) is the only demo surface, and every
KMP target hosts it through a thin platform entry point. As of now this
premise held across **all** targets — Android, Desktop (JVM), iOS, and
Web (Wasm + JS) all render the real shared `App()`.

### iOS and Web went live early (reconciles PRD R9)

PRD requirement **R9** planned for iOS and Web to remain **stubbed until
Phase 12**. In practice both went live ahead of that plan, and this is
*expected, good* drift — the zero-platform-code premise meant the real demo
"just worked" on every target rather than needing platform stubs:

- **iOS** — `:vektor-samples` `iosMain` hosts the shared `App()` via
  `MainViewController()` (`ComposeUIViewController { App() }`).
- **Web** — `:webApp` (`webMain`, Wasm + JS) calls the shared `App()` from
  `main()` via `ComposeViewport { App() }`.

R9's "stubbed until Phase 12" status is therefore **superseded**: there is no
stub to retire, because no stub was ever needed.

### `:iosApp` is intentionally not a Gradle module

`settings.gradle.kts` includes `:androidApp`, `:desktopApp`, and `:webApp`,
but **deliberately omits `:iosApp`**. The iOS app is a plain Xcode project
(`iosApp/`, product `VeKTor`) that consumes the `:vektor-samples` Kotlin
framework **directly** — it links the framework whose `baseName = "Vektor"`
and builds it through the Gradle task
`:vektor-samples:embedAndSignAppleFrameworkForXcode` (invoked from the Xcode
"Run Script" build phase). The Swift side does
`import Vektor` and calls `MainViewControllerKt.MainViewController()`.

> Note: each KMP module sets its own iOS framework `baseName`
> (`VektorCore`, `VektorParser`, `VektorRender`, `VektorCompose`,
> `VektorTestSupport`); the **demo-hosting** framework consumed by Xcode is
> `:vektor-samples`'s, baseName **`Vektor`** (not `VektorRender`).

### `:vektor-render` hand-wires the `skikoMain` source set

`:vektor-render` is the one module that customizes its KMP source-set
hierarchy. It declares a custom intermediate source set, **`skikoMain`**, that
groups every **Skiko-backed** target so the Skiko-based `actual`s are written
once instead of four times:

- **In the `skikoMain` group:** **JVM**, **JS**, **WasmJs**, and **iOS** — all
  share the Skiko PNG-encoder `actual` (`encodePng`, going through Skiko's
  `Image.makeFromBitmap(...).encodeToData(PNG)`).
- **Outside it:** **Android** is the lone target with its own `actual` under
  `androidMain`, using the native `Bitmap.compress(PNG, …)` path (it avoids the
  Bitmap → Skia round-trip Compose MP itself warns against).

`skikoMain` is declared as a **template group** inside
`applyDefaultHierarchyTemplate { … }` rather than as hand-wired `dependsOn`
edges. This is load-bearing: under **Compose-MP 1.11.1** (with **Kotlin
2.4.0**), customizing the source-set graph otherwise causes Kotlin's **default
hierarchy template to not be applied**, which orphans the intermediate
`iosMain` parent — `iosArm64Main`/`iosSimulatorArm64Main` would lose their
shared `iosMain`. Re-declaring the template (with the skiko group inside it)
keeps it active, which both silences the "Default Hierarchy Template not
applied" warning **and** restores the
`iosArm64Main`/`iosSimulatorArm64Main → iosMain` edges.

**Revisit on a Kotlin / Compose-MP bump.** The orphaning is a behaviour of the
hierarchy template under the current toolchain versions; a Kotlin or Compose-MP
upgrade may make the explicit `applyDefaultHierarchyTemplate { … }` redundant
(or change its shape). Re-check this block whenever those versions move.

This wrinkle is deliberately **module-local** to `:vektor-render` (the only
module needing a shared Skiko `actual`). The shared
`convention.kmp-library` plugin declares the common target set but **not** this
skiko group; keep the `skikoMain` block in `:vektor-render`'s own build file
rather than promoting it into the convention plugin.

### `:vektor-build` — document construction and mutation API

`:vektor-build` holds the **`Build` object + DSL scopes + edit lenses**
(`set`, `get`, `append`, `remove`, `replace`), extracted from `vektor-core`
for tidiness. Its only upstream dependency is `vektor-core`.

**Package layout (ADR-0001 §5 façade):** the public entry points (`Build`,
`document`, edit lenses) sit at the short root `com.parsleyj.vektor.*`;
scope types, builder vocabulary, and `VektorDsl` live at
`com.parsleyj.vektor.build.*`. The Gradle module name `vektor-build` does not
match the short root package — intentional, consistent with the other façade
modules.

**Receiver-free DSL:** the build DSL uses Kotlin context parameters
(`context(scope: XScope) fun …`, block params `context(XScope) () -> Unit`),
not extension receivers. See **ADR-0003** for the rationale.

**Friend-path seam (the wrinkle to record):** `vektor-build/build.gradle.kts`
wires per-target Kotlin friend-path compiler flags so the module can call
`vektor-core` `internal` symbols (node constructors, `SvgDocument` ctor, the
`*Internal` edit kernels, `nodeIdForSvgId`) without widening any core symbol to
`public`. The flags differ per target:

- **JVM / Android:** `-Xfriend-paths=<jar-path>`
- **JS / WasmJs:** `-Xfriend-modules=<klib-path>`
- **Native:** `-friend-modules=<klib-path>`

All paths are resolved to plain `String`s before being passed to the compiler
so the Gradle **configuration cache** can serialize them cleanly. A benign
`w: libraries in -friend-modules not included in -library` warning on Native
targets is expected (KGP behavior, not an error).

**Consumers** that need `implementation(projects.vektorBuild)`: `:vektor-parser`
and `:vektor-samples` `commonMain`; the test source sets of `:vektor-core` and
`:vektor-render`. `:vektor-compose` `commonMain` uses `api(projects.vektorBuild)`
instead (its `AnimatedVektor` binding DSL exposes `@VektorDsl` and the `set`/`get`
lenses in its public surface).

**Gate-list wrinkle:** `vektor-build` is included in the detekt KDoc gate's
hardcoded `kdocGateMainSourceDirs` list in the root `build.gradle.kts`.

**Detached block twins:** every `context(ContainerScope)` DSL builder in `BuildDsl.kt` has a matching `Build.*` twin that runs the same block scope, collects its children/runs/stops, and returns the constructed node detached (not appended to any parent) — for use as `SvgDocument.append` / `replace` payloads.

**Attribute DSLs (`com.parsleyj.vektor.build`):** three groups of helpers drop cleanly into unchanged `style=` / `transform=` builder parameters. `style { }` (`StyleScope` in `StyleBuild.kt`) mirrors named `Style` setters; `Color` values auto-wrap to `Paint.Solid`. `transform { }` (`TransformScope` in `TransformBuild.kt`) mirrors `Affine` companion factories as context setters that post-multiply in declaration order (first setter = leftmost / outermost SVG transform). `rgb` / `rgba` / `hex` / `color` build `Color` values; `deg` / `rad` convert or tag angle units before passing to the radian-taking `rotate`, `skewX`, and `skewY` setters.

### `AnimatedVektor` — Compose-native animation bindings (#166)

`@Composable AnimatedVektor(document, …, bindings)` in `:vektor-compose` is the
Level 1 animation layer: a sibling of `Vektor` whose trailing
`context(AnimationBindingScope) () -> Unit` block declares `(target, Attribute)`
bindings via four `animate` overloads — (`NodeId` | svg-id `String`) × (direct
value | `(V) -> V` transform). Per recomposition the block is re-collected and
folded over the base document with `set(...)` into a plain `val` (the
`mutableStateOf` footgun from the dash-reveal recipe is unrepresentable), then
delegated to `Vektor` verbatim. Compose owns all timing; the composable adds no
frame clock. Bindings fold in declaration order (last wins; transforms read the
folded value). Missing or type-mismatched targets warn through `onIssue` and are
skipped (`AnimationBindings.kt`), matching the lenient-runtime contract. The base
document's `<image>` assets are preloaded once per `(document, assetResolver)`
through `loadSvgAssets` (public seam in `:vektor-render`'s `PreparedSvg.kt`), so
per-frame derived documents never re-trigger asset resolution. Sample:
`AnimatedVektorSample.kt`; recipe: `docs/recipes/animated-vektor-bindings.md`.

### CSS cascade (STR-1, ADR-0011)

CSS is **on by default** since STR-1: `Parse.parse` passes `css = CssPolicy.Inline`
unless the caller opts out with `CssPolicy.None`. The cascade resolves at parse
time — `<style>` block rules are matched against each element's tag, id, class,
attributes, and structural position, and the winning declarations are merged into
the node's resolved `Style`, `transform`, and typed geometry fields. The
downstream model and render pipeline see only resolved values; no selectors
survive into `SvgDocument`. External or linked CSS (`@import`,
`<?xml-stylesheet?>`) is out of scope — VeKTor has no CSS resolver.

### Conditional processing (STR-2, ADR-0012)

`<switch>` and the conditional-processing attributes (`requiredFeatures`,
`requiredExtensions`, `systemLanguage`) are resolved at parse time — after the
CSS cascade, before `Build.document`. The prune collapses each `<switch>` to the
first child whose conditions pass, and drops any directly-rendered element
(`<g>`, shapes, `<use>`, `<image>`, `<text>`, root `<svg>`) whose conditions
fail. Definitional elements (`<clipPath>`, `<defs>`, `<symbol>`, gradients,
`<filter>`, `<pattern>`) are **immune** — their conditional attributes are
ignored, matching the resvg oracle. A failing root `<svg>` produces an empty
document (blank canvas). The `systemLanguages` config defaults to `["en"]`;
callers needing a different language environment pass it to the public `parse()`.

### `<solidColor>` paint server (#225)

`<solidColor>` is a definitional paint-server element (SVG Tiny 1.2 §11.8). It is
modeled as `SvgSolidColor` — a leaf that is neither `SvgContainer` nor `SvgStylable`.
Its two fields (`solidColor: Color`, `solidOpacity: Float`) collapse to a
`ResolvedPaint.Solid` during paint resolution: `solidOpacity × alpha` folds into the
color channel, and `Color.CurrentColor` resolves against the reference-site
`currentColor`. Paint references to a `<solidColor>` id are handled in the
`resolvePaintServer` dispatch alongside gradients and patterns. resvg v0.47 does not
implement `<solidColor>`; acceptance is via unit tests only (ADR-0013).

### `vector-effect: non-scaling-stroke` (#226)

`VectorEffect` is a non-inherited style property (enum: `None` / `NonScalingStroke`).
When `NonScalingStroke` is active, the `resolveStroke` projection step divides the
authored stroke width by the **uniform-scale approximation** of the accumulated parent
CTM — `√|det(CTM)|`. This is exact for `scale(k)` (the common case) and gives the
geometric mean for non-uniform scales. The renderer's CTM then re-scales the width
back, so the stroke appears at the authored device-pixel width regardless of transform
scale. `VectorEffect` is NOT seeded in `Style.INITIAL`; the resolved default is
`SvgInitialValues.VECTOR_EFFECT` (`None`). resvg v0.47 does not implement this
effect; acceptance is via unit tests only (ADR-0013).

### `viewport-fill` / `viewport-fill-opacity` (#227)

`viewport-fill` and `viewport-fill-opacity` are non-inherited style properties (SVG
Tiny 1.2 §11.12). **Currently root `<svg>` only**; nested `<svg>` and `<symbol>`
viewports are not affected. The `Container` render-tree node carries a `viewportFill`
paint (opacity-folded, null = no fill) and a `viewportRect` (the declared viewBox rect
in user-space, null when the root has no viewBox). The renderer draws a filled
rectangle covering `viewportRect` before the element's children. `viewportFill` is
`null` BY DESIGN as its initial value (no non-null encoding of `none`); there is no
`SvgInitialValues` constant for it. resvg v0.47 does not implement `viewport-fill`;
acceptance is via unit tests only (ADR-0013).

### `<view>` named viewport (#224)

`<view>` is a definitional element (SVG Tiny 1.2 §18.5) that names an alternative
viewport fragment. It is modeled as `SvgView` — a leaf that is neither `SvgContainer`
nor `SvgStylable`. It carries `viewBox: Rect?` and
`preserveAspectRatio: PreserveAspectRatio`. The element is parsed and indexed in the
`SvgDocument.elementsById` map at parse time; it is **inert** in a default render (no
influence on layout or painting). To render a named view, pass `viewId` to
`rasterize(…, viewId = "myView")`: the matching `SvgView`'s `viewBox` and
`preserveAspectRatio` replace the root's values for content-fit. A missing or
non-`SvgView` id silently falls back to the root's own values. `<view>` is inert in
resvg's plain render output; acceptance for parse + index uses a custom resvg fixture,
and the `viewId` path is covered by unit tests (ADR-0013).

### `<mask>` element — soft coverage compositing (#167, C9, ADR-0014)

`<mask>` is supported for both coverage modes and both coordinate-unit systems:

- **Luminance** (`mask-type="luminance"`, the SVG default): coverage =
  `luma(color) × alpha` per SVG §16.6.3 (ITU-R BT.709: 0.2125R + 0.7154G +
  0.0721B). Skiko uses `ColorFilter.luma` on a premultiplied surface (single
  pass); Android uses a two-pass DST_IN approach (non-premultiplied
  `ColorMatrixColorFilter` + alpha-restore pass).
- **Alpha** (`mask-type="alpha"`): coverage = raw alpha channel of the mask
  content; a single DST_IN pass suffices on both platforms.
- **Units**: `maskUnits` controls the region rect coordinate system
  (`objectBoundingBox` default); `maskContentUnits` controls the child
  geometry coordinate system (`userSpaceOnUse` default). Absent region
  dimensions fall back to the SVG `−10%..120%` outset on both unit modes.
- **Cycle guard**: nested `mask` references that re-enter a ref id already on
  the resolution chain resolve to "no mask" (lenient, matching resvg).

**Compositing order:** filter (innermost) → mask (outermost). `<clipPath>`
children bypass mask (and filter), contributing only silhouette geometry.

**Known fidelity gap — gradient luminance masks (issue #229):** luminance
masks over gradient or partial-alpha mask content render at ~89–94 SSIM vs
the resvg oracle (too bright). Root cause: VeKTor renders gradients in linear
light (required by the paint-server tranche) but evaluates mask luminance in
sRGB. Solid, image, and pure-alpha mask content matches exactly. No global fix
reconciles the three constraints simultaneously; tracked in #229 and
documented in ADR-0014. 19 of 39 `masking/mask` fixtures pass; the remainder
skip with reason comments in `expected.toml`.

### `<textPath>` arc-length glyph placement (#73 TXT-8, #194 TXT-7, ADR-0015)

`<textPath>` lays a text element's glyphs along the geometry of a referenced
`<path>`. Key design facts:

- **Supported subset:** `href` pointing to a `<path>` element, `startOffset`
  in user units or `%`, and `text-anchor` (start/middle/end). 40 of 44
  `text/textPath` fixtures graduate.
- **Geometry foundation (TXT-7):** `PathData.frameAtLength(t)` returns a
  `PathFrame` (point + unit tangent) in one flatten pass. Boundary rules:
  interior joint → incoming chord direction; past path end → last non-zero
  chord direction; zero-length path → `Point(1f, 0f)` (SVG default text
  direction). Arc density refined to π/512 rad/chord for tangent accuracy.
- **Glyph placement:** cursor = `startOffset + anchorShift + Σ advances`;
  each glyph is placed at `frameAtLength(cursorMid / total)` where `cursorMid`
  is the mid-advance arc-length. Glyphs whose `cursorMid` is outside
  `[0, total]` are **dropped** (not clamped), per SVG §10.13.3.
- **Resolution-in-projection invariant:** `<textPath>` href resolution (via
  `SvgDocument.pathById`) happens in the text-flattening projection stage,
  where the document id-map is available. The renderer has no `SvgDocument`
  access; the resolved `PathData`, path transform, and `startOffset` are baked
  into `ResolvedTextRun.textPath` (`TextPathPlacement`). Resolution failure
  (missing, non-path, or empty href) → falls back to plain inline text
  (matches resvg). `null` `textPath` on a `ResolvedTextRun` always means
  straight baseline.
- **Out of scope (skipped):** SVG2 `path=` inline-path-data attribute
  (`with-path`, `with-path-and-xlink-href`, `with-invalid-path-and-xlink-href`
  — score 0); `<textPath>` href to a basic shape / `link-to-rect` (only
  `<path>` is resolved). `side`/`method`/`spacing` are parsed and silently
  discarded; RTL `text-anchor` sign flip on path not implemented (noted gap).

See ADR-0015 for the full geometry spec, placement model, and conformance
details.

### `<marker>` paint — projection-time vertex expansion (#185, C11, ADR-0016)

`<marker>` is supported for `marker-start`, `marker-mid`, `marker-end`, and the
`marker` shorthand; `orient` (`auto` / `auto-start-reverse` / fixed angle);
`markerUnits` (`strokeWidth` default / `userSpaceOnUse`); `refX`/`refY`;
`markerWidth`/`markerHeight`; `viewBox` + `preserveAspectRatio`; and
overflow-hidden clipping (the SVG default — unset `overflow` clips content to the
`markerWidth` × `markerHeight` box; only explicit `overflow="visible"` disables it).

Marker instances are synthesised as ordinary `SvgG` nodes at **projection time**
(not as a pipeline pre-pass) — one `<g>` per (placement, vertex) pair — and
re-projected through the normal walk. The renderer needs no new code path or
`Renderable` subtype. Expansion runs at the marker-bearing leaf arms (after the
cascade) because placement needs the shape's per-command vertices, its resolved
`stroke-width`, and the inherited `marker-*` refs — all post-cascade, per-leaf
data. Vertex enumeration (`PathData.markerVertices()`) walks the unflattened
command stream; orientation follows SVG §11.6.2 (`orientAngleDegrees`). The
overflow clip is applied as a direct `ClipDefinition` (not a document-lookup
`clip-path` ref) because synthetic nodes are not registered in `SvgDocument`.
`<clipPath>` children suppress marker expansion, matching SVG spec §14.
`marker-start/mid/end` cascade as inherited properties; `null` encodes both
"unset" and `none`. See ADR-0016 for the full geometry spec and consequence table.

### Custom fixture oracle and unit-test-only acceptance (ADR-0013)

VeKTor maintains two acceptance paths for features outside the upstream resvg
conformance suite:

1. **Custom resvg fixtures** — hand-authored SVGs under
   `vektor-render/test-resources/custom-fixtures/`, walked by `CustomFixtureSuiteTest`.
   Used for features that resvg implements but the upstream suite does not cover (e.g.
   `<view>` parse + index).
2. **Unit-test-only** — for features resvg v0.47 does not implement (`<solidColor>`,
   `viewport-fill`, `non-scaling-stroke`), acceptance is entirely via unit tests in
   `vektor-core` / `vektor-parser`. AndroidSVG is used as an informal semantic
   reference but not as a pixel oracle.
