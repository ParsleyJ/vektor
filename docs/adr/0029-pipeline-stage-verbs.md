# ADR-0029 — Pipeline stage verbs: Projection vs Resolution

- Status: Accepted (2026-12-06)
- Deciders: ParsleyJ
- Related: issue #277 (2026-07 readability audit), ADR-0001 (package layout)

## Context

Seven near-synonym verbs named pipeline concepts, and the `*Projection`
objects' main method was `resolve` (`ClipProjection.resolve`,
`MaskProjection.resolve`, `FilterProjection.resolve`) next to `*Resolution`
files that do something else. Nothing said which verbs were the same kind of
operation.

## Decision

Each verb has one meaning:

- **Project** — a pipeline stage that turns a node into a renderable
  (`ProjectGeometry`, the `*Projection` objects).
- **Resolve** — look up a referenced resource and lower it (paint server,
  gradient, pattern: `GradientResolution`, `PatternResolution`).
- **Expand** — rewrite the tree by instantiating content it references
  (`ExpandUses`: inline `<use>`). Marker instances are expanded at projection
  time by `MarkerProjection.expandTagged`, not by `ExpandUses`.
- **Cascade** — compute each node's style from CSS and inheritance
  (`CascadeStyle`).
- **Flatten** — turn text into positioned glyph runs (`TextFlattening`).
- **Lower** — turn a fragment, clip or mask child into the renderable form its
  host stage consumes, through the one seam `NodeLowering` /
  `ProjectionScope.lower`.

**Inline** (`InliningExpandUses`) is the name of an Expand strategy, not a
stage verb.

The entry method of a `*Projection` object that implements a stage is
`project`: `ClipProjection.project`, `MaskProjection.project`,
`FilterProjection.project`. Other stage methods on a `*Projection` object
use the same verb with a suffix: `PaintProjection.projectPaint` /
`projectFill` / `projectStroke` / `projectColorForCurrentColor`,
`ClipProjection.projectDeprecatedClip`, `FilterProjection.projectFragment`.
Types and files keep their names.

## Consequences

- New stage code picks its verb from this list; a `*Projection` entry point is
  never called `resolve`.
- Test classes named `*Resolution*` (`ClipResolutionTest`,
  `FilterGraphResolutionTest`, …) keep their names, as types and files do.
- `resolve*` is reserved for helpers that look up a referenced resource
  (e.g. `resolvePattern`, the gradient resolve context in
  `GradientResolution.kt`); they are not stage entry points and keep the verb.

## Amendment — 2026-12-13

Use cases (ADR-0035) take their names from this list. Two verbs are added:

- **Load** — fetch external bytes or resources into the model through an
  outbound port (`LoadAssets`: resolve `<image>` sources and decode them).
- **HitTest** — map a point to the painted targets under it, in ADR-0032's
  sense (`HitTestPointer`).

**Resolve** already covers `ResolveNestedSvg`: it looks up the SVG document an
`<image>` references and lowers it. A use case named with Resolve is a stage
entry point; the `resolve*` helper rule above still applies to helpers.
