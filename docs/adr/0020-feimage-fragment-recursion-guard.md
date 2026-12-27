# ADR-0020 — feImage fragment lowering and the shared recursion-guard policy

- Status: Accepted (2026-07-03)
- Deciders: ParsleyJ
- Related: issue #214 (FLT-15 feImage), issue #184a (SVG-in-`<image>`),
  ADR-0018 (filter graph model)

## Context

`feImage` with a fragment href (`href="#id"`) draws a document element as
a filter GENERATOR. The referenced element may itself carry a filter whose
`feImage` references the first element (mutual recursion,
`filters/feImage/recursive-links-*`), or reference the very element being
filtered (`self-recursive`). SVG requires such references to be treated as
invalid; an implementation must not loop. The same problem shape returns
in #184a, where an SVG document referenced by `<image>` can reference its
referencing document.

## Decision 1 — fragments lower at projection through the existing `visited` set

`projectFragment` in `FilterProjection.kt` uses the shared
[`ProjectionScope.lower`](../../vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/projection/internal/domain/ProjectionScope.kt)
to project the referenced element. `projectFragment`:

1. refuses any id already in the projection's ambient `visited` set (the
   same set that guards `<use>` and `clip-path` cycles) — reporting one
   Warning and returning `null`, which the projection lowers to a
   transparent generator (`DISABLED_GENERATOR`) so the primitive yields
   EMPTY output rather than dropping the filter;
2. otherwise projects the referenced element with `visited + id`, so any
   nested feImage (or use/clip) that would re-enter the same id is refused
   at whatever depth it appears.

**The policy, stated once (shared with #184a):** *reference-expansion
recursion is guarded by a single string-id visited set threaded down the
projection; entering a reference adds its id for the WHOLE subtree, and a
repeat refuses with a warning and empty output — never an error, never a
partial expansion.* #184a's SVG-in-image re-entry must reuse this set (or
key it by asset URL where ids do not exist) rather than invent a second
mechanism.

### Amendment — 2026-12-27

SVG pictures inside pictures have no visited set any more: the limit of four
levels alone ends a file that contains itself. The set held hashes of the bytes,
because a decoder does not know the URL, and two different files with the same
hash made the inner one disappear. A file that contains itself is now drawn four
levels deep, as other files are, and the fifth level stays empty without a warning.

## Decision 2 — fragments rasterize at the render seam, not in core

The projection stores the projected fragment (`ImmutableList<Renderable>`)
on `RenderEffectSpec.ImageFragment`; the renderer rasterizes it into an
offscreen over the filter region — at the canvas's current device scale so
the root viewBox fit does not blur it — and feeds it to the graph as
`ImageFilter.makeImage`. Core stays measurement-free (R5); the offscreen
is a render-only concern, mirroring how `MaskSpec.content` is drawn. The
`renderWithEffect` seam gained a `drawNodes` callback so the platform
actual can draw projected nodes through the renderer's normal dispatch.

## Consequences

- The four recursion fixtures pin at 99–100 (the guarded primitive renders
  nothing, matching resvg).
- A fragment referencing an element ABOVE the filtered element in the tree
  is projected fresh (ids are only added along the reference chain), so
  legitimate reuse (`link-to-g`, `link-to-use`) is unaffected.
- Rasterized fragments are sampled once (LINEAR); chained feImage
  (`chained-feImage`) re-rasterizes per filter and softens — an accepted
  limitation recorded in `expected.toml`.
