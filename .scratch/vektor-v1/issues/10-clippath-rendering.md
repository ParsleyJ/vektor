# 10 — Real `<clipPath>` rendering

Status: completed

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

`<clipPath>` actually clips rendered content (PRD amendment to R4 phase list; the POC defined but did not render the clip). This issue slots in after style cascade (the elements inside `<clipPath>` need their own cascade resolution) and before gradients (gradients can reference clipped regions). With this, masked compositions render correctly across all 5 surfaces.

**Domain (`:vektor-core`):**

- `SvgClipPath(clipPathUnits: ClipPathUnits, children: ImmutableList<SvgNode>)` — container holding shapes that define the clip region. Implements `Container`.
- `ClipPathUnits` enum: `USER_SPACE_ON_USE` (default), `OBJECT_BOUNDING_BOX`.
- Per-element `clipPath: String?` attribute (a `url(#id)` reference). When present, the element's drawing is clipped by the referenced `<clipPath>`'s child geometry.
- `<clipPath>` is definitional — its children are NOT rendered directly. They are stored in a `defs`-style index on `SvgDocument` (or visited only via `clipPath=` references during projection).

**Parser (`:vektor-parser`):**

- `<clipPath id="..." clipPathUnits="...">` recognized; children parsed normally.
- `clip-path="url(#id)"` and `clipPath="url(#id)"` attributes recognized on any element (presentation attribute).

**Projection (`:vektor-core`):**

- `projectGeometry` skips `<clipPath>` children at the source — they emit zero direct `Renderable`s. They are reachable via the `SvgDocument`'s id index when a `clipPath=` ref is encountered.
- When a leaf has `clipPath: String?` non-null:
  - Look up the `<clipPath>` by id.
  - Build the union of its children's `PathData` (after CTM accumulation; treating `OBJECT_BOUNDING_BOX` units relative to the clipped element's bounds).
  - Emit a new `Renderable.ClippedPathLike(nodeId, ctm, path, fill, stroke, bounds, clipPath: PathData, clipFillRule: FillRule)` variant — OR augment `PathLike` with an optional `clipPath: PathData?` field.
- Choose the second option (augment existing `PathLike`) for minimal Renderable hierarchy growth.

```kotlin
data class PathLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val path: PathData,
    val fill: ResolvedPaint,
    val stroke: ResolvedStroke?,
    val bounds: Rect,
    val clipPath: ClipDefinition? = null,
) : Renderable

data class ClipDefinition(
    val path: PathData,
    val ctm: Affine,          // ctm of the clip geometry; may differ from the clipped element's
    val fillRule: FillRule,
)
```

**Render (`:vektor-render`):**

`SvgRenderer.draw` for `PathLike` with non-null `clipPath`:
- `scope.withTransform({ transform = clipPath.ctm.toComposeMatrix() }) { scope.clipPath(clipPath.path.toComposePath(), clipOp = ClipOp.Intersect) { drawTheElement() } }`.
- Compose's `DrawScope.clipPath` handles save/restore.

**Tests:**

- `cascadeStyle` test: `clipPath=` is inherited per SVG spec.
- `projectGeometry` test: `<clipPath>` children produce zero direct Renderables but resolve correctly when referenced.
- Render test: a fixture with a `<rect>` clipped to a `<circle>`-defined clipPath produces only the circular portion (pixel-sample assertion via `rasterize`).
- Resvg suite: clipPath fixtures graduate.

**Demo:**

`App()` adds a `<g>` with a `clipPath="url(#circleClip)"` showing a `<rect>` masked by a `<circle>` clip region.

## Acceptance criteria

- [ ] `<clipPath>` parses and its children are NOT rendered directly.
- [ ] `clipPath="url(#id)"` on any element correctly clips the element's drawing in all 4 KMP demos + rasterize.
- [ ] `ClipPathUnits.OBJECT_BOUNDING_BOX` math correctly transforms the clip geometry relative to the clipped element's bounds.
- [ ] `ClipPathUnits.USER_SPACE_ON_USE` (default) uses the user coordinate system.
- [ ] Resvg suite: clipPath fixtures graduate; no regressions.
- [ ] All four KMP demos build and run; the new clipPath example renders correctly.
- [ ] Headless JVM CI test passes.

## Blocked by

- `09-paint-inheritance-style-cascade.md`

## Comments

**2026-06-12 (implemented):** Grilled decisions and deviations:

- **`clip-path` does NOT inherit** — the issue's "inherited per SVG
  spec" test was wrong (it is a non-inherited property). The cascade
  resolves it own-only; `<g clip-path=...>` works by clipping the
  GROUP's rendered output: `Renderable.Container` carries a clip field
  alongside `PathLike`'s.
- **True geometric set operations**, not the issue's single-merged-
  PathData sketch: `ClipDefinition` holds per-child
  `(path, ctm, fillRule, intersect)` entries and the renderer merges
  with Compose `Path.combine` (Union across children, Intersect for
  chains) — overlapping children and even-odd rules compose exactly.
- **Intersection chaining shipped** (grilled scope expansion):
  `clip-path` on the `<clipPath>` element and on clip children both
  intersect. **Cycles are IGNORED at the repeating edge, not hidden**
  — the spec says render-nothing, but the resvg `recursive*` oracle
  (75–86 SSIM under hide → ~100 under ignore) pins lenient-ignore; a
  visited-id set still guarantees termination. Missing ids are also
  lenient (no clip).
- **`transform` on `<clipPath>` applies in USER space, outside the
  units mapping** (`transform ∘ obb ∘ childCtm`). First implemented
  the other way; the `transform-on-clipPath` fixture (61.81 → 99.99)
  is the only oracle distinguishing the orders — its `translate(100)`
  must be user units, not bounding-box widths.
- **`clip-rule` shipped fully** as an inherited `Style` field riding
  the existing cascade; `Style.INITIAL` gains its one documented
  exception (`clipPath = null` IS the concrete "none" initial).
- **First string-id surface**: `SvgClipPath.id` + a lazy
  `clipPathsById` index on `SvgDocument` (first occurrence wins).
  Issue 11 (gradients) generalizes.
- OBJECT_BOUNDING_BOX maps against geometry-only (pre-stroke-outset)
  bounds; a chained clip on a clip CHILD resolves its own OBB against
  that child's bounds (the child is the referencing element).
- Empty `<clipPath>` hides the element (resvg's `no-children` fixture
  agrees, 100).

Graduations: 40 fixtures at floor 95 (the whole core semantics
surface: units, chaining, recursion, transforms, clip-rule,
invalid-child skipping, fill/stroke/opacity-have-no-effect) + 3
text-bearing fixtures at floor 90 (text lands in issue 13; scores
should rise) + 2 thin-margin text fixtures pinned "skip" (re-floor at
13). Sentinels: `<use>` children (issue 12), CSS basic-shape clip-path
values, display/visibility on clip children, root-svg-without-size.
Demos: desktop jar, web wasm distribution, android debug built; iosApp
not built in this pass (unchanged practice).
