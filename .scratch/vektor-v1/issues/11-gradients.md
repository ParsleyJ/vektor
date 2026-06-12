# 11 — `<defs>` + gradients (linear + radial)

Status: completed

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

## Comments

**2026-06-13 (implemented):** Shipped in the issue-11/12/16/13 batch
(phase 2). Decisions, findings, and deviations:

- **`ResolvedPaint.Ref` was REMOVED**, not resolved-at-draw: paint
  refs lower at projection through `resolvePaintServer` into
  renderer-ready `ResolvedPaint.Linear/Radial` (all floats, bbox map
  folded into the shader-local transform). Renderers never look up.
- **Linear-light interpolation finding**: most suite references
  interpolate ramps in LINEAR LIGHT while every platform shader lerps
  in encoded sRGB. Bridged by oversampling each stop span through the
  linear-light curve (`linearLightStops`, 64 segments — within one
  byte of the references; 16 was off by 0.06 near black). A MINORITY
  of references (`many-stops`, the stop-color keyword fixtures) use a
  byte lerp instead — the suite is internally inconsistent; we follow
  the majority and pin the rest accordingly (documented in
  expected.toml).
- **UB placeholder finding**: fixtures titled "(UB)" ship a literal
  black-on-transparent "UB" image; any score against them is noise —
  and a fully-unpainted render scores a deceptive 100 because
  Rec601-luma × alpha collapses both to all-zero luma. All "skip".
- **Spec defaults are PERCENTAGES** (`x2=100%`, `cx=cy=r=50%`): in
  userSpaceOnUse they resolve against the viewport (width / height /
  normalized diagonal), not to bare user units — this fixed the whole
  `gradientUnits=userSpaceOnUse` cluster (30 → 99.7).
- **Exact focal radials on Skiko** via two-point conical shaders,
  INCLUDING the SVG2 `fr=` focal radius (real references exist;
  99.8+). Android approximates focal with the center radial
  (documented divergence; the JVM oracle grades the exact path).
- **Singular `gradientTransform` paints nothing + Warning** — Skia
  cannot wrap a non-invertible local matrix (was a hard crash).
- **`stop-color="currentColor"` resolves at the DEFINITION site**
  (cascade rewrite; gradient elements carry an own `color` attribute).
  `stop-color="inherit"` stays unmodeled (single fixture, ref-capped).

Graduations: the full paint-servers tranche (~120 fixtures at floors
90/95 plus documented skips) and ten older gradient-gated sentinels
flipped across structure/defs, painting/fill, painting/stroke,
fill/stroke-opacity, opacity, and structure/use. Pattern refs stay
out of v1.
