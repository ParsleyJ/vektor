# ADR-0026 — `FontResolver`: app-supplied fonts by `font-family` name

- Status: Accepted (2026-11-30)
- Deciders: ParsleyJ

## Context

A design-editor SDK built on VeKTor ships templates whose text uses the
product's own fonts (OFL faces bundled with the app). The templates name them
the usual way, `font-family="Londrina Solid"`, and the text must render in that
face both in Compose (`Vektor()`, `rememberSvgPainter`) and in headless
`rasterize` / `rasterizeToPng` (thumbnails, print output).

Before this decision no named family could be honoured:

- `parseSvgFontFamily` (`vektor-parser/.../internal/FontCoercion.kt`) keeps
  only the **first** entry of the list, quotes stripped, in `Style.fontFamily`.
  `font-family="LondrinaSolid-Black, 'Londrina Solid', sans-serif"` (the shape
  Illustrator exports: PostScript name first) becomes `"LondrinaSolid-Black"`,
  and the author's fallbacks are lost.
- `ResolvedTextStyle.toComposeTextStyle()`
  (`vektor-render/.../render/ComposeTextInterop.kt`) maps that one name onto
  the Compose generics (`serif`, `sans-serif`, `monospace`, `cursive`) and
  sends every other name to `FontFamily.Default`. Its KDoc says by-name lookup
  is "not currently supported".
- An earlier approach used a global mutable registry keyed on the lowercased
  first name, with no fallback and no diagnostics.

Text is laid out at **draw time** through a Compose `TextMeasurer` on every
target: `rememberTextMeasurer()` on the Compose path, and the shared
`createFontFamilyResolver()` measurer (`TextMeasure.skiko.kt`) on headless
Skiko targets. On headless Android `platformTextMeasurer()` is `null` and
`rasterize` skips text with a warning. The projection (`Renderable`,
`ResolvedTextRun`) is Compose-free and font-agnostic: core's text bounds are
estimates that never read font metrics.

The design has to settle eight questions:

1. The shape of the resolver: its inputs, its output type and its module.
2. What happens to the rest of the `font-family` list.
3. The matching order, including the generic families.
4. When and how a miss is reported through `onIssue`.
5. How the resolver reaches the draw code, and which public signatures change.
6. How it behaves on each KMP target, Compose and headless.
7. What is cached, and where.
8. Its visibility under `explicitApi()`, the API dumps, and the tests.

Out of scope: `@font-face` / SVG fonts, downloading fonts, per-glyph fallback
(Compose/Skia already do it), a headless text measurer for Android, and
`font-stretch` / `font-variant` (parsed, not rendered, as before).

## Decision

### 1 — `FontResolver` returns a Compose `FontFamily` for one family name

A new public `fun interface` in `vektor-render`, at the module's public root
(`com.parsleyj.vektor`, beside `rasterize`, per ADR-0001):

```kotlin
public fun interface FontResolver {
    /**
     * The face(s) for [family] at [weight] / [style], or null when this
     * resolver does not know the family (VeKTor then tries the next entry).
     */
    public fun resolve(family: String, weight: FontWeight, style: FontStyle): FontFamily?
}
```

`FontWeight`, `FontStyle` and `FontFamily` are the `androidx.compose.ui.text.font`
types. They are not core's `com.parsleyj.vektor.core.style.FontStyle`.

The contract:

- It is called once per **family name** of a run's list, in declared order,
  until one resolves (§3). `family` has its quotes stripped and its whitespace
  collapsed, with case preserved. Generic names (`serif`, …) are offered too,
  so an app can pin `sans-serif` to a bundled face and get the same output on
  every platform.
- `weight` is `FontWeight(run.fontWeight)` and `style` is the run's
  normal/italic. Compose still applies the run's `TextStyle.fontWeight` /
  `fontStyle` **inside** the returned family. A multi-face
  `FontFamily(Font(regular, W400), Font(bold, W700))` therefore gets the right
  face with no work in the resolver, and a single-face family is synthesised
  (fake bold/italic) as Compose always does. The weight/style arguments are
  for resolvers that pick from a flat catalogue or ask a platform API by
  name.
- It must be cheap, pure, thread-agnostic and non-throwing, and it should
  return **stable instances**. It runs per run per frame (§7), and Compose's
  text-layout cache keys on `TextStyle` equality, which includes the
  `FontFamily`.

**Why `FontFamily`, and not bytes or a typeface.** `FontFamily` is the only
font type the `TextMeasurer` consumes, and it is common Compose API on every
target. Each platform's own sources already wrap into it:

- bytes: `androidx.compose.ui.text.platform.Font(identity, data, weight, style)`
  on Skiko;
- files: `Font(File)` on JVM and Android;
- resources: `Font(R.font.x)` on Android, `org.jetbrains.compose.resources.Font(Res.font.x)`
  in Compose resources;
- platform typefaces: `FontFamily(Typeface(skiaTypeface))` on Skiko,
  `FontFamily(android.graphics.Typeface)` on Android.

A bytes-returning resolver in `vektor-core`, modelled on `AssetResolver`,
would make VeKTor build fonts itself: expect/actual per target, an identity
scheme, and a typeface cache. All of that already exists in Compose, so it is
rejected. Core stays Compose-free, and the type lives in `vektor-render`,
which already depends on `compose-ui-text`.

**Convenience.** The common case, "these bundled families by name", gets one
factory in the same file:

```kotlin
public fun fontResolverOf(families: Map<String, FontFamily>): FontResolver
```

Keys are matched trimmed and ASCII-case-insensitively, since CSS family names
are case-insensitive. Weight and style are ignored, because Compose picks the
face inside the family. The `FontFamily` values are the caller's stable
instances. There is no registry and no global state.

### 2 — The parser keeps the whole `font-family` list

`parseSvgFontFamily` returns the declared value **trimmed, otherwise as
written** (`"'Londrina Solid', sans-serif"`), or `null` when every entry is empty after removing quotes and trimming.
`Style.fontFamily` and `ResolvedTextStyle.fontFamily` keep the type
`String?`. Only their meaning widens, from "first family" to "the declared
family list". The KDoc says so.

- **Why not `ImmutableList<String>`.** It would change two public types,
  the `<use>` fold, the style DSL and every fixture, for a value that only one
  render function reads. The raw string also round-trips through
  `Attributes.Style` edits and a future writer (M2) unchanged.
- The list is split in `vektor-render` by `parseFontFamilyList(raw):
  List<String>`. The split is quote-aware: a comma inside `"…"` or `'…'` does
  not split. Matching outer quotes are stripped. Unquoted entries are trimmed
  and their whitespace runs collapse to one space (CSS: an unquoted family is
  a sequence of identifiers). Leading and trailing whitespace inside quoted names is trimmed before the resolver sees them; internal spacing is preserved. Empty entries are dropped.
- A generic keyword is recognised case-insensitively, whether quoted or not.
  CSS treats a quoted `"serif"` as a family name, and the ADR accepts that
  deviation (no real template quotes a generic).

### 3 — Matching: resolver, then generic, per entry; no resolver = generics only

For a run with `fontFamily = raw`:

```
names = parseFontFamilyList(raw)            // raw == null -> FontFamily.Default
if resolver == null:                        // walk to the first generic (Q1, #339)
    return names.firstNotNullOfOrNull(::genericFamily) ?: FontFamily.Default
for name in names:
    resolver.resolve(name, weight, style)?.let { return it }   // hit
    genericFamily(name)?.let { return it }                     // a generic always matches
    // else: a miss on a named family, continue
return FontFamily.Default
```

`genericFamily(name)` (on `name.trim().lowercase()`):

| name | result |
|---|---|
| `serif` | `FontFamily.Serif` |
| `sans-serif` | `FontFamily.SansSerif` |
| `monospace` | `FontFamily.Monospace` |
| `cursive` | `FontFamily.Cursive` |
| `fantasy`, `system-ui` | `FontFamily.Default` |
| anything else | `null` |

- **Without a resolver the list is walked to the generics.** Named entries
  are skipped (there is nothing to resolve them with) until the first entry
  that `genericFamily` maps; with none, `FontFamily.Default`. No issue is
  emitted. This was first ruled out (Q1) to keep pixels identical, and then
  done in #339: `"Arial, serif"` moved from `Default` to `Serif`. `fantasy`
  and `system-ui` map to `Default` and still stop the walk.
- Empty entries are dropped, so `", serif"` is `serif`. A padded quoted
  generic (`' serif '`) is recognised because `genericFamily` trims before it
  lowercases.
- The walk is the CSS font-matching order, reduced to whole families: the
  first entry that yields a family wins, and a generic always yields one.
  Per-glyph fallback inside the chosen family belongs to the platform text
  stack. That includes CMP 1.12's automatic fallback, which is orthogonal to
  this ADR.

The walk returns:

```kotlin
internal class FontMatch(
    val family: FontFamily,
    val missed: List<String>,     // named entries consulted that the resolver did not resolve
    val stoppedOnNamed: Boolean,  // true iff the walk stopped on a non-generic entry the resolver resolved
)
```

`stoppedOnNamed` is false when the walk stopped on a generic keyword (whether
the resolver or `genericFamily` supplied it) or ran out of entries. The
no-resolver branch returns `missed = emptyList()`, `stoppedOnNamed = false`. Draw
uses `family`, and §4 uses `missed` and `stoppedOnNamed`.

### 4 — A miss is a prepare-time `Warning`, once per declaration

The rule: a run warns **iff `missed` is non-empty and `stoppedOnNamed` is
false**, that is, the walk consulted at least one named family the resolver
did not know and then stopped on a generic keyword or ran out of entries. Who
supplied the final family does not matter: a resolver that pins `sans-serif`
to a bundled face still leaves the author's named family unresolved. In other
words, the text renders in a generic or default face even though the author
asked for a named one.

- `"Brand"` → miss → warns.
- `"Brand, serif"` → falls to serif → warns. This is the case a template
  author must hear about.
- `"Brand, sans-serif"` with the resolver pinning `sans-serif` → renders in
  the pinned face, still warns.
- `"LondrinaSolid-Black, Londrina Solid"`, where only the second resolves →
  no warning. Illustrator's PostScript-name-first lists would otherwise warn
  on every text element.
- `"serif"` alone → no warning. The author asked for a generic.
- With no resolver → never warns (§3).

There is one issue per distinct `(raw list, weight, style)` in the tree, in
first-seen order:

```
SvgIssue(Severity.Warning,
  "font-family \"Brand, serif\" (weight 700, italic): no named family resolved by " +
  "the FontResolver (tried \"Brand\"); text uses a generic or the platform default face",
  null)
```

`source` is `null`, as for every runtime issue.

**Where it fires.** It fires at prepare time and never inside a draw block.
That is the #294 precedent (`reportDroppedEffectPrimitives`), and it means a
redraw never re-reports and a draw lambda never writes Compose state. The
seam is one public function in `com.parsleyj.vektor.render`:

```kotlin
public fun reportUnresolvedFonts(
    tree: List<Renderable>,
    fontResolver: FontResolver,
    onIssue: (SvgIssue) -> Unit,
)
```

It walks `tree.forEachNode(descendMaskContent = true)`, filters `TextLike`,
dedups by the key above, and calls the §3 walk per distinct key.

- `rasterize` calls it once per call, right after the no-measurer text
  warning (which follows `reportDroppedEffectPrimitives`) and outside the projection-cache miss branch (the same reasoning: a cached
  tree owes the caller the same diagnosis), and only when `fontResolver !=
  null`. The issues land in `RasterizeResult.issues`.
- `Vektor()` and `rememberSvgPainter` call it from `LaunchedEffect(document,
  fontResolver)` with `liveOnIssue`, on a tree projected **inside the
  effect**: `prepareSvgUnloaded(document).tree` (painter:
  `prepareSvgUnloaded(document).tree`), with the default silent `onIssue` so
  projection issues are not reported twice. It must not read the
  `produceState` value: that state's `remember` has no keys, so right after a
  document change it still holds the previous document's tree, and the new
  document would never be reported. Text runs do not depend on asset loading,
  so the unloaded tree has the same runs. Keying on the document, not on
  `prepared`, also stops the unloaded→loaded swap from double-reporting.

#### Amendment — 2026-12-24

The decision above is kept as written. In `Vektor()` and `rememberSvgPainter`
the report now projects the source of the drawing on screen,
`prepareSvgUnloaded(preparation.source).tree`: the document with its loaded
  pictures, or with a stand-in for each picture still loading.

- **Why the old reason no longer holds.** The state that `producePreparedSvg`
  returns is remembered per document. It belongs to the document given from
  its first composition on, and never holds the tree of the previous one.
- **Why not the bare document.** The projection memo gives the issues of a
  subtree only when it projects that subtree for the first time. A silent
  projection of a document with unresolved pictures would take the "image not
  loaded" issue away from the load that has to report it.
- **What stays.** The effect is keyed on `(document, fontResolver)` and not on
  the prepared tree, so a document is reported once per resolver and the
  unloaded→loaded swap does not repeat it. The projection stays silent.

### 5 — Plumbing: one defaulted parameter, threaded beside the measurer

Every public entry point gains `fontResolver: FontResolver? = null`. In the
rasterize family and the composables it goes **immediately after
`assetResolver`**, its sibling resolver.
It is never the last parameter of a function whose current last parameter is
a lambda, because a fun-interface last parameter would capture trailing-lambda
call sites such as `Vektor(doc) { link -> … }`.

| Function | File |
|---|---|
| `VektorRasterizer.rasterize`, `rasterizeTo`, `rasterizeToPng`, `rasterizeSvg`, `rasterizeSvgTo`, `prepareSvg`, `imageDecoder`, `draw` | `vektor-render/.../vektor/VektorRasterizer.kt` |
| `TreeRenderer.draw` | `vektor-render/.../render/TreeRenderer.kt` |
| `PreparedSvg.draw`, `PreparedSvg.drawCanvasTree` | `vektor-render/.../render/PreparedSvg.kt` |
| `Vektor(document, …)`, `Vektor(svg, …)` | `vektor-compose/.../compose/Vektor.kt` |
| `rememberSvgPainter` | `vektor-compose/.../compose/SvgPainter.kt` |

Inside `vektor-render`, a parameter `fontResolver: FontResolver?` is added
next to every internal `textMeasurer` / `measurer` parameter on the path to
`toComposeTextStyle`. It is a pure addition, and the measurer is not wrapped
into a new type. `toComposeTextStyle(fontResolver)` replaces its `when` with
the §3 walk. The three layout entry points (`layoutText`,
`layoutVerticalText`, `placeGlyphsOnPath`) take it as a trailing `= null`
parameter, so the existing layout unit tests compile unchanged.

The parameter does not enter `prepareSvgUnloaded` or the projection. It
**does** enter `prepareSvg` (trailing `fontResolver: FontResolver? = null`),
for one reason only: nested-SVG `<image>`s (#342, below). Text in the host
document still resolves at draw time.

Pattern tiles and feImage fragments receive the resolver and measurer from the
draw pass.

**Nested SVG `<image>`s (#342, supersedes the original Q3 deferral).**
`SvgAwareImageDecoder` rasterizes them at asset-load time, inside the
projection-cache miss branch, and the bitmap is baked into the cached tree.
The decoder now takes the resolver and forwards it to its inner `rasterize`
and to the recursive decoder, so text at any nesting depth resolves fonts
like the host's. The resolver matters to a loaded tree **only if the load
actually rasterized a nested SVG**, so it is a load key only then:

- **Rule.** The decoder sets a flag when it rasterizes an SVG payload.
  `prepareSvg` exposes it as `PreparedSvg.dependsOnFontResolver` (public, so
  `vektor-compose` can read it). It is decided after loading, from what was
  decoded, not by pre-scanning hrefs: an external href may be a raster or an
  SVG, and a pre-scan would have to guess.
- **Headless.** `DocProjectionKey` does not change. Each cache entry records
  whether it depends on fonts and, if so, the resolver it was loaded with.
  `get(key, fontResolver)` hits a dependent entry only when the resolver
  `equals` the stored one; other entries ignore the resolver. A custom
  `imageDecoder` never marks an entry dependent.
- **Compose.** `producePreparedSvg` (shared by `Vektor()` and
  `rememberSvgPainter`) keys `produceState` on the document, asset resolver
  and slot identity as before, plus `fontResolver` **only while the last load
  reported `dependsOnFontResolver`**. When that key turns on right after the
  first load, the producer sees that the inputs equal the last load's and
  skips it, so there is no double load.
- **Identity.** The resolver is compared with `equals`, like the other keys.
  `fontResolverOf` and `FontResolver { … }` lambdas do not override it, so it
  is reference identity: the same instance hits, a new one (even from an
  equal map) misses.
- **Cost and limits.** For a document with no nested SVG images, a resolver
  change (even an unremembered resolver, new on every recomposition or call)
  re-loads nothing and only re-runs the §4 diagnostics. For a document with
  nested SVG images, a new resolver instance re-loads (re-fetches) **all**
  its assets, raster ones included: skipping them would need a byte cache
  below `loadAssets`, which does not exist. An unstable resolver on such a
  document re-loads on every recomposition, so it must be stable (§7).
- **Diagnostics.** Font misses inside a nested SVG are silent: the inner
  `rasterize`'s issues are dropped, like all its other issues.

#### Amendment — 2026-12-24

The decision above is kept as written, except how Compose holds the prepared
document. `producePreparedSvg` no longer uses `produceState`: it remembers one
state per document, whose first value is a projection without the pictures
still loading, and a `LaunchedEffect` runs the load. Where §5, §7 and Q3 say
`produceState`, read this load.

- **Why.** The value of `produceState` outlives its keys, so the previous
  document stayed on screen until the load of the new one ended.
- **What stays.** The font key rule: `fontResolver` is a key of the load only
  while the last load rasterized a nested SVG. When that key turns on after the
  first load, the inputs equal the last load's and the load is skipped, so
  there is still no double load. Each document still has one font report (§4).
- **What is new.** An edited document shows the pictures of the last load until
  its own load ends. When an edit and a new font resolver arrive together, a
  nested SVG picture therefore keeps the old fonts until then.

### 6 — Targets

| Path | Target | Behaviour |
|---|---|---|
| `Vektor()` / `rememberSvgPainter` | all (Android, JVM, iOS, wasm/js) | Resolver families are measured by `rememberTextMeasurer()`, i.e. `LocalFontFamilyResolver`. Every Compose `Font` kind works, resources included. |
| `rasterize*` | JVM, iOS, wasm/js (Skiko) | The shared `createFontFamilyResolver()` measurer loads `Font(identity, bytes)` / `Font(File)` families synchronously. |
| `rasterize*` | Android | Unchanged. There is no headless measurer, so text is skipped with the existing warning, and the resolver is never consulted. No font warning is added on top. |

- **Fonts must load blocking.** A `FontLoadingStrategy.Async` font (downloadable
  Google Fonts) lays out in the fallback face on a canvas draw and is never
  awaited. Bytes, files and resources are blocking by default. The KDoc says
  so.
- **Skiko identity.** `Font(identity, data)` caches by `identity`, so two
  different byte arrays under one identity collide. Use one identity per
  file.
- Compose-resources fonts are `@Composable` to build, so an app resolves them
  in composition and passes a `remember`ed resolver. For headless use it reads
  the bytes (`Res.readBytes`) and builds `Font(identity, bytes)`.

### 7 — Caching: no new cache; a font check on nested-SVG entries, and stable instances

- **Projection.** It is untouched. `Renderable` carries the raw family string,
  and core's text bounds do not read fonts, so the per-subtree memo and the
  defs epoch are unaffected. `DocumentProjectionCache` entries that hold
  nested-SVG bitmaps also record their resolver (§5, #342).
  *Note (2026-12-27):* neither cache holds on to decoded pictures without a limit
  any more. The per-subtree memo keeps no part that holds one, and at most 64 MB of
  other parts; `DocumentProjectionCache` keeps at most 64 MB of drawings and pictures
  beside its limit of 64 documents. The font check applies to the entries that are kept.
- **Typefaces and layouts.** Compose's `FontFamily.Resolver` caches loaded
  typefaces per `Font`, and the `TextMeasurer` caches layouts per
  `(text, TextStyle)`. Both hit as long as the resolver returns the same
  `FontFamily` instances, which `fontResolverOf` guarantees by construction.
- **Per frame.** Each run splits its family string and makes at most a few
  `resolve` calls, which are map lookups for `fontResolverOf`. That is noise
  next to `TextMeasurer.measure`. VeKTor adds no cross-frame memo.
  *ponytail:* if profiling shows the split or the resolve, add an internal
  `HashMap<(raw, weight, style), FontFamily>` held by the caller's `remember`
  (Compose) or the `rasterize` call.
- **Compose keys.** `rememberSvgPainter` adds `fontResolver` to the `remember`
  keys of its painter. `Vektor()`'s draw lambdas capture it, so a new
  resolver redraws. A new resolver also re-runs the §4 report
  (`LaunchedEffect(document, fontResolver)`). It re-loads assets only when the
  last load rasterized a nested-SVG `<image>` (§5): then the `produceState`
  is keyed on it, and every asset is re-fetched. Callers should pass a
  **stable** resolver (a `val` or a `remember`). An unremembered one costs a
  diagnostics pass per recomposition, plus a full asset re-load per
  recomposition on documents with nested SVG images. The KDoc says so.

### 8 — Public API and dumps

New public declarations. Each has an explicit `public`, an explicit return
type and KDoc, as `explicitApi()` strict and the detekt KDoc gate require:

- `com.parsleyj.vektor.FontResolver` (fun interface) and its `resolve`;
- `com.parsleyj.vektor.fontResolverOf(Map<String, FontFamily>): FontResolver`;
- `com.parsleyj.vektor.render.reportUnresolvedFonts(...)`: Unit.

Changed signatures: those in the §5 table, all additive defaulted parameters
except `TreeRenderer.draw`. That one is an abstract method of a public fun
interface, so its arity changes. `TreeRenderer` implementations are bound
only through the internal `RenderKoin` container, so no external code can
supply one; the arity change breaks no consumer. The only implementation is
`ComposeCanvasRenderer` (plus one test lambda), so no overload is added.

The dumps that change are `vektor-render/api/jvm/vektor-render.api`,
`vektor-render/api/vektor-render.klib.api`,
`vektor-compose/api/jvm/vektor-compose.api` and
`vektor-compose/api/vektor-compose.klib.api`. `vektor-core` and
`vektor-parser` dumps must **not** change: the only core change is KDoc, and
the parser change is internal.

`vektor-compose` already exposes `vektor-render` as an `api` dependency, so
`FontResolver` in the `Vektor()` signature needs no build change.

### 9 — Conformance

`SVG11.10.10.01` ("a prioritized list of font family names and/or generic
family names") is marked `implemented` while only the first entry was ever
read. The list-walk test claims it with `@covers SVG11.10.10.01`. The
requirement's `notes` record that the list is walked in order, and that
without a `FontResolver` named entries are skipped until a generic (#339).

## Consequences

- Apps render templates in their own fonts with one parameter, the same one
  in Compose and in headless Skiko raster. There is no global registry.
- The parser no longer discards fallback families. Code that read
  `style.fontFamily` as "one name" now sees the declared list (only
  `ComposeTextInterop.kt` does, inside the repo).
- A template author learns about a missing brand font through `onIssue`,
  once per declaration, with no noise for PostScript-name-first lists.
- Without a resolver, no issues are raised; since #339 a value whose first
  entries are unknown names renders in the first generic it lists (§3).
- Headless Android still renders no text. This ADR does not change that.
- Nested SVG `<image>` content (`SvgAwareImageDecoder`) resolves fonts
  through the resolver at any depth (#342). The resolver re-loads assets only
  for documents whose load rasterized a nested SVG (§5). Font misses inside
  nested SVGs are silent.
- `prepareSvg` gained a trailing `fontResolver` parameter. This is **not**
  source-compatible: a trailing lambda after `onIssue` now binds to
  `fontResolver`, a fun interface. Its JVM signature also changed. Both are accepted because
  nothing has been released. `PreparedSvg` gained the public
  `dependsOnFontResolver` property.
- Text inside feImage fragments draws with the resolver but is not visited by
  `reportUnresolvedFonts` (fragment content is not in `Container.children`),
  so a miss there is silent.
- The resvg suite's bundled OFL fonts (`test-resources/resvg-suite/fonts/`)
  can now be wired through a resolver in `ResvgSuiteTest`, which should raise
  text parity. That moves SSIM floors, so it is a separate step.

## Rulings on open questions

- **Q1 — walk the list without a resolver?** Initially no (legacy first-entry
  behaviour kept). Done in #339: the no-resolver path walks the list to the
  first generic.
- **Q2 — resvg suite fonts.** Wire them through a resolver in a separate PR
  after this is implemented: `sans-serif` → NotoSans, `serif` → NotoSerif,
  `monospace` → NotoMono, `cursive` → Yellowtail, `fantasy` →
  SedgwickAveDisplay. Floors only move up.
- **Q3 — nested SVG `<image>` text.** First deferred; done in #342 (§5).
  The resolver enters `prepareSvg`; `DocProjectionKey` is unchanged. Only
  for a document whose last load rasterized a nested SVG does a new resolver
  miss the projection cache or re-key `produceState`, re-loading all its
  assets.
- **Q4 — severity of a miss.** `Warning`.

## Amendment — 2026-12-24

`<text>` in a `<pattern>` tile is now drawn. `patternBrush` takes the measurer and the
resolver of the draw pass and hands them to the tile's own draw, so text in a tile finds
its fonts like the rest of the document. Where the decision above says that pattern tiles
draw with `null` and hold no text, this replaces it.
