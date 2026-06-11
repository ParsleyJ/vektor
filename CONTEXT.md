# VeKTor — Context

VeKTor is a Kotlin Multiplatform SVG library for Compose Multiplatform:
parse SVG into an `SvgDocument`, render it on-screen via the `Vektor(...)`
composable, or off-screen via `rasterize` / `rasterizeToPng` — same
document, same pipeline, no `compose-runtime` required for the headless
path. Targets: Android, iOS (arm64 + simulator), desktop JVM, JS browser,
WasmJs browser. The v1 PRD and issue tracker live under
`.scratch/vektor-v1/`.

## Glossary

- **`SvgDocument`** — the parsed, immutable SVG model (`:vektor-core`).
- **Projection pipeline** — the four-stage lowering from `SvgDocument` to
  renderables, run by `renderTree`:
  `ExpandUses → CascadeStyle → ProjectGeometry → ToCanvas`. Stages are
  identity stubs until their owning issue lands.
- **`Renderable`** — output of projection: `Container` / `PathLike` tree
  with node-local CTMs.
- **`Style`** — the per-element presentation-attribute holder on every
  `SvgStylable` node (all fields nullable; `null` = unset → inherits via
  the cascade, issue 09; until then projection falls back to SVG initial
  values).
- **`TreeRenderer`** — the render-backend seam (`:vektor-render`):
  walks a `Renderable` tree onto a Compose `DrawScope`. Default
  implementation: `ComposeCanvasRenderer`. Public façade: `SvgRenderer`.
- **`rasterize` / `rasterizeToPng`** — the PRD-pinned off-screen API
  (`:vektor-render`), headless-JVM safe.
- **Isolated container** — each Gradle module's private Koin instance
  (`CoreKoin`, `RenderKoin`, `ParserKoin`); never the global Koin
  context. See [ADR 0001](docs/adr/0001-koin-di.md).
- **Smoke / resvg suite** — SSIM-scored fixture oracles in
  `:vektor-render` jvmTest; entries graduate from `"fail"` to numeric
  floors as shape support lands. Note: resvg expected PNGs are 2.5× the
  viewBox, so the resvg side stays ungraduated until `toCanvas` scaling
  (issue 17); 1:1 smoke fixtures carry pixel proof until then.

## Decisions

- [ADR 0001 — Koin DI, isolated per-module containers](docs/adr/0001-koin-di.md)
