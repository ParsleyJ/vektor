# VeKTor — Domain Context

The project glossary and cross-cutting facts to read before exploring the
codebase. PRDs and issues live as GitHub issues in `ParsleyJ/vektor`.

For the architecture narrative (modules, pipeline, mechanisms) see
`ARCHITECTURE.md`; this file stays a glossary: per-feature semantics, each with
its ADR / issue pointer. **Rule: deep design detail lives in the ADR; this file
carries the summary and the pointer.**

## Code organization

`vektor-core` is organized into subpackages — `geometry`, `model`, `paint`,
`style`, `projection`, `path` — with cross-cutting entry/utility code (`Build`,
`Issues`, `Images`, `A11y`, `VektorPipeline`) flat at the module root, and
implementation in per-area `.internal` packages (Koin wiring in `core.internal.di`). Each module puts its **public
entry points** at the short root `com.parsleyj.vektor.*`, **implementation** in
`com.parsleyj.vektor.<module>.*`, and **private** code in
`com.parsleyj.vektor.<module>.internal`. The full layout rule, the file-naming
rule, and the rationale are recorded in **ADR-0001**; the per-module Koin DI
isolation in **ADR-0002**, and the one-public-class-per-module shape with
constructor injection in **ADR-0030** (`docs/adr/`).

Inside an area's `internal` package, code is grouped by role (**ADR-0035**):
a **use case** is a stateless `internal` class with one `operator fun invoke`
in `<area>.internal.domain`; **inbound** adapters (`.internal.inbound`)
translate caller input into use-case calls; **outbound** adapters
(`.internal.outbound`) implement the ports `domain` declares, for I/O and
platform work; `.internal.di` holds the module's Koin wiring. Dependencies
point inward: inbound → domain ← outbound.

Visibility is **explicit**: every library module compiles with
`explicitApi()` in strict mode, so a main-source declaration must say `public`,
`internal` or `private`, and a public function or property must state its
return type. The five published modules additionally commit their public ABI
under `<module>/api/` (`apiCheck` in `check`; `apiDump` to regenerate) — see
`ARCHITECTURE.md` §API surface & gates.

Variant sets follow the **payload rule**: an `enum class` when the
variants are pure names — no payload, no per-variant type — and none is
expected to grow one; a `sealed` hierarchy as soon as any variant carries data
or needs a type of its own. Per-variant *behavior* alone does not force
`sealed`: an exhaustive `when` with no `else` is house style either way, so the
enum still breaks every branch site when a variant is added, at less cost.
Stragglers migrate opportunistically as their files are touched — no big-bang
pass.

## Platform / build topology

VeKTor's premise is **zero platform-specific demo code**: a single Compose
`App()` in `:vektor-samples` (`commonMain`) is the only demo surface, and every
KMP target — Android, Desktop (JVM), iOS, Web (Wasm + JS) — hosts it through a
thin platform entry point. iOS and Web host the shared app.

Build-wiring facts, detailed in `ARCHITECTURE.md` §Modules and §4:

- **`:iosApp` is intentionally not a Gradle module** — a plain Xcode project
  linking `:vektor-samples`'s framework (baseName `Vektor`).
- **`:vektor-render` hand-wires the `skikoMain` source set** as a template
  group inside `applyDefaultHierarchyTemplate { … }`; this is load-bearing
  under Kotlin 2.4.0 / Compose-MP 1.11.1 and must be **re-checked on every
  toolchain bump**. Keep it module-local, out of the convention plugin.
- **`:vektor-build` reaches `vektor-core` internals via per-target friend-path
  compiler flags** (the seam that lets node constructors stay `internal`).
  A benign `-friend-modules` warning on Native targets is expected.

### `:vektor-build` — document construction and mutation API

Holds `Build` + DSL scopes + edit lenses (`set`, `get`, `append`, `remove`,
`replace`); only upstream dependency is `vektor-core`. Public entry points sit
at the short root package (ADR-0001 §5 façade). The DSL is **receiver-free** —
Kotlin context parameters, not extension receivers (**ADR-0003**), and every
container builder has a detached `Build.*` twin returning the node un-appended,
for use as edit payloads. The attribute helper DSLs (`style { }`,
`transform { }`, color/angle builders) are specified in **ADR-0004**.
Consumers needing `implementation(projects.vektorBuild)`: `:vektor-parser` and
`:vektor-samples` main; test source sets of core/render/compose. The detekt
KDoc gate covers it automatically: the gate derives its module list from the
`convention.kmp-library` plugin (root `build.gradle.kts`).

## Feature semantics (glossary)

### Pipeline stage verbs (ADR-0029)

**Project** = a stage turning a node into a renderable (`*Projection.project`);
**Resolve** = looking up a referenced resource (paint server, gradient,
pattern). Expand, Cascade, Flatten, Lower, **Load** (fetch external bytes into
the model) and **HitTest** (map a point to painted targets) are distinct verbs;
Inline is an Expand strategy. Definitions in **ADR-0029**.

### CSS cascade (ADR-0011)

CSS is **on by default** (`CssPolicy.Inline`; opt out with `CssPolicy.None`).
The cascade resolves **at parse time**: winning declarations merge into each
node's resolved `Style` / `transform` / geometry; no selectors survive into
`SvgDocument`. External CSS (`@import`, `<?xml-stylesheet?>`) is out of scope.
**Media conditions** (`@media`, `<style media>`) are checked at the same time against
a `MediaSituation` (`CssPolicy.Inline(media = …)`; default: screen, light, the size of
the drawing); one that can't be checked skips its rules with a warning.

### Presentation-property descriptor table (`vektor-core/.../style/internal/domain/PresentationProps.kt`)

One row per `Style` field (css name, inherited flag, `Style.INITIAL` seeding,
initial value, get-lens, accumulator writer) is the single source of truth
that the cascade merge, `Style.INITIAL`, and the `<use>` fold all iterate;
a handful of properties keep bespoke merge/fold rules as documented specials.
Deep detail lives in the code KDoc, not here.

### Conditional processing (ADR-0012)

`<switch>` and `requiredFeatures` / `requiredExtensions` / `systemLanguage`
resolve at parse time (after the cascade, before `Build.document`).
Definitional elements are immune; a failing root `<svg>` yields an empty
document. `systemLanguages` defaults to `["en"]`, overridable via `VektorParser.parse()`.

### `<solidColor>` paint server

SVG Tiny 1.2 §11.8 definitional paint server. Modeled as `SvgSolidColor` — a
leaf that is neither `SvgContainer` nor `SvgStylable`; `solidColor` +
`solidOpacity` collapse to `ResolvedPaint.Solid` in the paint owner,
`PaintProjection` (`paint/internal/domain/PaintProjection.kt`)
(opacity folds into the color channel; `currentColor` resolves at the
reference site). resvg doesn't implement it → unit-test-only acceptance
(ADR-0013).

### `vector-effect: non-scaling-stroke`

Non-inherited property (enum `None` / `NonScalingStroke`). Projection divides
the authored stroke width by `√|det(CTM)|` (exact for uniform scale, geometric
mean otherwise); the renderer's CTM re-scales it back, so strokes keep their
authored device-pixel width. Default lives in `SvgInitialValues.VECTOR_EFFECT`,
not `Style.INITIAL`. Unit-test-only acceptance (ADR-0013).

### `viewport-fill` / `viewport-fill-opacity`

Non-inherited (SVG Tiny 1.2 §11.12); **root `<svg>` only** for now. The
`Container` render-tree node carries an opacity-folded `viewportFill` paint and
a `viewportRect`; the renderer fills that rect before drawing children. Any
paint works, and the rect is the bounding box of a gradient or pattern. `null`
is the initial value *by design* (no non-null encoding of `none`).
Unit-test-only acceptance (ADR-0013).

### `<view>` named viewport

SVG Tiny 1.2 §18.5 definitional element; modeled as `SvgView` (leaf, neither
container nor stylable) carrying `viewBox` + `preserveAspectRatio`. Inert in a
default render; `VektorRasterizer.rasterize(…, viewId = "…")` substitutes its values for the
root's content-fit. Missing/non-view id falls back silently. Acceptance:
custom fixture for parse+index, unit tests for the `viewId` path (ADR-0013).

### `<mask>` (ADR-0014)

Both coverage modes (`luminance` default per BT.709, `alpha`) and both unit
systems (`maskUnits` / `maskContentUnits`); compositing order filter → opacity →
mask → blend mode → clip, for a `<g>` and for any other element; re-entrant
mask refs resolve to "no mask". Full spec, platform compositing strategies, and
the consequence table: **ADR-0014**.
**Known gap:** `color-interpolation="linearRGB"` on the `<mask>` itself, which
asks for the luminance in linear light, is ignored.

### `<textPath>` (ADR-0015)

Glyphs placed by arc length along a referenced `<path>` via
`PathData.frameAtLength`; supports `href`-to-path, `startOffset` (user units
or %), `text-anchor`, `x`/`dx` along the path and `dy` away from it. The path is
measured after its `transform`. Out-of-range glyphs are dropped, not clamped. Href
resolution happens in projection (renderer never sees the document); failure
falls back to plain inline text. Geometry spec, boundary rules, and the
skipped SVG2 forms: **ADR-0015**.

### `<marker>` (ADR-0016)

`marker-start/mid/end` + shorthand, `orient` (incl. `auto-start-reverse`),
`markerUnits`, `refX/refY`, `viewBox`, and default overflow-clip. Instances are
synthesized as ordinary `SvgG` nodes at **projection time** (one per placement
vertex) and re-projected through the normal walk — no new renderer code path.
Full geometry spec and consequence table: **ADR-0016**.

### Context paints — the surviving object-sentinel idiom

`fill="context-fill"` / `context-stroke` (SVG 2) ride through the cascade as
the object sentinels `Paint.ContextFill` / `Paint.ContextStroke`. This is the
one deliberate exception to the typed-null idiom used for every other
"resolve-me-later" value (e.g. ellipse auto-radius as `Float?`): a sentinel is
a legal member of the `Paint` sealed set, so it can inherit and cascade like
any paint until a *referencing element* supplies the context — marker
expansion substitutes the marker-bearing shape's resolved fill/stroke, and
`<use>` expansion lowers it to plain inheritance. Parse, cascade, and the
expansion stages (`ExpandUses`, marker expansion, text flattening) may all
legitimately see a sentinel; paint resolution is the boundary — a sentinel
arriving there un-substituted means "no context" and paints nothing,
mirroring `none` (KDoc on `Paint.ContextFill`).

### Acceptance paths for non-resvg features (ADR-0013)

Two paths: **custom resvg fixtures** (`test-resources/custom-fixtures/`,
`CustomFixtureSuiteTest`) for features resvg implements but its suite doesn't
cover; **unit-test-only** for features resvg lacks entirely. The full
suite-by-suite map is `docs/testing-map.md`.

### `<a>` hyperlink activation (ADR-0024)

`href`/`xlink:href` rides as a nullable field on the existing transparent
carriers instead of a new node type: `SvgG.href` for a container `<a>`
(a transparent `SvgG`) and `Tspan.href` for an inline `<a>` inside
`<text>`. It threads through projection onto `Container.href` /
`ResolvedTextRun.href` (an inline anchor's href is inherited by every nested
tspan/text run under it, nearest enclosing anchor wins). The Compose surface
is `Vektor(..., onLinkActivate: ((LinkActivation) -> Unit)? = null)`; the pure
`collectLinks()` walk (threading the absolute CTM, and never pruning a linked
container's children) resolves every activatable region, and one invisible
click-catcher (`LinkOverlayBox`) is laid over each region to dispatch a tap/click
to `onLinkActivate` — without replacing the canvas-drawn content the way a
slot does. Text hit-testing is coarse by construction — an inline anchor's
region is the whole enclosing `<text>` element's bounds, not the linked run's
glyph extent (core cannot measure glyphs); per-run/per-glyph precision
remains a tracked follow-up. Full decision and scope boundary: **ADR-0024**.

### `data-*` attribute map (ADR-0025)

Every `SvgNode` carries `data: ImmutableMap<String, String>`. Its keys drop
the `data-` prefix and keep their case (`data-panel` becomes `"panel"`), and the
values are the raw strings. Reads and edits go through the existing lens API:
`doc.get(id, Attributes.data("panel"))`, and
`doc.set(id, Attributes.data("panel"), v)`, where `v = null` removes the entry.
CSS `[data-x]` selectors still match the raw attributes at parse time, so a
post-parse data edit does not restyle. A `<use>` clone takes the use's data.
The defs epoch ignores a definition's own data. Full decision: **ADR-0025**.

### Shader effects (ADR-0037)

A drawing names an app-registered effect with `vk:effect`; it never supplies GPU
code. The effect consumes the node's content after its filter, in encoded sRGB.
The app's uniform block runs at draw time and sees the node's document-space
bounds. Unsupported or invalid programs draw their input and report an issue.
An animated effect requests frames from the view's frame clock; `vkTime` and
the uniform scope's `timeSeconds` give shared seconds since its frame loop began.
Effects appearing later read the same time. Headless callers supply
time explicitly (default zero); the renderer never reads a clock.

- **Backdrop root**: a container whose resolved `enable-background` is `new`
  (optionally `new x y w h`, the region in the container's user space) AND
  that has a possible reader — a `RenderEffectSpec.Shader` step — below it.
  A reader belongs to its NEAREST root above it; a container's own shader
  step reads the root above that container, never itself. The projected
  container carries the root as `Container.backdropRoot` (region included);
  `null` otherwise. `enable-background` is parsed as a presentation attribute
  and via CSS, is not inherited, and defaults to `accumulate`; invalid values
  warn and stay unset. Shader steps inside clip paths, masks, patterns and
  markers are not readers. `BackgroundImage`/`BackgroundAlpha` stay wontfix
  (ADR-0017).
- **Backdrop sampling**: a reader whose program declares `backdrop`
  sees what its nearest root has drawn so far, cut off at the reader and
  cropped to the reader's area and the root's region; a later reader sees an
  earlier reader's output. A reader with no root above it reads transparent
  and warns once; a drawing without a reader renders as before. Android requires
  API 33 and a hardware canvas.

### Slots (ADR-0034)

- **Slot**: a Compose composable declared in `Vektor(...) { Slot(key, placement) { … } }`
  that paints at its place in the template's paint order. It is clipped,
  masked and blended there like a raster image.
- **Content**: what the slot's lambda draws. It is laid out at the slot box's
  on-screen pixel size, recorded into the slot's own `GraphicsLayer`, and drawn
  by the template walk at the slot's `SlotMarker`.
- **Chrome**: editor UI that is not template content (selection frames,
  handles, markers, drag ghost, text cursor). It is not a slot: the host draws
  it in its own layer above the whole template.
- **Envelope**: what `spliceSlots` leaves in place of an element a slot
  replaces. The element's own clip, mask, opacity, blend and filter stay, and
  the marker takes the leaf's place, so the slot gets the element's effects.
- **Input target**: a template element declared to take pointer input within
  its exact shape, stacked with slots by paint index. Template elements are
  otherwise not Compose nodes and never capture input.

### Font resolution (ADR-0026)

`Style.fontFamily` holds the declared `font-family` list as written. An app
supplies fonts through a `FontResolver` (`resolve(family, weight, style):
FontFamily?`, or `fontResolverOf(map)`) passed to `Vektor()`,
`rememberSvgPainter` and the `rasterize*` family. At draw time the list is
walked in order: a resolver hit wins, a generic keyword maps to the Compose
generic, and anything else falls through to `FontFamily.Default`. A run whose
named families all miss raises one prepare-time `Warning`. With no resolver
named entries are skipped until the first generic, and no issues are raised.
Headless Android still draws no text. Full decision: **ADR-0026**.

### Requirement-level conformance traceability (ADR-0023)

Complementing the pixel oracles, **SVG 1.1 (Second Edition)** is catalogued as
machine-readable requirements under `docs/conformance/svg11/` (one TOML per
chapter; stable ids `SVG11.<section>.<ordinal>`). A test claims a requirement
with a `@covers SVG11.x.y.zz` KDoc marker (or inline `// covers:`), and
`ConformanceTraceabilityTest` (`:vektor-conformance`, runs under `check`)
enforces that every `implemented` requirement is covered and that markers name
real ids. Enforcement is **graduated** like the resvg SSIM floors — only
`implemented` is hard-required, so chapters ingest as backlog. Policy:
`docs/conformance/README.md`; decision: **ADR-0023**.
