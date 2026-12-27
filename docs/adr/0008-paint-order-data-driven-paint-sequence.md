# ADR-0008 — `paint-order` and Data-Driven Paint Sequence

- Status: Accepted (2026-06-26)
- Deciders: ParsleyJ

## Context

SVG `paint-order` (SVG2 §11.4) lets authors control the sequence in which
fill, stroke, and markers are painted onto a shape. Before PAI-6 (issue #180),
`ComposeCanvasRenderer.drawShape` hardcoded fill-then-stroke: fill was always
painted first, stroke second, markers not at all (unimplemented). Ignoring
`paint-order` means stroked text with no fill cannot be authored correctly —
the stroke is always buried under the fill.

The property requires two decisions:

1. **What type represents a `paint-order` sequence in the model?**
2. **How does `drawShape` consume the resolved sequence without hardcoding?**

## Decision 1 — `enum class PaintOrderSlot` + `ImmutableList` permutation

Introduce `enum class PaintOrderSlot { FILL, STROKE, MARKERS }`.
`Style.paintOrder: ImmutableList<PaintOrderSlot>?` carries the authored
3-permutation, and `ResolvedStyle.paintOrder: ImmutableList<PaintOrderSlot>`
exposes the non-nullable resolved value (defaulting via
`SvgInitialValues.PAINT_ORDER`).

An `enum` was chosen for the slot type (not a sealed interface) because the
three keywords (`fill`, `stroke`, `markers`) have no payload; they are pure
labels. This follows the `FontStyle` / `Visibility` / `ImageRendering`
precedent in this codebase: sealed sums carry data, enums label distinct
states.

`Style.paintOrder` is **NOT seeded in `Style.INITIAL`**. This follows the
`visibility` / `textDecoration` null-propagation precedent, chosen here
specifically because the value is an `ImmutableList`: seeding a non-null list
in `INITIAL` would mean every unset node's `Style` carries a distinct list
object and loses copy-on-write node identity (the invariant that
`CascadeStyleTest` guards with `assertSame`). Leaving the field `null` and
defaulting it at the `ResolvedStyle` boundary (via `?: SvgInitialValues.PAINT_ORDER`)
keeps the identity invariant intact for the overwhelming majority of nodes that
never set `paint-order`.

The canonical initial order (`FILL, STROKE, MARKERS`) is the single source of
truth in `SvgInitialValues.PAINT_ORDER`. The parser module (which is internal
to `SvgInitialValues`) maintains its own local `private val CANONICAL_PAINT_ORDER`
for the `"normal"` keyword fast-path and omitted-slot completion; this is not
redundancy — `SvgInitialValues` is `internal` to `:vektor-core` and cannot be
accessed from `:vektor-parser`.

## Decision 2 — Data-driven `drawShape` loop

`drawShape` iterates the resolved `paintOrder` list and dispatches each slot
with an exhaustive `when (slot)` expression:

```
for (slot in paintOrder) {
    when (slot) {
        PaintOrderSlot.FILL    -> paintPath(path, fill, Fill)
        PaintOrderSlot.STROKE  -> {
            if (stroke != null) {
                paintPath(path, stroke.paint, stroke.toComposeStroke())
            }
        }
        PaintOrderSlot.MARKERS -> { /* inert — PAI-9 */ }
    }
}
```

The `else` branch is intentionally absent. Any future addition of a new
`PaintOrderSlot` arm will produce a compile-time exhaustiveness error at every
`when` dispatch site rather than silently falling through. The canonical
`FILL → STROKE → MARKERS` ordering produces byte-identical output to the old
hardcoded fill-then-stroke path, which is why all pre-existing fixtures
continue to pass.

## Consequences

- **All 14 `painting/paint-order` resvg fixtures graduate at SSIM floors 88–93.**
  The fill/stroke reorder is the dominant signal; the negligible MARKERS gap
  does not push any fixture below graduation.
- **MARKERS slot is inert.** `marker-start`/`-mid`/`-end` are
  unimplemented (deferred to PAI-9). The slot is parsed, cascaded, and
  positioned correctly in the permutation so that the authored paint sequence
  round-trips and is ready for PAI-9 with no model changes.
- **Text has its own order.** Every resolved run of a `<text>` carries its fill, its
  stroke and its `paint-order`; the renderer paints neighbouring runs of one style
  together, first the underline and overline, then the letters, then the line through
  them, each in that order. Text has no markers.
- **Raise fixture floors when PAI-9 lands.** The SSIM gap attributable to
  missing markers should narrow once the MARKERS slot paints real marker
  geometry; re-baseline the `painting/paint-order` floors at that point.
- **CascadeStyleTest `assertSame` invariant is preserved.** Because
  `paintOrder` is null in `Style.INITIAL` and unset nodes stay null through
  the cascade, the copy-on-write identity test continues to hold without
  fixture changes.

## Amendment — 2026-12-24

The decisions above are kept as written. Two of their statements no longer
hold: the MARKERS slot is no longer inert, and markers follow `paint-order`.

### Decision 3 — Markers are placed by the projection

A shape with markers projects to one `Container` that stands for the element
(ADR-0016, amendment). Its children follow the resolved sequence: the slots
before `MARKERS` in one `PathLike`, the marker instances, then the slots after
`MARKERS` in a second `PathLike`. So fill and stroke are split in two parts only
when the markers come between them. `drawShape` itself never paints a marker:
its `MARKERS` arm stays empty.

The container and both parts carry the shape's node id. Transform, clip,
opacity, blend mode, mask and filter sit on the container or around it, so each
applies once to fill, stroke and markers together. Hit testing reports the id
once (ADR-0032, amendment), and a slot on the element takes the place of all of
its parts.
