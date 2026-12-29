# Changelog

All notable changes to VeKTor are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/), and the project aims to adhere to
[Semantic Versioning](https://semver.org/).

## [Unreleased]

The first release. No artifact has been published yet; version tagging and
any artifact publishing happen separately.

- Drawing repeated paint-server references allocates less memory.

### Changed — breaking

- `BasicShape.Inset` replaces `rx` and `ry` with `radii`, an `InsetRadii` of four `InsetCorner` values.
  Code that builds `Inset` or reads `rx` or `ry` must be edited.
- Nested `<svg>` parses to one group with direct children; `SvgG.Viewport` edits its frame.
- **Parameters before `onIssue` changed** — `maxCreatedElements` precedes `onIssue` in both `Vektor`
  overloads, `rememberSvgPainter`, `VektorRasterizer.rasterize`, `rasterizeTo`, `rasterizeToPng`,
  `rasterizeSvg`, `rasterizeSvgTo` and `prepareSvgUnloaded`, and `VektorPipeline.renderTree`.
  `imageDecoder` also precedes `onIssue` in `rememberSvgPainter`, `rasterizeTo`, `rasterizeToPng`,
  `rasterizeSvg` and `rasterizeSvgTo`. In `VektorRasterizer.rasterize` it remains after `onIssue`;
  in `Vektor` it precedes the trailing `slots` parameter instead. Pass `onIssue` by name rather
  than by position. Where `onIssue` is last, a trailing lambda still works; a trailing lambda on
  `Vektor` supplies slots. `VektorRasterizer.rasterize` cannot take `onIssue` as a trailing lambda.
  Named arguments are unaffected by the insertion.
- Explicit `none` on marker properties now suppresses inherited markers. The public `Style` and `ResolvedStyle` marker properties hold `""` for `none` where they previously held `null`, so checks such as `markerEnd != null` change behaviour without a compile error.
- Pattern tiles inherit their pattern's style, including CSS and `currentColor`. Breaking: `SvgPattern` now implements `SvgStylable`, and it and `Build.pattern` expose `style`; exhaustive `SvgStylable` matches need a pattern branch, and binaries using the changed APIs must be recompiled.
- **Gradients are darker in the middle** — they mix the colours of their stops as sRGB values, as browsers do and
  SVG asks for: halfway between black and white is 128, no longer 188. `color-interpolation="linearRGB"` on the
  gradient, or on an element around it, gives the old look. The property is new in the model
  (`Style.colorInterpolation`, `ResolvedStyle.colorInterpolation`, `SvgGradient.colorInterpolation` and both
  gradient builders) and is kept by `writeSvg`. Binaries that call the constructor or `copy` of these classes, or
  the builders, must be recompiled. A gradient in linear light has more stops in the resolved tree than in the file.
- `loadAssets`, `rasterize` and `Vektor` read and decode a picture that a document uses several times once. An
  `AssetResolver` gets one call for it instead of one for each use; a failure still gives a warning for each use.
- **Slots are declared with `Vektor(...) { Slot(...) }`** — the `slotResolver`
  parameter, `SlotResolver`, `slotResolver { }` and `SlotInfo` are removed. Both
  `Vektor` overloads take a trailing `slots: @Composable VektorSlotScope.() -> Unit`;
  `Slot(key, placement = SlotPlacement.Element(id)) { … }` replaces element `id`.
  Slot content now paints in the template's paint order, under its clips, masks,
  opacity and blend (ADR-0034).
- **Slots are spliced after projection** — `VektorPipeline.renderTree` now takes
  `(document, viewport, maxCreatedElements, onIssue)` and `prepareSvg` takes
  `(document, resolver, onIssue, fontResolver, maxCreatedElements, imageDecoder)`.
  Slots are spliced into the canvas tree after projection (ADR-0034); a projected
  tree never contains a `SlotMarker`.
- **A slot's box is the element's geometry box** — for a stroked shape, the slot
  covers the shape's `x`/`y`/`width`/`height` (or path extent), no longer half the
  stroke width beyond it, and a group's slot covers the union of its children's
  geometry boxes. `slotBounds` and slot input follow the same box.
- **`SplicedTree.consumedAnchors`** — a slot whose anchor sits inside an element
  another slot replaces is now reported in the new `consumedAnchors` map (marker id
  to the outermost replaced element's id) and no longer in `missingAnchors`. A `TopOf`
  slot on a group another slot replaces is reported there too, mapped to that
  group. `missingAnchors` keeps anchors absent from the painted tree. `SplicedTree` gained the
  parameter after `missingAnchors`, with no default, so direct constructor callers
  must pass it; its later components shift by one.
- **`SvgTextRun.Tspan` gained `id` and `data`** — two new last parameters with defaults. Kotlin
  code that builds, copies or destructures a `Tspan` compiles unchanged. Java and Swift callers of
  the constructor or of `copy` must pass the two values, and binaries that call either must be
  recompiled. Two runs that differ only in `id` or `data` are no longer equal.
- **`SlotPlacement.TopOfGroup` works on a single element** — on a shape, an image or a
  text, the slot is painted right after everything the element paints, at the same place
  as `Above`; before, it placed nothing and warned that the element was not in the painted
  tree. The element's own transform, clip, mask, filter, opacity and blend don't apply to
  the slot. That is new for an element with a mask or a filter, and for an image or a text
  with a blend mode: there the slot was painted inside them. A slot on a group is still
  inside the group's. `SpliceAnchor.TopOf` follows the same rule.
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
  `VektorRasterizer.draw`. The rasterization and preparation functions gained `maxCreatedElements`,
  and those that load pictures gained `imageDecoder`; see the parameter-order change above.
  Java callers only: the JVM facade class of `ImageBitmap.encode` moved from `RasterizeKt` to `VektorRasterizerKt` (#272, ADR-0030).
- **Projection moved to `VektorPipeline`** — the `SvgDocument.renderTree(...)` and
  `List<Renderable>.toCanvas(fit)` extensions are removed. Call
  `VektorPipeline.renderTree(document, ...)` and `VektorPipeline.toCanvas(tree, fit)`
  (the `companion object Default`) instead; `renderTree` gained `maxCreatedElements`
  (#272, ADR-0030).
- **An exception from an `AssetResolver` or `ImageDecoder` no longer comes out of the
  call** — `loadAssets`, `rasterize` and its variants, `prepareSvg`, `Vektor` and
  `rememberSvgPainter` leave that picture out, draw the rest and report a warning
  that says why. A failed `fetch` in the browser, a timeout or cancellation inside the
  resolver or decoder, and an SVG picture whose own drawing throws count too; only
  cancelling the caller ends the load, and an `Error` still comes out. `rasterize` does
  not remember such a drawing, so the next call tries again. Code that relied on the
  exception must read the warnings (`onIssue` or `RasterizeResult.issues`).
- **Content bounds moved to `VektorPipeline`** — replace `document.intrinsicBounds()`
  with `VektorPipeline.intrinsicBounds(document)` or call it on an injected pipeline
  to measure that pipeline's projection (ADR-0030).
- **`ResolvedPaint.Pattern.tile` includes the scale of `patternTransform`** — the
  matrices of the children now contain it, as they already contained the size of the
  bounding box for `patternContentUnits="objectBoundingBox"`. An app with its own
  renderer must no longer apply that scale to the children. The KDoc of `tile` defines
  the coordinate system.
- **`SvgIssue` gained `unsupportedFeature`** — its constructor and `copy` take a new last
  parameter, `null` by default, there is a fourth destructuring component, and `equals`
  compares it. Kotlin code that creates issues still compiles; Java callers have to pass
  the new argument, and code compiled against the old constructor or `copy` has to be
  compiled again.
- **`CssPolicy` is a class, no longer an enum** — `CssPolicy.None`, `CssPolicy.Inline`,
  parameters of the type and `==` stay as they are. New is
  `CssPolicy.Inline(media = MediaSituation(…))` for dark mode, print or another size
  (ADR-0011). What to change:
  - `when (css)` with only the two entries needs an `else` where its value is used. As a
    statement it still compiles, but does nothing for a policy with a situation of its
    own. To know whether CSS is read, write `css != CssPolicy.None`.
  - `entries`, `values()`, `valueOf()`, `enumValues()`, `name`, `ordinal` and `<` are gone, and
    the type no longer fits `EnumMap`, `EnumSet`, an annotation argument or a Java
    `switch`. Use a `Map` or `Set`, and keep names of your own for settings you store.
  - `import com.parsleyj.vektor.parser.CssPolicy.Inline` becomes
    `import com.parsleyj.vektor.parser.CssPolicy.Companion.Inline`; the same goes for `None`.
  - `toString()` returns another text, and the type is no longer `java.io.Serializable`.
  - Code compiled against the enum must be compiled again. On the JVM, code that only
    passes or compares the two constants keeps working.
- **Media conditions decide whether rules apply** — `@media` checks media types, `width`,
  `height`, `orientation` and `prefers-color-scheme`, with `not`, `only`, `and`, commas
  and nesting. Before, only `@media print` was skipped, and the rules under every other
  condition applied, those for dark mode included. The `media` attribute of `<style>`
  had no effect and now follows the same rules. A condition that can't be checked, such as
  `(min-resolution: 2dppx)`, skips its rules with a warning. By default a file is read for
  a screen in light mode with the size of the drawing (ADR-0011).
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

  Kotlin code that only builds these primitives stays as it is. Their constructors and `copy`
  methods changed, as did those of the other `FilterPrimitive` classes, which gained
  `colorInterpolationLinear`, and `FilterNodeSpec`, which gained `linearRgb`. Apps and
  libraries that use these constructors or `copy` methods have to be compiled again (ADR-0007).
- **`ResolvedTextStyle.textDecoration` is a `ResolvedTextDecoration`** — it was a `TextDecoration`. Each line is a
  `TextLinePaint` (fill and stroke) instead of a Boolean; `null` means that the line isn't drawn.
- **`ResolvedTextStyle.fill` is a `ResolvedPaint`** — it was a `Color.Resolved?`; `null` is
  now `ResolvedPaint.None` and a colour `ResolvedPaint.Solid`. `ResolvedTextStyle` gained
  `stroke` and `paintOrder`. `ResolvedPaint.Linear` and `ResolvedPaint.Radial` gained
  `boundingBox`: the box of a text is an estimate, so an app with its own renderer can move
  the gradient from there to the letters it measured.

### Fixed

- Parsing builds the style handler table once rather than for every document and nested SVG picture.
- Gradient matrix checks avoid boxed number lists, and projection walks up the ancestor chain once
  rather than looking up each ancestor from the root again. Results are unchanged.

- Embedded pictures refused for size now report the decoder's limit.
- Passing `DefaultImageDecoder` to `rasterize` now draws SVG pictures and reports picture warnings.
- Right-to-left text with letter spacing keeps its intended position on Android.
- Named text baselines and vertical text stay aligned when font sizes change on Android.
- `inset()` with two radii now assigns them to alternating pairs of corners: `round 5px 10px` draws differently.
  Three or four radii, or several after the slash, no longer drop the clip.
- Huge blur values draw like the largest supported blur.
- Morphology radii that overflow in bounding-box units draw like the largest finite radius.
- A malformed Gaussian blur deviation list now reports a parsing issue and draws unblurred.
- Pattern tiles stay sharp when stretched unevenly.
- Masks and filter images on nested SVGs preserve their content under viewport culling, and mask strokes honor non-scaling stroke.
- Clip paths and masks on nested SVGs now follow their viewBox coordinates.
- Letters with `letter-spacing` or `word-spacing` on a curved `<textPath>` now turn at their own middle, and the last one is no longer dropped because of the space after it.
- On Android, a drop shadow without a blur keeps a hard edge on a hardware canvas too.
- While pictures load, slot warnings keep their declaration order on every platform: the slots after one whose element may be a loading picture wait for the pictures too. A warning about a transform without an inverse names the right element when the canvas is scaled, as on a high-density screen.
- On JS, a transform whose inverse is too large for a Float now has no inverse, as on the other platforms.
- Text inside a `clipPath`, including a direct `use` of text, now clips its target.
- An inherited `currentColor` takes the `color` of the element that paints, as Chrome does: the
  keyword travels down the tree unchanged and resolves where the fill or stroke is drawn, so a
  child with its own `color` paints in its own colour. Before, the colour was baked where the
  `fill` or `stroke` was written and every descendant inherited that baked colour. A
  `context-fill` or `context-stroke` in marker content likewise carries the keyword and resolves
  where the marker content stands. `stop-color`, `flood-color` and `lighting-color` still resolve
  where their definition stands, which is what Chrome does too.
- `<use>` width and height override the frame of a referenced nested `<svg>`.
- Nested `<svg>` filters measure user-space lengths in the `viewBox` coordinate system.
- Nested `<svg>` elements inside pattern tiles clip to their viewport without internal-id warnings.
- `x`, `y`, `dx`, `dy` and `rotate` lists on text give one entry to each character. An emoji took two and was
  torn apart. Emoji sequences and letters with accents of their own are placed and drawn whole, also in vertical
  text and on a path.
- A cached part inside another cached part keeps counting toward the cache's memory limit until
  the last entry that holds it is removed. Before, removing a middle entry and then the part
  reported its bytes as freed while an outer entry still held them.
- The colour of `feDropShadow`, `feDiffuseLighting` and `feSpecularLighting` is drawn as the
  file gives it on desktop, iOS and web. Before, middle tones came out much too light in a
  filter that works in linearRGB, the default: `#808080` was drawn as `#bcbcbc`.
- `color-interpolation-filters` now works on each filter primitive and on the elements around
  a `<filter>`, also in a `style` attribute or a style sheet. Before, only the attribute on
  `<filter>` itself was read. This holds for desktop, iOS and web; Android still ignores it.
- The bitmap of a pattern tile and of an `feImage` that shows an element is given back right
  after the draw on desktop, iOS and web. Before, it stayed until the garbage collector ran,
  which doesn't see this memory: an animation could add several megabytes per frame.
- Text is filled and outlined like a shape: with gradients, patterns and the colour after a
  missing reference, with every stroke property and in the order of `paint-order`. Before, it
  was drawn in one colour or not at all. Bounding-box units of a gradient measure the letters
  of the whole `<text>`, also when only a `<tspan>` uses it. A text with many changes of style
  costs little more than one in a single style.
- Each line of `text-decoration` has the fill and stroke of the element that declares it, and runs
  along everything inside that element. Before, it had the paint of the letters, and a decoration
  on a `<tspan>`, also `none`, ended the lines of the text around it.
- Underline, overline and the line through text are painted with fill and stroke on every
  platform, and text on a path and vertical text can have an overline too. On desktop, iOS and the
  web an underline was black, or had the colour of another text with the same letters. The lines now
  stand at the same height on every platform: the overline at the top of the letters' line
  instead of a third above it.
- A few finite numbers no longer end the drawing with an exception: a turned or skewed
  gradient on a line that is almost flat, gradient points, dash lengths, spot lights and
  transfer function values so far apart that their distance does not fit in a `Float`, and
  a negative or very large filter region with `feTile`. A gradient that cannot be drawn
  paints nothing, with a warning; dashes that cannot be added up make a solid line; a
  negative `width` or `height` of a filter or filter primitive counts as 0.
- Nothing of a `<filter>` is drawn outside its region any more, as in browsers. A filter without
  `x`, `y`, `width` and `height` has one too, 10% larger than the shape on each side: a wide
  blur or a far shadow now needs a larger region. The CSS filter functions have no region.
- Filters, masks and the clip path of a group measure the bounding box without strokes. For a
  straight line that box has no area, so a filter or mask in bounding box units hides the line,
  with a warning; `userSpaceOnUse` units show it.
- Percentages of a filter region and of filter primitives in `userSpaceOnUse` units measure the nearest
  `<svg>` or `<symbol>` around the filtered element, as in browsers. They measured the root.
- A filter on a `<use>` of a `<symbol>`, or on the `<symbol>`, takes what the box of the symbol leaves of its
  content. The box cut the result: a shadow or blur stopped at its edge.
- Percentages of a `userSpaceOnUse` gradient and of a `<marker>` measure the viewport the definition
  stands in; those of `textLength` and of a clip shape with `view-box` measure the nearest viewport
  around the element, from 0,0. They measured the `viewBox` of the root: without one such a gradient
  was a single colour, such a marker was not drawn and such a text was drawn on one spot.
- The `font` shorthand works in `style` and in style sheets: `font: italic bold 12px/1.5 "Noto Sans", serif`
  sets the font properties, and those it leaves out get their initial value. It was skipped as unknown.
- Colours with spaces and a slash (`rgb(0 128 0 / 50%)`, `hsl(120 100% 25% / .5)`), an alpha in `rgb()` and
  `hsl()`, `rgba()` and `hsla()` without one, and a hue in `grad` are read. HSL percentages outside of 0 to 100
  count as the nearest. As in browsers, numbers and percentages mixed between commas (`rgb(0, 50%, 0)`) make a
  colour unreadable.
- `color="currentColor"` is the inherited colour, and `drop-shadow()` without a colour takes the `color` of its
  element. Both were black.
- CSS keywords are read in upper and lower case, in style sheets and in attributes: `fill="INHERIT"`,
  `stroke-linecap: Round`, `font-weight: BOLD`. About half of the properties took lower case only.
- Taps, hit testing and slots work in a drawing with very large units (scaled to less than about 1/3000, such as a
  map in metres). `Affine.inverse()` refused every small scale; now only a transform that flattens the plane has no inverse.
  A transform whose inverse has a coefficient too large for a Float, such as a scale of 1e-39 on one axis and 1e10 on
  the other, has no inverse either: `inverse()` throws and taps pass it by.
- The place of `circle()` and `ellipse()` in `clip-path` can have keywords or one value: `circle(40% at top left)`,
  `circle(at 10px)`. With them the clip was ignored, with a warning.
- The lengths of a CSS shape in `clip-path` begin at the corner of its box, as in browsers, not at 0,0 of user space:
  `circle(10px at 10px 10px)`, `ellipse()`, `polygon()` with lengths and `path()` move with the element. Without a
  named box, and with `border-box`, the box includes the stroke. `closest-side` and `farthest-side` measure from the
  centre, insets that meet hide the element, and corners of `inset()` that are too large shrink together.
- A CSS clip shape with a negative radius is unreadable, as in browsers: `circle(-5px)`, `ellipse(10px -5px)` and
  the corner radii of `inset(1px round -5px)` are ignored with a warning. Negative insets, places and polygon
  points stay allowed. A word after the shape that is no box, as in `circle(5px) foo`, is unreadable too; before,
  it was dropped in silence. The box may also stand before the shape: `fill-box circle(5px)` means the same as
  `circle(5px) fill-box`, and two boxes are unreadable. `margin-box` reads as the stroke box, and `padding-box`
  and `content-box` as the fill box.
- A comment inside a CSS value separates the words and numbers around it: `1/* a */2` is no longer 12.
- `feImage` with `href="#id"` is sharp in a turned or mirrored element, and in one that is scaled in one
  direction. Before, the element was drawn at one pixel for each unit there (desktop, iOS, web).
- With `primitiveUnits="objectBoundingBox"`, a point light or a spot light is measured from the
  corner of the bounding box, no longer from the origin of the drawing.
- Data URIs preserve unescaped emoji and other characters outside the Basic Multilingual Plane.
- `viewport-fill` with a gradient or a pattern now paints the viewport. Before, it painted
  nothing, and a gradient or pattern in bounding-box units also gave a misleading warning.
- `mix-blend-mode` on a group that also has a `filter` is no longer ignored.
- A slot that is larger than its group is drawn in full when the group has an `opacity`, a
  `mix-blend-mode` or `isolation: isolate`. Before, the group's own size cut it.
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
- `transform-origin` now also acts at the right place on a `<use>` of a shape and on the shape it names, on
  mask content with `maskContentUnits="objectBoundingBox"`, and on a path that text follows. A shape that its
  origin moves into the visible part is no longer left out when only a part of the drawing is drawn.
- Percentages and keywords in `transform-origin` now measure the nearest `<svg>` or `<symbol>` around the
  element, from the point 0,0 as in browsers, and `em` and `ex` follow the font size also on a `<use>`. The
  root's own origin still starts at the corner of its `viewBox`. When only a part of the drawing is drawn, the
  root's `transform` now counts for what is left out.
- A `transform` on the outermost `<svg>` without a `transform-origin` now turns the drawing around its middle,
  as in browsers. Before, it turned around the point 0,0, so an icon with `transform="rotate(90)"` left the
  picture. A transform that is set on the root of a parsed document without one still acts around 0,0.
- `writeSvg` now writes the text layout properties (such as `letter-spacing`, `text-decoration` and
  `writing-mode`), `paint-order`, `vector-effect`, `mask-type`, `mix-blend-mode`, `isolation` and
  `viewport-fill`, which it left out with a warning.
- A `viewBox` on a `<pattern>`, which is still not supported, gives a warning.
- A `<pattern>` with an `href` that contains only a `<use>` of a missing element paints nothing. Before, it
  painted the tile of the pattern that its `href` names.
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
- A `<use>` of a `<symbol>` without `width` or `height` now fills the nearest `<svg>` or `<symbol>` around it,
  as in browsers. Before, it always took the root's `viewBox`: inside a nested `<svg>` the symbol was too large
  or too small, and in a document without a `viewBox` it was drawn at its own size.
- `writeSvg` no longer drops `transform-origin`, which moved the element: it works the origin into the
  matrix, or writes the property when the point is not known and on the outermost `<svg>`. When the written
  file is read back, a new transform set on an element with such a matrix turns it around the point 0,0.
- `writeSvg` writes the position of a nested `<svg>` as `x` and `y`, or on a `<g>` around it, because
  SVG 1.1 viewers ignore `transform` on a nested `<svg>`. When the written file is read back,
  `bringToFront`, slots above or below that `<svg>` and `Attributes.Transform` work inside the `<g>`.
- `writeSvg` writes a translucent fill, stroke or gradient stop as an opaque colour with `fill-opacity`,
  `stroke-opacity` or `stop-opacity`, because many tools cannot read `#rrggbbaa`. The old form stays
  where the opacity property would change the drawing, for example on some elements around a `<use>`.
  When the written file is read back, a new colour set on such a shape keeps that opacity.
- `writeSvg` keeps more of what only code can set: a clip shape without points still hides everything, and a path
  without a first move begins at 0,0. An `invert()` or `opacity()` above 1 and result names with spaces
  around them give a warning.
- A `<feConvolveMatrix>` with more than 256 numbers in its kernel no longer throws while drawing. Skia can't apply
  it, so it changes nothing, as in Chrome, and gives a warning. A kernel made in code that doesn't fit its order
  hides the element, as one from a file does.
- `writeSvg` writes an opaque colour that is not made of whole bytes as `rgb(...)` instead of `rgba(...)`.
- **`stop-color="inherit"` and `stop-opacity="inherit"` take the gradient's value** — a `<stop>` that inherits
  was black and opaque, whatever `stop-color` and `stop-opacity` stood on its gradient.
- SVG issue messages and strict parse errors now cut long values from the file at 60
  characters and leave out the encoded data of a data URI, such as the bytes of an image.
  Text in a data URI can still show in pieces of up to 60 characters when its scheme is
  written with CSS escapes, when it closes a CSS comment that starts before it, or when it
  comes after a quote or parenthesis that ends the URI early. The names in
  `unsupportedFeatures()` and in the error for an unknown page are cut in the same way.
- Embedded pictures drawn at half their size or smaller look smoother; `image-rendering` hints for hard pixels still apply.
  On iOS, desktop and web this leaves out pictures reduced more than 1.5 times as much along one side as along the other.
  On Android, a drawing that is recorded small and then enlarged with `graphicsLayer`, instead of being drawn again,
  shows such a picture less sharp.
- An embedded PNG, JPEG or WebP of more than 16,777,216 pixels (4096 × 4096) is drawn from a smaller copy, over the
  same area and with a warning that names both sizes. One that declares more than 536,870,911 pixels
  is not drawn; the limit can be lowered. On iOS, desktop and web, a PNG is decoded in full before it is made smaller:
  at that limit a colour PNG with transparency can take 2.7 GB, or 4.8 GB interlaced; at 134,217,728 pixels,
  about 0.7 GB, or 1.2 GB interlaced. Use `DefaultImageDecoder.withMaxPixels` to lower the limit.
- On iOS, desktop and web, an embedded picture whose file is cut off or damaged gives a warning; a
  progressive JPEG often gives none. The part of it that can be read is drawn, as before.
- The colour profile of an embedded picture now counts on iOS, desktop and web too: a photo in Display P3
  was drawn with colours that are too pale.
- Files that nest elements without bound, or whose references multiply, no longer end the
  process with a stack overflow or out-of-memory error. The parser reads 256 levels of
  nested elements, a nested `<svg>` counting as three, and as many nested style sheet
  blocks; what lies deeper is skipped. The `<use>`, marker, pattern, mask, clip path,
  `<tref>` and `feImage` references of a document and of the SVG pictures inside it may
  create 20,000 elements together and a tree of 256 levels. Eight points, characters,
  gradient stops or filter primitives count as one more element, and a definition other
  than a `<use>` target does not count when it is used once. Beyond that a `<use>` or
  `<tref>` is not drawn, an element is drawn without the marker, pattern, mask, clip path
  or filter, and a picture that is shown again is left out. `maxCreatedElements` changes
  the number. Each limit reports one Error issue on every call, so a file that is nested
  too deep throws with `strict = true`.
- Drawing many SVG pictures inside one document no longer keeps the projected tree of each
  in the document cache, where 40 large ones filled a heap of 512 MB.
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
- CSS escapes now work in selectors such as `#a\:b`, `[data\-x]` and `[data-x="a\"b"]`.
- `<style>` rules, `<switch>`, `systemLanguage` and the other conditional attributes work in
  the content of a `<pattern>`, and `data-*` attributes there are kept.
- An inline `transform` is no longer reported as an unknown property, and a value that cannot
  be read gives one issue instead of two.
- `drop-shadow()` reads a color that is written as a function, such as `rgba(255, 0, 0, .3)`
  or `hsl(0, 100%, 50%)`. Before, the shadow was black.
- `currentColor` works in `flood-color`, `lighting-color` and `drop-shadow()`, which drew it
  black. A primitive takes its own `color`, else that of its `<filter>`, else the one around
  the filter, and `drop-shadow()` takes the `color` of the element that has it.
- The end of a CSS value closes the brackets and the quote that are still open, as in `rgb(0,128,0`
  or `filter="blur(4px"`, and `URL(#a)` is read as `url(#a)`. Before, the value was ignored.
- A `filter` list with text between its functions, and a `drop-shadow()` with a fourth length, a
  second color or a color that cannot be read, now make the whole declaration invalid with a warning. Before, the rest of the value was used.
- A negative amount or blur in a CSS filter function, such as `contrast(-1)`, makes the whole
  declaration invalid with a warning, as CSS asks for. Before, it counted as 0, or turned colors around.
- The names of CSS filter functions are read in any case, such as `Blur(4px)`.
- `x`, `y`, `width` and `height` of `feBlend`, and of an `feMerge` without content, are no
  longer lost.
- Selectors with many steps, files with many warnings, and long `filter` values without a
  function no longer take time that grows out of proportion to their size.
- A closing tag too many no longer ends the element around it, which lost everything after it
  up to the end of the file. It is skipped with an Error issue, also when it is a `</svg>` that
  comes too early. A misspelt closing tag, such as `</def>`, still ends the element that has
  none of its own, now with an Error. A closing tag of an outer element ends the elements
  inside it, with one Error for each, and a file that is cut off gives one Error instead of
  a Warning for each open element. An element after the last `</svg>` is still not read, but
  it gives an Error too. With `strict = true` the parser now refuses all these files.
- A style sheet rule with a long value, such as a `clip-path: polygon(...)` with thousands of
  points, no longer takes the parser that memory and time again for each element it matches.
- A `feTurbulence` with a very high `numOctaves` draws the picture that 20 octaves give,
  instead of failing or losing parts of it.
- Transforms (also of gradients and patterns) and `points` now read packed numbers such
  as `10-20` and `.5.5`. Before, the whole transform was ignored and the shape stopped at
  the packed pair.
- Transforms now accept units, in the attribute, in the CSS property and in gradients and
  patterns: `px` in `translate` and in the centre of `rotate`, and `deg`, `rad`, `turn` and
  `grad` for angles. Before, any unit caused the whole transform to be ignored.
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
  `feConvolveMatrix` whose errors keep the element from rendering warns too.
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
- `rememberSvgPainter` no longer loads the document again on every frame when its caller
  makes a new `AssetResolver` in each composition, as in
  `rememberSvgPainter(document, assetResolver = MyResolver())`. A finished load now only
  draws the painter again. It recomposes the caller at most once, when the document turns out to
  embed an SVG picture that needs the `FontResolver`.
- Drawing SVG text on several threads at once no longer ends the process or hangs on
  Skiko targets. It happened when the texts differed only in colour, on the first use of
  fonts from a `FontResolver`, and with many different text styles. Texts are now laid
  out and painted one at a time; the rest of each drawing still runs in parallel. Compose
  text that the application lays out on another thread at the same time is not covered and
  can still hang or end the process.
- A slot whose element sits inside an element another slot replaces now warns that
  its element is inside that replaced element and names the replacing slot,
  instead of claiming its element is not in the painted tree. A `TopOfGroup` slot on
  a group another slot replaces warns that it is replaced, naming that slot.
  Both still place nothing.
- A `<tspan>`, and an `<a>` in a text, now keeps its `id` and `data-*` attributes, and `writeSvg`
  writes them back. Before, they were dropped without a warning. Lookups and edits by id, `<use>`
  and other references still find only elements, not a `<tspan>`.
- A slot placed on the `id` of a `<tspan>`, or of an `<a>` in a text, now warns that slots stand only on
  elements such as the `<text>` around it, instead of claiming that the `id` does not exist.
- A `TopOfGroup` slot on a nested `<svg>` now lies among its children: the `viewBox` scales it and
  the viewport cuts it. Before, it was drawn unscaled and uncut above them.
- A slot under a transform without an inverse, such as `scale(0)`, is left out: it has no
  bounds and takes no input, and one warning names the slot and the element that has the
  transform. Before, it was laid out at 1×1 pixel, not drawn, and nothing was reported. The
  slot comes back, with its state, when an edit gives the transform an inverse.
  `SplicedTree.frames` has no entry for such a slot.
- Horizontal `ideographic` alignment and dominant baselines approximate the em-box
  bottom using normalized layout ascent and descent, instead of the layout-box bottom
  used by `text-after-edge` (#353). Vertical layout still ignores baseline offsets.
- A cancelled asset load stops once its `AssetResolver` returns, even when the
  resolver ignores cancellation. Changing a `Vektor` or `rememberSvgPainter`
  document no longer lets the previous document's late load replace the new one.
- `Vektor(document, …)` and `rememberSvgPainter` draw a new document at once. The previous
  drawing no longer stays until the new document's pictures are loaded, and an edit keeps the
  pictures that are already loaded on screen. The intrinsic size of the painter follows too.
- `Vektor(document, …)` and `rememberSvgPainter` project an unchanged document once, not on
  every recomposition of the caller.
- `Vektor(document, …)` and `rememberSvgPainter` no longer report a picture as not loaded while
  it is still loading. If the load fails, the issues arrive once, when it ends.
- The slots of `Vektor(document, …)` stay on their elements when the document changes. The
  warning for a slot whose element is not in the painted tree now comes when the pictures of
  the document are loaded.
- `Vektor(svg, …)` no longer warns about a slot that does not fit the previous drawing while a
  new text is being parsed. A slot that does not fit the new text either warns when that text
  is drawn, unless it has warned before.
- Re-projection after an edit no longer reuses stale output for an unchanged element.
  This happened under an ancestor whose `transform` changed, or after the root `viewBox` changed.
  - A `vector-effect: non-scaling-stroke` width now follows the new parent scale.
  - With a viewport, an element moved into or out of view by its parent is now drawn or culled correctly.
  - `transform-origin` pivots, marker sizes and filter regions now follow a new root `viewBox`.
  - Editing the path of a `<textPath>`, the text a `<tref>` refers to or the element an `<feImage>` refers to now redraws what uses it.
  - Every edit of a clip path, mask, paint server, filter or marker now redraws what uses it. Some moves and resizes, such as a clip from (0, 0) to (2, 2), kept the old drawing.
- `systemLanguage` is read as a comma-separated list, so `en,it` matches either language. A
  list separated only by spaces is no longer accepted: `it en` is one unknown language.
- Parsing time no longer grows with the square of the number of elements in the same or in
  separate containers that `<switch>`, `systemLanguage`, `requiredFeatures` or
  `requiredExtensions` leave out.
- On Android, a group with `opacity` keeps it when its filter changes nothing (a zero blur or
  morphology radius) or uses a primitive that Android does not draw. It was fully opaque.
- On Android below 12, and in headless rasterization on any version, a blur of more than 532
  pixels is drawn as one of 532, as on the other platforms. Its time grew with `stdDeviation`,
  to seconds or more for a value of a million.
- On Android, `feGaussianBlur` and `feDropShadow` are as soft as their `stdDeviation` says. A blur was
  a third too sharp, and a shadow drawn by `rasterize` had hard edges.
- On Android below 12, and in headless rasterization on any version, a blur also fades where the
  element is cut by the filter region, as on the other platforms. It had a hard edge there.
- On Android, `in="SourceAlpha"` gives a blur, a shadow or a colour matrix the element in black. It
  was drawn in its own colours.
- On Android, `feColorMatrix` is drawn on every version and in `rasterize`. Below Android 12 it did
  nothing, and `rasterize` failed with an exception.
- On Android, `feFlood`, `feGaussianBlur`, `feDropShadow` and `feColorMatrix` keep to the `x`, `y`,
  `width` and `height` of the primitive.
- On Android 13 and later, pattern tiles that fall on whole pixels keep their colour edges
  under a turn or a scale, as on the other platforms.
- On Android, a JPEG with an EXIF orientation is drawn turned, and its width and height are
  those of the turned picture, as on the other platforms.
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
- A `transform` on the root `<svg>` counts too, there and for the width of a
  `non-scaling-stroke`.
- `paint-order` honours the position of `markers` in all six orders, also between fill
  and stroke.
- Bounding-box units of a mask on a filtered element measure the element without the
  spread of its filter.
- `overflow` from a `<style>` rule decides whether a nested `<svg>` clips its content.
- Images and groups in a `<clipPath>` are skipped, with one warning for each
  of them that names the element and the clip.
- A `clip-path`, `mask` or marker that is not in the document gives a warning, as a missing paint or
  filter did already.
- `rasterize` with another `imageDecoder` no longer returns the drawing that the first decoder made
  of the same document.
- SVG pictures inside a document no longer take places in the cache of `rasterize`, where they
  could never be found again.
- **Text of several lines in a group with `opacity`, `isolation` or `mix-blend-mode`** —
  only the first line was drawn. The estimated bounds of a `<text>`, which set the size of
  the group's layer, now also cover lines and columns placed by `x`, `y`, `dx` and `dy`,
  `<textPath>`, vertical text, `letter-spacing`, `word-spacing`, `textLength`, `rotate` and
  `baseline-shift`. Letters that turn after `textLength` stretched them, that negative
  spacing takes back past the start, or that several `dy` move away from a path are no
  longer cut off either.
- **Bounding-box units, slots, hit tests and links on a `<text>`** use a closer box than the
  one for layers: the letters from the start of each line to the side that `text-anchor` and
  `direction` give, from the top to the bottom of the letters, each letter still counted as
  one font size wide. The box no longer reaches to the other side of the start of a line, nor
  far above and below it, so a tap there doesn't hit the text, and a clip path, mask or
  filter in `objectBoundingBox` units covers less around it. The slot of a text has this box.
  `LinkActivation.bounds` still holds the larger one, but a tap activates the link inside the
  closer box only.
- **A group layer with something far outside the canvas** — coordinates near the largest
  float gave the layer an infinite size, and the whole group was not drawn.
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
- Percentages now also work in the geometry that CSS sets, such as `rect { width: 50% }`, and in `stroke-width`,
  `stroke-dasharray` and `stroke-dashoffset`, where they measure the diagonal of the viewport. Before, they were
  dropped with a warning.
- A negative `stroke-width` is unreadable, and so is a negative `width`, `height`, `r`, `rx` or `ry` that CSS sets:
  the declaration or attribute that it would replace counts, as in browsers. Before, the shape or its stroke was not drawn.
- CSS now sets `x`, `y`, `width` and `height` on `<image>`, and `x` and `y` on `<use>`, from a style sheet
  and from `style=""`, as it already did for the shapes. CSS sizes on `<use>` leave its size attributes in effect.
  `SvgImage` and `SvgUse` gain `Width` and `Height` attributes next to their `X` and `Y`.
- CSS `width:auto` and `height:auto` now override size attributes on images and rectangles.
- CSS reset keywords now override geometry and transform attributes with their initial values.
- CSS `rx:auto` and `ry:auto` now clear the corner radius attributes of a rectangle, as they already did on ellipses.
- Percentages inside a `<symbol>` measure its `viewBox`, no longer the viewport around the `<symbol>`.
- A percentage in a document without a `viewBox` or a size still counts as unset, now with a warning. A nested
  `<svg width="100%">` in such a document is drawn, and so is one with only a `width` or a `height`; their content
  was missing.
- Units may be written in upper case, such as `10MM`. A space before the unit, as in `10 mm`, now makes
  the length unreadable, and so does a unit after `stroke-miterlimit`, both as in browsers.
- A space between two pieces of text, as in `<tspan>Hello</tspan> <tspan>world</tspan>`, is no longer
  lost: it is drawn, written, and counts as a character in lists of positions and rotations. White
  space collapses over the whole text, so no space is doubled where two pieces meet, also around one
  with `display: none`. Around a `<tref>` to a missing element both spaces stay.
- `xml:space="preserve"` keeps the spaces, line breaks and tabs of a text, on the text, on a part of it or on an
  element around it. `writeSvg` writes it on a text that would lose spaces otherwise. A `<tref>` still draws the
  text it names with the spaces collapsed.
- `textLength` on a `<tspan>` works in every text. Before, it was ignored unless another attribute placed the
  letters one by one.
- A part of a text with its own `y` starts a new line for `text-anchor`, as one with its own `x` does.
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
- On Android, a mask, blur or shadow of more than 8 million pixels, or 4,096 along one side, is cut to
  its visible part, and drawn less sharp only if that part is still too large. Before, a very large region took seconds
  and gigabytes of memory, or ended the app.
- Pattern tiles of more than 8 million pixels stay sharp at any zoom and no longer slow down panning
  and zooming. A shape that has more than 16 of them, or tiles with much content, shows them less sharp.
- `feImage` with `href="#id"` draws the element at its right size when the filter region is larger
  than 4096 pixels per side. Before, it was enlarged and cut off.
- A filter region that reaches beyond about 1e18 units no longer hides the element.
- Editing and redrawing a document over and over no longer fills the memory. Every version stayed:
  a document of a thousand elements took 0.3 MB for each edit, until the memory ran out. At
  most about 64 MB of drawn parts stay now, with their text, gradient stops and definitions.
- Decoded pictures leave memory once nothing shows them. Every picture ever drawn stayed, about
  1 GB after 40 large ones. After `rasterize` at most 64 MB of drawings and pictures stay, and a
  drawing larger than that is loaded again by the next call.
- `rasterize` with its default arguments finds the drawing of the previous call. It loaded and
  kept the same document again each time. All `DataUriAssetResolver` instances are now equal.
- `rasterize` and `VektorPipeline.renderTree` report the warnings of a drawing on every call. A call
  that took the drawing or parts of it from a cache reported only the other warnings. `Vektor` and
  `rememberSvgPainter` do not repeat a warning while a document is edited or animated, also one about a picture.
- An SVG picture with the same hash as the picture around it is drawn. An SVG file that contains
  itself is drawn four levels deep, as nested files are; its first repetition was left out.
  A resolver is asked again at each level when the file names itself under several addresses: with six
  of them about 9,300 times, instead of 42.
- Cancelling the caller of `rasterize` also stops it between loading, projecting and drawing, not
  only while a picture loads.
- A `font` shorthand whose line height after the `/` is unreadable or negative, such as
  `20px/garbage serif` or `20px/-2 serif`, is rejected as a whole, as browsers reject it: the
  previous font stays and the parser reports one warning. Before, the line height was dropped
  unchecked and the shorthand applied its size and family.
- A CSS escape in a `url(...)` reference stands for the character it encodes, as in browsers:
  `fill:url(#M\69 XeD)` names `MiXeD`, and an escaped `)` or quote no longer ends the reference.
  A comment marker inside an unquoted `url(...)` belongs to the reference, so `url(#Mi/**/XeD)`
  names `Mi/**/XeD`. Before, escapes were kept literally and a comment inside the reference was
  cut out of the name.

### Added — core capabilities

- Set a lower picture pixel limit with `DefaultImageDecoder.withMaxPixels`, passed as `imageDecoder` to rendering or Compose entry points.
- **`VektorRasterizer.imageDecoder(resolver, onIssue, fontResolver, maxCreatedElements, imageDecoder)`** — the decoder
  `prepareSvg` loads pictures with, SVG pictures included, for callers that run
  `loadAssets` themselves.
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
- **`maxCreatedElements`** sets how many elements references may create, on every function
  that draws or measures: `VektorPipeline.renderTree` and `intrinsicBounds`, the
  `VektorRasterizer` functions, `Vektor` and `rememberSvgPainter`. The default of 20,000
  is enough for a chart of 10,000 points with a marker on each or for 6,600 letters that
  reuse a glyph; a dense page exported from a PDF may need more.
- **Headless rasterization** — `VektorRasterizer.rasterize(...)` → `ImageBitmap` and
  `rasterizeToPng(...)` → `ByteArray`, callable from a plain `main()` with no
  Compose runtime.
- **Lenient runtime** — unresolved `<use>`/paint references and undecodable images
  degrade gracefully and are reported through an observable issue sink instead of
  throwing.
- **`SvgIssue.unsupportedFeature`** — the stable name of the feature an issue reports as not
  supported, such as `element:foreignObject`, or `null`. `unsupportedFeatures()` reads it
  instead of the message, whose wording may change between releases.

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
  `feMorphology`, `feConvolveMatrix` (Android applies the last primitive only, and
  draws `feOffset` and the last three unfiltered).
- CSS: the `<style>` element + selector cascade (type/class/id/attribute/pseudo,
  specificity) — enabled by default. `@media` and `<style media>` for screen, print,
  size, orientation and dark mode.
- Conditional processing: `<switch>` with `requiredFeatures` /
  `requiredExtensions` / `systemLanguage`.
- Text on a path: `<textPath>` (`startOffset`, `href`) and `<tref>`.
- Hyperlinks: `<a>` content participates in hit testing; taps report link activation.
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
ICC colours in SVG paint (`icc-color()`, `<color-profile>`), `<cursor>`, external
stylesheet files. No CLI binary, no batch rasterize API.

### Known limitations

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

[Unreleased]: https://github.com/ParsleyJ/vektor-svg
