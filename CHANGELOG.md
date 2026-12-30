# Changelog

All notable changes to VeKTor are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/), and the project aims to adhere to
[Semantic Versioning](https://semver.org/).

## [Unreleased]

The first release. No artifact has been published yet; version tagging and
any artifact publishing happen separately.

### Added — core capabilities

- Set a lower picture pixel limit with `DefaultImageDecoder.withMaxPixels`, passed as `imageDecoder` to rendering or Compose entry points.
- **`VektorRasterizer.imageDecoder(resolver, onIssue, fontResolver, maxCreatedElements, imageDecoder)`** — the decoder
  `prepareSvg` loads pictures with, SVG pictures included, for callers that run
  `loadAssets` themselves.
- **Hit testing** — `hitTest` and `hitTestAll` on a projected `List<Renderable>` map a
  document point to the topmost node under it, or to every node under it, topmost first
  (ADR-0032). Clips gate hits; the viewport does not.
- **Move and reorder** — move and reorder primitives plus `parentOf`, `indexInParent` and
  `childNodes` for typed child access (ADR-0031).
- **Pointer events in Compose** — `Vektor` accepts `onPointerEvent` and reports
  `SvgPointerEvent`s (`Down`, `Move`, `Up`, `Cancel`, `Scroll`) in document coordinates,
  with pointer capture per pointer id (ADR-0033). Each event carries the `viewBox` its
  `position` was mapped through, so a handler reads `position` against that viewBox
  rather than one from a later composition.
- **`documentToCanvas`** — the document-to-canvas-pixels affine `Vektor` draws with and
  inverts for pointer positions, so an overlay drawn in screen space (selection boxes,
  handles) lines up with the document; `.inverse()` maps pixels back.
- **App-supplied fonts** — pass a `FontResolver` to Compose or headless rasterization
  to match `font-family` entries in order. Unresolved named families that fall back
  to a generic or default face produce a prepare-time warning. Without a resolver
  the list is walked past named families to the first generic keyword
  (`"Arial, serif"` renders as `serif`). Text inside nested-SVG `<image>`s uses the
  resolver too; for documents with such images a new resolver instance re-loads
  their assets, so pass a stable one. `prepareSvg` takes a `fontResolver`
  parameter. `PreparedSvg.dependsOnFontResolver` reports whether the load rasterized
  a nested SVG, so the resolver affects the loaded tree.
- **Data attribute map** — every node retains its `data-*` attributes (keys without
  the prefix, case-preserved) as `SvgNode.data`; read or swap one entry through
  `doc.get` / `doc.set` with `Attributes.data(name)` (null removes) or the whole map
  with `Attributes.Data` — no re-parsing (ADR-0025).

- **Compose rendering** — `@Composable Vektor(document, …)` draws an SVG on a
  Compose canvas across Android, Desktop, iOS, and Web (Wasm), with
  `contentScale` / `alignment` viewport fitting.
- **Pure mutation API** — `doc.set(id, attr, value)` returns a new immutable
  document in `O(depth-of-node)` with structural sharing, plus `get` / `append` /
  `remove` / `replace`. Drives one attribute from app state without re-parsing.
- **Slots** — `Vektor(doc) { Slot(key, SlotPlacement.Element(id)) { … } }` replaces
  an element with a developer `@Composable` painted at the element's place in the
  template's paint order and clipped like a raster image there; unrelated
  mutations skip the slot's recomposition.
- `SplicedTree.consumedAnchors` identifies slots whose anchors are consumed by replaced elements; `missingAnchors` reports other slots that could not be inserted.
- **`maxCreatedElements`** sets how many elements references may create, on every function
  that draws or measures: `VektorPipeline.renderTree` and `intrinsicBounds`, the
  `VektorRasterizer` functions, `Vektor` and `rememberSvgPainter`. The default of 20,000
  is enough for a chart of 10,000 points with a marker on each or for 6,600 letters that
  reuse a glyph; a dense page exported from a PDF may need more.
- **Headless rasterization** — `VektorRasterizer.rasterize(...)` → `ImageBitmap` and
  `rasterizeToPng(...)` → `ByteArray`, callable from a plain `main()` with no
  Compose runtime.
- **SVG writing** — `writeSvg` serializes a document to normalized SVG text, retaining
  supported model content and reporting omissions (ADR-0027).
- **Lenient runtime** — unresolved `<use>`/paint references and undecodable images
  degrade gracefully and are reported through an observable issue sink instead of
  throwing.
- **`SvgIssue.unsupportedFeature`** — the stable name of the feature an issue reports as not
  supported, such as `element:foreignObject`, or `null`. `unsupportedFeatures()` reads it
  instead of the message, whose wording may change between releases.
- App-registered SkSL/AGSL shader effects selected by `vk:effect`, with draw-time
  uniforms and a sample tint. Invalid or unavailable effects preserve their input
  and report an issue. A program may declare a `uniform shader backdrop` child
  that reads what its nearest backdrop root has drawn so far (below). An `animated`
  effect repaints on the view's frame clock without recomposing and reads `vkTime`,
  the view's shared animation time; headless draws take the time as an input.

### Added — SVG features

- Per-character rotation is supported on text paths.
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
- Vertical text: `writing-mode` lays out text vertically.
- Compositing: CSS `mix-blend-mode` and `isolation` control blending and isolated groups.
- Images: `<image>` — built-in `data:` resolver; bring-your-own `AssetResolver`
  for `https://` / `file://` / platform resources (platform recipes included).
- Viewport: `viewBox` + `preserveAspectRatio` (all align × meet/slice).
- Accessibility: `<title>`, `<desc>`, `<metadata>` parsed and retained (not drawn).
- Masking: `<mask>` (luminance + alpha, `maskUnits`/`maskContentUnits`, `mask-type`).
- Patterns: `<pattern>` fill & stroke (`patternUnits`/`patternContentUnits`,
  `viewBox`, `preserveAspectRatio`, `href` inheritance, also in `Build.pattern`).
- Markers: `<marker>` with `marker-start`/`-mid`/`-end`, `orient`, `markerUnits`,
  `refX`/`refY`, and `overflow` clip.
- Filters: `<filter>` graphs of `feGaussianBlur`, `feDropShadow`, `feFlood`,
  `feOffset`, `feColorMatrix`, `feComponentTransfer`, `feMorphology`,
  `feConvolveMatrix`, `feBlend`, `feComposite`, `feMerge`, `feDisplacementMap`,
  `feDiffuseLighting`, `feSpecularLighting`, `feTurbulence`, `feImage` and `feTile`.
  Skiko applies the graph; Android applies only the final primitive, with degraded
  or no-op support for many primitives. See [filter support](docs/filters.md).
- CSS: the `<style>` element + selector cascade (type/class/id/attribute/pseudo,
  specificity) — enabled by default. `@media` and `<style media>` for screen, print,
  size, orientation and dark mode.
- Conditional processing: `<switch>` with `requiredFeatures` /
  `requiredExtensions` / `systemLanguage`.
- Text on a path: `<textPath>` (`startOffset`, `href`) and `<tref>`.
- Hyperlinks: `<a>` content participates in hit testing; taps report link activation.
- SVG Tiny 1.2 extras: `<view>`, `<solidColor>`,
  `vector-effect="non-scaling-stroke"`, and `viewport-fill`.
- The SVG 1.1 `enable-background` property (`accumulate` | `new` | `new x y w h`),
  as a presentation attribute and via CSS, not inherited, initial `accumulate`;
  invalid values warn and stay unset. A container with `new` projects as a
  backdrop root (`Container.backdropRoot`, region in the container's user space)
  only when a possible shader reader sits below it, belonging to its nearest root.
  The build DSL takes an `enableBackground` attribute on the `g`, `svg` and
  `symbol` factories. On Skiko a reader whose program declares `backdrop` sees a
  snapshot of its nearest root, cropped to the reader's area and the region;
  drawings without a reader render as before, a rootless reader warns once and
  reads transparent. Android backdrop sampling requires API 33 and a hardware canvas.
  `BackgroundImage` / `BackgroundAlpha` stay wontfix (ADR-0017, amended by ADR-0037).

### Not currently supported

SMIL animation, scripting, `<foreignObject>` (slots replace it), variable fonts,
ICC colours in SVG paint (`icc-color()`, `<color-profile>`), `<cursor>`, external
stylesheet files. No CLI binary, no batch rasterize API.

### Known limitations

- **Masked shader effects on Android** draw without the shader and report a warning:
  masks use software bitmaps, while shaders need a hardware canvas.
- **Large embedded pictures** — the default decoder refuses pictures above 536,870,911 pixels; on iOS, desktop and web, PNGs are decoded in full before reduction and can use several GB. Lower the limit with `DefaultImageDecoder.withMaxPixels`.
- **Bidirectional text across runs** keeps runs in logical order rather than
  resolving their order across the text chunk.
- **`transform-origin` on `<clipPath>`, gradients and `<pattern>`** is ignored. It is
  an SVG 2 form outside the supported part of SVG 2.
- **Cross-platform output is not byte-identical.** The contract is a per-surface
  SSIM ≥ 90 bar (±5 for text-heavy content), not pixel parity.
- **Slot input ignores skew.** Slot content paints under the full template CTM, but
  a slot frame's `skewX`/`skewY` is dropped from its input and semantics, with a
  Warning issue.
- **`rasterize` ignores slots** — slot dispatch is a Compose-runtime feature; the
  headless path renders the underlying SVG node instead.
- **Resvg acceptance is JVM-measured in this release.** Desktop and headless JVM
  share the renderer; Android/iOS/Web run the same `commonMain` rendering code but
  the suite has not yet been executed on those device runners.
- **Patterns in bounding-box units on text** measure an estimated box, which counts each
  letter as one font size wide, so their tiles are too wide. Gradients measure the letters.
- **Radial-gradient focal points** render exactly on Skia targets; the Android
  backend approximates with the plain center radial.
- **Some filter primitives are Skia-only.** Android draws only the last primitive of a
  filter, and most primitives do nothing there, with a warning; `docs/filters.md` has the table.
- **Text font-fallback** differs slightly between iOS/Wasm and the JVM/Android
  Skia stacks; covered by the ±5 SSIM text-heavy tolerance.

[Unreleased]: https://github.com/ParsleyJ/vektor
