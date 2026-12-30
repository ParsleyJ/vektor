# 0001 — vektor-core package & file organization

- Status: Accepted (2026-06-21) — extended by
  [ADR-0035](0035-role-subpackages-inside-internal.md) (role subpackages inside
  `internal`)
- Deciders: ParsleyJ

## Context

`vektor-core` had grown to **37 source files in one flat package**
(`com.parsleyj.vektor.core`), mixing geometry value types, the SVG node model,
paint/gradient/pattern resolution, the style cascade, the projection pipeline,
path math, DI wiring, and miscellaneous utilities as siblings. Two further
drifts compounded the flatness:

- **File-naming idioms had diverged** — some files are *namespace files* named
  for a topic (`Shapes.kt`, `Gradients.kt`), others are *one-type-per-file*
  (`Color.kt`, `Style.kt`) — with no stated rule, so the split was arbitrary at
  scale (`PaintServers.kt` reached 686 lines under a misleading singular name).
- **No layout convention was written down.** `docs/adr/` did not exist; a
  code-quality review found that two independent reviews *confabulated* a
  non-existent "ADR 0001 (Koin DI)" — readers invent conventions that aren't
  recorded. The package layout, the file-naming rule, and the module
  package-root convention were all tribal knowledge.

The codebase is otherwise architecturally disciplined (sealed-interface
exhaustiveness, `expect`/`actual` seams, per-module DI isolation, clean pipeline
boundaries). The problem to fix is *organizational entropy*, concentrated in
`vektor-core`.

## Decision

**1. Subpackage layout for `vektor-core`.** The public API is organized into
cohesive subpackages; cross-cutting entry/utility code stays flat at the module
root:

*Note (2026-12-24):* the block records the layout as decided and is not kept up
to date. ADR-0035 moved the internal declarations it names into role packages:
`CascadeStyle` to `core.style.internal.domain`; `ProjectGeometry`,
`ProjectionContext`, `ProjectionCache`, `ToCanvas` and `ExpandUses` to
`core.projection.internal.domain`; `PathBounds` to `core.path.internal.domain`.
`Build`, `BuildDsl` and `PathBuild` left core for `vektor-build` (ADR-0003). The
other names are where the block puts them. For the current package map, see
[`ARCHITECTURE.md`](../../ARCHITECTURE.md#package-convention-adr-0001) and
[ADR-0035](0035-role-subpackages-inside-internal.md).

```
core.geometry      Point, Rect, Size, Length, Affine, PreserveAspectRatio
core.model         SvgNode, SvgDocument, Shapes, Text, NodeId, Attribute, Gradients, Patterns, A11yNodes (SvgTitle/SvgDesc/SvgMetadata)
core.paint         Paint, ResolvedPaint, Color
core.style         Style, CascadeStyle, ResolvedStyle
core.projection    Renderable, ProjectGeometry, ProjectionContext, ProjectionCache, ToCanvas, ExpandUses
core.path          PathData, PathBuild, PathBounds, PathLength, ArcGeometry
core               (flat) Build, BuildDsl, Issues, Images, A11y, VektorPipeline (incl. intrinsicBounds)
```

*Amendment (ADR-0035):* `CoreKoin` and the core Koin module declarations moved
from the flat root to `core.internal.di`, the role package for Koin wiring.

*Amendment (issue #292):* `core.paint.PaintResolution` was folded into the single
paint owner `core.paint.internal.domain.PaintProjection` — per §3 below,
paint-resolution internals belong in the mirrored `internal` subpackage.
`GradientResolution` / `PatternResolution`, the per-server-type lowering the owner
calls, live beside it.

*Amendment (issues #293, #267):* the two `core.projection` monoliths were split
along §4's file-naming rule. `Renderable.kt` keeps the sealed root and `withCtm`;
its variants moved to `ShapeRenderables.kt` / `TextRenderables.kt` /
`SlotRenderables.kt`, with `ClipAndMask.kt` and `FilterSpec.kt` for the
definition and effect-spec types. `ProjectGeometry.kt` keeps only the walk
(cache, recursion, dispatch) plus `ProjectionScope.kt`, `ViewportCulling.kt` and
`DefsEpoch.kt` — the memo-key and cull machinery that is part of the stage seam;
the per-concern lowerings (`{Shape,Image,Text,Container}Projection`,
`EffectWrapping`, `TransformPivot`) are internals and therefore live in
`core.projection.internal` per §3. *Since ADR-0035* the walk, those three files
and the lowerings all live in `core.projection.internal.domain`, and the text
lowering is `TextFlattening.kt`.

**2. `SvgNode` subtypes are co-located in `core.model`.** Gradient and pattern
nodes (`SvgLinearGradient`, `SvgRadialGradient`, `SvgPattern`) are `SvgNode`
subtypes that *also* act as paint servers. They live with the rest of the sealed
hierarchy in `model` — not in `paint` — so the closed sum and its exhaustive
`when` sites stay together. `core.paint` holds paint *resolution* logic and
`Color`, not the model nodes. For the same reason the accessibility nodes
`SvgTitle`/`SvgDesc`/`SvgMetadata` (also `SvgNode` subtypes) live in `model`
(`A11yNodes.kt`); only the `SvgDocument.title`/`description`/`metadata` accessor
extensions remain flat in `A11y.kt`.

**3. Internals mirror the public subpackages.** Implementation-only code lives in
a per-area `internal` package next to the public code it backs
(`core.paint.internal.domain`, `core.projection.internal.domain`,
`core.path.internal.domain`, `core.geometry.internal.domain`) rather than in one
flat `core.internal` drawer.

**4. File-naming rule.**
- One primary public type → **singular** file named for the type (`Color.kt`).
- A small cohesive family of related declarations → **plural namespace** file
  named for the topic (`Shapes.kt`).
- Algorithm / resolution helpers → `<Thing>Resolution.kt` (e.g.
  `GradientResolution.kt`), never buried under a type-shaped singular name.
- Keep files focused; a file approaching ~700 lines or mixing unrelated concerns
  is a split signal, not a naming problem to paper over.

**5. Module package-root convention (the façade rule).** Within any module:
- **Public entry points** live at the short root `com.parsleyj.vektor.*`
  (e.g. `rasterize` in `vektor-render`, `parse` in `vektor-parser`).
- **Implementation** lives in the nested module package
  `com.parsleyj.vektor.<module>.*`.
- **Private implementation** lives in `com.parsleyj.vektor.<module>.internal`.

`vektor-core` intentionally has **no** bare-root entry point — the parser is the
consumer-facing entry into the pipeline, so core exposes only types under
`core.*`. Modules nest their internal package as `.<module>.internal`
(uniform across core/parser/render).

## Consequences

- Kotlin `internal` is **module-wide**, so relocating files *between subpackages
  of the same module* does not break `internal`/no-modifier access — only
  cross-module `public` imports (parser, render, compose, tests) shift. The
  reorg is therefore a large but mechanical, behavior-preserving diff, taken once.
- New declarations have an obvious home; navigation and onboarding improve;
  reviewers and lint can enforce the layout instead of re-deriving it.
- Trade-off: a one-time wide import churn and the loss of trivial `git blame`
  locality on moved files (mitigated by `git log --follow`).
- This ADR is the authority for "where does X go" in `vektor-core`; extend it
  rather than inventing a parallel convention.
