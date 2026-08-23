# 0006 — transform-origin Value Model and viewBox-Relative Pivot Resolution

- Status: Accepted (2026-06-24)
- Deciders: ParsleyJ

## Context

SVG2 `transform-origin` relocates the pivot about which an element's
`transform` is applied. Without it, the transform matrix `M` is applied
directly; with a pivot `o = (ox, oy)`, the effective matrix is
`T(ox,oy) · M · T(−ox,−oy)`. This is a pure post-parse, pre-render
computation: there is no `transform-origin` attribute on the parsed model
node; it arrives only as a `Style` field and is resolved to user-space
coordinates at projection time.

Before STR-5 (issue #182), no `transform-origin` support existed. Authoring
a pivot (e.g. `transform-origin: center`) had no effect; the element
transformed about the SVG canvas origin unconditionally.

The property requires two decisions that are independent but interact:

1. **What type represents an authored `transform-origin` value?**
2. **Against which reference box do percentage and keyword values resolve
   at projection time?**

Decision 2 is non-obvious. SVG2 §17.8 defines `transform-box` (default
`view-box`) as the selector; for the most common authoring patterns
(`center`, `50% 50%`, `top left`) the wrong choice is visually incorrect
on nearly every real SVG.

## Decision 1 — Value Model

Introduce `sealed interface OriginComponent` with two arms:

- `Len(length: Length)` — a concrete length value (e.g. `10px`, `2em`,
  unitless user-space).
- `Percent(fraction: Float)` — a fractional position where `0f` is the
  start edge and `1f` is the end edge of the reference box. The `fraction`
  is stored as a ratio, not a raw CSS percentage number: `50%` → `0.5f`.

CSS positional keywords are normalised to `Percent` at parse time:
`left` / `top` → `Percent(0f)`, `center` → `Percent(0.5f)`,
`right` / `bottom` → `Percent(1f)`. No keyword variant exists in the model;
keyword semantics live exclusively in the parser.

`Percent` and `Len` are deliberately distinct arms rather than a
single `Length` value because they resolve differently at projection time
(see Decision 2). Collapsing them into one type (by treating `50%` as
`Length(50, PERCENT)`) would force the projection to re-inspect the unit
to branch on resolution — defeating the purpose of a sealed type.

`data class TransformOrigin(x: OriginComponent, y: OriginComponent)` pairs
the two axis components. The two axes always carry the x-component in `x`
and y-component in `y`, regardless of authoring order
(`top left` == `left top` — the parser normalises axis assignment).

`Style.transformOrigin: TransformOrigin?` holds the authored value.
`null` IS the SVG initial value (`transform-origin: 0 0`). There is no
non-null encoding of "no custom pivot"; the field's absence is carried by
the nullable, exactly as `Style.clipPath` and `Style.filter` do.
`Style.INITIAL` does NOT seed `transformOrigin` — it stays `null` by
design, matching the `clipPath` / `fontFamily` / `filter` null-is-initial
convention.

## Decision 2 — Resolve the Pivot Against the SVG Viewport viewBox

The SVG2 default `transform-box` is `view-box`. The reference box is the
root `<svg>` element's `viewBox` attribute — a rectangle with origin
`(viewBox.x, viewBox.y)` and extent `(viewBox.width, viewBox.height)`.

Resolution rules per axis:

- `OriginComponent.Percent(f)`:  `viewBoxMin + f * viewBoxExtent`
- `OriginComponent.Len(length)`: `viewBoxMin + length.resolve(ctx)`,
  where `ctx` uses `viewBoxExtent` as the viewport reference length (so
  embedded percentage-lengths also resolve against the viewBox; px/pt/mm
  are unaffected).

**This was not the first implementation.** An initial version resolved the
pivot against the element's own bounding box, following the precedent of
`clip-path`'s `fill-box` / `object bounding box` default. That choice is
wrong for `transform-origin`:

- The SVG2 spec mandates `transform-box: view-box` as the default for
  `transform-origin` on graphical elements (not `fill-box`).
- resvg fixture comparisons proved the mismatch: `transform-origin: top left`
  produced a pivot of `(0, 0)` (the viewBox origin), not the bbox corner;
  `transform-origin: 25% top` on a 200×200 viewBox produced pivot
  `(50, 0)` — 25% of the viewBox width 200, not 25% of the element's bbox.
  Both fixtures failed under the bbox model and passed once switched to
  view-box.
- For elements centered in the viewBox the two references coincide; the
  error only manifests off-center, which masked the bug in casual testing.

The pivot is resolved by the file-private `resolveAxis` and assembled into
the effective matrix by `pivotedCtm` in
`vektor-core/…/projection/internal/TransformPivot.kt` (split out of
`BasicShapesProjectGeometry` in #267), both called at projection time (stage 3).

## Decision 3 — Null Fast-Path

When `style.transformOrigin == null`, `pivotedCtm` returns `node.transform`
unchanged — no matrix construction, no viewBox lookup.

This fast-path is the regression-safety guarantee: every element that did not
author `transform-origin` produces a `ctm` byte-identical to the pre-STR-5
output, even if `pivotedCtm` is now called unconditionally for all
node types. The fast-path was verified by running the full resvg golden
suite before any fixture was promoted to non-skipped.

A secondary null-return from `pivotedCtm` exists when `style.transformOrigin`
is non-null but the root `<svg>` carries no `viewBox` attribute: without a
reference box the pivot cannot be resolved, so the function falls back to
returning `node.transform` unchanged. This is lenient; all in-scope fixtures
declare `viewBox`.

## Consequences

- **Consequences (done):** `TransformOrigin` and `OriginComponent` are pure
  value types (sealed interface / data class); they carry no projection
  logic. Pivot resolution is wholly contained in
  `projection/internal/TransformPivot.kt` — `pivotedCtm` is called at every leaf
  and container assembly site (`ShapeProjection.pathLike`,
  `ContainerProjection.container`, `projectText` (formerly
  `TextProjection.text`, folded into `ProjectGeometry.kt` by
  arch-review-2/projection-scope-seam), `ImageProjection.image`).
- **Known limitation — `transform-origin` on reference elements (deferred):**
  `transform-origin` on `<clipPath>` (pivoting `clipPathUnits`),
  `<linearGradient>` / `<radialGradient>` (pivoting `gradientTransform`),
  `<pattern>` (pivoting `patternTransform`), and `<textPath>` is NOT
  implemented. The fixtures for those forms remain skipped and are tracked
  as a follow-up.
- **Known limitation — `transform-box` override (deferred):**
  Only the default `view-box` reference is implemented. `fill-box`,
  `stroke-box`, and `content-box` (element bounding-box variants) are not
  supported; authoring an explicit `transform-box` override is ignored.
- **Known limitation — `em`/font-relative lengths:**
  `resolveAxis` uses a hard-coded `fontSize = 16f` when constructing its
  `LengthContext`. `em`/`ex` origin lengths therefore resolve against the
  CSS `medium` default, not the element's actual computed font size. A
  threaded font context is needed; deferred.
- **Known limitation — nested viewports:**
  The pivot always resolves against the root `<svg>` viewBox. An element
  inside a nested `<svg>` or behind an intervening `<g transform>` does
  not get a viewport-local pivot frame; it shares the root frame.
- **Alternatives considered:**
  - *Parse-time bbox resolution*: rejected — `<g>` has no parse-time bbox;
    even leaf shapes cannot compute a bbox without a full layout pass.
    Projection already holds the viewport uniformly; resolve there.
  - *Element bbox reference*: rejected — proven wrong by resvg fixtures;
    see Decision 2 above.
