# ADR-0028 — SVG pages: nested `<svg data-page>` and single-page documents

- Status: Accepted (2026-12-02)
- Deciders: ParsleyJ
- Related: issue #337 (M3), ADR-0019 (nested `<svg>` lowering), ADR-0025
  (`data-*` map)

## Context

Templates are multi-page SVGs: each page is a nested `<svg>` carrying
`data-page` (ADR-0025). The app has to list the pages and render one page on
its own, with that nested `<svg>`'s viewport and `viewBox` as the canvas.

ADR-0019 lowers every nested `<svg>` at parse time to an outer `SvgG`
(authored style/id, `transform · translate(x, y)`) over an optional viewport
clip and an inner `viewBoxFit` group. The outer group keeps the element's
`data-*` map, so `data["page"]` is already visible. What the lowering lost is
the resolved viewport size: when the clip is absent (no authored size, or
`overflow: visible`) nothing in the tree records `width × height`.

## Decision

### 1 — `SvgG.viewport: NestedSvgViewport?`

`SvgG` gains `viewport: NestedSvgViewport? = null` (last parameter, part of
`equals`). `NestedSvgViewport` holds what the lowering would otherwise bake
away: the resolved `size`, the authored `viewBox` and
`preserveAspectRatio`, and `sizeAuthored` (whether `width`/`height` was
authored, which decides the viewport clip). The `x`/`y` origin is not kept;
it is already folded into the outer group's transform. Overflow stays in the
outer group's style.

The parser sets it on the outer group of every nested `<svg>` with a
resolvable size, through `Build.viewportG(...)` (a public extension in
`vektor-build`, the only module with access to the model constructors; the
parser has none). Ordinary groups and `<a>` keep `null`. Projection and
rendering ignore it, so goldens and parity floors are unchanged.

The synthetic viewport clip ids keep embedding the clip rect's `NodeId`
(`__vektor-nested-svg-viewport-NodeId(raw=…)`), unique per process, so
nodes moved between documents never collide. The writer never writes them
back (see below), and a re-parse mints fresh ones.

**Write-back.** The writer (ADR-0027) writes a viewport-bearing `SvgG` as
`<svg transform=T width height viewBox preserveAspectRatio …>` with
`x = y = 0` (the parser rebuilds the outer transform as `T · translate(0,0)`),
`width`/`height` only when authored, skips the synthetic clip group, and
writes the inner fit group's children directly. `overflow` is now a written
property. Pages therefore survive a write/parse round trip. If the subtree
no longer has the shape the parser builds, the writer emits a Warning and
writes a plain `<g>`. The shape is: one child group; when the size is
authored and overflow clips, that group holds exactly the synthetic
`<clipPath>` (default units, style and transform) with one default-styled
`rect(0, 0, w, h)` matching the viewport, then the inner group; the inner
group's transform equals the `viewBoxFit` and it has no style, id or data.

### 2 — What a page is

A **page** is an `SvgG` with a non-null `viewport` (a lowered nested
`<svg>`) whose data map has the key `"page"`, reached through rendered
groups only: the walk descends `<svg>`, `<g>` and `<a>` and skips
non-rendered subtrees (`<defs>`, `<symbol>`, `<clipPath>`, `<mask>`,
`<pattern>`, `<marker>`, …), so a `data-page` there is not a page. A `data-page` on any other
element (a plain `<g>`, the root `<svg>`) does not make a page. A nested
`<svg>` whose size cannot be resolved (no size anywhere up the chain) has no
viewport and is not a page.

- **Index**: zero-based document order (pre-order walk) among pages, at any
  depth. A page nested inside another page is a page too.
- **Name**: the `data-page` value, raw (ADR-0025).
- **Id**: the element's `id`, or `null`.

API in `vektor-core` (`com.parsleyj.vektor.core.model`):

```kotlin
public data class SvgPage(val index: Int, val name: String, val id: String?, val node: SvgG)
public val SvgDocument.pages: List<SvgPage>
public fun SvgDocument.page(index: Int): SvgDocument
public fun SvgDocument.page(key: String): SvgDocument
```

`page(key)` matches the first page whose `name` equals `key`, then the
first whose `id` equals `key`. Names win over ids so that `data-page="2"`
keeps meaning page "2" even if some other page has `id="2"`.

### 3 — Unknown pages throw

An unknown index or key throws `IllegalArgumentException` naming the
available pages. This is the mutation API's contract for a bad target
(`remove`, `replace`), and a page lookup is a programming-time choice, not
content the renderer meets. A caller that wants to probe uses
`pages.firstOrNull { ... }`. No `SvgIssue` is emitted.

### 4 — A page render is a re-rooted document

`page(...)` returns a new `SvgDocument`, so every renderer (headless
`rasterize*`, Compose `Vektor()`) renders a page with no new entry point:

```
root <svg viewBox="0 0 w h" width=w height=h>   (root style, inherited props only)
├─ <g> per ancestor, outermost first              (inherited props only, identity transform)
│  └─ page outer <g>   (transform reset to identity; style, data, children kept)
└─ <defs>              (every other root child, the page removed)
```

- The canvas is the page viewport `w × h`; the page's inner `viewBoxFit`
  group maps its `viewBox` into it, and its viewport clip (when present)
  still applies.
- The page's own position (`x`, `y`, its `transform`) and every ancestor
  transform are dropped: the page *is* the canvas.
- Inherited styling still applies. Each ancestor between the root and the
  page becomes an identity-transform group carrying only its *inherited*
  properties (the `inherited` flag of the presentation-property table), and
  so does the root. Non-inherited ones (`opacity`, `clip-path`, `mask`,
  `filter`, …) are dropped, since they belong to the composed document, not
  the page. Author CSS is already baked into node styles at parse time
  (ADR-0011), so a class-styled ancestor works the same way. Ancestors with
  no inherited property add no group.
- Everything else moves under a `<defs>`, so it does not paint but its
  gradients, patterns, clip paths, filters, symbols and `<use>` targets stay
  reachable by id. Node ids stay unique because the page is removed from the
  rest first. Other pages, now under `<defs>`, are no longer listed in the
  page document's `pages`.

## Consequences

- No render-module or Compose change; page rendering is
  `rasterize(doc.page("cover"), size)` / `Vektor(doc.page(0))`.
- Re-rooting is O(document) per call; callers that render a page often
  should keep the returned document.
- Hit-testing and slot markers on a page document report the page's own
  coordinates.

## Amendment — 2026-12-24

SVG 1.1 has no `transform` on a nested `<svg>`, and its viewers ignore it. This
changes the write-back of section 1. A translation is written as `x` and `y`, each
left out when it is 0. For any other transform the writer puts
`<g transform="matrix(…)">` around the `<svg>`. Only the transform goes on that
`<g>`: `id`, style, `data-*` and size stay on the `<svg>`, and page lookup finds it
through the group.

One case keeps `transform` on the `<svg>`: when a `<use>` names it and the transform
is not a translation. The `<use>` copies the `<svg>` without the `<g>` around it, so
the copy would lose the transform.

In a document read back, that `<g>` is the parent of the `<svg>`. So
`bringToFront` and the slot placements `Above` and `Below` act inside the `<g>` and
in its coordinates, and `Attributes.Transform` of the `<svg>` no longer holds the
matrix.

One limit remains. A masked element whose mask has no content is left out, and its
box does not count in the box of its parent. A `<g>` that draws nothing still counts
as content. So when a mask holds only a nested `<svg>` that draws nothing (for
example with `display="none"`) and gets a `<g>`, the masked element stays invisible
but its box counts after a re-read.
