# Changelog

All notable changes to VeKTor are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/), and the project aims to adhere to
[Semantic Versioning](https://semver.org/).

## [1.0.0] — unreleased

First public release. The repository is currently **private and unpublished**; the
`1.0.0` git tag and any artifact publishing happen separately (see
`RELEASE_CHECKLIST.md`).

### Added — core capabilities

- **Compose rendering** — `@Composable Vektor(document, …)` draws an SVG on a
  Compose canvas across Android, Desktop, iOS, and Web (Wasm), with
  `contentScale` / `alignment` viewport fitting.
- **Pure mutation API** — `doc.set(id, attr, value)` returns a new immutable
  document in `O(depth-of-node)` with structural sharing, plus `get` / `append` /
  `remove` / `replace`. Drives one attribute from app state without re-parsing.
- **Slot dispatch** — `slotResolver` replaces any matched SVG node with a
  developer `@Composable`, positioned, transformed, and clipped to the node's
  place; unrelated mutations skip the slot's recomposition.
- **Headless rasterization** — `rasterize(...)` → `ImageBitmap` and
  `rasterizeToPng(...)` → `ByteArray`, callable from a plain `main()` with no
  Compose runtime.
- **Lenient runtime** — unresolved `<use>`/paint references and undecodable images
  degrade gracefully and are reported through an observable issue sink instead of
  throwing.

### Added — SVG features

- Shapes: `<rect>` (incl. `rx`/`ry`), `<circle>`, `<ellipse>`, `<line>`,
  `<polyline>`, `<polygon>`, `<path>` (all commands incl. elliptical arcs).
- Grouping & transforms: `<g>`, `transform=` (matrix/translate/scale/rotate/skew).
- Styling: presentation attributes + per-element `style="…"`, the inheritance
  cascade, and `currentColor`.
- Paint: solid colors (`#hex`, `rgb()/rgba()`, `hsl()/hsla()`, named), fill &
  stroke, opacities, `fill-rule`.
- Gradients: `<linearGradient>` and `<radialGradient>` (`spreadMethod`,
  `gradientUnits`, `href` inheritance).
- Clipping: `<clipPath>`.
- References: `<use>` expansion (incl. `<symbol>` / `<defs>`).
- Text: `<text>` + `<tspan>` (pen controls, `text-anchor`).
- Images: `<image>` — built-in `data:` resolver; bring-your-own `AssetResolver`
  for `https://` / `file://` / platform resources (5 platform recipes included).
- Viewport: `viewBox` + `preserveAspectRatio` (all align × meet/slice).
- Accessibility: `<title>`, `<desc>`, `<metadata>` parsed and retained (not drawn).

### Tooling

- Quality gates wired into `./gradlew check`: spotless (ktlint) formatting and a
  detekt public-API KDoc gate; a GitHub Actions CI workflow.
- Rendering correctness measured against the vendored resvg test suite via SSIM;
  v1 acceptance is ≥ 80% of in-scope entries at SSIM ≥ 90.

### Non-goals (v1)

Filters, masks, patterns, markers, SMIL animation, scripting, `<foreignObject>`
(slots replace it), the CSS `<style>` element / external CSS, `<textPath>`,
variable fonts, ICC color management, `<cursor>`, `<a>` hyperlinks, and `<switch>`.
No CLI binary, no batch rasterize API, no encoder other than PNG.

### Known limitations

- **Cross-platform output is not byte-identical.** The contract is a per-surface
  SSIM ≥ 90 bar (±5 for text-heavy content), not pixel parity.
- **Slot dispatch ignores skew.** A node's transform is decomposed into
  translate/rotate/scale for the Compose layer; SVG `skewX`/`skewY` on a slotted
  node is dropped.
- **`rasterize` ignores slots** — slot dispatch is a Compose-runtime feature; the
  headless path renders the underlying SVG node instead.
- **Resvg acceptance is JVM-measured in this release.** Desktop and headless JVM
  share the renderer; Android/iOS/Web run the same `commonMain` rendering code but
  the suite has not yet been executed on those device runners (tracked in
  `RELEASE_CHECKLIST.md`).
- **Radial-gradient focal points** render exactly on Skia targets; the Android
  backend approximates with the plain center radial.
- **Text font-fallback** differs slightly between iOS/Wasm and the JVM/Android
  Skia stacks; covered by the ±5 SSIM text-heavy tolerance.

[1.0.0]: https://github.com/ParsleyJ/vektor-svg
