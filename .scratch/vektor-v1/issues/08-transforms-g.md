# 08 — Transforms + `<g>` + CTM accumulation

Status: in-progress

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

`transform=` attribute on any element + `<g>` container + CTM (current transformation matrix) accumulation through nested containers. This makes nested artwork — every real-world SVG — render correctly.

**Domain (`:vektor-core`):**

- `SvgG(transform: Affine = identity(), children: ImmutableList<SvgNode>)` — the `<g>` group container. Implements the `Container` interface.
- `transform: Affine` field added to every existing shape (`SvgRect`, `SvgCircle`, `SvgEllipse`, `SvgLine`, `SvgPolygon`, `SvgPolyline`, `SvgPath`) where missing. Default `identity()`.

**Parser (`:vektor-parser`):**

`TransformParser` handles the SVG `transform=` mini-language:
- `matrix(a, b, c, d, e, f)` → `Affine.matrix(a, b, c, d, e, f)`.
- `translate(tx)` / `translate(tx, ty)` → `Affine.translate(tx, ty)`.
- `scale(s)` / `scale(sx, sy)` → `Affine.scale(sx, sy)`.
- `rotate(angle)` / `rotate(angle, cx, cy)` → `Affine.rotate(toRadians(angle), cx, cy)`.
- `skewX(angle)` → `Affine.skewX(toRadians(angle))`.
- `skewY(angle)` → `Affine.skewY(toRadians(angle))`.
- Multiple transforms in one attribute compose right-to-left: `transform="translate(10) rotate(45)"` → `translate * rotate`.
- Tolerant of comma/whitespace between args and between transform calls.

`SvgParser` extracts `transform=` from every element where applicable and feeds it through `TransformParser`.

**Projection (`:vektor-core`):**

`projectGeometry` now accumulates the CTM as it walks the tree:
- Entry CTM at `<svg>` is identity.
- At each `Container` (`SvgSvg`, `SvgG`), push `ctm * container.transform` onto a stack; walk children with that CTM; pop on exit.
- Each emitted `Renderable` carries the accumulated `ctm` in its `ctm` field per R5.
- Bounds for a `Container` is the union of children's bounds, computed in the local coordinate frame (children's bounds are already in their local frame after CTM application).

**Render (`:vektor-render`):**

- `SvgRenderer.draw` applies the `ctm` per `Renderable`: `scope.withTransform({ transform = renderable.ctm.toComposeMatrix() }) { … }`. Compose's `withTransform` handles save/restore.
- `Affine.toComposeMatrix()` conversion utility (`Affine` is row-major 2×3; Compose's `Matrix` is column-major 4×4 — be careful).

**Tests:**

- `TransformParser` tests covering each transform function + chained transforms + relative-vs-absolute composition order.
- `projectGeometry` CTM test: a nested `<g transform="translate(10)"><g transform="translate(20)"><circle cx="0" cy="0"/></g></g>` emits a `PathLike` whose `ctm` represents `translate(30, 0)`.
- `Affine.toComposeMatrix` conversion test: round-trip through Compose `Matrix`; sample point transforms match.
- Resvg suite: transform-using fixtures graduate; `<g>`-containing fixtures graduate.

**Demo:**

`App()` adds a nested `<g>` with a `transform="rotate(45) translate(20, 0)"` containing some shapes. Visible verification that nesting works.

## Acceptance criteria

- [ ] `TransformParser` handles every transform function, relative-vs-absolute composition, whitespace/comma tolerance, multiple transforms in one attribute.
- [ ] `<g>` parses correctly and projects through `projectGeometry` with CTM accumulation.
- [ ] A nested-`<g>` fixture renders identically across all 4 KMP demos + rasterize output (SSIM cross-check).
- [ ] Resvg suite: transform + group fixtures graduate; no allowlist regressions.
- [ ] All four KMP demos still build and run; the new nested-`<g>` example renders correctly.
- [ ] Headless JVM CI test passes.

## Blocked by

- `05-tracer-bullet-circle-rasterize.md`

## Comments

**2026-06-12 (note from issue 09):** When `<g>` lands, group `opacity`
needs TRUE compositing: the issue-09 cascade bakes the opacity product
into descendant alpha, which is exact only while a group's children
cannot overlap each other. With `<g>`, overlapping siblings under a
translucent group will double-darken at the overlap unless the
renderer composites the group into an offscreen layer
(`canvas.saveLayer(alpha)`) instead. Plan: `Renderable.Container`
gains an `opacity` field; the renderer wraps children in
saveLayer when it is < 1; the cascade then stops baking the product
through `<g>` boundaries (it keeps baking through `<svg>`, which has
no overlap semantics today). The resvg `painting/opacity` fixtures
with overlapping shapes are the acceptance oracle.

**2026-06-12 (implemented):** Much of the issue text was already built
by the time this issue started: `SvgNode.transform` exists on every
node since issue 06-era scaffolding, projection already threads
node-local transforms into `Renderable.ctm`, and the renderer already
nests CTMs via `Renderable.Container` + `withTransform`. The real
scope was the `transform=` mini-language, `<g>` itself, and the
opacity-compositing note above. Grilled deviations and decisions:

- **Node-local CTMs, not accumulated** (mirrors the issue-17 deviation
  comment): the acceptance test "a `PathLike` whose ctm represents
  `translate(30, 0)`" assumed accumulated CTMs. Nested `<g>`s project
  to nested `Container`s each carrying only its own transform;
  `GContainerTest` pins the nested structure and `structure/transform`
  + `structure/g` resvg fixtures pin the rendering (99.87–100 SSIM).
- **Group opacity went UNIFORM, beyond the issue-09 note's plan**: the
  cascade stops baking opacity through ALL containers (`<svg>`
  included — `parentOpacityProduct` deleted), every
  `Renderable.Container` carries its node's own opacity, and the
  renderer saveLayers any container with opacity < 1. No svg-vs-g
  special case.
- **Leaf opacity uses a hybrid rule**: a leaf painting BOTH fill and
  stroke at opacity < 1 carries `PathLike.opacity` (renderer
  saveLayers so the stroke covers its own fill edge instead of
  blending against it); a leaf painting at most one keeps the exact
  alpha fold with zero layer cost. Semantic migrations recorded in
  `CascadeStyleTest` and `ResolvePaintTest`.
- **Transform parse errors invalidate the WHOLE attribute** (warn +
  identity), per CSS/SVG2 — deliberately unlike the `points`
  valid-prefix recovery. CSS `transform` inside `style=""` stays an
  unknown-property warn+ignore (different grammar; out of scope).
- **`SvgContainer` now extends `SvgStylable`** — every container
  carries presentation attributes, so projection reads `style` off the
  generic container arm without narrowing.

Oracle confirmed: `painting/opacity/group-opacity` 97.71 → 99.95 and
`mixed-group-opacity` 98.59 → 100 after saveLayer landed. Graduations:
12 phase-B `"fail"` sentinels (the `<g>`-wrapped inheritance fixtures,
`line/with-transform`, `rect/invalid-coordinates`, `em-units`), the 21
`structure/transform` + `structure/g` fixtures (floor 95), the two
group-opacity oracles lifted 90 → 95, and `opacity/bBox-impact`
(97.93, floor 90). Demos: desktop jar, web wasm distribution, and
android debug built; iosApp not built in this pass (no change from
prior issues' practice).
