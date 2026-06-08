# 04 — Tracer bullet: SvgCircle end-to-end on-screen

Status: ready-for-human

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

The architectural validation slice. One SVG shape (`<circle>`) goes from XML → `SvgDocument` → projection → `Renderable` → `Canvas` draw → user-visible circle on all four Compose MP demo apps. Plus the structural-sharing recomposition-skip property is asserted via a Compose UI test. If this issue passes, the design from R1–R7 is validated end-to-end and every later feature slice is "widening" rather than "validating."

Off-screen rasterize comes in issue 05; this slice covers the on-screen path only.

**Domain (`:vektor-core`):**
- `SvgNode` sealed hierarchy, with `SvgSvg`, `SvgCircle`, and a `Container` interface for `<svg>`.
- `SvgCircle` (typed): `cx: Float`, `cy: Float`, `r: Float`, `fill: Paint.Solid`, `transform: Affine = identity()`.
- Minimal `Paint` sealed hierarchy: just `Paint.Solid(color: Color)`. No `Paint.None`, no `Paint.Ref` yet.
- `SvgDocument` immutable. `findById(NodeId)`, `getElementById(String)`, `walk()`, internal `NodeId → path` index for O(depth) `set`.
- `Attribute<SvgCircle, *>` for `Cx`, `Cy`, `R`, `Fill`, `Transform`.
- `Build.circle(cx, cy, r, fill, transform)` — mints a NodeId via the builder.
- Public mutation surface: `doc.set / get / append / remove / replace` per R6.
- `Renderable` sealed hierarchy with `PathLike(nodeId, ctm, path, paint, bounds)` and `Container(nodeId, ctm, children, bounds)`. Other variants from R5 land in their own slices.
- `SvgDocument.renderTree(isSlot)` public entry. Internal pipeline: `expandUses` and `cascadeStyle` are pass-through stubs that return the doc unchanged; `projectGeometry` handles `SvgCircle` (emits one `PathLike` with the circle approximated as 4 cubic Béziers using the standard κ ≈ 0.5522847) and `SvgSvg` (emits `Container`). `toCanvas` exists as identity (real viewBox-fit lands in issue 17).

**Parser (`:vektor-parser`):**
- `XmlPull` ported from POC archive with the self-close-pop bug fixed (per D13 + `next_steps.md`) and the entity table hoisted.
- Enough attribute parsing to handle `<svg viewBox="0 0 W H"><circle cx="..." cy="..." r="..." fill="#rrggbb"/></svg>`.
- `Vektor.parse(xml, strict = false, unknown = UnknownPolicy.Drop): ParseResult` is `suspend`. `ParseResult(doc: SvgDocument, issues: List<SvgIssue>)`. `SvgIssue(severity, message, source: SourceLoc?)`. `Severity.{Info, Warning, Error}`.

**Render (`:vektor-render`):**
- `SvgRenderer.draw(scope: DrawScope, tree: List<Renderable>)`. Dispatches `PathLike → DrawScope.drawPath`. `Container` iterates children. Other `Renderable` variants are not reachable in this slice.
- `PathData → Compose Path` translator, cached by `PathData` identity. No arc-to-cubic yet (no arcs in this slice).
- Stub `rasterize` from issue 03 stays as-is.

**Compose adapter (`:vektor-compose`):**
- `@Composable Vektor(document: SvgDocument, modifier: Modifier = Modifier)`. No slot resolver, no `ContentScale` yet. Internally: `val tree by remember(document) { derivedStateOf { document.renderTree() } }`; `Canvas(modifier) { SvgRenderer.draw(this, tree) }`.

**Samples (`:vektor-samples`):**
- `App()` composable replaces the placeholder. Holds `var doc by remember { mutableStateOf(initialDoc) }` where `initialDoc` contains one `SvgCircle`. A Compose `Slider` mutates `doc = doc.set(circleId, SvgCircle.R, sliderValue)`. A sibling `Text("constant")` element does NOT recompose on slider drag (verified by injecting a recomposition counter into the sibling slot).
- All four demo apps (`:androidApp`, `:desktopApp`, `:iosApp`, `:webApp`) consume `App()` and display the circle + slider.

**Tests:**
- `:vektor-core` unit tests: `renderTree` for a circle-only doc emits one `PathLike` with the cubic approximation; `doc.set(circleId, SvgCircle.R, v)` returns a new doc with unrelated subtree (e.g., a sibling Container) reference-equal to the input.
- `:vektor-parser` unit tests: parses the Phase 1 SVG subset; `UnknownPolicy.Drop` drops unsupported elements; `strict = true` throws on `Severity.Error`.
- `:vektor-compose` Compose UI test (via `createComposeRule()`): mounts `App()`, drags the slider, asserts the circle visibly resizes, asserts the sibling-Text recomposition counter increments zero times across the slider drag.
- resvg suite: graduates whatever circle-only fixtures pass at SSIM ≥ 90 from implicit-skip to numbered entries in `expected.toml`. Realistically a handful; the floor for this slice.

## Acceptance criteria

- [ ] `./gradlew :vektor-core:allTests` passes including the circle `renderTree` test and the structural-sharing reference-equality test.
- [ ] `./gradlew :vektor-parser:allTests` passes including the Phase 1 subset parse test and strict-mode throw test.
- [ ] `./gradlew :vektor-compose:allTests` passes including the sibling-skip recomposition assertion.
- [ ] `./gradlew :vektor-render:jvmTest --tests com.parsleyj.vektor.render.suite.ResvgSuiteTest` passes with at least one circle-only fixture graduated to a numbered SSIM ≥ 90 entry.
- [ ] `./gradlew :desktopApp:run` displays the circle and slider; dragging the slider smoothly resizes the circle.
- [ ] `./gradlew :androidApp:installDebug` and on-device verification: same behavior.
- [ ] iOS simulator (via Xcode `open iosApp/`) runs and shows the same behavior.
- [ ] WASM `./gradlew :webApp:wasmJsBrowserDevelopmentRun` runs and shows the same behavior in browser.

## Blocked by

- `01-scaffold-modules-poc-archive.md`
- `02-cross-cutting-algebra.md`
- `03-test-infrastructure.md`
