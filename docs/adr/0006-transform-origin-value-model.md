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
`vektor-core/…/projection/internal/domain/TransformPivot.kt` (split out of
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
  `projection/internal/domain/TransformPivot.kt` — `pivotedCtm` is called at every leaf
  and container assembly site (`ShapeProjection.pathLike`,
  `ContainerProjection.container`, `projectText` in `ProjectGeometry.kt`,
  `ImageProjection.image`).
- **Out of scope — `transform-origin` on reference elements
  (amended 2026-12-29):** `transform-origin` on `<clipPath>` (pivoting
  `clipPathUnits`), `<linearGradient>` / `<radialGradient>` (pivoting
  `gradientTransform`) and `<pattern>` (pivoting `patternTransform`) is not
  implemented and not planned. VeKTor supports SVG 1.1 in full and SVG 2 only
  in part; this SVG 2 form is outside that part, and Firefox and Safari do not
  support it either. Its six reference fixtures stay skipped.
- **Known limitation — `transform-box` override (deferred):**
  Only the default `view-box` reference is implemented. `fill-box`,
  `stroke-box`, and `content-box` (element bounding-box variants) are not
  supported; authoring an explicit `transform-box` override is ignored.
- **`em`/font-relative lengths:** the parser turns `em`/`ex` origin lengths into
  user units with the element's computed font size.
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

## Amendment — 2026-12-27: the viewport around the element, and its font size

Decision 2 measures the root `viewBox` for every element, from the corner where
it starts. Browsers measure the viewport that the element stands in, from the
point 0,0. The pivot now does the same. This replaces the rules of Decision 2 and
removes two known limitations, "`em`/font-relative lengths" and "nested viewports".

**Box.** A percentage or a keyword measures the nearest viewport around the
element, in the user units inside it:

- in a nested `<svg>`, its `viewBox`, else its own size;
- in a `<symbol>` that a `<use>` draws, its `viewBox`, else the `width` and
  `height` of the `<use>`, and for a missing side that of the viewport around;
- else the root `viewBox`, else the absolute `width` and `height` of the root.

The box starts at the point 0,0 there, also when the `viewBox` starts at another
point: with `viewBox="100 0 200 200"`, `center` is the point 100,100. So a length
is the coordinate itself and needs no viewport. Only a percentage in a document
without any of these sizes still leaves the transform as it is.

The outermost `<svg>` is the exception. It is a box of the page, so its own origin
starts at the corner of that box, where its `viewBox` starts: with the same `viewBox`,
its `center` is the point 200,100. Its initial origin is `center`, not `0 0`. The parser
writes that into the model for a root with a transform; `null` there still means the point 0,0.

**Copies and definitions.** What a `<use>` copies stands in the viewport of the
copy. The content of a `<mask>`, `<clipPath>`, `<marker>` or `<pattern>`, a path that
text follows and what an `<feImage>` draws stand in the viewport around the
definition. A `<symbol>` around a definition does not count, as for the other
percentages of a definition.

**Font size.** `em` and `ex` measure the computed font size of the element that has
the origin, also when it is a `<use>` or gets the size from a style rule.

**One place.** Only the projection resolves an origin, after the cascade. The
expansion of a `<use>` of one shape folds both transforms into one matrix. When one
of the two has an origin, it now keeps them apart, as a group around the shape, and
the projection makes the one shape of it, so that such a `<use>` is still a legal
child of a `<clipPath>`. Without an origin nothing changes. The projection carries
the viewport down its walk, and the viewport is a part of the key of the memo,
because an edit of a nested `viewBox` leaves the elements inside it equal.

**Visible part.** With a visible part given, the transform of the root, with its
origin, now counts when an element is left out: the visible part is mapped into the
coordinates inside the root.
