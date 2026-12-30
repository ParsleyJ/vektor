# ADR-0015 — `<textPath>` arc-length glyph placement

- Status: Accepted (2026-06-28)
- Deciders: ParsleyJ

## Context

SVG `<textPath>` lays a text element's glyphs along the geometry of a
referenced `<path>` instead of along the straight horizontal baseline. Each
glyph is placed at a point on the curve and rotated so its baseline is tangent
to the path. This requires per-glyph arc-length queries — point and tangent
direction — against the referenced path geometry.

Two distinct issues closed this gap:

- **TXT-7 (#194)** — prerequisite glyph-walk geometry: `PathData.tangentAtLength`,
  `PathData.frameAtLength`, `PathFrame`, and the refined arc-flattening density
  that makes tangent estimates accurate enough for visible text placement.
- **TXT-8 (#73)** — the `<textPath>` element itself: model, parser, projection,
  and render-layout.

`<textPath>` was a critical AndroidSVG-parity gap (issue #73). The
conformance suite's `text/textPath` category provides 44 fixture pairs.

## Decision

### TXT-7 — Geometry foundation (`PathData.tangentAtLength` / `frameAtLength`)

A `PathFrame` value type (point + unit tangent) is introduced alongside two
new `PathData` extension functions:

- **`tangentAtLength(t)`** — returns the unit direction vector at normalized
  arc-length fraction `t ∈ [0, 1]`.
- **`frameAtLength(t)`** — returns the `PathFrame` (point + tangent) in one
  flatten pass — the per-glyph query `<textPath>` layout makes.

Both share a single internal flatten pass (`FlattenedPath.frameAt` in
`path/internal/domain/PathFlattening.kt`) and delegate boundary-case handling
consistently:

| Situation | Point | Tangent |
|-----------|-------|---------|
| Interior joint between chords | interpolated | incoming chord direction |
| Past path end | last chord endpoint | last non-zero chord direction |
| Zero-length path (all chords zero or empty) | first MoveTo / origin | `Point(1f, 0f)` (SVG default text direction) |

The `t ∈ [0, 1]` parameter is clamped before use; values outside the range
behave as `0` or `1`.

**Arc-flattening density** for `ArcTo` commands is refined from π/64 to
**π/512 radians per chord** (`ARC_MAX_RADS_PER_CHORD`). This yields tangent
errors under ≈ 0.006 rad at arc endpoints — well inside the ≤ 0.01 rad
tolerance required for visually acceptable glyph rotation. The finer density
applies only to `PathFlattening.kt`'s flatten pass; the render module builds Skia
paths via `ArcToCubic` and is unaffected.

`tangentAtLength` and `frameAtLength` are used exclusively by `<textPath>`
layout. `length()` and `pointAtLength()` are unaffected (they share the same
flattener but query only the chord walk, not the tangent).

### TXT-8 — `<textPath>` model, parser, projection, render

#### Model — `SvgTextRun.TextPath`

`SvgTextRun.TextPath` is a new arm of the `SvgTextRun` sealed interface,
parallel to `Tspan` and `Tref`. It carries:

- `href` — the bare id of the referenced `<path>` (leading `#` stripped at
  parse time).
- `startOffset` — a `Length` (user units or %) giving the along-path distance
  to the first glyph.
- `runs` — the nested content runs (literal text and tspans).
- `style` — a per-field style layer folded over the parent style at projection.

#### Parser — `parseTextPath`

`parseTextPath` in `TextHandlers.kt` reads `href`, `startOffset`, and style
attributes, then recurses into the child content runs via the shared text-run
walker. The referenced `<path>` is NOT resolved at parse time — the parser has
no document id-map.

`side`, `method`, and `spacing` SVG attributes are read and silently discarded:
they have no model field and their SVG behaviour (side=right, geometric method,
distributed spacing) is not currently supported. The conformance fixtures still graduate
because resvg also ignores these attributes for the tested cases.

#### Projection — resolution in PROJECTION, not render

The renderer has no access to the `SvgDocument`; the text projection stage
(`TextFlattening`) already has both. Accordingly, **`<textPath>` href
resolution happens in projection**:

`resolveTextPathPlacement` (private, `TextFlattening.kt`) calls
`SvgDocument.pathById(href)` to retrieve the referenced `SvgPath`, then
constructs a `TextPathPlacement` carrying:

- `path` — the referenced `SvgPath.d` (`PathData`), in the path element's
  local coordinate space.
- `pathTransform` — the path element's own `transform`, about its
  `transform-origin`, mapping path-local coordinates into the `<text>`
  element's local space.
- `startOffset` — carried unresolved as a `Length`; `%` resolves against the
  path's total length at layout time.

This one `TextPathPlacement` is baked into every `ResolvedTextRun.textPath` field
for child runs of the `<textPath>` element. A `null` value means the run is
laid along the straight baseline — the invariant for all non-`<textPath>` runs
and the fallback when resolution fails.

**Resolution failure** (empty href, no element with that id, or the id
resolves to a non-`<path>` node) emits a `Severity.Info` issue and falls back
to `null`, so the child runs render on the straight baseline (matching resvg
behaviour). Only `<path>` is a valid target; SVG also permits basic shapes
(`<rect>`, `<circle>`, …) as `<textPath>` references, but resolving those to
path geometry is not currently supported — they resolve to `null` here.

`SvgDocument.pathById` follows the same typed-resolution pattern as
`clipPathById`, `maskById`, `textById`, etc. — a single typed surface that
returns `null` for missing ids AND for non-path ids, without surfacing the
distinction.

#### Render layout — `placeGlyphsOnPath` / `PathPlacedGlyph`

`placeGlyphsOnPath` in `TextPathLayout.kt` converts the `ResolvedTextRun`s of one
`<textPath>` into a `List<PathPlacedGlyph>` each, one entry per grapheme cluster.
Positioning lists consume one entry per Unicode code point; the values at the
start of a cluster place the whole cluster. The runs follow one another on the path.
The cursor walk:

1. Apply `pathTransform` to the path data (arcs become cubics) and measure its
   `total` length: SVG §10.13.1 puts the path into the coordinate system of the
   text, so lengths and angles are those of the drawn path.
2. Resolve `startOffset` (`%` → fraction × total, user units → direct) and set
   `cursor₀ = startOffset + x`, where `x` is that of the `<text>` when the
   `<textPath>` comes first in it.
3. For each run: an `x` sets `cursor = startOffset + x` and opens an anchor chunk,
   `dx` adds to `cursor`, and `dy` adds to `away`, the distance from the path,
   which lasts to the end of the `<textPath>`. A `y` is ignored.
4. For each grapheme, measure its advance `adv` without spacing. Add letter
   spacing and, for a space, word spacing to `adv`, clamp to zero, and advance
   the cursor by that amount.
5. Shift each anchor chunk by the `text-anchor` of its first run, with `width`
   from the start of its first glyph to the end of its last:
   - `text-anchor: start` → `0`
   - `text-anchor: middle` → `−width/2`
   - `text-anchor: end` → `−width`
6. Compute `cursorMid`, the midpoint of each glyph's own advance without spacing. If
   `cursorMid < 0` or `cursorMid > total`: **DROP** the glyph (not clamped).
7. Otherwise: sample `frameAtLength(cursorMid / total)` for point and tangent,
   move the point by `away` to the right of the tangent, record the
   `PathPlacedGlyph`.

Dropped glyphs (outside `[0, total]`) are absent from the output list and
never drawn — matching SVG §10.13.3.

`PathPlacedGlyph` carries the glyph string, its anchor point in the space of the
text, the tangent angle in radians, and the pre-measured line. The draw
step converts it with `lineOnPath` and draws the resulting `PlacedLine` in
`TextDrawing.kt`, without further measurement.

**RTL `text-anchor` on a path:** the anchor-shift sign is NOT flipped for RTL
text on a path. The LTR and RTL `text-anchor` cases use identical shift
arithmetic. This is a noted gap; the fixture suite does not exercise RTL
path-text combinations in the passing set.

### Conformance

40 of 44 `text/textPath` fixtures graduate (text-heavy per-target floors
applied). Four fixtures are honestly skipped:

| Fixture | Reason |
|---------|--------|
| `with-path` | SVG2 `path=` inline-path-data attribute — not in AndroidSVG; not currently supported |
| `with-path-and-xlink-href` | Same SVG2 `path=` attribute |
| `with-invalid-path-and-xlink-href` | Same SVG2 `path=` attribute |
| `link-to-rect` | `<textPath href="#rect-id">` targets a basic shape; only `<path>` is resolved |

### Clean-room note

AndroidSVG source code was referenced only as a feature-parity checklist, not
as an implementation guide. AndroidSVG's `TextPath` model carries only
`href` + `startOffset`, confirming that `side`, `method`, and `spacing` are
outside the AndroidSVG scope and need not be modeled.

## Consequences

- **`<textPath>` is supported** for `href` to a `<path>`, `startOffset` in
  user units or `%`, and `text-anchor` (START/MIDDLE/END), `x`, `dx`, `dy` and
  word spacing on the path.
- **Glyph drop** (not clamp) outside `[0, total]` matches SVG §10.13.3.
- **Resolution in projection** is the invariant: the renderer never touches
  `SvgDocument`; `TextPathPlacement` is the boundary.
- **SVG2 `path=` inline path data** is not supported (the
  three `with-path` fixtures score 0 and are skipped).
- **Basic-shape href targets** (`<rect>`, `<circle>`, …) resolve to `null`
  and fall back to the straight baseline (not currently supported; `link-to-rect`
  fixture skipped).
- **`side` / `method` / `spacing`** are parsed and silently discarded; fixtures
  that use them still graduate because resvg also ignores them.
- **RTL `text-anchor` on a path** uses LTR sign arithmetic (noted gap;
  deferred to TXT-11/12).
- **Vertical writing mode on a path** is deferred.
  `baseline-shift` and `textLength` are not applied on a path
  either.
- **Amendment (2026-12-28):** Per-glyph `rotate` on a path turns each glyph about its start point, as SVG 1.1 §10.4 says. Placement uses the midpoint of the glyph's own advance, excluding spacing after it. Core bounds remain font-independent estimates of the whole path, with margins for `dy` and rotation; unusually wide glyphs and extreme font overhangs can exceed these estimates.
- **Straight text after a `<textPath>`** goes on at the pen of the straight
  line, as if the text on the path had stood there, not at the end of the path.
