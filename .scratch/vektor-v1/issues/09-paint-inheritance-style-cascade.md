# 09 — Paint inheritance + style cascade + stroke

Status: ready-for-human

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
