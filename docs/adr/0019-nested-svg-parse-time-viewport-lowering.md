# ADR-0019 — Nested `<svg>`: parse-time viewport lowering

- Status: Accepted (2026-07-02)
- Deciders: ParsleyJ
- Related: issue #179 (STR-4), ADR-0016 (marker projection-time
  expansion), the symbol-viewport synthesis in `ExpandUses.kt`

## Context

A nested (non-root) `<svg>` establishes a new viewport: a coordinate
system at (`x`,`y`) of size (`width`,`height`), its `viewBox` mapped in
via `preserveAspectRatio`, contents clipped to the viewport unless
`overflow` says otherwise. Until #179 the parser warned and dropped the
subtree.

Issue #179 left one design question open: **how to reuse the symbol
viewport synthesis cleanly**. `ExpandUses` already synthesizes exactly
this shape for `<use>` → `<symbol>` — a `<g>` carrying the `viewBoxFit`
transform plus a synthetic `<clipPath>` — but it runs at projection time
and is keyed to `<use>` targets; a nested `<svg>` is not a `<use>`
target. The options:

(a) factor the symbol synthesis into a shared helper invoked from both
    symbol expansion and a new nested-svg projection step;
(b) add a dedicated viewport-projection step in `RenderTree`;
(c) lower nested `<svg>` **at parse time** to the same *shape* the
    symbol path synthesizes, without sharing code.

A second problem gates the choice: `%` lengths on the nested `<svg>`
(and on shapes inside it) must resolve against the **parent viewport**
(SVG §7.10) — resvg's `nested-svg-with-rect-and-percent-values` fixture
is explicit that the *nearest* ancestor viewport wins, not the root.
Projection resolves percentages against the single root viewBox
(`ctx.doc.root.viewBox`); threading a viewport *stack* through
projection would touch the memoization key (`ProjectionKey` /
`ViewportBucket`) and every cached-projection seam.

## Decision — option (c): parse-time lowering + a parse-time viewport stack

The parser dispatch's `"svg"` entry routes to `parseNestedSvg`, which
lowers the element while parsing it:

```
outer <g>  (authored style/id, transform · translate(x, y))   ← match-keyed
└─ viewport <g>  (synthetic clip-path ref; ABSENT when unclipped)
   ├─ <clipPath id="__vektor-nested-svg-viewport-…"> rect(0,0,w,h)
   └─ inner <g>  (viewBoxFit(viewBox, w×h, preserveAspectRatio))
      └─ …children…
```

`ParseContext` gains a **viewport stack**: the root `<svg>` seeds it
(its `viewBox`, else its absolute `width`/`height`), and each nested
`<svg>` pushes its own viewport (its `viewBox`, else its resolved size)
around its children's parse. Percentages on nested-svg geometry and on
shape coordinates (`readCoordAttr`) resolve against the innermost
viewport — which also delivered `%` coordinates for plain shapes
(`shapes/rect/percentage-values-*`, `shapes/ellipse/percent-values`,
`shapes/line/percent-units` graduate).

Why not (a)/(b): the shared-helper factoring buys little — the symbol
path's inputs (`use.width/height` override chain, context-paint
substitution, `reident`) are `<use>`-specific, so a "shared" helper
degenerates to two call sites passing mostly different arguments — and
both (a) and (b) leave the `%`-against-parent-viewport problem unsolved
unless projection also grows a viewport stack, which is exactly the
invasive change this decision avoids. Parse-time lowering keeps
projection, caching, and the renderer entirely unchanged: the output is
plain `SvgG`/`SvgClipPath` nodes that every downstream stage already
understands, and `<use href="#nested-svg-id">` works for free because
the wrapper is an ordinary `<g>` target.

### Sub-decisions

- **The synthetic clip ref lives on its own match-key-less middle
  group**, not on the outer wrapper: the author-CSS cascade REBUILDS a
  match-keyed node's style from its captured attributes, so a synthetic
  `clip-path` on the outer `<g>` would be wiped. The middle group is
  invisible to the cascade; the outer wrapper carries only authored
  state.
- **Clip only when a size was authored** (`width` or `height` present):
  resvg (`nested-svg-one-with-rect-and-one-with-viewBox`) does not clip
  a nested `<svg>` that declares only a `viewBox`.
- **`overflow: auto` behaves as `visible`** on SVG viewport elements
  (SVG 2 §14.3.3; resvg `nested-svg-with-overflow-auto` agrees). Only
  the unset default (UA `hidden`), `hidden`, and `scroll` clip. The
  symbol path's stricter reading (`auto` clips) is left unchanged —
  no symbol fixture exercises it.
- **Authored size ≤ 0 disables rendering** (SVG §5.1.2): the subtree is
  consumed and dropped.

## Known limitations (accepted)

- `width`/`height` on a `<use>` referencing a nested `<svg>` should
  override the target's size (SVG 1.1 §5.6); the viewport is baked
  before `<use>` resolution, so the override does not apply
  (`structure/use/xlink-to-svg-element-with-{rect,viewBox,width-height-on-use}`
  stay `"fail"` sentinels).
- An `overflow: visible` delivered via a `<style>` CSS rule (not a bare
  attribute / inline `style=""`) is not seen — the same pre-cascade
  read limitation as the symbol path.
- Percentages and `em`/`ex` resolve at parse time, against the parent viewport
  and the element's computed font size.
- The XML-robustness tail of `structure/svg/` (ENTITY references,
  namespace prefixes, encoding, id validation) is parser
  infrastructure, tracked separately from #179 per the issue's scope
  note — explicit skips in `expected.toml` carry the live scores.

## Amendment — 2026-12-24

The decisions above are kept as written. The second known limitation no longer
holds: an `overflow` that comes from a `<style>` rule is seen. The element's own
attributes decide about the clip when the wrapper is built, and the author-CSS
cascade decides again for each wrapper whose style a rule changes, adding or
removing the middle group.

That limitation also names the symbol path, which never had it: the clip of a
`<symbol>` is made when its `<use>` is expanded, after the rules have been applied.

## Amendment — 2026-12-27

The viewport stack also serves the lengths that CSS sets and the stroke lengths, and a
`<symbol>` with a `viewBox` pushes that `viewBox` while its content is parsed. A `<symbol>`
without one gets its size from each `<use>`, which parsing does not know: percentages in it
measure the viewport around the `<symbol>`.

A nested `<svg>` whose percentages have no viewport to measure counts them as unset, with a
warning, so it is drawn. Before, a `width` or `height` in percent disabled it there.

## Amendment — 2026-12-28

The viewport stack remains a parse-time decision, but the tree shape above is replaced.
Each nested `<svg>` is one `SvgG`, carrying its resolved frame and the authored children
directly. Projection computes the `viewBox` fit and viewport clip from that frame and
the current `overflow`. The element's effects wrap the clipped content; its filter
uses the `viewBox` coordinate space. A `<use>` can override the nested viewport's size.
No synthetic viewport clip definition is stored in the document.

2026-12-28: Clip-path and mask also use the nested `viewBox` coordinate space, like filter.
SVG 2 says `viewBox` leaves the element's `x`, `y`, `width` and `height` alone but sets a new
user coordinate system for its other attributes and its descendants, and CSS Masking resolves
`userSpaceOnUse` in the user coordinate system of the referencing element. Neither names the
nested `<svg>` case; this reading matches the filter handling and Chrome. The viewport clip
itself stays in the parent's space.
On the nested element, a `view-box` clip reference box is its own `viewBox`.
