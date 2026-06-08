# 11 — `<defs>` + gradients (linear + radial)

Status: ready-for-human

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

`<defs>` element + `<linearGradient>` + `<radialGradient>` + full `Paint.Ref` resolution in `projectGeometry`. With this, gradient-using SVGs render correctly — a large class of real-world icons and illustrations.

**Domain (`:vektor-core`):**

- `SvgDefs(children: ImmutableList<SvgNode>)` — definitional container. Implements `Container`. Children are NOT rendered directly; they live in the id index for `Paint.Ref` resolution.
- `SvgLinearGradient(id: String?, x1: Length, y1: Length, x2: Length, y2: Length, gradientUnits: GradientUnits, gradientTransform: Affine, spreadMethod: SpreadMethod, stops: ImmutableList<SvgStop>)`.
- `SvgRadialGradient(id: String?, cx: Length, cy: Length, r: Length, fx: Length?, fy: Length?, gradientUnits: GradientUnits, gradientTransform: Affine, spreadMethod: SpreadMethod, stops: ImmutableList<SvgStop>)`.
- `SvgStop(offset: Float, stopColor: Color, stopOpacity: Float)`.
- `GradientUnits` enum: `USER_SPACE_ON_USE`, `OBJECT_BOUNDING_BOX` (default).
- `SpreadMethod` enum: `PAD` (default), `REFLECT`, `REPEAT`.
- `Paint.Ref(id: String)` already exists from issue 09.

**Parser (`:vektor-parser`):**

- `<defs>`, `<linearGradient>`, `<radialGradient>`, `<stop>` all recognized.
- `gradientTransform=` parsed via `TransformParser`.
- `offset=` accepts both `0.5` and `50%` forms (normalize to `0..1`).
- `stop-color` + `stop-opacity` parsed (presentation attributes on `<stop>`).

**Projection (`:vektor-core`):**

- `projectGeometry` skips `<defs>` content and gradient definitions (they emit zero direct Renderables).
- When a `Paint.Ref(id)` reaches projection (on a leaf's `fill` or `stroke.paint`), look up the gradient by id:
  - Resolve coords per `gradientUnits`: `OBJECT_BOUNDING_BOX` means coords are relative to the bounding box of the element being painted (0..1 in each axis); `USER_SPACE_ON_USE` means user coordinates.
  - Apply `gradientTransform` to the resolved coords.
  - Emit a `ResolvedPaint.Gradient` variant carrying everything the renderer needs (start/end or center/radius/focal, stops, transform, spread, units) so the renderer never needs to look up the gradient definition.

`ResolvedPaint` grows:

```kotlin
sealed interface ResolvedPaint {
    data object None : ResolvedPaint
    data class Solid(val color: Color, val alpha: Float) : ResolvedPaint
    sealed interface Gradient : ResolvedPaint {
        val stops: ImmutableList<SvgStop>
        val transform: Affine
        val spreadMethod: SpreadMethod
    }
    data class Linear(...) : Gradient
    data class Radial(...) : Gradient
}
```

**Render (`:vektor-render`):**

- `Brush` translator: `ResolvedPaint → Brush`. `Solid → SolidColor(color)`. `Linear → Brush.linearGradient(...)`. `Radial → Brush.radialGradient(...)`. Handle `spreadMethod` via Compose's `TileMode` (PAD → Clamp, REFLECT → Mirror, REPEAT → Repeated).
- `SvgRenderer.draw` for `PathLike` with a `ResolvedPaint.Gradient`: `drawPath(path, brush = brush, alpha = alpha, ...)`.

**Tests:**

- `projectGeometry` test: a fixture with `<linearGradient id="g1">` referenced from a circle's `fill="url(#g1)"` produces a `PathLike` with `ResolvedPaint.Linear` carrying the right coords for both `gradientUnits` modes.
- `projectGeometry` test: unresolved `Paint.Ref("nope")` falls back to `Color.Transparent` per PRD lenient-runtime rule + appends an `SvgIssue` to the observable list.
- Render test: rasterize a linear gradient + radial gradient + verify pixel sampling at gradient endpoints matches stop colors within tolerance.
- Resvg suite: gradient fixtures graduate.

**Demo:**

`App()` adds a circle filled with a linear gradient and a rect filled with a radial gradient. Both gradients defined in a `<defs>` block.

## Acceptance criteria

- [ ] `<defs>`, `<linearGradient>`, `<radialGradient>`, `<stop>` all parse correctly.
- [ ] Both `userSpaceOnUse` and `objectBoundingBox` units resolve correctly on every shape they can paint.
- [ ] `gradientTransform=` composes correctly.
- [ ] All three `spreadMethod` modes render visibly correctly (asserted by pixel sampling at out-of-range coords).
- [ ] Unresolved `Paint.Ref` falls back to transparent + appends an `SvgIssue`.
- [ ] Resvg suite: gradient fixtures graduate; no regressions.
- [ ] All four KMP demos build and run; the new gradient examples render correctly.
- [ ] Headless JVM CI test passes.

## Blocked by

- `09-paint-inheritance-style-cascade.md`
