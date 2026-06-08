# 10 — Real `<clipPath>` rendering

Status: ready-for-human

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
