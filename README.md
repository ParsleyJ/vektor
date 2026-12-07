# VeKTor

A Kotlin Multiplatform SVG library for **Compose UI** and **off-screen
rasterization** — Android, Desktop (JVM), iOS, Web (Wasm), and headless JVM.

VeKTor parses an SVG into an immutable model you can **render in Compose**,
**mutate one attribute at a time from app state** (no re-parsing), **rasterize to
PNG bytes**, and **replace any node with your own `@Composable`** positioned and
clipped to that node's place — *slot dispatch*, VeKTor's flagship feature.

> ⚠️ **Status: pre-release — not yet published.** The repository is
> private and there is no published artifact or Maven coordinate yet. The
> snippets below describe the API as it will ship. See [CHANGELOG.md](CHANGELOG.md).

## Quickstart — render an SVG in Compose

```kotlin
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.SvgDocument

@Composable
fun Logo(svg: String) {
    // VektorParser.parse(...) is suspend; do it off the composition with produceState.
    val doc by produceState<SvgDocument?>(initialValue = null, svg) {
        value = VektorParser.parse(svg).doc
    }
    doc?.let { Vektor(it, modifier = Modifier.size(120.dp)) }
}
```

## The four library modules

| Module | Use it for | Compose runtime? |
|---|---|---|
| **`:vektor-core`** | The immutable model + pure pipeline: parsed node types, the `doc.set(...)` mutation API, style cascade, projection, and the `AssetResolver` contract. | No |
| **`:vektor-parser`** | `VektorParser.parse(xml)` → `SvgDocument` (+ collected issues). | No |
| **`:vektor-render`** | The Compose-canvas renderer **and** headless `VektorRasterizer.rasterize` / `rasterizeToPng` — usable from a plain `main()`. | No (Skia, not Compose runtime) |
| **`:vektor-compose`** | The `@Composable Vektor(...)` and **slot dispatch** (`SlotResolver` / `SlotInfo`). | Yes |

For an on-screen Compose app, depend on **`:vektor-compose`** (it brings the rest).
For a server/build-time rasterize pipeline, depend on **`:vektor-render`** only and
skip the Compose runtime entirely.

## Run the example catalog

`:vektor-samples` ships a browsable catalog — one screen per supported SVG
feature (shapes, gradients, masks, markers, filters, slot dispatch, …) plus
interactive mutation demos. It is a single shared Compose `App()`; every
platform app is just a thin host for it:

```bash
./gradlew :desktopApp:run          # Desktop (JVM) — fastest way to explore
./gradlew :webApp:wasmJsBrowserDevelopmentRun  # Web (Wasm)
# Android: run the :androidApp configuration from Android Studio
# iOS: open iosApp/ in Xcode (it builds :vektor-samples via a Run Script phase)
```

The catalog source (`vektor-samples/src/commonMain/.../samples/Catalog.kt`) is
also the quickest working example of most APIs described below.

## Mutation — drive one attribute from app state

`doc.set(...)` returns a **new** document in `O(depth-of-node)`, sharing structure
with the old one — so a slider can drive an attribute at 60fps without re-parsing.

```kotlin
import com.parsleyj.vektor.core.*

// Update the radius of the node with id="knob" directly by its SVG id.
val next = doc.set("knob", SvgCircle.R, sliderValue)
// `next` is a new SvgDocument; hand it to Vektor(next) to re-render.
// (throws IllegalArgumentException if no element with that id exists)
```

Each node type exposes typed attribute lenses (`SvgCircle.R`, `SvgRect.X`,
`SvgRect.Width`, …). There is also `doc.get(id, attr)`, `doc.append(...)`,
`doc.remove(...)`, and `doc.replace(...)` — all pure functions.

## Data attributes — template metadata on every node

Every parsed node keeps its `data-*` attributes as `SvgNode.data` (`<tspan>`, `<stop>` and filter primitives are not nodes, so theirs are dropped): an immutable
map keyed **without** the `data-` prefix and case-preserved (`data-page="2"`
becomes `data["page"] == "2"`). Read it directly on a node, or through the
same lens API as every other attribute — `doc.get(id, attr)` /
`doc.set(id, attr, value)` — with `Attributes.data(name)` for one entry
(`set(..., null)` removes it) and `Attributes.Data` for the whole map:

```kotlin
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.get
import com.parsleyj.vektor.set

val page: String? = doc.get("photo-main", Attributes.data("page"))   // "1" or null
val next = doc.set("color-bg", Attributes.data("theme"), "light")    // swap one value, no re-parse
```

Templates usually tag their editable parts by id convention (`photo-…`,
`text-…`, `color-…`) and carry the metadata in `data-*`; swap a value with
`set()` and hand the new document back to `Vektor(next)`. A working end-to-end
example — parse, read the data map, swap text/colour/photo via `set()`,
rasterize — is `TemplateSmokeTest` in `vektor-render` jvmTest. CSS `[data-x]`
selectors are resolved at parse time, so a post-parse data edit does not
restyle.

## Slot dispatch — put a native composable at an SVG node's place

Match any node and return a `@Composable`; VeKTor positions, transforms, and clips
it to that node's bounds. The replaced subtree is not drawn.

```kotlin
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.parsleyj.vektor.compose.Vektor

Vektor(
    document = doc,
    slotResolver = { node ->
        if (node.id == "cta") {
            { _ /* SlotInfo */ ->
                Button(onClick = ::checkout, modifier = Modifier.fillMaxSize()) {
                    Text("Buy now")
                }
            }
        } else {
            null
        }
    },
)
```

The composable receives a `SlotInfo(bounds, ctm, node)` if it needs the node's
geometry. Pointer input, recomposition, and nested `Vektor(...)` all work inside a
slot.

## Rasterize — SVG to PNG bytes (no Compose runtime)

```kotlin
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer

val png: ByteArray = VektorRasterizer.rasterizeToPng(VektorParser.parse(svgXml).doc, IntSize(256, 256))
```

There is also `VektorRasterizer.rasterize(...)` returning an `ImageBitmap`. The headless path honors
the document's own `preserveAspectRatio`; `rasterize` deliberately **ignores slot
dispatch** (slots are a Compose-runtime feature).

## Asset loading — `<image href="...">`

The built-in resolver handles `data:` URIs only. For `https://`, `file://`, or
platform resources, supply your own `AssetResolver` and `chain` it:

```kotlin
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.chain

Vektor(doc, assetResolver = DataUriAssetResolver().chain(MyHttpResolver()))
```

Complete, runnable `AssetResolver` recipes per platform:

- [Android (Coil)](docs/recipes/asset-loading-android-coil.md)
- [Desktop (URLConnection)](docs/recipes/asset-loading-desktop-urlconnection.md)
- [iOS (NSURLSession)](docs/recipes/asset-loading-ios-nsurlsession.md)
- [Web (fetch)](docs/recipes/asset-loading-web-fetch.md)
- [Headless JVM (URLConnection)](docs/recipes/asset-loading-headless-jvm-urlconnection.md)

Animation recipes:

- [Animated dash reveal — self-drawing path via `strokeDashOffset`](docs/recipes/animated-dash-reveal.md)

## Fonts — app-supplied font families

Text renders in a named `font-family` only if the app supplies that family.
Pass a `FontResolver` to `Vektor()` / `rememberSvgPainter`, or to the headless
`VektorRasterizer.rasterize` / `rasterizeToPng` (the parameter sits right after
`assetResolver`). `fontResolverOf(mapOf("Brand Sans" to family))` covers the
common case — a map from family name to a Compose `FontFamily`, matched
trimmed and case-insensitively:

```kotlin
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.fontResolverOf
import java.nio.file.Files

// Headless JVM/Skiko: load bundled font bytes once, one identity per file.
val brand = FontFamily(Font(identity = "BrandSans.ttf", data = Files.readAllBytes(path)))
val png: ByteArray = VektorRasterizer.rasterizeToPng(doc, size, fontResolver = fontResolverOf(mapOf("Brand Sans" to brand)))
```

At draw time the declared `font-family` list is walked **in order**, each entry
tried against the resolver first and then, for a generic keyword (`serif`,
`sans-serif`, `monospace`, `cursive` — an app can even pin `sans-serif` to a
bundled face), against the matching Compose generic. The first hit wins, so a
generic ends the walk; if nothing matches the platform default is used. When a
named family does not resolve and the run ends up on a generic or the default
face, VeKTor reports one prepare-time `Warning` per declaration through
`onIssue`. Without a `fontResolver` the list is still walked: named families
are skipped until the first generic keyword, and no issues are reported. Use
blocking fonts only (bytes, files, resources) — downloadable/web fonts are not
awaited. There is no system-font lookup by name and no `@font-face` support.

## SVG feature support

**Supported:**

| Area | Supported |
|---|---|
| Shapes | `<rect>` (incl. `rx`/`ry`), `<circle>`, `<ellipse>`, `<line>`, `<polyline>`, `<polygon>`, `<path>` (all commands incl. elliptical arcs) |
| Grouping & transforms | `<g>`, `transform=` (`matrix`/`translate`/`scale`/`rotate`/`skewX`/`skewY`) |
| Styling | presentation attributes + per-element `style="…"`, the inheritance cascade, `currentColor` |
| Data attributes | `data-*` retained as `SvgNode.data` on every element that parses to a node (not `<tspan>`, `<stop>` or filter primitives); read/edit via `doc.get` / `doc.set` with `Attributes.data(...)` |
| Paint | solid colors (`#hex`, `rgb()/rgba()`, `hsl()/hsla()`, named), fill & stroke, `fill-opacity`/`stroke-opacity`/`opacity`, `fill-rule` |
| Gradients | `<linearGradient>`, `<radialGradient>` (incl. `spreadMethod`, `gradientUnits`, `href` inheritance) |
| Clipping | `<clipPath>` |
| References | `<use>` (expansion, incl. `<symbol>`/`<defs>`) |
| Text | `<text>` + `<tspan>` (pen controls, `text-anchor`) |
| Fonts | app-supplied families via `FontResolver` (`fontResolverOf`) on `Vektor()` / `rememberSvgPainter` / `rasterize*` — in-order `font-family` list matching, prepare-time warning on an unresolved named family |
| Images | `<image>` (`data:` built-in; bring your own resolver for the rest) |
| Viewport | `viewBox`, `preserveAspectRatio` (all align × meet/slice) |
| Accessibility | `<title>`, `<desc>`, `<metadata>` (parsed, kept in the tree, not rendered) |
| Masking | `<mask>` (luminance + alpha, `maskUnits`/`maskContentUnits`, `mask-type`) |
| Patterns | `<pattern>` fill & stroke (`patternUnits`/`patternContentUnits`, `href` inheritance, `viewBox`) |
| Markers | `<marker>` with `marker-start`/`-mid`/`-end`, `orient`, `markerUnits`, `refX`/`refY`, `overflow` clip |
| Filters | `<filter>` graphs (`in`/`result` chaining) — every primitive from `feGaussianBlur` to `feTurbulence`, `feImage` and the lighting family. **Android applies only the graph's last node and no-ops most primitives** — see the per-primitive × per-platform table in [docs/filters.md](docs/filters.md) |
| CSS | the `<style>` element + selector cascade (type/class/id/attribute/pseudo, specificity) — on by default |
| Conditional | `<switch>` + `requiredFeatures` / `requiredExtensions` / `systemLanguage` |
| Text on a path | `<textPath>` (`startOffset`, `href`) and `<tref>` |
| Hyperlinks | `<a>` parsed as a transparent group (link activation not yet surfaced) |
| Tiny 1.2 extras | `<view>`, `<solidColor>`, `vector-effect="non-scaling-stroke"`, `viewport-fill` |

**Not currently supported** (parsed-but-ignored or dropped per `UnknownPolicy`):
SMIL animation (`<animate>`, …), `<script>`, `<foreignObject>` (use slots instead),
variable fonts, system-font lookup by family name and `@font-face` / web
(downloadable) fonts — supply a `FontResolver` for named families instead —
ICC color profiles, `<cursor>`, external stylesheet files,
filter primitives outside the set above (dropped at parse time with an Info
issue), and `<a>` link *activation* (the element itself parses — only the
interaction is deferred).

## Performance targets

Soft performance targets (verified manually, not CI-gated — see
[docs/perf-baseline.md](docs/perf-baseline.md)) on a 100-node document:

| Operation | Target |
|---|---|
| `renderTree` | ≤ 8 ms |
| `toCanvas` | ≤ 4 ms |
| `VektorRasterizer.draw` | ≤ 4 ms / frame |
| `rasterize` 256×256 | ≤ 50 ms (JVM headless) |
| Working set | ≤ 256 KB / typical doc |

Baseline devices: Pixel 7, M1 MacBook, iPhone 13. Cross-platform rendering is held
to a per-surface SSIM ≥ 90 bar (±5 for text-heavy content), not byte-identical
output. See the resvg acceptance report under
`vektor-render/build/reports/vektor/` after running `:vektor-render:jvmTest`.

## For maintainers

- [`ARCHITECTURE.md`](ARCHITECTURE.md) — modules, the parse → model →
  projection → render pipeline, and the cross-cutting mechanisms.
- [`docs/adding-a-feature.md`](docs/adding-a-feature.md) — the checklist for
  adding an SVG element or presentation attribute.
- [`docs/testing-map.md`](docs/testing-map.md) — which test suite guards which
  kind of change (resvg parity, Chromium-oracle corpora, unit tests).
- [`docs/filters.md`](docs/filters.md) — the filter primitive × platform status
  table; the one stage with two backends and known Android gaps.
- [`CONTEXT.md`](CONTEXT.md) — domain glossary; [`docs/adr/`](docs/adr/) — the
  decision log.

> `CLAUDE.md` and `docs/agents/` configure AI-agent workflows used to develop
> this repo (issue conventions, style rules for agents). Human contributors can
> skim them for the style rules but are not required to follow the agent
> process.

## Migration from the POC

If you used the earlier `com.parsleyj.vektor.poc` API, see
[docs/migration-from-poc.md](docs/migration-from-poc.md).

## License

VeKTor is licensed under the [Apache License 2.0](LICENSE). See [NOTICE](NOTICE)
for attributions. Contributions are welcome under the same license once the
project is public — see [CONTRIBUTING.md](CONTRIBUTING.md).
