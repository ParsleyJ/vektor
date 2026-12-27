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
- **`SvgTextRun.Tspan` gained `id` and `data`** — two new last parameters with defaults. Kotlin
  code that builds, copies or destructures a `Tspan` compiles unchanged. Java and Swift callers of
  the constructor or of `copy` must pass the two values, and binaries that call either must be
  recompiled. Two runs that differ only in `id` or `data` are no longer equal.
- **`ResolvedPaint.Pattern.tile` includes the scale of `patternTransform`** — the
  matrices of the children now contain it, as they already contained the size of the
  bounding box for `patternContentUnits="objectBoundingBox"`. An app with its own
  renderer must no longer apply that scale to the children. The KDoc of `tile` defines
  the coordinate system.

### Fixed

- A `<tspan>`, and an `<a>` in a text, now keeps its `id` and `data-*` attributes, and `writeSvg`
  writes them back. Before, they were dropped without a warning. Lookups and edits by id, `<use>`
  and other references still find only elements, not a `<tspan>`.
- A slot placed on the `id` of a `<tspan>`, or of an `<a>` in a text, now warns that slots stand only on
  elements such as the `<text>` around it, instead of claiming that the `id` does not exist.
- `transform-origin` now also acts at the right place on a `<use>` of a shape and on the shape it names, on
  mask content with `maskContentUnits="objectBoundingBox"`, and on a path that text follows. A shape that its
  origin moves into the visible part is no longer left out when only a part of the drawing is drawn.
- Percentages and keywords in `transform-origin` now measure the nearest `<svg>` or `<symbol>` around the
  element, from the point 0,0 as in browsers, and `em` and `ex` follow the font size also on a `<use>`. When
  only a part of the drawing is drawn, the root's `transform` now counts for what is left out.
- `writeSvg` now writes the text layout properties (such as `letter-spacing`, `text-decoration` and
  `writing-mode`), `paint-order`, `vector-effect`, `mask-type`, `mix-blend-mode`, `isolation` and
  `viewport-fill`, which it left out with a warning.
- `writeSvg` writes `<pattern>`. Before, it left the element out with a warning, and what it painted
  was gone from the written file.
- `writeSvg` writes `<filter>` with all its primitives, and the `filter` property with a reference or
  with filter functions. Before, it left both out with a warning, and the element was drawn without
  its filter in the written file.
- `writeSvg` writes `<marker>` and the properties `marker-start`, `marker-mid` and `marker-end`. Before,
  it left all of them out with a warning.
- `writeSvg` writes `<solidColor>`, `<view>`, the basic shapes of `clip-path` (such as `circle()`) and
  `clip`. Before, it left them out with a warning. Only `<metadata>` is still left out.
- `clip-path="inset(… round 5px / 3px)"` and `clip-path="circle(40%)"` are read. Before, the slash
  between the two radii, and a radius without a position, made the whole value unreadable, with a warning.
- `writeSvg` no longer drops `transform-origin`, which moved the element: it works the origin into the
  matrix, or writes the property when the point is not known. When the written file is read back, a new
  transform set on such an element turns it around the point 0,0.
- `writeSvg` writes the position of a nested `<svg>` as `x` and `y`, or on a `<g>` around it, because
  SVG 1.1 viewers ignore `transform` on a nested `<svg>`. When the written file is read back,
  `bringToFront`, slots above or below that `<svg>` and `Attributes.Transform` work inside the `<g>`.
- `writeSvg` writes a translucent fill, stroke or gradient stop as an opaque colour with `fill-opacity`,
  `stroke-opacity` or `stop-opacity`, because many tools cannot read `#rrggbbaa`. The old form stays
  where the opacity property would change the drawing, for example on some elements around a `<use>`.
  When the written file is read back, a new colour set on such a shape keeps that opacity.
- `writeSvg` writes an opaque colour that is not made of whole bytes as `rgb(...)` instead of `rgba(...)`.
- SVG issue messages and strict parse errors now cut long values from the file at 60
  characters and leave out the encoded data of a data URI, such as the bytes of an image.
  Text in a data URI that is not encoded (SVG or CSS source), or that follows a scheme
  written with CSS escapes, can still show in pieces of up to 60 characters. The names in
  `unsupportedFeatures()` and in the error for an unknown page are cut in the same way.
- A few finite numbers no longer end the drawing with an exception: a turned or skewed
  gradient on a line that is almost flat, gradient points, dash lengths, spot lights and
  transfer function values so far apart that their distance does not fit in a `Float`, and
  a negative or very large filter region with `feTile`. A gradient that cannot be drawn
  paints nothing, with a warning; dashes that cannot be added up make a solid line; a
  negative `width` or `height` of a filter or filter primitive counts as 0.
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
- Nothing of a `<filter>` is drawn outside its region any more, as in browsers. A filter without
  `x`, `y`, `width` and `height` has one too, 10% larger than the shape on each side: a wide
  blur or a far shadow now needs a larger region. The CSS filter functions have no region.
- Filters, masks and the clip path of a group measure the bounding box without strokes. For a
  straight line that box has no area, so a filter or mask in bounding box units hides the line,
  with a warning; `userSpaceOnUse` units show it.
- Percentages of a filter region and of filter primitives in `userSpaceOnUse` units measure the nearest
  `<svg>` or `<symbol>` around the filtered element, as in browsers. They measured the root.
- With `primitiveUnits="objectBoundingBox"`, a point light or a spot light is measured from the
  corner of the bounding box, no longer from the origin of the drawing.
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
- Data URIs preserve unescaped emoji and other characters outside the Basic Multilingual Plane.
- `viewport-fill` with a gradient or a pattern now paints the viewport. Before, it painted
  nothing, and a gradient or pattern in bounding-box units also gave a misleading warning.
- `mix-blend-mode` on a group that also has a `filter` is no longer ignored.
- `mix-blend-mode` now works on `<image>` and `<text>`, and on any element that also has a
  `filter` or a `mask`. Before, it was ignored there.
- `clip-path` on a shape, text or image with a `filter` now cuts the filter's result. Before,
  the element was clipped first, and a blur or a shadow reached beyond the clip. The `opacity`
  of a filtered image or text now applies after the filter, too.
- The content of a `<pattern>` tile is now drawn like the rest of the document. Text,
  `clip-path`, `mask`, `filter`, markers, `paint-order`, `mix-blend-mode`, `display`,
  `visibility` and `transform-origin` in a tile were silently ignored before.
- Pattern content now inherits `fill`, `font-size`, `color` and the other inherited
  properties from the groups around it, inside and outside the `<pattern>`. Before, it
  started from the initial values, so a shape in `<g fill="red">` was black.
- Pattern content now has the right size under a `patternTransform` that scales or skews.
  Before, it was too small for its tile or cut off. The content of a tile larger than
  8192 pixels per side is no longer cut off either.
- On Skiko targets, pattern tiles that do not fall on whole pixels are now smoothed, so
  lines along the edges of such tiles keep their thickness. The check uses the pattern's
  own position and transform and the average scale of its ancestors. It does not see the
  rotation or offset of an ancestor. Under an uneven scale, such as `scale(2,1)` or
  `preserveAspectRatio="none"`, it can also smooth tiles that do fall on whole pixels.
- `patternTransform` now acts in user space on a pattern with
  `patternUnits="objectBoundingBox"`, the default, as in Chrome and resvg, although the
  text of the standard puts it inside the bounding box. Before, it acted there:
  `translate(5,0)` moved the tiles by five box widths, and a rotation skewed them in a box
  that is not square. `ResolvedPaint.Pattern.transform` holds the new order.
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
- Centred and right-aligned text, several `<tspan>` in a row, `textLength`, vertical text and
  text on a path are placed by the width of each piece of text with its fraction, no longer
  rounded up to a whole user unit. The error was visible in drawings with small units. On
  Android, and in browsers on macOS, iOS and Windows, the width of each letter was rounded as
  well.
- Letter spacing no longer pushes upright letters off the column of vertical text.
- A path is measured once for all letters of a `<textPath>` and for repeated calls of `length`,
  `pointAtLength`, `tangentAtLength` and `frameAtLength`. A long text on a path with many curves
  took more than a minute.
- A space in a text with both `letter-spacing` and `word-spacing` now gets both.
- On Android 15 and later, a `<tspan>` after a text with letter or word spacing no longer stands too
  close to it. On older versions the first letter of a text with letter spacing stands at the start
  of the text instead of half of the spacing after it.
- On Skiko targets (JVM, iOS, web) text stands on its baseline at every font size, also when
  the letters come from a fallback font. It was up to about one user unit too high or too low,
  and the named baselines, the overline and vertical text were placed from the same rounded
  height. In a font with a line gap the letters also stood too high by half of that gap. On
  Android text already stood on its baseline, but line heights there are still whole units, so
  the named baselines, the overline and vertical text can be off by up to about half a unit.
- On Android, a group with `opacity` keeps it when its filter changes nothing (a zero blur or
  morphology radius) or uses a primitive that Android does not draw. It was fully opaque.
- On Android below 12, and in headless rasterization on any version, the time a blur takes
  depends on the size of its layer only. It also grew with `stdDeviation`, to seconds or
  more for a value of a million.
- On Android, a JPEG with an EXIF orientation is drawn turned, and its width and height are
  those of the turned picture, as on the other platforms.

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
- `em` and `ex` in coordinates count as if the font size were 16, with a warning. Before, they counted
  as unset, without one.
- A percentage in a document without a `viewBox` or a size still counts as unset, now with a warning.
- Units may be written in upper case, such as `10MM`. A space before the unit, as in `10 mm`, now makes
  the length unreadable, and so does a unit after `stroke-miterlimit`, both as in browsers.
- A space between two pieces of text, as in `<tspan>Hello</tspan> <tspan>world</tspan>`, is no longer
  lost: it is drawn, written, and counts as a character in lists of positions and rotations. White
  space collapses over the whole text, so no space is doubled where two pieces meet, also around one
  with `display: none`. Around a `<tref>` to a missing element both spaces stay.
- A line break in text now separates words like a space, as in browsers. Before, `Hello` and `world` on
  two lines without other blanks were joined.
- The pieces of text in one `<textPath>` now follow one another along the path. Before, each `<tspan>`
  started at the beginning of the path, and so did every letter when `rotate` or a list of positions
  was set.
- `x`, `dx` and `dy` now move text on a path: `x` and `dx` along it, `dy` away from it. Word spacing
  moves the letters there too.
- Text on a path with a `transform` keeps its spacing and turns with the drawn path, and the
  `transform-origin` of the path counts. A percentage in `startOffset` is one of the drawn path.
- A single `dx` or `dy` on `<text>` is no longer ignored.
- The overline of text smaller than about 12 user units is no longer too thick.
- A `rotate` value on `<text>` or `<tspan>` that is not a number now gives a warning.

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
  `href` inheritance).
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
