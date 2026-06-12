# 09 — Paint inheritance + style cascade + stroke

Status: completed

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

The full SVG presentation-attribute cascade. Every later feature (gradients, text, clipPath) depends on this. After this issue, an SVG with parent-set `fill` and child-inherited paint renders correctly; `currentColor` resolves; opacity composes; stroke is real.

**Domain (`:vektor-core`):**

- `Paint` sealed hierarchy grows: `Paint.Solid(color: Color)` (existed), `Paint.None`, `Paint.CurrentColor` (sentinel; resolves to the inherited `color` attribute during cascade), `Paint.Ref(id: String)` (placeholder for gradients; full resolution lands in issue 11).
- Every shape's `fill: Paint` typing changes from `Paint.Solid` to `Paint` to allow None/CurrentColor/Ref.
- New per-shape attributes: `stroke: Paint = Paint.None`, `strokeWidth: Float = 1f`, `strokeLineCap: StrokeCap = Butt`, `strokeLineJoin: StrokeJoin = Miter`, `strokeMiterLimit: Float = 4f`, `strokeDashArray: ImmutableList<Float> = persistentListOf()`, `strokeDashOffset: Float = 0f`, `strokeOpacity: Float = 1f`, `fillOpacity: Float = 1f`, `opacity: Float = 1f`, `fillRule: FillRule = NonZero`, `color: Color` (the value `currentColor` resolves to).
- `ResolvedPaint` data class used by `PathLike` — after cascade, `Paint.CurrentColor` is replaced with `Paint.Solid(currentColor)`; `Paint.None` stays as a sentinel; `Paint.Ref` keeps its id until issue 11.

**Parser (`:vektor-parser`):**

- `StyleParser` handles the per-element `style="fill: red; stroke: blue; opacity: 0.5"` syntax — splits on `;`, then on `:`, into `Map<String, String>`. Style-attribute values override presentation-attribute values per SVG spec.
- All new attributes parse via existing or new parsers (`Paint` parsing — handle `none`, `currentColor`, `#rgb`/`#rrggbb`, `rgb(...)`, named colors, `url(#id)` → `Paint.Ref("id")`).
- `StrokeDashArrayParser` splits on whitespace/comma.

**Projection (`:vektor-core`):**

- `cascadeStyle` is no longer a pass-through stub. It walks the tree top-down with an inherited style context. For each node:
  - Inherited: `color`, `fill`, `stroke`, `strokeWidth`, `strokeLineCap`, `strokeLineJoin`, `strokeMiterLimit`, `strokeDashArray`, `strokeDashOffset`, `fillRule`, `opacity` (multiplicative), `fillOpacity` (multiplicative), `strokeOpacity` (multiplicative). Per SVG spec: most paint/style attributes inherit.
  - Locally-set attributes override inherited values.
  - Resolves `Paint.CurrentColor` → `Paint.Solid(currentColor)` before storing on the leaf.
  - Resolves opacity multiplication: a child's effective fill opacity = `parent.opacity * parent.fillOpacity * child.opacity * child.fillOpacity`. Stored as a single resolved alpha on `ResolvedPaint`.
- `projectGeometry` consumes the cascaded tree; `PathLike` carries `ResolvedPaint` for fill AND stroke.

**Renderable (`:vektor-core`):**

`PathLike` updated:

```kotlin
data class PathLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val path: PathData,
    val fill: ResolvedPaint,         // may be Paint.None
    val stroke: ResolvedStroke?,     // null if no stroke
    val bounds: Rect,
) : Renderable

data class ResolvedStroke(
    val paint: ResolvedPaint,
    val width: Float,
    val lineCap: StrokeCap,
    val lineJoin: StrokeJoin,
    val miterLimit: Float,
    val dashArray: ImmutableList<Float>,
    val dashOffset: Float,
)
```

**Render (`:vektor-render`):**

`SvgRenderer.draw` handles fill + stroke separately per `PathLike`:
- If `fill != Paint.None`: `scope.drawPath(path, brush = fill.toBrush(), alpha = fill.alpha, style = Fill, fillType = fillRule)`.
- If `stroke != null`: `scope.drawPath(path, brush = stroke.paint.toBrush(), alpha = stroke.paint.alpha, style = Stroke(stroke.width, stroke.miterLimit, stroke.lineCap, stroke.lineJoin, stroke.pathEffect))` where `pathEffect = PathEffect.dashPathEffect(stroke.dashArray.toFloatArray(), stroke.dashOffset)` if dash array non-empty.

**Tests:**

- `cascadeStyle` tests: child inherits unset `fill`; child overrides inherited `fill`; `currentColor` resolves to the inherited `color`; nested opacity multiplies; `stroke=none` short-circuits to no stroke; presentation attribute is overridden by `style=` value.
- `:vektor-parser` tests for `StyleParser`, `Paint` parsing (all forms), `StrokeDashArrayParser`.
- Resvg suite: large jump in numbered entries as fill-only and stroke fixtures graduate.

**Demo:**

`App()` updates to use inheritance (parent `<g>` with `fill="..."` containing children that don't set `fill`), `currentColor` (a `<g color="red">` parent with `fill="currentColor"` children), and stroke with dash array. Visible verification that everything composes.

## Acceptance criteria

- [ ] `cascadeStyle` produces correctly-resolved leaves for every inheritable presentation attribute.
- [ ] `currentColor`, multiplicative opacity, and `Paint.None` short-circuits all asserted by unit tests.
- [ ] Stroke (including dash array) renders identically in all 4 KMP demos + rasterize.
- [ ] Resvg suite: significant tranche of fill+stroke+cascade fixtures graduate; no regressions.
- [ ] All four KMP demos build and run; the new cascade/stroke demo composes correctly.
- [ ] Headless JVM CI test passes.

## Blocked by

- `05-tracer-bullet-circle-rasterize.md`

## Comments

**2026-06-11 (decisions pre-made during issue 06):** A grill-me session
on this issue pivoted into implementing 06 first; the following design
points are already settled and partially landed:

- The model side described under "Domain" above already exists:
  `Style` (13 nullable fields, `null` = unset → inherit),
  `StrokeLineCap`/`StrokeLineJoin`/`FillRule` enums, the full `Paint`
  sealed surface (`Solid`/`None`/`CurrentColor`/`Ref`), and
  `SvgStylable` (`SvgSvg` + all seven shapes). This issue's remaining
  scope: the real `cascadeStyle` walk, `ResolvedPaint`/`ResolvedStroke`
  on `PathLike`, stroke rendering, `StyleParser` (`style=""` attr) +
  parsing of the remaining 12 presentation attributes, and resolving
  `currentColor`.
- "Every shape's `fill: Paint` typing changes" is done; the per-shape
  attribute spec above maps onto `Style` fields rather than individual
  data-class properties.
- The demo sketch above uses `<g>`, which lands in issue 08 — if 08
  hasn't landed first, use `<svg>` (it is `SvgStylable`) as the
  inheritance/currentColor parent.
- Resvg note: the painting fixtures additionally need issue 17's
  viewBox scaling (every suite PNG is 2.5× the viewBox); do not expect
  a tranche to graduate here unless 17 is done.

**2026-06-12 (implemented, follows PR #7/issue 17):** Landed with these
deliberate deviations from the spec text above, all grilled:

- **Opacity semantics corrected to spec.** The issue's formula
  (`parent.opacity × parent.fillOpacity × child.opacity ×
  child.fillOpacity`) was wrong: `fill-opacity`/`stroke-opacity`
  inherit by REPLACEMENT (no multiplication); `opacity` does not
  inherit at all — it is group compositing alpha, baked
  multiplicatively into descendants as an approximation that is exact
  until `<g>` exists (saveLayer note recorded on issue 08).
- **`ResolvedPaint` is a sealed interface** (`None` /
  `Solid(Color.Resolved)` with composed alpha premultiplied into
  `color.a` / `Ref(id, alpha)`) — CurrentColor statically
  unrepresentable post-cascade. `PathLike` = fill + fillRule +
  stroke: `ResolvedStroke?`; bounds outset by `width/2` when stroked.
- **Cascade is doc→doc copy-on-write** (`InheritingCascadeStyle`):
  unchanged nodes keep their instances (preserves structural sharing
  for the future per-subtree render memo); a11y nodes pass through.
- **Parser semantic migration:** `url(#id)` now parses to `Paint.Ref`
  (06 behavior was warn+unset); a fallback after `url()` is
  parsed-and-ignored with a warning (issue 11 revisits). `inherit` →
  unset. Numbers plain-or-px only (Length wiring deferred to 13/16).
- **Bug found by the new currentColor smoke fixture:** the root
  `<svg>`'s presentation attributes were silently discarded by
  `parseSvg` (attrs must be read before the pull cursor advances into
  children). Fixed + pinned by a parser unit test.
- Resvg painting tranche graduated empirically post-17 (~75 fixtures
  at floors; sentinels for `<g>`/`<path>`/gradients/Length-unit
  misses). Pixel proof also via two new 1:1 smoke fixtures
  (dashed-line, currentcolor-inherit).
- Remaining 09-adjacent gaps for later issues: true group opacity via
  saveLayer (08), paint-server resolution (11), Length units (13/16),
  `paint-order` (unscheduled).

**2026-06-12 (genius pass — future-work ideas):**
- Incremental re-cascade on lens mutation — `InheritingCascadeStyle` already returns the *same node instance* when a subtree's resolved style is unchanged, so structural sharing is preserved across cascades. That makes a memoized cascade cheap: cache the resolved `SvgDocument` keyed on the source root's identity, and on a lens edit only the mutated path's nodes are `!==`, so re-cascading re-resolves just that path and reuses every untouched sibling subtree by reference. The payoff is interactive editing (recolor one shape) at O(depth) instead of O(tree). Lives in `:vektor-core` as a stateful `CascadeStyle` decorator.
- Dirty-subtree projection memo riding on cascade identity — because cascade preserves `===` for unchanged subtrees, `ProjectGeometry` can memo `SvgNode → Renderable` in an identity map: after a recolor, every subtree whose cascaded node is reference-equal to last frame skips re-projection entirely. This is the structural-sharing dividend the cascade's copy-on-write design was explicitly built for (per the impl note "preserves structural sharing for the future per-subtree render memo") — worth a dedicated issue to actually cash it in. Lives in `:vektor-core` between `CascadeStyle` and `ProjectGeometry`.
- Property-based cascade laws — the cascade has clean algebraic invariants that fuzz well and would catch regressions the example-based tests miss: replacement inheritance is *idempotent* (cascading an already-cascaded doc is identity); a leaf's resolved value equals the nearest set ancestor's value; baked `opacity` down any root→leaf path equals the product of per-node `opacity ?: 1`; `Paint.CurrentColor` is unrepresentable in any output (the `ResolvedPaint` invariant). Generate random trees with random partial styles and assert these. Lives in `:vektor-core` commonTest.
- `ResolvedPaint.Ref` is the gradient seam — issue 11 hookpoint already exists — `ResolvedPaint.Ref(id, alpha)` carries the composed alpha *through* the cascade so that when paint servers resolve, the gradient just multiplies its stops by `alpha` with no re-cascade. Worth noting explicitly on issue 11: the alpha-compositing work is already done; 11 only needs `id → Brush` resolution and to honor the carried `alpha`. Prevents 11 from re-deriving opacity. Cross-link, lives in `:vektor-core`/`:vektor-render`.
- Style DSL / `copy`-builder for authoring fixtures and tests — every cascade test and smoke fixture currently hand-constructs `Style(fill=…, stroke=…, …)` with 13 nullable fields. A tiny `style { fill(Red); stroke(Blue, width=2f); dash(4f, 2f) }` builder (and `ResolvedStroke` sugar like `solidStroke(color, width)`) would make the test suite and any programmatic-SVG API dramatically more readable, and double as the public construction API once VeKTor supports building docs in code rather than only parsing them. Lives in `:vektor-core`.
- `currentColor` as a runtime theming knob — the cascade resolves `currentColor` against the seeded root `color`, which today is always `SvgInitialValues.COLOR` (black). Expose `renderTree(currentColor: Color = …)` (or a `Vektor(..., tint: Color?)` param) so a single icon authored with `fill="currentColor"` recolors to match `LocalContentColor` — exactly how Material icons behave. The mechanism is already in place; it just needs the root seed to be a parameter instead of a constant. Lives in `RenderTree.kt` + `:vektor-compose`.
- Cascade snapshot/golden test from the resolved tree — `InheritingCascadeStyle` output is a plain immutable `SvgDocument`, so a `cascade(doc).toDebugString()` golden (resolved fill/stroke/opacity per node id) gives a fast, pixel-free regression net that pinpoints *which attribute on which node* drifted — far cheaper to debug than an SSIM delta. Pairs well with a fixture-diff dashboard that renders this alongside the resvg score. Lives in `:vektor-core` commonTest, feeding the score-probe tooling.
