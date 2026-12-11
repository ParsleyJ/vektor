# ADR-0024 — `<a>` hyperlink: `href` retention and Compose link activation

- Status: Accepted (2026-08-21) — partly
  superseded by [ADR-0034](0034-slots-in-the-paint-pass.md)
  (the slot API it cites: `SlotResolver`, `collectSlots`, `SlotBox` overlays)
- Deciders: ParsleyJ

## Context

`<a>` has parsed as a transparent wrapper since issue #178: a container `<a>`
produces an ordinary `SvgG`, and an inline `<a>` inside `<text>` produces an
ordinary `Tspan` — both carry their children/content through unmodified, but
neither retained the element's `href`/`xlink:href` attribute. That was a
deliberate, tracked limitation (#237): VeKTor draws into a **host-owned,
interactive Compose tree** (unlike a raster-only renderer), so hyperlink
activation is meaningful here in a way it might not be for a purely static
rasterizer — but nothing in the pipeline modeled the link target end to end.

Three shape questions had to be settled before implementation:

1. Does `<a>` need a new node type, or can the existing transparent-wrapper
   model just grow a field?
2. What is the Compose-side activation surface — a per-anchor
   `Modifier.clickable`-style API, or something else?
3. Do container `<a>` and inline `<a>` need separate collection/activation
   paths, or can one mechanism serve both?

## Decision

### 1 — `href` rides as a nullable field, no new node type

`SvgG.href: String?` and `SvgTextRun.Tspan.href: String?` carry the anchor's
resolved target (after `xlink:href` fallback), defaulting to `null` for the
overwhelming common case (an ordinary `<g>` / `<tspan>`). No new sealed
`SvgNode` / `SvgTextRun` variant was introduced — `<a>` continues to parse as
a transparent `SvgG` / `Tspan` (per #178), so retaining its target is a field
addition to the existing carrier rather than a new type in either sealed
hierarchy. This mirrors how `<use>`/`<textPath>`/`<tref>` already carry their
own `href` as a plain field, not a distinct wrapper concept.

The field threads unchanged through projection: `Container.href` /
`ResolvedTextRun.href` are the render-tree counterparts, populated by
`ContainerProjection.container` (reading the source `SvgG.href` when present —
every other `SvgContainer` variant has no anchor concept and projects `null`)
and by `TextFlattening`'s tspan-tree walk (a `Tspan.href` applies to every
character run in its subtree, inherited by nested tspans/text runs the same
way `baseline-shift` accumulates downward — nearest enclosing anchor wins).

### 2 — Activation is a tree-walk hook on `Vektor()`, not per-anchor `Modifier.clickable`

The Compose surface is `onLinkActivate: ((LinkActivation) -> Unit)? = null` on
`Vektor()`, modeled directly on the `SlotResolver`/`collectSlots` precedent: a
pure, non-Compose `collectLinks()` walks the projected canvas tree via the
shared `walk` seam (`Renderable.kt`, #331), threading the absolute CTM
the same way `collectSlots` does, and resolves every activatable `<a>` region
into a `LinkActivation(href, bounds, ctm)`. A `null` callback (every pre-#237
call site) is the untouched fast path — no walk, no allocation.

A per-anchor `Modifier.clickable` was rejected: VeKTor's render tree has no
Compose node per SVG element to attach a modifier to (the canvas draws the
whole projected tree in one pass, and the slot mechanism is the only place
individual nodes get their own composable). Mirroring the existing
slot-overlay seam — resolve absolute placement during the walk, let the
adapter layer act on it — reuses a pattern the codebase already has instead
of inventing a second one.

Dispatch is a click-catching overlay, `LinkOverlayBox` (`Link.kt`), laid over
each resolved region — the click equivalent of `SlotBox`, positioned via the
same `slotPlacement` decomposition, but never replacing the anchor's drawn
content: unlike `SlotBox`, it draws nothing itself and does not clip, so the
anchor's children/glyphs keep painting on the canvas underneath while the
overlay only intercepts the tap. `Vektor()` lays one `LinkOverlayBox` per
`collectLinks()` region whenever `onLinkActivate` is non-null and the
projected tree actually has a link; a `null` callback or a link-free document
stays on the untouched fast path (no overlay, no per-region allocation).

### 3 — One `collectLinks()` walk serves both container and inline anchors

`collectLinks()` handles `Container.href` and `ResolvedTextRun.href` in the
same walk, rather than two separate collectors: a `Container` with a
non-null `href` contributes one `LinkActivation` at its own bounds, and a
`TextLike` contributes one `LinkActivation` per **distinct** href among its
flattened runs. Unlike `collectSlots`, the walk **always** recurses into a
`Container`'s children regardless of whether the container itself is an
anchor — a slot prunes its subtree at projection time, but an anchor's
content must keep drawing and may itself contain further nested anchors.

**Known granularity gap (documented, not solved here):** an inline anchor's
activation region is the enclosing `<text>` element's whole
`TextLike.localBounds`, not the linked run's own glyph extent — core cannot
measure glyphs (constraint R5), so a `<text>` with only part of its content
wrapped in an inline `<a>` reports the whole element as activatable. Per-run
precision would need a render-side re-measurement pass, the same kind of
follow-up already noted for `TextLike`'s own bounds.

## Consequences

- `SvgG.href` / `Tspan.href` / `Container.href` / `ResolvedTextRun.href` are
  additive, defaulted fields — no existing call site changes shape.
- `AnchorParseTest` (#178) still pins `<a>`'s transparent-wrapper content
  model; `AnchorHrefRetentionTest` and `AnchorHrefProjectionTest` pin the new
  retention/projection behavior end to end (parser → model → projected tree).
- SVG 1.1 §17.2's IRI-via-`href`/`xlink:href` requirement
  (`SVG11.17.2.02`) graduates from `out-of-scope` to `implemented` in the
  conformance catalog (`docs/conformance/svg11/ch17-linking.toml`) — VeKTor
  now retains the link target end to end AND dispatches activation to a host
  callback; actually following the resolved IRI (navigation) remains a host
  concern, since VeKTor has no navigation environment of its own. §17.2's
  content-model requirement (`SVG11.17.2.01`) moves from `out-of-scope` to
  `partial`: `<a>` is now modelled (not merely unmodelled/dropped), but the
  "except itself" restriction on nested anchors is unenforced.
