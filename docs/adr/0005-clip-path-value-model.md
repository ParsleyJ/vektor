# 0005 — `clip-path` Value Model (`ClipPathValue` sealed type)

- Status: Accepted (2026-06-24); partly superseded by [ADR-0007](0007-filter-value-model-and-css-filter-functions.md)
- Deciders: ParsleyJ

## Context

Before MSK-2, `Style.clipPath` was typed `String?` and carried only the
bare fragment id from a `url(#id)` reference. This was sufficient while
only `<clipPath>` element references were supported, but CSS basic shapes
(`circle()`, `ellipse()`, `inset()`, `polygon()`, `path()`) require
additional structure: a shape geometry value *and* a reference box against
which its lengths and percentages resolve. A bare `String?` cannot
distinguish a reference id from a serialised shape, and cannot carry the
geometry or box data alongside it.

The `filter` property remained `String?` throughout this change: it only
ever carries a `url(#id)` reference, so widening it to a sealed type would
add complexity with no benefit.

## Decision

Introduce `sealed interface ClipPathValue` with two arms:

- `Ref(id: String)` — the `url(#id)` form; preserves the observable
  behaviour of the old `String?` field byte-for-byte.
- `Shape(shape: BasicShape, referenceBox: GeometryBox)` — a CSS
  `<basic-shape>` paired with its reference box.

`Style.clipPath` becomes `ClipPathValue?`, where `null` encodes `none`/
unset (the SVG initial value). There is no non-null variant for "no clip";
`null` IS the concrete initial value, consistent with `filter` and
`fontFamily`. `Style.INITIAL` leaves `clipPath` null by design.

`BasicShape` is a `sealed interface` with five data-class arms
(`Circle`, `Ellipse`, `Inset`, `Polygon`, `Path`). `ShapeRadius`
(`Fixed`/`ClosestSide`/`FarthestSide`) covers the radius argument of
`circle()` and `ellipse()`, including the CSS keyword defaults.
`GeometryBox` is an enum (`BorderBox`, `FillBox`, `StrokeBox`, `ViewBox`);
when no box is authored, the parser defaults to `BorderBox`, as CSS Masking
says. An SVG element has no border box, so its stroke box counts instead.

## Consequences

- **Migration surface:** the change touched cascade, resolved-style,
  `ExpandUses`, the build DSL (`StyleScope.clipPath`), and sample files.
  All call sites that previously passed a bare `String` id now construct
  `ClipPathValue.Ref(id)`.
- **Reference-box resolution:** `StrokeBox` and `ViewBox` geometry is
  correct in the model but the resvg golden fixtures for those values show
  a white-background rendering artefact (the resvg harness's own
  limitation, not a model or projection bug); these cases are noted as
  known fixture caveats, not failures.
- **`filter` not widened:** `filter` deliberately stays `String?`; it
  carries only `url(#id)` references and requires no structural extension.
- **Exhaustive dispatch:** because `BasicShape` and `ClipPathValue` are
  sealed, every projection and cascade site exhaustively branches with a
  `when` and no `else` — adding a new arm breaks all sites at compile time.

## Amendment (2026-12-27) — default reference box

The default reference box changed from `FillBox` to `BorderBox`. For an SVG
element, its stroke box is used instead.
