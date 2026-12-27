# Changelog

All notable changes to VeKTor are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/), and the project aims to adhere to
[Semantic Versioning](https://semver.org/).

## [Unreleased]

The first release. No artifact has been published yet; version tagging and
any artifact publishing happen separately.

### Changed — breaking

- **Slots are declared with `Vektor(...) { Slot(...) }`** — the `slotResolver`
  parameter, `SlotResolver`, `slotResolver { }` and `SlotInfo` are removed. Both
  `Vektor` overloads take a trailing `slots: @Composable VektorSlotScope.() -> Unit`;
  `Slot(key, placement = SlotPlacement.Element(id)) { … }` replaces element `id`.
  Slot content now paints in the template's paint order, under its clips, masks,
  opacity and blend (ADR-0034).
- **Projection-time slot dispatch is removed** — the `isSlot` parameter is gone from
  `VektorPipeline.renderTree`, `VektorRasterizer.prepareSvg` and
  `VektorRasterizer.prepareSvgUnloaded`, so `renderTree` now takes
  `(document, viewport, onIssue)` and `prepareSvg` takes
  `(document, resolver, onIssue, fontResolver)`. Slots are spliced into the canvas
  tree after projection (ADR-0034); a projected tree never contains a `SlotMarker`,
  and the projection cache no longer keys on a slot predicate.
- **A slot's box is the element's geometry box** — for a stroked shape, the slot
  covers the shape's `x`/`y`/`width`/`height` (or path extent), no longer half the
  stroke width beyond it, and a group's slot covers the union of its children's
  geometry boxes. `slotBounds` and slot input follow the same box.
- **`SplicedTree.consumedAnchors`** — a slot whose anchor sits inside an element
  another slot replaces is now reported in the new `consumedAnchors` map (marker id
  to the outermost replaced element's id) and no longer in `missingAnchors`. A `TopOf`
  slot on an element another slot replaces is reported there too, mapped to that
  element. `missingAnchors` keeps anchors absent from the painted tree and `TopOf`
  anchors on a leaf, which has no children to paint above. `SplicedTree` gained the
  parameter after `missingAnchors`, with no default, so direct constructor callers
  must pass it; its later components shift by one.
- **Links hit their painted shape** — a link's tap area is now the painted shape of
  its content, not its bounding box, and links stack with slots and input targets
  in paint order: whatever paints on top gets the tap first.
- **Template decor no longer blocks slot input** — taps on template content painted
  over a slot reach the slot. To make a template element capture taps, list its id
  in the new `Vektor` parameter `inputTargets` and handle `onInputTarget`
  (`InputTargetTap(id, position)`, position in template units).
- **`Vektor` gained `onPointerEvent`** — both overloads take a new trailing parameter
  `onPointerEvent: ((SvgPointerEvent) -> Unit)? = null`. Source-compatible for Kotlin
  callers, but the JVM signature changed, so Java callers and prebuilt binaries that
  link `Vektor` must be recompiled (ADR-0033).
- **Parsing moved to `VektorParser`** — the top-level `parse(...)` function is removed.
  Call `VektorParser.parse(...)` (the `companion object Default`) instead; the
  parameters are unchanged (#272, ADR-0030).
- **Rasterization moved to `VektorRasterizer`** — the top-level `rasterize`,
  `rasterizeTo`, `rasterizeToPng`, `rasterizeSvg`, `rasterizeSvgTo`, `prepareSvg`
  and `prepareSvgUnloaded` functions and the `SvgRenderer` object are removed. Call
  them as methods of `VektorRasterizer` (the `companion object Default`), e.g.
  `VektorRasterizer.rasterizeToPng(doc, size)`; `SvgRenderer.draw` becomes
  `VektorRasterizer.draw`. Parameters are unchanged. Java callers only: the JVM facade class of `ImageBitmap.encode` moved from `RasterizeKt` to `VektorRasterizerKt` (#272, ADR-0030).
- **Projection moved to `VektorPipeline`** — the `SvgDocument.renderTree(...)` and
  `List<Renderable>.toCanvas(fit)` extensions are removed. Call
  `VektorPipeline.renderTree(document, ...)` and `VektorPipeline.toCanvas(tree, fit)`
  (the `companion object Default`) instead; the other parameters are unchanged
  (#272, ADR-0030).
- **Content bounds moved to `VektorPipeline`** — replace `document.intrinsicBounds()`
  with `VektorPipeline.intrinsicBounds(document)` or call it on an injected pipeline
  to measure that pipeline's projection (ADR-0030).
- **Filter colours can be the current colour** — `FilterPrimitive.DropShadow.floodColor`,
  `Flood.floodColor`, `DiffuseLighting.lightingColor` and `SpecularLighting.lightingColor`
  are now a `Color`, as `SvgStop.stopColor` is, and no longer always a `Color.Resolved`.
  Code that reads one of them has to handle `Color.CurrentColor` too. The parser leaves it
  when neither the primitive nor its `<filter>` has a `color`, so what counts is the `color`
  around the filter, or that of the element with the `drop-shadow()`:

  ```kotlin
  val shadow: Color.Resolved =
      when (val color = primitive.floodColor) {
          is Color.Resolved -> color
          Color.CurrentColor -> colorInForce // the `color` you know for that place
      }
  ```

  Code that only builds these primitives stays as it is. Apps and libraries that use them
  have to be compiled again (ADR-0007).

### Fixed

- The colour of `feDropShadow`, `feDiffuseLighting` and `feSpecularLighting` is drawn as the
  file gives it on desktop, iOS and web. Before, middle tones came out much too light in a
  filter that works in linearRGB, the default: `#808080` was drawn as `#bcbcbc`.
- `color-interpolation-filters` now works on each filter primitive and on the elements around
  a `<filter>`, also in a `style` attribute or a style sheet. Before, only the attribute on
  `<filter>` itself was read. This holds for desktop, iOS and web; Android still ignores it.
- SVG issue messages and strict parse errors now cut long values from the file at 60
  characters and leave out the encoded data of a data URI, such as the bytes of an image.
  Text in a data URI can still show in pieces of up to 60 characters when its scheme is
  written with CSS escapes, when it closes a CSS comment that starts before it, or when it
  comes after a quote or parenthesis that ends the URI early. The names in
  `unsupportedFeatures()` and in the error for an unknown page are cut in the same way.
- Files that nest elements without bound, or whose `<use>` references multiply, no longer
  end the process with a stack overflow or out-of-memory error. The parser reads 256
  levels of nested elements, a nested `<svg>` counting as three, and as many nested style
  sheet blocks; what lies deeper is skipped. The `<use>` references of a document may
  create 75,000 elements, plus four for each `<use>` and two for each element it
  contains, and a tree of 256 levels; references beyond that are not drawn. Each limit
  reports one Error issue, so a file that is nested too deep throws with `strict = true`.
  Markers, patterns, masks, clip paths, `<tref>` and `feImage` references that multiply
  have no limit yet. Embedded SVG pictures have no common one: each gets its own.
- A CSS declaration whose value cannot be read is ignored, as CSS says, instead of removing
  the value set before it by an attribute, a rule, or an earlier declaration. This holds for
  every property, `transform` and geometry included, and for `style` attributes and `<style>`
  rules alike. The issue now ends in `ignoring the declaration`. An unreadable attribute
  still counts as not set.
- `initial`, `unset`, `revert` and `revert-layer` clear a property as `inherit` does, in upper
  or lower case and without an issue, and so does `alignment-baseline: auto`. An inherited
  property then takes the value of its parent, also after `initial`, where CSS asks for the
  initial value.
- A line break or tab in an attribute value counts as a space, as XML says. A character
  reference such as `&#10;` still gives a line break.
- `!important` is supported in `style` attributes and `<style>` rules. It used to make the
  value unreadable. Written documents carry the winning value without the mark.
- Quotes, brackets, comments, upper-case property names, and a missing closing quote or
  brace no longer break the declarations and rules around them. A `;`, `:` or brace inside a
  quoted string, brackets or `url(...)` belongs to the value.
- `@import`, `@charset`, `@namespace`, and other at-rules without a block no longer swallow the
  rule after them, and a style sheet that ends inside a block no longer fails the parse. A
  sheet in a CDATA section is read when `<!--` and `-->` are around it. Outside CDATA they
  are an XML comment, and the sheet is skipped.
- `url("#a")`, `url('#a')` and `url( #a )` work for paints, clip paths, masks, markers and
  filters.
- `<style>` rules reach gradient stops, the `color` of a gradient, `<solidColor>`, `<tspan>`,
  `<textPath>`, and the colours of `feFlood`, `feDropShadow`, `feDiffuseLighting` and
  `feSpecularLighting`.
- `:first-child` and `+` in a selector work on ancestors and several times in a row, and count
  every element, `<title>` and `<style>` included. Before, `.a + .b rect` and `a + b + c`
  matched nothing, and a shape after a `<title>` counted as the first child.
- A comma or `]` in the quotes of an attribute selector no longer breaks the selector.
- `<style>` rules, `<switch>`, `systemLanguage` and the other conditional attributes work in
  the content of a `<pattern>`, and `data-*` attributes there are kept.
- An inline `transform` is no longer reported as an unknown property, and a value that cannot
  be read gives one issue instead of two.
- `drop-shadow()` reads a color that is written as a function, such as `rgba(255, 0, 0, .3)`
  or `hsl(0, 100%, 50%)`. Before, the shadow was black.
- `currentColor` works in `flood-color`, `lighting-color` and `drop-shadow()`, which drew it
  black. A primitive takes its own `color`, else that of its `<filter>`, else the one around
  the filter, and `drop-shadow()` takes the `color` of the element that has it.
- A `filter` list with text between its functions or without a closing parenthesis, and a
  `drop-shadow()` with a fourth length, a second color or a color that cannot be read, now make
  the whole declaration invalid with a warning. Before, the rest of the value was used.
- A negative amount or blur in a CSS filter function, such as `contrast(-1)`, makes the whole
  declaration invalid with a warning, as CSS asks for. Before, it counted as 0, or turned colors around.
- The names of CSS filter functions are read in any case, such as `Blur(4px)`.
- `x`, `y`, `width` and `height` of `feBlend`, and of an `feMerge` without content, are no
  longer lost.
- Selectors with many steps, files with many warnings, and long `filter` values without a
  function no longer take time that grows out of proportion to their size.
- A style sheet rule with a long value, such as a `clip-path: polygon(...)` with thousands of
  points, no longer takes the parser that memory and time again for each element it matches.
- A `feTurbulence` with a very high `numOctaves` draws the picture that 20 octaves give,
  instead of failing or losing parts of it.
- Transforms (also of gradients and patterns) and `points` now read packed numbers such
  as `10-20` and `.5.5`. Before, the whole transform was ignored and the shape stopped at
  the packed pair.
- A comma before the closing parenthesis of a transform, as in `translate(10,)`, now makes
  the whole transform invalid with a warning, like any other missing number.
- `NaN`, `Infinity`, numbers too large to hold (`1e999`) and forms that are not SVG
  numbers (`1f`, `1d`, hexadecimal) in coordinates, lengths, angles, opacities, `viewBox`,
  `points`, dash lists, transforms, path data, filter primitives, CSS filter functions and
  colours are now treated like any other unreadable value. One such coordinate used to make
  the whole group around it disappear without a warning, and one such number in a filter
  (`brightness(NaN)`, `<feFuncR slope="NaN">`) used to end drawing with an exception.
- Every number that a filter primitive reads now gives a warning when it is unreadable.
  Before, `feColorMatrix`, `feFuncR`, `feFuncG`, `feFuncB`, `feFuncA`, `feGaussianBlur`,
  `feMorphology`, `feTurbulence` and `feConvolveMatrix` used their defaults in silence. An
  `feConvolveMatrix` whose errors keep the element from rendering warns too. Numbers that
  are not read, such as the second one of `stdDeviation`, still give no warning.
- Number lists in filter primitives (`values`, `tableValues`, `radius`, `order` and
  `kernelMatrix`) are now read when only a tab or a line break separates two numbers, and
  `targetX` and `targetY` with blanks around the number.
- Units in CSS `hue-rotate()` are now read in any case, such as `90DEG`.
- A length whose unit makes it too large to hold, such as `font-size="1e38in"`, is now
  unreadable too. That font size used to end drawing with an exception. The same goes for a
  percentage of the viewport in a coordinate or in the geometry of a nested `<svg>`, such as
  `x="3e38%"`, which used to make the group around it disappear without a warning.
- A very large hue rotation, such as `hue-rotate(3e38deg)`, and a gamma transfer function
  with `amplitude="0"` and a negative `exponent` no longer end drawing with an exception.
- Drawing SVG text on several threads at once no longer ends the process or hangs on
  Skiko targets. It happened when the texts differed only in colour, on the first use of
  fonts from a `FontResolver`, and with many different text styles. Texts are now laid
  out and painted one at a time; the rest of each drawing still runs in parallel. Compose
  text that the application lays out on another thread at the same time is not covered and
  can still hang or end the process.
- A slot whose element sits inside an element another slot replaces now warns that
  its element is inside that replaced element and names the replacing slot,
  instead of claiming its element is not in the painted tree. A `TopOfGroup` slot on
  an element another slot replaces warns that it is replaced, naming that slot.
  Both still place nothing.
- Horizontal `ideographic` alignment and dominant baselines approximate the em-box
  bottom using normalized layout ascent and descent, instead of the layout-box bottom
  used by `text-after-edge` (#353). Vertical layout still ignores baseline offsets.
- A cancelled asset load stops once its `AssetResolver` returns, even when the
  resolver ignores cancellation. Changing a `Vektor` or `rememberSvgPainter`
  document no longer lets the previous document's late load replace the new one.
- Re-projection after an edit no longer reuses stale output for an unchanged element.
  This happened under an ancestor whose `transform` changed, or after the root `viewBox` changed.
  - A `vector-effect: non-scaling-stroke` width now follows the new parent scale.
  - With a viewport, an element moved into or out of view by its parent is now drawn or culled correctly.
  - `transform-origin` pivots, marker sizes and filter regions now follow a new root `viewBox`.

- Percentages of a `<mask>` or `<pattern>` in `userSpaceOnUse` units measure the viewport the
  definition stands in: the nearest nested `<svg>`, else the root's `viewBox` or absolute size.
  A mask with `width="100%"` no longer cuts the element, and such a pattern no longer
  draws nothing. Percentages are still written back as authored.
- A `<mask>` in `userSpaceOnUse` units without `x`, `y`, `width` or `height` no longer follows the
  box of the masked element: its region starts at -10% and is 120% large, both of the viewport's
  size, measured from the origin of the user space.
- `append`, `replace` and `move` throw an `IllegalArgumentException` instead of putting a node beneath
  itself. Lookups in such a document ran until the memory was full.
- `move` finds and places nodes correctly in a document that holds a node twice.
- The width of a `non-scaling-stroke` inside a mask now follows the element's own transform.
- A shape and its markers are drawn as one element: `transform`, `opacity`, `mask`,
  `clip-path` and `filter` of the shape now cover its markers, and a slot that replaces
  the shape replaces its markers too.
- Markers are no longer cut inside a group with `opacity` or a filter, nor dropped when
  the shape is outside the drawn viewport, and a shape with markers no longer has bounds
  that reach to the origin. Bounding-box units and slot boxes leave markers out.
- The tap area of a shape with markers includes its markers, and `hitTestAll` reports the
  shape once.
- A hidden shape (`visibility` hidden or collapse) no longer draws its markers.
- With a viewport, `transform-origin` counts when deciding whether an element is in view.
- `paint-order` honours the position of `markers` in all six orders, also between fill
  and stroke.
- Bounding-box units of a mask on a filtered element measure the element without the
  spread of its filter.
- `overflow` from a `<style>` rule decides whether a nested `<svg>` clips its content.
- Text, images and groups in a `<clipPath>` are still skipped, now with one warning for each
  of them that names the element and the clip.
- Coordinates and stroke lengths (`stroke-width`, `stroke-dasharray`, `stroke-dashoffset`) now read
  `mm`, `cm`, `in`, `pt` and `pc`, at 96 user units per inch. A shape with `x="10mm"` used to be drawn
  at 0, and one with `width="10mm"` not at all, both without a warning.
- `<use>` and `<image>` now read units and percentages in `x`, `y`, `width` and `height`, such as
  `<image width="100%">`. Before, only bare numbers counted.
- `x`, `y`, `dx` and `dy` of text now read units, `px` included, and percentages. Before, `x="10px"`
  counted as 0 without a warning. A list with an unreadable value still keeps the values before it, now
  with a warning.
- `em` and `ex` are now measured with the font size of the element, whether an attribute, `style=""` or a
  style sheet sets it on the element or around it. So are percentages of `font-size`, `letter-spacing`
  and `word-spacing`. Before, text counted as if the font size around it were 16, coordinates and
  stroke lengths left out `em` and `ex`, and CSS filter functions took them as 0. A document size such as
  `<svg width="10em">` follows the font size of the `<svg>`. What `<use>` shows is measured where it is
  defined: a font size on the `<use>` changes its text, but no coordinate in `em`.
- `font-size` reads `larger` and `smaller`.
- A percentage in a document without a `viewBox` or a size still counts as unset, now with a warning.
- Units may be written in upper case, such as `10MM`. A space before the unit, as in `10 mm`, now makes
  the length unreadable, and so does a unit after `stroke-miterlimit`, both as in browsers.

### Added — core capabilities

- **Hit testing** — `hitTest` and `hitTestAll` on a projected `List<Renderable>` map a
  document point to the topmost node under it, or to every node under it, topmost first
  (ADR-0032). Clips gate hits; the viewport does not.
- **Move and reorder** — move and reorder primitives plus `parentOf`, `indexInParent` and
  `childNodes` for typed child access (#396, ADR-0031).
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
  their assets, so pass a stable one (#342). `prepareSvg` gained a trailing
  `fontResolver` parameter (a trailing lambda after `onIssue` binds to it). New public `PreparedSvg.dependsOnFontResolver` reports whether the load rasterized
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
- **Headless rasterization** — `VektorRasterizer.rasterize(...)` → `ImageBitmap` and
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
- Masking: `<mask>` (luminance + alpha, `maskUnits`/`maskContentUnits`, `mask-type`).
- Patterns: `<pattern>` fill & stroke (`patternUnits`/`patternContentUnits`,
  `href` inheritance, `viewBox`).
- Markers: `<marker>` with `marker-start`/`-mid`/`-end`, `orient`, `markerUnits`,
  `refX`/`refY`, and `overflow` clip.
- Filters: `<filter>` applying a single primitive — `feGaussianBlur`,
  `feDropShadow`, `feFlood`, `feOffset`, `feColorMatrix`, `feComponentTransfer`,
  `feMorphology`, `feConvolveMatrix` (only the first primitive is applied; the
  last five render on Skia and no-op on Android).
- CSS: the `<style>` element + selector cascade (type/class/id/attribute/pseudo,
  specificity) — enabled by default.
- Conditional processing: `<switch>` with `requiredFeatures` /
  `requiredExtensions` / `systemLanguage`.
- Text on a path: `<textPath>` (`startOffset`, `href`) and `<tref>`.
- Hyperlinks: `<a>` parsed as a transparent group (link activation deferred).
- SVG Tiny 1.2 extras: `<view>`, `<solidColor>`,
  `vector-effect="non-scaling-stroke"`, and `viewport-fill`.

### Tooling

- Quality gates wired into `./gradlew check`: spotless (ktlint) formatting, a
  detekt public-API KDoc gate, and `apiCheck` against the committed public-ABI
  dumps; a GitHub Actions CI workflow.
- `explicitApi()` (strict) on every library module: visibility and public
  return types are stated in source rather than inferred, and the five
  published modules commit JVM + klib ABI dumps under `<module>/api/`
  (`./gradlew apiDump` to regenerate).
- Rendering correctness measured against the vendored resvg test suite via SSIM;
  Acceptance is ≥ 80% of in-scope entries at SSIM ≥ 90.

### Not currently supported

SMIL animation, scripting, `<foreignObject>` (slots replace it), variable fonts,
ICC color management, `<cursor>`, external stylesheet files, multi-primitive
filter graphs (`in`/`result` chaining) and the remaining primitives
(`feComposite`, `feMerge`, `feBlend`, `feTile`, `feImage`, lighting, turbulence),
and `<a>` link *activation* (the element parses — only the interaction is
deferred). No CLI binary, no batch rasterize API, no encoder other than PNG.

### Known limitations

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
- **Radial-gradient focal points** render exactly on Skia targets; the Android
  backend approximates with the plain center radial.
- **Some filter primitives are Skia-only.** `feOffset`, `feColorMatrix`,
  `feComponentTransfer`, `feMorphology`, and `feConvolveMatrix` render on the
  Desktop/iOS/Web Skia backend but currently no-op on Android.
- **Mask luminance fidelity.** Gradient / partial-alpha mask content renders
  slightly bright versus a strict sRGB-luminance reference (a working-space gap).
- **`<a>` link activation is not surfaced.** The element parses as a transparent
  group; the hyperlink target is dropped pending an activation API.
- **Text font-fallback** differs slightly between iOS/Wasm and the JVM/Android
  Skia stacks; covered by the ±5 SSIM text-heavy tolerance.

[Unreleased]: https://github.com/ParsleyJ/vektor-svg
