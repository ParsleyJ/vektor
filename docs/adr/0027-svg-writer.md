# ADR-0027 — SVG writer: `SvgDocument` back to SVG text

- Status: Accepted (2026-12-02)
- Deciders: ParsleyJ

## Context

A design-editor SDK ships its templates as SVG. The app parses a template,
edits it through `set()` and the `data-*` lenses (ADR-0025), and then has to
save the result as SVG text again. Nothing in VeKTor turns an `SvgDocument`
back into markup today (issue #336, milestone M2).

The model is not a DOM. The parser resolves a lot at parse time: the CSS
cascade (ADR-0011), conditional processing (ADR-0012), nested `<svg>`
lowering (ADR-0019), and `<a>` as an `SvgG` with an `href` (ADR-0024). Unknown
elements and attributes are dropped. So the writer cannot reproduce the
source bytes. What it can promise is a *model* round trip: parse the output
again and get an equal document.

The design has to settle:

1. The module and the entry point, and how problems are reported.
2. The supported subset, and what happens to everything else.
3. Number, colour and attribute formatting, and escaping.
4. Element and attribute ordering.
5. What "equal document" means in the tests.

Out of scope: pretty-printing options, source-preserving output (comments,
unknown attributes, the original `<style>` sheet), and an XML library.

## Decision

### 1 — `writeSvg(doc)` in `vektor-core`, issues in the result

```kotlin
// package com.parsleyj.vektor.core
public fun writeSvg(doc: SvgDocument): SvgWriteResult

public data class SvgWriteResult(
    val svg: String,
    val issues: List<SvgIssue>,
)
```

It mirrors `parse(xml): ParseResult(doc, issues)`: same `SvgIssue` type, same
"collect, never throw" contract. Every unsupported item is one
`Severity.Warning` with `source = null` (the model has no source positions).
The message names the element (and its `id` when it has one) and the dropped
item, for example `writeSvg: <filter id="f"> is not supported; element
dropped`.

**Module: `vektor-core`.** The module DAG is core ← build ← parser, so core is
the only home every model consumer can reach without new edges. It also lets
the writer read core's `internal` presentation-property table
(`presentationProps`): each row has the CSS name and a getter, so the writer
reports *every* set `Style` field it cannot write, including fields added
later, without a hand-kept list. `vektor-build` (the issue's first guess)
cannot see that table, and `vektor-parser` would make writing depend on the
parser for no reason. Round-trip tests live in `vektor-parser`'s test source
set, which already depends on core. The DAG gains no edge.

The implementation is `internal`, under `com.parsleyj.vektor.core.writer.internal.inbound`
(ADR-0001's per-area `internal/` rule). It builds a small XML tree
(element / text) and serialises it in one pass.

### 2 — The supported subset

This is the current subset; the amendments below record how it grew.

**Elements written:** `svg` (root and nested), `g` (and `a` when `SvgG.href` is set),
`defs`, `symbol`, `use`, `clipPath`, `mask`, `rect`, `circle`, `ellipse`,
`line`, `polyline`, `polygon`, `path`, `image` (unresolved `href` only),
`text` with its runs (literal text, `tspan`, inline `a`, `tref`, `textPath`),
`linearGradient` and `radialGradient` with their `stop`s, `pattern`, `marker`,
`filter` and its primitives, `solidColor`, `view`, `title`, `desc`.

Their modelled attributes and content are written, including `id`, `transform`
and `data-*`, subject to the reported exceptions below.

**Presentation properties written:** `fill`, `stroke`, `stroke-width`,
`stroke-linecap`, `stroke-linejoin`, `stroke-miterlimit`, `stroke-dasharray`,
`stroke-dashoffset`, `fill-opacity`, `stroke-opacity`, `opacity`,
`fill-rule`, `color`, `clip-path` (the `url()` form), `clip-rule`, `mask`,
`font-family`, `font-size`, `font-weight`, `font-style`, `text-anchor`,
`display`, `visibility`, `marker-start`, `marker-mid`, `marker-end`,
`image-rendering`, `shape-rendering`, `overflow`, `mask-type`, `font-stretch`,
`font-variant`, `font-kerning`, `text-decoration`, `letter-spacing`,
`word-spacing`, `baseline-shift`, `mix-blend-mode`, `isolation`, `paint-order`,
`transform-origin`, `direction`, `writing-mode`, `dominant-baseline`,
`alignment-baseline`, `unicode-bidi`, `vector-effect`, `viewport-fill`,
`viewport-fill-opacity`, `clip`, `filter`, `color-interpolation` and
`color-interpolation-filters`. Basic-shape `clip-path` values are written too.
Paints cover every `Paint` variant
(`none`, `currentColor`, colours, `url(#id) fallback`, `context-fill`,
`context-stroke`).

**Reported losses and warnings:**

- `metadata`, whose text may depend on namespace declarations outside it;
- an `<image>` whose `href` is already `ImageRef.Resolved` (the decoded
  asset has no markup form);
- a `paint-order` that does not contain each of the three layers once;
- a CSS filter function list containing primitives that cannot be expressed as
  functions;
- a `url(#id)` reference whose id contains `)` or whitespace, which the
  unquoted form cannot carry;
- a resolved `<feImage>` without an `href` is written empty; filter result
  names that are empty or have surrounding spaces are reported because readers
  change them;
- a `data-*` attribute whose key is not ASCII-only (letters, digits,
  `.`, `_`, `-` after `data-`), and any attribute whose number is NaN or
  infinite (both reachable through the edit API); characters outside the
  XML 1.0 `Char` production, unpaired surrogates included, are replaced
  by U+FFFD and reported. The output is always well-formed.

Arc `xAxisRotation` is held in radians and written in degrees, choosing the
float that the parser maps back to the same radians.

Dropping is always reported, so nothing disappears silently (issue #336).
The subset is what templates use today; widening it is additive: write the
field and take its name off the reported set.

### 3 — Formatting and escaping

- **Numbers.** `Float.toString()`, minus a trailing `.0`. It is the shortest
  form that reads back to the same `Float` on the JVM; on JS it is longer but
  still exact. Exponent forms (`1.0E-5`) are valid SVG numbers.
- **Lengths.** The number plus the unit suffix (`px`, `%`, `em`, …; none for
  user units).
- **Transforms.** Identity is omitted; anything else is `matrix(a b c d e f)`.
  The model keeps only the composed `Affine`, so the authored list
  (`translate(…) rotate(…)`) is not recoverable, and the matrix is exact.
- **Colours.** `#rrggbb` when alpha is 1, `#rrggbbaa` otherwise, when every
  channel is an exact 8-bit value (true for every hex, named and integer
  `rgb()` colour the parser reads). Other channels fall back to
  `rgba(r, g, b, a)` with float channels; that form can drift by one float
  ulp on reading.
- **Paths and points.** Absolute commands (`M L C Q A Z`), space-separated:
  the model stores absolute coordinates only.
- **Escaping.** Attribute values escape `& < > "`; text content escapes
  `& < >`. Everything else is written as is (UTF-8 is the caller's concern).
- **References.** `xlink:href="#id"` for `use`, `tref`, `textPath` and
  gradient templates, raw `xlink:href` for `image` and `a`, with
  `xmlns:xlink` declared on the root. SVG 1.1 readers need the `xlink:` form,
  and VeKTor's parser reads both.
- **Output.** No XML declaration, no indentation, one line. The root carries
  `xmlns="http://www.w3.org/2000/svg"`.

### 4 — Ordering

- Elements: document order, exactly as in the model.
- Attributes, per element: `id`; the element's own geometry fields in
  constructor order; `transform`; presentation properties in `Style`
  constructor order; then `data-*` in the map's iteration order, which is
  document order (ADR-0025).

Unchanged input gives byte-identical output, so diffs of saved templates stay
small.

### 5 — Round-trip equality

Parsing mints fresh `NodeId`s, so two parses are never `==`. The tests
compare roots with the `NodeId`s blanked: structural equality on everything
else. The round trip runs over the resvg test suite in
`vektor-render/test-resources`: every file the writer handles with no issue
must parse back equal. Files that raise a writer issue are skipped, and the
test asserts a floor on how many files did round-trip, so it cannot pass by
skipping everything.

### 6 — Public API and dumps

New: `writeSvg` and `SvgWriteResult` in `vektor-core`. The
`vektor-core/api/*` dumps change; no other module's do.

### 7 — Conformance

The writer produces SVG; the catalogued requirements are about reading and
rendering it. No requirement changes status, and the tests carry no
`@covers` tag.

## Consequences

- An edited template saves to SVG text, and loading it again gives the same
  model for the supported subset.
- Output is normalised, not source-preserving: CSS rules arrive as attributes,
  transforms as matrices, relative path commands as absolute ones, `<switch>`
  as its chosen branch. Comments and unknown markup are already gone at parse
  time.
- Filters, markers and patterns are written; unsupported content is reported.

## Known limitations

- A colour whose channels are not exact bytes is written as `rgba(...)`
  floats and may read back one ulp off.
- A lowered nested `<svg>` is written back from its viewport frame and authored
  children. Projection computes its clip; no synthetic clip definition is stored
  in the document (ADR-0019's 2026-12-28 amendment).

## Amendment — 2026-12-24

SVG 1.1 colours have no alpha, and many tools read `#rrggbbaa` as black or as
nothing. This changes the colour rule of section 3 and the promise of section 5.

**Subset.** Section 2 also covers a nested `<svg>` (ADR-0028) and the `overflow`
property.

**Colours.** The alpha of a `fill`, `stroke` or `stop-color` goes to
`fill-opacity`, `stroke-opacity` or `stop-opacity`, multiplied by the opacity
that is in effect there. The colour is written as `#rrggbb`, or as `rgb(r, g, b)`
when a channel is not a whole byte. The first two properties are inherited apart
from the colour. So an element below a changed one gets an opacity of its own when
it sets its own colour or opacity. The old forms (`#rrggbbaa` and `rgba(…)`) stay
where the picture could change:

- on `color`, which has no opacity property;
- on the fallback after `url(#id)`, because the opacity would dim the paint
  server too;
- on a `<use>`, and on an element around a `<use>` or around the element it names,
  because the copied content can combine the colour with another opacity;
- in a document with a `<use>`, on an element around a `context-fill` or
  `context-stroke`, because that paint becomes the inherited colour when the
  `<use>` sets none;
- inside an element that a `<use>` names, on a colour without its own opacity
  property, when an element of the last two points sets that property. The
  inherited opacity then differs from copy to copy.

**Round trip.** Reading a written file gives a document that draws the same
picture, not always an equal one: a colour can have lost its alpha to an opacity
property, and a nested `<svg>` can have a `<g>` around it (ADR-0028). Writing that
document gives the same text again. The tests compare the projected drawing, and
the structure where neither change applies.

**Edits after a re-read.** The same edit can then give another result. A new colour
on a shape replaces the old colour and its alpha in the original document. In the
document read back it keeps the opacity property, so it is drawn translucent.
ADR-0028 gives the effect of the `<g>` around a nested `<svg>`.

## Amendment — 2026-12-26

This widens the subset of section 2 and changes the transform rule of section 3.

**Subset.** The writer also writes `mask-type`, `font-stretch`, `font-variant`,
`font-kerning`, `text-decoration`, `letter-spacing`, `word-spacing`,
`baseline-shift`, `mix-blend-mode`, `isolation`, `paint-order`,
`transform-origin`, `direction`, `writing-mode`, `dominant-baseline`,
`alignment-baseline`, `unicode-bidi`, `vector-effect`, `viewport-fill` and
`viewport-fill-opacity`. These style properties are still reported and dropped:

- `marker-start`, `marker-mid`, `marker-end` and `filter`, which need an element
  that is not written;
- `clip` and the basic shapes of `clip-path`, which are shapes;
- a `paint-order` set in code that does not name each of the three layers once,
  because CSS adds the missing layers.

A test walks over every style property that the parser knows. Each one must come
back from a round trip or be in the test's list of losses with a reason.

**Form.** `font-kerning`, `mix-blend-mode` and `isolation` have no presentation
attribute, so they go into a `style` attribute after the other properties.
`writing-mode` uses the SVG 1.1 names `lr-tb` and `tb-rl`, which newer viewers
read too; `vertical-lr` has no such name. The alpha of a `viewport-fill` goes to
`viewport-fill-opacity`.

**`transform-origin`.** SVG 1.1 viewers do not know this property and would
transform the element around the wrong point. The writer therefore works the
origin into the matrix and leaves the property out. Percentages and keywords
refer to the root `viewBox`, as in the projection. The property stays, as an
attribute and without a warning, where VeKTor does not use it (no transform, a
translation only, or an element that the projection does not transform) and where
the writer does not know the point:

- in a document without a root `viewBox`;
- for an origin in `em` or `ex`, because the font size can be inherited. A nested
  `<svg>` with such an origin keeps its own `transform` as well.

**Round trip.** An element whose origin went into the matrix comes back with
another transform and no origin, and draws the same. An edit that sets a new
transform on it then turns it around the point 0,0. On a `<use>` with `x` or `y`,
the last digit of a position can differ, because the same terms are added in
another order.

## Amendment — 2026-12-26: the `id` and `data-*` of a `<tspan>`

This removes a known limitation: the two were dropped when the file was read.

**Model.** `SvgTextRun.Tspan` has two more fields, `id` and `data`, with the names,
types and defaults they have on `SvgNode`. One `<tspan>` in a file is always one
`Tspan`, also when it holds other pieces, is hidden, or keeps no character after the
white space collapses. So each `id` is written once per element of the source and
comes back on the same run. An `<a>` in a text is a `Tspan` too and keeps both
values in the same way. `<tref>` and `<textPath>` have no such fields; their `id`
and `data-*` are still dropped when the file is read.

**Writing.** The attribute order is that of section 4: `id` first, `data-*` last. A
warning about a `<tspan>` names its `id`. A document without these attributes is
written as before.

**Lookups.** A run is not a node, so `getElementById`, the edit functions and every
`#id` reference (`<use>`, `<tref>`, `<textPath>`, `url()`) still look at nodes only.
For them the `id` of a `<tspan>` does not exist, and it does not hide a node that has
the same `id` later in the file. An edit replaces the runs of the `<text>`
(`SvgText.Runs`). A slot placed on such an `id` still places nothing, and its warning
now says that the `id` names a `<tspan>`.

## Amendment — 2026-12-27: the viewport of a `transform-origin`

Percentages and keywords refer to the nearest viewport around the element, as in the
projection (ADR-0006, amendment), and no longer to the root `viewBox`. An origin in
absolute lengths goes into the matrix in every document. One in percent stays a
property where the writer does not know that viewport:

- in a document whose root has neither a `viewBox` nor an absolute size;
- on an element that a `<use>` names, and inside it, when the document has more than
  one viewport, because each copy can stand in another one.

On the outermost `<svg>` the property is always written with a transform. Without it,
browsers and the parser turn the drawing around its middle (ADR-0006, amendment).

## Amendment — 2026-12-27: paint servers and other definitions

The subset of section 2 grows by the elements that only a reference draws.

**`<pattern>`** is written with every attribute of the model and with its tile. Before,
the reference to a dropped pattern stayed and painted nothing. The tile inherits from the
elements around the pattern, so colours with alpha in it follow the rule of the amendment
of 2026-12-24, and a `<use>` in it counts like any other.

**`<filter>`** is written with all 17 primitives of the model, and the `filter` property
with it. Before, the property was dropped, so the element was drawn without its filter.

- Every number is written, also a default. The attributes that name a mode are left out
  when they have their default.
- The alpha of a flood colour goes to `flood-opacity`. The colour of a light has no opacity
  property, so it keeps its alpha.
- A list of filter functions is written as functions. A primitive that is no function's
  result, which only code can put into such a list, drops the property with a warning.
  A `<filter>` in its place would need an id that the document does not have.
- `grayscale()` and `sepia()` are stored as matrices, and the writer computes their amount
  back to six decimals.
- An `<feImage>` keeps its `href`, whether its picture is loaded or not. Without one, a
  loaded picture cannot be written, and the warning names the filter.
- A `<feConvolveMatrix>` in error is written with a `targetX` outside its kernel when its
  other attributes no longer show the error. Without that, the element would be drawn after
  re-reading.

**`<marker>`** is written with every attribute and its content, and `marker-start`,
`marker-mid` and `marker-end` with it. A context paint in a marker takes the colour of the
marked shape but not its opacity, and a marker can inherit one from the elements around it. So
in a document with markers and a context paint, the graphics and the elements around them keep
the alpha in their colours, as the elements around a `<use>` do.

**`<solidColor>`** and **`<view>`** are written. The alpha of a solid colour goes to
`solid-opacity`.

**The basic shapes of `clip-path`, and `clip`,** are written as CSS functions, with every
position and edge. `inset()` radii use CSS border-radius shorthand: one to four corners,
optionally followed by a slash and one to four vertical radii. Without a slash the vertical
radii match the horizontal radii. The writer collapses repeated radii and omits the slash
when both axes match.

**`<metadata>`** stays the only element that is dropped, with a warning. The model holds its
content as text, and the prefixes in it can be declared on an element around it, so the written
file might not be well-formed. Of the style properties, only a `paint-order` set in code that
lacks a layer is still dropped.
