# VeKTor

Render, edit, hit-test and drive SVG from Kotlin state in Compose Multiplatform:
Android, Desktop, iOS, Web (Wasm) and headless JVM. VeKTor parses an SVG into an
immutable document; you render it, change one attribute at a time, receive
pointer events in document space, and replace any node with your own
`@Composable`. There is no SMIL animation and no `<script>`.

**Pre-release:** the API is still changing and there is no published artifact
yet. Build from source, or use the sample app. See [CHANGELOG.md](CHANGELOG.md).

- [Render SVG in Compose](#quickstart) on Android, Desktop, iOS and Wasm.
- [Edit one attribute at a time](#edit-one-attribute-at-a-time), with no re-parse (`doc.set`).
- [Pointer input and hit testing](#pointer-input-and-hit-testing): drag, handles, pan and zoom.
- [Slots](#slots): replace any node with your own `@Composable`.
- [Rasterize to PNG](#rasterize-to-png-headless) headlessly, with no Compose runtime.
- **Tested against the standard.** Rendering is scored against the resvg test
  suite's reference images (SSIM), and every supported SVG 1.1 requirement is catalogued and
  tied to a test. See [docs/conformance/README.md](docs/conformance/README.md).

## See it

![A slider edits one attribute of the document; only that node changes.](docs/media/hero-2-edit.gif)

*Editing: `doc.set` changes one attribute and the view updates, with no re-parse.*

![Dragging a node and its handles, and panning and zooming the document.](docs/media/hero-3-pointer.gif)

*Pointer input: events arrive in document space with the node under the pointer.*

![A Compose button sitting where an SVG node was.](docs/media/hero-4-slots.gif)

*Slots: a native composable placed, transformed and clipped to a node's place.*

## Quickstart

```kotlin
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.Vektor

@Composable
fun Logo(svg: String) {
    Vektor(svg = svg, modifier = Modifier.size(120.dp))
}
```

`Vektor(svg: String, ...)` parses on the first composition and again when the
string changes, and draws nothing until the first parse completes. When you want to
edit the document, parse it yourself and keep the `SvgDocument` in state:

```kotlin
val doc: SvgDocument = VektorParser.parse(svgXml).doc // suspend; also returns .issues
Vektor(document = doc)
```

`VektorParser` is in `com.parsleyj.vektor`, `SvgDocument` in
`com.parsleyj.vektor.core.model`.

## Modules

| Module | Use it for | Compose runtime? |
|---|---|---|
| `:vektor-core` | The immutable model and pure pipeline: node types, style cascade, projection, hit testing, the `AssetResolver` contract. | No |
| `:vektor-build` | Building documents in code (`Build.document { ... }`) and editing them: `set`, `get`, `append`, `remove`, `replace`. | No |
| `:vektor-parser` | `VektorParser.parse(xml)` returning an `SvgDocument` and the collected issues. | No |
| `:vektor-render` | The canvas renderer and headless `VektorRasterizer.rasterize` / `rasterizeToPng`. Depends on `:vektor-core` and `:vektor-parser`. | No (Skia, not the Compose runtime) |
| `:vektor-compose` | `@Composable Vektor(...)`, slots, pointer input. Depends on `:vektor-render`. | Yes |

`:vektor-compose` does not expose `:vektor-build`, so an app that calls `doc.set`
adds both. For a server or build-time rasterize pipeline, use `:vektor-render`
and skip the Compose runtime.

The rest of the repo: `:vektor-samples` (one shared Compose `App()`),
`:androidApp`, `:desktopApp` and `:webApp` (thin hosts for it), `iosApp/` (an
Xcode project), plus `:vektor-conformance`, `:vektor-konsist`,
`:vektor-test-support` for tests, and `build-logic/build-twins-ksp` (an
included-build project, not a Gradle module) for code generation.

## Run the example catalog

`:vektor-samples` is a browsable catalog: one screen per supported SVG feature,
plus interactive demos (editing, drag and drop, handles, pan and zoom, slots).

```bash
./gradlew :desktopApp:run          # Desktop (JVM), the fastest way to explore
./gradlew :webApp:wasmJsBrowserDevelopmentRun  # Web (Wasm)
# Android: run the :androidApp configuration from Android Studio
# iOS: open iosApp/ in Xcode (it builds :vektor-samples via a Run Script phase)
```

The catalog source (`vektor-samples/src/commonMain/.../samples/Catalog.kt`) is
also the quickest working example of most APIs below.

## Dark mode and print

`@media` rules in a file are checked once, while it is parsed. By default that is
for a screen in light mode with the size of the drawing. For anything else, parse
the file again with a `MediaSituation`:

```kotlin
import com.parsleyj.vektor.parser.CssPolicy
import com.parsleyj.vektor.parser.MediaSituation

val dark = MediaSituation(isDark = true) // also: isPrint, width, height
val doc = VektorParser.parse(svgXml, css = CssPolicy.Inline(media = dark)).doc
```

Media types, `width` and `height` (with `min-` and `max-`), `orientation` and
`prefers-color-scheme` are read, with `not`, `only`, `and` and commas. The rules
under any other condition are skipped, with a warning in `issues`.

## Edit one attribute at a time

`doc.set(...)` returns a **new** document in `O(depth-of-node)`, sharing
structure with the old one, so a slider can drive an attribute every frame
without re-parsing. `set` and `get` live in `:vektor-build`.

```kotlin
import com.parsleyj.vektor.set
import com.parsleyj.vektor.core.model.SvgCircle

// Update the radius of the node with id="knob". Throws IllegalArgumentException
// if no element has that id, or if it is not a circle.
val next: SvgDocument = doc.set("knob", SvgCircle.R, sliderValue)
Vektor(document = next)
```

Each node type exposes typed attributes (`SvgCircle.R`, `SvgCircle.Cx`, ...).
`doc.get(id, attr)`, `doc.append(...)`, `doc.remove(...)` and `doc.replace(...)`
are pure functions too. To drive an edit from a Compose animation, see
[docs/recipes/animated-dash-reveal.md](docs/recipes/animated-dash-reveal.md).

### Data attributes

Every parsed node keeps its `data-*` attributes as `SvgNode.data`, keyed without
the `data-` prefix (`data-panel="2"` is `data["panel"] == "2"`). Read and edit them
with the same `get` / `set`, through `Attributes.data(name)`:

```kotlin
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.get
import com.parsleyj.vektor.set

val panel: String? = doc.get("hero-image", Attributes.data("panel"))
val next: SvgDocument = doc.set("color-bg", Attributes.data("theme"), "light")
```

`set(..., null)` removes an entry. CSS `[data-x]` selectors are resolved at parse
time, so a later data edit does not restyle.

A `<tspan>` is a piece of its `<text>`, not a node. It keeps its `id` and `data-*` in
`SvgTextRun.Tspan`, but lookups and edits by id do not find it: edit `SvgText.Runs`
of the `<text>` instead. The `data-*` of the other elements that are not nodes
(`<tref>`, `<textPath>`, `<stop>` and filter primitives) are dropped.

`TemplateSmokeTest` in `vektor-render` jvmTest is a working parse, edit and rasterize
example.

## Pointer input and hit testing

Pass `onPointerEvent` to `Vektor` to receive down, move, up, cancel and scroll
events. `position` is in document user space and `hit` is the `NodeId` of the
topmost painted node, or `null`. A press captures the node it landed on until
release. Details: [ADR-0032](docs/adr/0032-hit-testing-semantics.md) (hit testing)
and [ADR-0033](docs/adr/0033-pointer-dispatch-capture-and-coordinates.md)
(dispatch and capture).

```kotlin
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.set

var doc: SvgDocument by remember { mutableStateOf(initial) }
var isDragging: Boolean by remember { mutableStateOf(false) }

Vektor(
    document = doc,
    onPointerEvent = { event ->
        when (event.kind) {
            SvgPointerKind.Down -> {
                isDragging = event.hit != null && event.hit == doc.getElementById("knob")?.nodeId
            }
            SvgPointerKind.Move -> {
                if (isDragging) {
                    doc = doc
                        .set("knob", SvgCircle.Cx, event.position.x)
                        .set("knob", SvgCircle.Cy, event.position.y)
                }
            }
            SvgPointerKind.Up,
            SvgPointerKind.Cancel,
            -> {
                isDragging = false
            }
            SvgPointerKind.Scroll -> Unit
        }
    },
)
```

Outside Compose, `List<Renderable>.hitTest(point)` and `hitTestAll(point)` in
`:vektor-core` run the same test on a projected tree. The samples include drag
and drop, transform handles and pan and zoom built on this.

## Slots

Declare slots in `Vektor`'s trailing lambda. A slot names an element by id; its
composable is laid out over the element's box and paints at the element's place
in the template's paint order. Template content drawn earlier is under it, later
content is over it, and the element's clip paths, masks, opacity and blend apply to
it like a raster image there. The element itself is not drawn.

```kotlin
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxSize
import com.parsleyj.vektor.compose.SlotPlacement

Vektor(document = doc) {
    Slot(key = "cta", placement = SlotPlacement.Element("cta")) {
        Button(onClick = onCheckout, modifier = Modifier.fillMaxSize()) {
            Text("Buy now")
        }
    }
}
```

The content is measured at the box's on-screen pixel size. Slot placement supports
translate, scale and rotation; a skew on an ancestor transform is painted, but the
slot's input and semantics are placed without it, and `onIssue` reports a
`Warning`. A slot under a transform without an inverse, such as `scale(0)`, is left
out with a `Warning` until the transform changes.

Other placements keep the element: `Below` and `Above` paint next to it, and
`TopOfGroup` paints right after everything it paints. In a group, that is above its
children and under the group's own transform, clip, mask and opacity. A single element
(a shape, an image, a text) holds no slot, so there `TopOfGroup` is the same as `Above`,
and only the effects of the element's parents apply.

## Rasterize to PNG, headless

No Compose runtime is needed; `:vektor-render` is enough.

```kotlin
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer

// Both calls are suspend functions.
val png: ByteArray = VektorRasterizer.rasterizeToPng(VektorParser.parse(svgXml).doc, IntSize(256, 256))
```

`VektorRasterizer.rasterize(...)` returns a `RasterizeResult`, and
`rasterizeSvg(xml, size)` parses and rasterizes in one call. The headless path
honors the document's `preserveAspectRatio` and ignores slots, which need the
Compose runtime.

More: [asset loading](docs/assets.md) for `<image href>` beyond `data:` URIs,
[fonts](docs/fonts.md) for app-supplied font families, and
[performance targets](docs/perf-baseline.md).

## SVG feature support

**Supported:**

| Area | Supported |
|---|---|
| Shapes | `<rect>` (incl. `rx`/`ry`), `<circle>`, `<ellipse>`, `<line>`, `<polyline>`, `<polygon>`, `<path>` (all commands incl. elliptical arcs) |
| Grouping & transforms | `<g>`, `transform=` (`matrix`/`translate`/`scale`/`rotate`/`skewX`/`skewY`) |
| Styling | presentation attributes + per-element `style="…"`, the inheritance cascade, `currentColor` |
| Data attributes | `data-*` retained as `SvgNode.data` on every element that parses to a node; read/edit via `doc.get` / `doc.set` with `Attributes.data(...)`. A `<tspan>` keeps its own in `SvgTextRun.Tspan.data` |
| Shader effects | Namespaced `vk:effect` selects an app-registered SkSL/AGSL shader on a graphic or container; Android requires API 33 and a hardware canvas. Backdrop is transparent until backdrop roots are implemented. |
| Paint | solid colors (`#hex`, `rgb()/rgba()`, `hsl()/hsla()`, named), fill & stroke, `fill-opacity`/`stroke-opacity`/`opacity`, `fill-rule` |
| Gradients | `<linearGradient>`, `<radialGradient>` (incl. `spreadMethod`, `gradientUnits`, `href` inheritance) |
| Clipping | `<clipPath>` |
| References | `<use>` (expansion, incl. `<symbol>`/`<defs>`) |
| Text | `<text>` + `<tspan>` (pen controls, `text-anchor`, fill and stroke with colours, gradients and patterns, `text-decoration`) |
| Fonts | app-supplied families via `FontResolver` (`fontResolverOf`) on `Vektor()` / `rememberSvgPainter` / `rasterize*` — in-order `font-family` list matching, prepare-time warning on an unresolved named family |
| Images | `<image>` (`data:` built-in; bring your own resolver for the rest) |
| Viewport | `viewBox`, `preserveAspectRatio` (all align × meet/slice) |
| Accessibility | `<title>`, `<desc>`, `<metadata>` (parsed, kept in the tree, not rendered) |
| Masking | `<mask>` (luminance + alpha, `maskUnits`/`maskContentUnits`, `mask-type`) |
| Patterns | `<pattern>` fill & stroke (`patternUnits`/`patternContentUnits`, `viewBox`, `preserveAspectRatio`, `href` inheritance) |
| Markers | `<marker>` with `marker-start`/`-mid`/`-end`, `orient`, `markerUnits`, `refX`/`refY`, `overflow` clip |
| Filters | `<filter>` graphs (`in`/`result` chaining) — every primitive from `feGaussianBlur` to `feTurbulence`, `feImage` and the lighting family. `color-interpolation-filters` works on each primitive and is inherited. **Android applies only the graph's last node, always in sRGB, and no-ops most primitives** — see the per-primitive × per-platform table in [docs/filters.md](docs/filters.md) |
| CSS | the `<style>` element + selector cascade (type/class/id/attribute/pseudo, specificity) — on by default; `@media` and `<style media>` for screen, print, size, orientation and [dark mode](#dark-mode-and-print) |
| Conditional | `<switch>` + `requiredFeatures` / `requiredExtensions` / `systemLanguage` |
| Text on a path | `<textPath>` (`startOffset`, `href`) and `<tref>` |
| Hyperlinks | `<a>` parsed as a transparent group that keeps its `href`; activation is reported through `onLinkActivate` on `Vektor` |
| Tiny 1.2 extras | `<view>`, `<solidColor>`, `vector-effect="non-scaling-stroke"`, `viewport-fill` |

**Not currently supported** (parsed-but-ignored or dropped per `UnknownPolicy`):
SMIL animation (`<animate>`, …), `<script>`, `<foreignObject>` (use slots instead),
variable fonts, system-font lookup by family name and `@font-face` / web
(downloadable) fonts — supply a `FontResolver` for named families instead —
ICC color profiles, `<cursor>`, external stylesheet files,
`rem`, `ch` and viewport units such as `vw`,
filter primitives outside the set above (dropped at parse time with an Info
issue).

Pattern tiles, elements drawn by `feImage`, and on Android masks, blurs and shadows
are drawn less sharp when they need a temporary bitmap of more than 8 million pixels,
or, except for tiles, of more than 4,096 pixels along one side.

**Read but not drawn:** `shape-rendering`, `font-stretch`, `font-variant` and `font-kerning`
are kept, inherited and written back, but do not change the drawing.

**Known limits:**

- The `middle`, `hanging` and `mathematical` baselines are fixed parts of the font size or
  of the ascent, because Compose reports only the ascent and the descent of a font.
- `unicode-bidi: bidi-override` is best effort.
- On Android `rasterize` draws no text and says so in a warning. `Vektor` and
  `rememberSvgPainter` do draw it.
- On Android a radial gradient with a moved focus is drawn as if the focus were the centre.
- Percentages in a gradient, `<pattern>`, `<mask>`, `<clipPath>` or `<marker>` measure the
  viewport around the definition, not the one around the element that uses it. Those of a
  `<filter>` measure the viewport around the filtered element.

## For maintainers

- [`ARCHITECTURE.md`](ARCHITECTURE.md): modules, the parse, model, projection
  and render pipeline, and the cross-cutting mechanisms.
- [`docs/adding-a-feature.md`](docs/adding-a-feature.md): the checklist for
  adding an SVG element or presentation attribute.
- [`docs/testing-map.md`](docs/testing-map.md): which test suite guards which
  kind of change (resvg parity, Chromium-oracle corpora, unit tests).
- [`docs/filters.md`](docs/filters.md): the filter primitive by platform status
  table; the one stage with two backends and known Android gaps.
- [`CONTEXT.md`](CONTEXT.md) is the domain glossary; [`docs/adr/`](docs/adr/) is
  the decision log. Code style rules are in [`docs/talkative-code.md`](docs/talkative-code.md).

## License

VeKTor is licensed under the [Apache License 2.0](LICENSE). See [NOTICE](NOTICE)
for attributions. Contributions are welcome under the same license once the
project is public — see [CONTRIBUTING.md](CONTRIBUTING.md).
