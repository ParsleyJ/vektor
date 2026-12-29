# 0032 — Hit testing over the Renderable tree

- Status: Accepted (2026-12-09)
- Deciders: ParsleyJ

## Context

Interactive demos need to answer "what is under the pointer?" against the
projected tree. The tree is the render command form (ADR-0029 vocabulary): no
ids beyond `NodeId`, no inheritance, geometry already in node-local space. Hit
testing has to match what the user sees as painted, so it must follow the same
visibility and paint decisions as drawing, without a renderer or a glyph
measurer in core.

## Decision

1. `List<Renderable>.hitTest(point)` returns the `NodeId` of the topmost painted
   leaf, or `null`. `hitTestAll(point)` returns every such leaf, topmost first.
   `hitTest` is the first element of `hitTestAll`. `point` is in the space the
   roots' CTMs are applied in: user space for `prepared.tree`, pixel space for
   `canvasTree(fit)`.
2. Traversal visits children in reverse, depth first, so later siblings and
   deeper nodes are on top. Each node maps the point into its own space with the
   inverse of its absolute CTM. A node whose CTM is not invertible is skipped
   with its subtree.
3. Leaves: `PathLike` hits by fill (not `ResolvedPaint.None`, under `fillRule`,
   subpaths implicitly closed) or by stroke (within `width / 2` of any flattened
   segment), after a quick reject on `localBounds`. `ImageLike` hits inside
   `dst`. `TextLike` hits inside `localBounds` when a run is visible. `SlotMarker`
   hits inside `bounds`. Hidden leaves never hit.
4. Clips: a node's `ClipDefinition` must admit the point. Its children are a
   union, each mapped through its own `ctm`, and the chained `intersect` is
   applied on top. A clip with no children admits nothing.
5. Containers are never returned. A container's `clip` gates its whole subtree.
   Its `viewportRect` does not: the painter fills the viewport but never clips to
   it, so hit testing follows what is painted. A hit inside a child returns that
   child.
6. `<use>` expands to geometry carrying the `<use>`'s `NodeId`, so a hit on it
   resolves to the `<use>`.

## Ceilings

These are deliberate simplifications, and each is documented at its site:

- Stroke caps, joins and dashes are ignored. The stroke band is a distance test
  to the flattened centre line, so corners and line ends are round.
- Masks and filters are ignored. A point in a masked-out area still hits.
- Text is glyph-less: the hit area is the construction-time `localBounds`
  estimate, not the drawn glyphs.
- `hitTest` walks the whole tree on each query, and each path query re-flattens
  its geometry. Both are O(size of the tree) per call. Add an early exit or a
  cached flattening when pointer move rates require it.

## Consequences

- Public surface grows by `hitTest` and `hitTestAll` in
  `projection/HitTest.kt`. Helpers stay `internal`: point-in-outline and
  segment distance in `projection/internal/domain/PointInPath.kt`, and the per-variant
  predicates in `projection/internal/domain/HitTesting.kt` and `HitClip.kt`.
- `path/internal/domain/PathFlattening.kt` gains an `internal` chord helper,
  `flattenedChords(closeSubpaths)`, so hit testing reuses the existing curve
  flattening instead of copying it. The default stays the open geometry that
  `length` and `pointAtLength` rely on.

## Amendment — 2026-12-24

The decisions above are kept as written, with one addition to decision 1:
`hitTestAll` returns each `NodeId` once, at its topmost hit. A shape with markers
is painted in several parts that share its id (ADR-0008 and ADR-0016,
amendments), and it is one element. Its hit area includes its markers.

## Amendment — 2026-12-26

Decision 3 said that `TextLike` hits inside `localBounds`. That box is made for
layers, where a box too small cuts letters off: it reaches as far to the left of the
start of a line as to the right, and two font sizes above and below the baseline.
Text now hits inside the estimated box of its letters, the one that bounding-box
units and slots measure. The ceiling stays: text is glyph-less, so a hit is a hit
on an estimate, one font size for each letter, not on the drawn glyphs.

## Amendment — 2026-12-28 — text clips

Text clips gate hits using the estimated text box, together with the other
clip silhouettes and intersections. Authored masks and filters remain ignored.
