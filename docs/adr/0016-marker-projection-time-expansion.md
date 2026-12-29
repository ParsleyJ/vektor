# ADR-0016 — `<marker>` paint: projection-time node expansion

- Status: Accepted (2026-06-28)
- Deciders: ParsleyJ

## Context

SVG `<marker>` paints a symbol at the authored command vertices of a referencing
shape — the first vertex (`marker-start`), every interior vertex (`marker-mid`),
and the final vertex (`marker-end`). Each symbol instance is independently
positioned and rotated, and may scale with the referencing element's stroke width.

`<marker>` was a critical AndroidSVG-parity gap (issue #185, cluster C11). The
conformance suite's `painting/marker` category provides the fixture pairs against
which the feature was validated.

`marker-start`, `marker-mid`, and `marker-end` (plus the `marker` shorthand) are
inherited style properties, so they propagate through the cascade like `fill` and
`stroke`. This made it necessary to resolve them at the per-leaf level, after the
cascade has run, rather than in a document pre-pass.

## Decision

### 1 — Projection-time expansion into ordinary nodes

`<marker>` instances are synthesised as ordinary `SvgG` nodes **at PROJECTION
time**, not as a pipeline pre-pass. The synthesised nodes re-enter the normal
projection walk; the renderer requires no new code path or `Renderable` subtype.
This mirrors `ExpandUses`' strategy for `<symbol>`/`<use>`: rewrite into existing
node types rather than extending the renderable vocabulary.

Expansion happens at the **marker-bearing leaf arms** (circle, rect, ellipse, line,
polygon, polyline, path) rather than as a pre-pass because marker placement needs
post-cascade, per-leaf data unavailable to a document-level pass:

- the shape's flattened-command vertices (to determine placement points and
  tangents),
- the referencing element's resolved `stroke-width` (for `markerUnits=strokeWidth`
  scaling), and
- the resolved `marker-start`/`marker-mid`/`marker-end` refs (which are inherited
  and therefore per-leaf after the cascade).

The synthesis is performed by `MarkerProjection.expandTagged` (in
`vektor-core/…/projection/internal/domain/MarkerProjection.kt`). The dispatch from each
leaf arm goes through `EffectWrapping.withMarkers` and its private
`expandMarkers` (in `projection/internal/domain/EffectWrapping.kt`), reached from the
shared `projectShapeLeaf` tail in `ProjectGeometry.kt`. When no marker property
is set (the common case) the leaf
arm returns unchanged — no allocation, byte-identical output to the pre-#185 path.

### 2 — Vertex and tangent enumeration

`MarkerVertices.kt` provides `PathData.markerVertices()`, which walks the
**unflattened command stream** and produces an `ImmutableList<MarkerVertex>`,
one entry per authored command endpoint. Each `MarkerVertex` carries:

- `point` — the authored vertex coordinate in path-local space;
- `inDir` — the raw incoming tangent direction (zero vector at a subpath start);
- `outDir` — the raw outgoing tangent direction (zero vector at a subpath end).

This is distinct from the arc-length sampler in `PathLength.kt`: that file answers
"where am I at fraction `t` of total length" for `<textPath>`. Marker placement
instead pins to per-command joints of the unflattened stream and needs both
join tangents, not a single direction of travel.

The `MarkerPlacement` enum classifies each vertex as `START` (first), `MID`
(interior), or `END` (last). `orientAngleDegrees(vertex, placement, orient)`
computes the rotation angle from the `orient` value:

- `Angle` → the fixed degree value, independent of vertex and placement.
- `Auto` → `atan2` of a placement-specific direction: `outDir` at START, `inDir`
  at END, the bisector of the normalised in+out directions at MID.
- `AutoStartReverse` → identical to `Auto` at every vertex except START, where
  an additional `+180°` is applied, making a single arrowhead symbol usable as
  both a start and end cap.

A zero direction vector (the absent-tangent convention at subpath starts/ends and
degenerate vertices) collapses to `0°` rather than `atan2(0, 0) = NaN`.

### 3 — Overflow defaults to HIDDEN

Per the SVG UA stylesheet (SVG 1.1 §11.6.2), an unset `overflow` on `<marker>`
clips marker content to the `markerWidth` × `markerHeight` viewport box. Only an
explicit `overflow="visible"` disables the clip.

The overflow clip is applied **directly as a `ClipDefinition`** on the projected
`Container` renderable, rather than via a document-lookup `clip-path` reference.
The reason: projection-time synthetic `SvgG` nodes are never registered in the
`SvgDocument` id indexes (`markerById`, `clipPathById`), so the document lookup
path cannot see them. `MarkerProjection.expandTagged` returns the clip box as the
third member of its result triples; `expandMarkers` applies it directly using
`ShapeGeometry.sharpRectPath`.

This default-hidden behaviour is what the resvg fixtures
`painting/marker/default-clip.svg` and the `markerUnits` fixtures enforce: their
oversized content must clip to the small viewport box.

### 4 — `markerUnits` scaling, refX/refY anchoring, and viewport fit

`STROKE_WIDTH` (the SVG default) scales the entire marker coordinate system by the
referencing shape's resolved `stroke-width`. `USER_SPACE_ON_USE` uses scale `1`.
Any unknown or invalid `markerUnits` value falls back to `STROKE_WIDTH` (the SVG
lacuna), not to `USER_SPACE_ON_USE`.

The per-vertex content-to-user CTM is:

```
translate(vertex.point) · rotate(orientAngle) · scale(unitsScale)
    · translate(-refX·sx, -refY·sy) · (viewBoxFit, when viewBox present)
```

When `viewBox` is absent the fit affine is omitted and the refX/refY translate
uses scale `1`. When `viewBox` is present, `refX`/`refY` are scaled by the fit
affine's diagonal (`sx`, `sy`) so the anchor point maps correctly into viewBox
space. The anchor translate is applied to the **already-fitted** content — it
sits to the LEFT of `viewBoxFit` in the product — mirroring resvg's
`pre_translate(-refX·sx, -refY·sy)` followed by `pre_concat(vbox_ts)`. Placing
it to the right of the fit instead leaves the anchor at
`(refX·sx·(1-sx), refY·sy·(1-sy))`, an offset that scales with `unitsScale` and
drifts arrowheads off their vertices (regression fixed 2026-07-01; guarded by
`MarkerProjectionTest.viewBox marker anchors refX refY onto the vertex`).

### 5 — `<clipPath>` children suppress marker expansion

Markers are skipped when projecting `<clipPath>` children. The projection mode
`ClipSilhouette` (already used to suppress mask and filter wraps for clip children) also
gates `withMarkers`: in that mode it returns the shape unchanged. This matches SVG spec
§14: `<clipPath>` children contribute only silhouette geometry; markers (like filter and
mask) have no effect.

### 6 — `marker-*` are inherited style properties

`marker-start`, `marker-mid`, `marker-end`, and the `marker` shorthand cascade as
**inherited** properties (replacement semantics — a descendant value replaces the
ancestor's). They are stored as bare fragment ids (`String?`) on `Style`; `null`
encodes both "unset" and the SVG initial `none` — there is no explicit-none vs
unset distinction, following the `clipPath`/`filter`/`mask` null-is-initial
convention. The resolved boundary (`ResolvedStyle.markerStart/Mid/End`) passes
them through nullable unchanged.

The `marker` shorthand is expanded by the CSS cascade (or the parser) into the
three longhand properties before the model is constructed; there is no `marker`
field on `Style`.

## Consequences

- **`<marker>` is supported** for all six placement properties (`marker-start`,
  `marker-mid`, `marker-end`, and shorthand), `orient` (auto / auto-start-reverse
  / fixed angle), `markerUnits` (strokeWidth / userSpaceOnUse), `refX`/`refY`,
  `markerWidth`/`markerHeight`, `viewBox`, `preserveAspectRatio`, and
  overflow-hidden clipping.
- **No new `Renderable` variant** is needed. The renderer is untouched by this
  feature.
- **Overflow clip is not document-registered.** Synthetic clip boxes are applied
  directly; they cannot be referenced by `clip-path="url(#id)"` from other
  elements.
- **`markerUnits` unknown values fall back to `STROKE_WIDTH`**, not to
  `USER_SPACE_ON_USE`. A zero-width-stroke shape with the default `markerUnits`
  renders no marker content (scale collapses to 0).
- **`marker-*` stores no explicit-none.** `null` means both "unset" and
  `marker-*: none`; there is no runtime distinction. This is consistent with
  `clipPath`/`filter` but differs from `mask`, which uses a `MaskValue.None`
  sentinel to distinguish the two states.
- **MID vertices at a two-vertex path are empty.** `markerVertices()` returns no
  MID entries for a two-point path (indices 1..size-2 is empty when size ≤ 2).

## Amendment — 2026-12-24

The decisions above are kept as written. Decision 1 did not say how the shape and
its markers belong together:

- **One container per marked shape.** `withMarkers` puts the shape and its markers into
  one `Container` under the shape's own node id, before the mask and filter wraps. The
  container takes over the shape's transform, clip, opacity and blend mode, so all of
  them cover the markers too. Its children follow `paint-order` (ADR-0008, amendment).
- **Two boxes.** The container's bounds include the markers: they are what is painted,
  and viewport culling uses them. The element's bounding box does not: bounding-box units
  of a mask, filter, clip path or paint, on the shape or on a group around it, and the box
  of a slot leave the markers out.
- **A hidden shape draws no markers.** `visibility` hidden or collapse, its own or
  inherited, hides the markers with the shape, whatever the marker's content says.

## Amendment — 2026-12-29

Marker properties on `Style` now distinguish unset (`null`) from explicit `none`
(`""`). Unset inherits the parent's value; explicit `none` suppresses an inherited
marker and is itself inherited. At the `ResolvedStyle` boundary, both `null` and
`""` render without a marker.
