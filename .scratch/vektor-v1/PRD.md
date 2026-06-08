# VeKTor v1 — Clean-Architecture Rewrite

Status: ready-for-agent

## Problem Statement

A developer is shipping a Compose Multiplatform app whose visual layer is an SVG — they want sliders, theme changes, and timeline animations to drive specific SVG attributes directly from app state, without re-parsing or re-authoring the document on every change. They also want the option to render that same SVG to a bitmap or PNG bytes for thumbnails, exports, sharing caches, server pipelines, or build-time asset generation. And inside the visual layer they often want to put native Compose widgets — a `Button`, a `TextField`, an animated counter — at the *position and bounds of a specific SVG node*, without manually computing transforms or laying out by hand.

Today this is split across two unhappy options. SVG-in-Compose libraries assume parse-once-then-freeze: the developer can display an SVG, but to change one attribute they either rebuild the source XML and reparse, or fall back to a Compose `Canvas` and write the rendering themselves. Off-screen SVG renderers (resvg, batik, headless Chromium) live outside the Compose UI stack, so the same document can't drive both on-screen and off-screen flows from one model. And no mainstream library lets the developer hand any SVG node off to a Compose composable that inherits the node's coordinates, transform, and bounds.

The VeKTor POC validated all three flows are achievable on one document model but the POC's structure (single 454-line renderer with a 17-arm `when`, monolithic coercion layer, ad-hoc mutation API) won't scale to a maintained library. The developer needs a clean-architecture v1 that delivers all three flows with a small, stable, immutable-document API.

## Solution

VeKTor v1 is a Compose Multiplatform library — `:vektor-core`, `:vektor-parser`, `:vektor-render`, `:vektor-compose`, plus a `:vektor-samples` shared demo — that delivers three things from one immutable `SvgDocument`:

1. **Pure-functions mutation.** `doc.set(id, attr, v)` returns a new `SvgDocument` with the change applied. The structural sharing through `PersistentList` children means unrelated subtrees retain reference equality, so the projection pipeline (`renderTree`) and the Compose adapter skip work for everything that didn't change.

2. **Slot dispatch.** The developer passes a `slotResolver: (SvgNode) -> (@Composable (SlotInfo) -> Unit)?` to the `@Composable Vektor(...)` entry. Returning non-null replaces the node — it is not drawn to canvas — and a `SlotBox` wrapper applies the node's CTM and bounds and invokes the composable, which receives `SlotInfo(bounds, ctm, node)` for self-awareness. Null falls through to normal SVG rendering. Slots are clipped to their declared bounds by default.

3. **Suspend rasterize.** `suspend fun rasterize(doc, size, density, background, padding): ImageBitmap` and `suspend fun rasterizeToPng(...): ByteArray` produce the same document off-screen. Same projection pipeline (`renderTree` → `toCanvas`) as the on-screen renderer. PNG is the only built-in encoder in v1. No batch API.

All five surfaces are tier-1: Android, Desktop, iOS, Web/WASM, and a headless JVM mode (the library used without `compose-runtime`, CI-validated). Each phase of the implementation ships only when all five gates pass.

The architectural plan that backs this solution is `/Users/pj/VeKTor/Vektor_plan1.md` (R1–R9 + carried-forward D1–D20 + C1–C11), with amendments listed under §Implementation Decisions below.

## User Stories

1. As a Compose Multiplatform app developer, I want a `@Composable Vektor(document)` entry that renders an `SvgDocument` to a Compose `Canvas`, so that I can drop an SVG into my UI in three lines.

2. As a Compose Multiplatform app developer, I want to parse an SVG string into an `SvgDocument` via `suspend Vektor.parse(xml, strict, unknown)`, so that I can load asset SVGs at app startup without blocking the main thread on large files.

3. As a Compose Multiplatform app developer, I want `Vektor.parse` to return a `ParseResult` containing the document and a list of `SvgIssue`s with severity and source location, so that I can surface parser problems to my logs or my CI without losing the partial document.

4. As a Compose Multiplatform app developer, I want `Vektor.parse(strict = true)` to throw on `Severity.Error` issues, so that my CI fixtures fail loudly when the bundled SVG is malformed.

5. As a Compose Multiplatform app developer, I want `Vektor.parse(unknown = UnknownPolicy.Drop)` and `UnknownPolicy.RecurseChildren`, so that I can choose between "ignore unsupported elements entirely" and "keep walking their children" without writing custom parser hooks.

6. As a Compose Multiplatform app developer, I want to mutate an `SvgDocument` via `doc.set(nodeId, SvgCircle.Cx, 42f)` returning a new immutable doc, so that I can drive SVG attributes from `mutableStateOf` without manual diffing or reparse.

7. As a Compose Multiplatform app developer, I want `doc.set` to complete in O(depth-of-node) time, so that updating one node in a 1000-node document at 60fps does not break the frame budget.

8. As a Compose Multiplatform app developer, I want every mutable SVG attribute on every supported shape exposed as a typed `Attribute<N, V>` reference inside a per-shape object (e.g. `SvgCircle.Cx`, `SvgRect.Width`, `SvgPath.D`), so that the mutable surface of each shape is auto-completable and impossible to typo at the call site.

9. As a Compose Multiplatform app developer, I want `doc.append(parentId, child)`, `doc.remove(nodeId)`, and `doc.replace(nodeId, new)`, so that I can add and remove SVG nodes from app state without rebuilding the source XML.

10. As a Compose Multiplatform app developer, I want `Build.circle(...)`, `Build.rect(...)`, `Build.path { ... }`, and one builder per supported shape, so that I can construct SVG documents programmatically without writing XML.

11. As a Compose Multiplatform app developer, I want unrelated subtrees of my `SvgDocument` to remain reference-equal across mutations, so that when I change one attribute on one node the Compose adapter skips recomposition of every other slot.

12. As a Compose Multiplatform app developer, I want `@Composable Vektor` to accept a `slotResolver: (SvgNode) -> (@Composable (SlotInfo) -> Unit)?`, so that I can hand any SVG node off to a Compose composable that inherits the node's position and bounds.

13. As a Compose Multiplatform app developer, I want the slot composable to receive `SlotInfo(bounds: Rect, ctm: Affine, node: SvgNode)`, so that the composable can introspect its own positioning and the original SVG node when it needs to.

14. As a Compose Multiplatform app developer, I want a slot to *replace* the matched node (the node is not drawn to canvas), so that overlaying my Compose widget on top of a still-rendered SVG element is not the default surprise.

15. As a Compose Multiplatform app developer, I want my slot composable clipped to its declared bounds by default, so that an oversized slot composable doesn't bleed into the rest of my SVG.

16. As a Compose Multiplatform app developer, I want a nested `Vektor(...)` inside a slot composable to work, so that I can build hierarchical UIs where one SVG node hosts another SVG document.

17. As a Compose Multiplatform app developer, I want pointer input on slot composables to behave like any Compose UI (taps, drags, gestures), so that interactive widgets inside the SVG are first-class.

18. As an off-screen rendering developer, I want `suspend rasterize(doc, size, density, background, padding): ImageBitmap`, so that I can produce thumbnails and previews for SVG documents without putting them on screen first.

19. As an off-screen rendering developer, I want `suspend rasterizeToPng(...): ByteArray`, so that I can save, upload, or stream rendered SVGs without writing my own PNG encoder.

20. As an off-screen rendering developer, I want `rasterize` to accept a `background: Color` and `padding: PaddingValues`, so that I can produce transparent or filled rasterizations with a consistent visual margin.

21. As an off-screen rendering developer, I want `rasterize` to accept a `density: Density`, so that I can produce 1×, 2×, and 3× variants of the same SVG without writing my own scaling math.

22. As a headless-JVM integrator, I want `:vektor-core` + `:vektor-parser` + `:vektor-render` to be consumable from a plain JVM `main()` without `compose-runtime`, so that I can build server-side rasterize pipelines and build-step image generators that don't depend on a UI framework.

23. As a headless-JVM integrator, I want `rasterize` and `rasterizeToPng` to work in that environment, so that I can produce PNG bytes from a pure JVM service.

24. As an iOS / Web Compose MP developer, I want every feature available on Android and Desktop to work identically on iOS and Web with the same code, so that the library is one less cross-platform divergence to worry about.

25. As a developer integrating image-bearing SVGs, I want a built-in `DataUriAssetResolver` for `data:image/...;base64,...` hrefs, so that inline icon sheets and small embedded assets work with zero configuration.

26. As a developer integrating image-bearing SVGs, I want an `AssetResolver` SAM interface, so that I can supply my own resolver for `https://`, `file://`, or platform-resource hrefs using my app's existing image-loading stack (Coil, Glide, NSURLSession, fetch, URLConnection).

27. As a developer integrating image-bearing SVGs, I want a `DefaultImageDecoder` per platform that decodes whatever the platform `ImageBitmap` natively supports, so that I don't need to wire decoders manually.

28. As a developer integrating image-bearing SVGs, I want a missing or failed `<image>` to render as a transparent rect of the declared bounds (never throw), so that one broken asset doesn't crash my app.

29. As a developer dealing with imperfect SVG content, I want unresolved `<use href="#missing">` to silently drop the node, so that one bad reference doesn't break the whole document.

30. As a developer dealing with imperfect SVG content, I want unresolved gradient `Paint.Ref("nope")` to fall back to `Color.Transparent`, so that one bad paint reference renders something predictable instead of crashing.

31. As a developer dealing with imperfect SVG content, I want all runtime issues (missing assets, unresolved refs, decode failures) collected in an observable list, so that I can log or surface them without each failure throwing.

32. As an SVG author, I want VeKTor to render all basic shapes (`rect`, `circle`, `ellipse`, `line`, `polygon`, `polyline`), so that the simple cases I write by hand just work.

33. As an SVG author, I want VeKTor to render `<path>` with all standard commands (M/L/H/V/C/S/Q/T/A/Z), so that path data exported by Illustrator, Figma, Inkscape, or Sketch renders correctly.

34. As an SVG author, I want all standard transforms (`matrix`, `translate`, `scale`, `rotate(+cx,cy)`, `skewX`, `skewY`) to compose correctly through nested groups, so that grouped artwork preserves its intended layout.

35. As an SVG author, I want full paint inheritance and style cascade (every standard presentation attribute, `currentColor`, opacity, all stroke attributes including `stroke-dasharray`), so that the SVG renders the way a browser would render it.

36. As an SVG author, I want `<defs>` + `<linearGradient>` and `<radialGradient>` (both `userSpaceOnUse` and `objectBoundingBox`), so that gradient-heavy designs render correctly.

37. As an SVG author, I want `<use>` expansion (including transform composition and nested `<use>` chains), so that symbol-libraries and icon-sheets work.

38. As an SVG author, I want `<text>` and `<tspan>` with `text-anchor` and multi-line via `tspan`, so that the simple labels in my SVGs render.

39. As an SVG author, I want `<image>` (including `data:` URI), so that embedded raster assets render.

40. As an SVG author, I want `viewBox` and `preserveAspectRatio` with all `meet` / `slice` × align combinations, so that the SVG fits the canvas as I authored it.

41. As an SVG author, I want `<clipPath>` to actually clip rendered content (not just be parsed), so that masked compositions render correctly.

42. As an SVG author, I want `<title>`, `<desc>`, and `<metadata>` parsed (even if not rendered), so that a future v1.x can surface them for accessibility.

43. As a library consumer, I want explicit documentation of what is NOT supported in v1 (filters, masks, patterns, markers, SMIL, scripting, `foreignObject`, CSS `<style>` element, `textPath`, variable fonts, ICC color profiles, `<cursor>`, `<a>`, `<switch>`), so that I can decide up-front whether VeKTor fits my asset library.

44. As a library consumer, I want `:vektor-core` to be consumable on its own (no parser, no render, no Compose), so that a server-side validator or doc-tree mutator has the smallest possible dependency footprint.

45. As a library consumer, I want `:vektor-core` + `:vektor-parser` + `:vektor-render` to be consumable without `:vektor-compose`, so that a headless rasterize pipeline doesn't drag in `compose-runtime`.

46. As a library consumer, I want `:vektor-core` + `:vektor-render` + `:vektor-compose` to be consumable without `:vektor-parser`, so that a programmatic-only Compose app (constructing SVG via `Build.*`) doesn't pay for an XML parser it never uses.

47. As a library consumer, I want the public API to follow SemVer (v1.0.0 at the end of Phase 12; v1.x non-breaking for source-public symbols; new sealed-hierarchy subtypes wait for v2; one-minor `@Deprecated(WARNING)` cycle before removal), so that I can pin a version and trust minor upgrades.

48. As a library consumer, I want KDoc on every public symbol, a README with a quickstart, five platform asset-loading recipes (Android with Coil, Desktop with URLConnection, iOS with NSURLSession, Web with fetch, headless JVM with URLConnection), and a one-page migration guide from the POC, so that adoption is self-serve.

49. As a maintainer, I want every phase from Phase 1 onward gated on all four Compose MP demo apps (`:androidApp`, `:desktopApp`, `:iosApp`, `:webApp`) compiling, running, and showing the new feature working — plus the headless JVM rasterize CI test passing — so that platform-specific surprises surface immediately rather than at Phase 12.

50. As a maintainer, I want the resvg test suite vendored as the per-phase oracle, with at least 80% of in-scope entries passing at SSIM ≥ 90 on every surface for v1.0.0 (text-heavy entries get ±5 SSIM per-target tolerance), so that I have an objective bar for "feature X works" and "v1 is done."

51. As a maintainer, I want soft performance targets documented in the PRD (`renderTree` ≤ 8 ms on a 100-node doc; `toCanvas` ≤ 4 ms; `SvgRenderer.draw` ≤ 4 ms per frame; `rasterize` 256×256 of 100-node doc ≤ 50 ms on JVM headless; working set ≤ 256 KB per typical doc; baseline devices: Pixel 7, M1 MacBook, iPhone 13), so that future contributors have a regression-flagging bar even without CI bench gates.

## Implementation Decisions

The full architectural plan is `/Users/pj/VeKTor/Vektor_plan1.md`. The decisions below are either *amendments* to that plan or *clarifications* that this PRD locks in.

**Modules (R2, unchanged):**
- `:vektor-core` — domain types, edit API (`Attribute<N, V>` + `doc.set/get/append/remove/replace`), `Renderable` hierarchy, `renderTree` projection, `loadAssets` use case, `AssetResolver` interface, `DataUriAssetResolver`. Depends on `kotlinx.collections.immutable` + `kotlinx.coroutines.core`. No Compose.
- `:vektor-parser` — `XmlPull` (ported from POC), attribute parsers, AST builder, `Vektor.parse`. Depends on `:vektor-core`. No Compose.
- `:vektor-render` — `SvgRenderer.draw`, `PathData → Compose Path` translator with arc-to-cubic, `Brush` translator, `rasterize`, `rasterizeToPng`, `DefaultImageDecoder`. Depends on `:vektor-core` + `compose-ui-graphics` + `compose-ui-text`. No `@Composable`.
- `:vektor-compose` — `@Composable Vektor(...)`, `SlotBox`, `ContentScale → Affine` mapping. Depends on `:vektor-render` + `compose-runtime` + `compose-ui`.
- `:vektor-samples` — shared `App()` composable consumed by all four KMP demo apps.

No umbrella aggregator module. No `:vektor-cli` artifact in v1.

**Projection pipeline (R3, unchanged):**
`SvgDocument.renderTree(isSlot)` is one public entry, factored internally into `expandUses → cascadeStyle → projectGeometry` (each independently unit-testable). `toCanvas` is a separate post-pass with a different memo lifetime (changes on canvas resize, not on document mutation). Per-subtree memoization keyed on `(subtree-reference, inherited-paint, parent-ctm)` is local to a single `renderTree` traversal.

**Renderable hierarchy (R5, unchanged):**
Sealed; every variant has `nodeId: NodeId` and `ctm: Affine`. Bounds live per-subtype: `PathLike` has computed bounds, `TextLike` has none (adapter measures), `ImageLike` has explicit `dst: Rect`, `Container` has bounds union of children, `SlotMarker` has `underlyingKind: SlotUnderlyingKind` (`Geometry(bounds)` or `Text`). No `Invisible` variant — invisible nodes are skipped at the source.

**Path storage (R7, unchanged):**
`PathData.commands` is `ImmutableList<PathCommand>`. Sealed `PathCommand` with `MoveTo`, `LineTo`, `CubicTo`, `QuadTo`, `ArcTo`, `Close`. `ArcTo` survives as a first-class primitive (D20); arc-to-cubic conversion lives in `:vektor-render` as a cached `PathData → Compose Path` translation.

**Mutation API (R6, unchanged):**
```kotlin
abstract class Attribute<N : SvgNode, V> internal constructor() {
    abstract fun get(node: N): V
    internal abstract fun set(node: N, value: V): N
}

fun <N : SvgNode, V> SvgDocument.set(id: NodeId, attr: Attribute<N, V>, value: V): SvgDocument
fun <N : SvgNode, V> SvgDocument.get(id: NodeId, attr: Attribute<N, V>): V
fun SvgDocument.append(parentId: NodeId, child: SvgNode): SvgDocument
fun SvgDocument.remove(nodeId: NodeId): SvgDocument
fun SvgDocument.replace(nodeId: NodeId, new: SvgNode): SvgDocument

object SvgCircle { val Cx: Attribute<SvgCircle, Float>; /* … */ }   // one per shape
object Build { fun circle(cx, cy, r, /* defaults */): SvgCircle; /* … */ }
```

`Attribute<N, V>` instances live in the same module as the node (`:vektor-core`) because Kotlin `internal` is module-scoped. `NodeId → path` index on `SvgDocument` keeps `doc.set` at O(depth).

**Slot dispatch contract (amendment — was scattered across R1b/R5/R8):**

The public contract is:
```kotlin
typealias SlotResolver = (SvgNode) -> (@Composable (SlotInfo) -> Unit)?

data class SlotInfo(
    val bounds: Rect,
    val ctm: Affine,
    val node: SvgNode,
)

@Composable
fun Vektor(
    document: SvgDocument,
    slotResolver: SlotResolver = { null },
    contentScale: ContentScale = ContentScale.Fit,
    modifier: Modifier = Modifier,
)
```

Resolver returns null → node renders normally. Non-null → node is *not drawn to canvas*; `SlotBox(SlotInfo)` renders the composable, applies `ctm` as the transform, sizes to `bounds`, and clips to `bounds` by default. Hit-testing flows through normal Compose pointer input. Nested `Vektor(...)` inside a slot is a regular composable call and works.

**Rasterize API (amendment — was one-line mention):**
```kotlin
suspend fun rasterize(
    doc: SvgDocument,
    size: IntSize,
    density: Density = Density(1f),
    background: Color = Color.Transparent,
    padding: PaddingValues = 0.dp,
): ImageBitmap

suspend fun rasterizeToPng(
    doc: SvgDocument,
    size: IntSize,
    density: Density = Density(1f),
    background: Color = Color.Transparent,
    padding: PaddingValues = 0.dp,
): ByteArray
```

No batch API in v1. PNG is the only built-in encoder. Cross-platform byte-identical output is a v2 goal — v1 commits to the per-surface SSIM bar described under Testing Decisions, not byte parity.

**Threading model (amendment — was implicit):**
- `renderTree`, `expandUses`, `cascadeStyle`, `projectGeometry`, `toCanvas`, and all `Attribute<N, V>` accesses are pure and main-thread-safe (callable from any context).
- `Vektor.parse`, `rasterize`, `rasterizeToPng`, `loadAssets` are `suspend`.
- `SvgRenderer.draw(scope: DrawScope, tree)` runs wherever the caller's `DrawScope` runs (Compose UI thread for `Canvas`; whatever pool `rasterize` uses for off-screen).

**Error handling (amendment — was implicit):**
- Parse: `parse` returns `ParseResult(doc, issues: List<SvgIssue>)`. `strict = true` throws on any `Severity.Error`.
- Resolve + decode: always lenient at runtime. Missing image renders as transparent rect of declared bounds. Unresolved `<use>` drops the node. Unresolved gradient ref falls back to `Color.Transparent`. All runtime issues are collected in an observable list (per-render or `StateFlow`-shaped; exact shape decided during Phase 9 / Phase 10).

**Asset loading (amendment — `loadAssets` was one-line mention):**
- `:vektor-core` ships `AssetResolver` SAM and `DataUriAssetResolver` (pure parse of `data:image/...;base64,...`, no platform dependencies).
- `:vektor-render` ships `DefaultImageDecoder` per platform (decodes whatever Compose `ImageBitmap` natively accepts).
- Consumer-supplied resolvers handle `https://`, `file://`, platform resources; the README provides five recipes (Android with Coil, Desktop with URLConnection, iOS with NSURLSession, Web with fetch, headless JVM with URLConnection).

**SVG feature scope (amendment to R4 phase list):**
Phases 2–11 as written, plus:
- A new "real clipPath rendering" phase between Phase 5 (cascade) and Phase 6 (gradients) — `<clipPath>` actually clips rendered content, not just parsed.
- `<title>` / `<desc>` / `<metadata>` parsed (no-op render) in Phase 0 or Phase 2, wherever cheapest.

Out of scope (documented as non-goals): filters, masks, patterns, markers, SMIL animation, scripting, `<foreignObject>`, CSS `<style>` element, `<textPath>`, variable fonts / OpenType features, ICC color profiles, `<cursor>`, `<a>`, `<switch>` / `requiredFeatures`.

**Phase-validation cadence (amendment to R9):**
Every phase from Phase 1 onward ships only when:
- All four KMP demo apps (`:androidApp`, `:desktopApp`, `:iosApp`, `:webApp`) compile, run, and show the new feature.
- The headless JVM rasterize CI test passes (validates `:vektor-render` works without `compose-runtime`).
- New unit tests pass.
- Relevant resvg-suite entries graduate to numbered SSIM entries (or `fail` if deliberately partial); no allowlist regressions.

R9 as originally written (defer iOS + Web to Phase 12) is **dropped** — replaced by the rule above. `:iosApp` and `:webApp` are not stubs; they consume `:vektor-samples`' `App()` composable from Phase 1.

**Stability commitment:**
v1.0.0 publishes at the end of Phase 12. v1.x is non-breaking for the source-public API: no removed/renamed symbols, no signature changes on `Attribute<N, V>` or the mutation API, no field changes on existing `SvgNode` or `Renderable` subtypes. Adding a new `Attribute<N, V>` to an existing `object SvgX` IS allowed in a minor version (additive). Adding new `SvgNode` or `Renderable` subtypes waits for v2 (sealed-hierarchy additions break exhaustive `when`s). Deprecation: one minor version with `@Deprecated(WARNING)` before removal.

## Testing Decisions

**What makes a good test in this codebase:** asserts external behavior at the highest seam that can verify the property. Internal pipeline functions (`expandUses`, `cascadeStyle`, `projectGeometry`) are exceptions — they are explicitly factored for per-stage testing because the v1 plan (R3) calls for it. Tests exercise public API or compose-from-public-API; they do not assert on private fields or peek into structural sharing internals except via reference-equality assertions where that's the externally-observable contract.

**Nine seams cover v1:**

1. **resvg-suite gate** (`:vektor-render` test sources): the highest end-to-end SVG-spec correctness oracle. The resvg test-suite is vendored as a git submodule. Per phase, in-scope entries are rasterized via `:vektor-render`'s `rasterize` and SSIM-compared against resvg's expected PNGs. Numbers graduate into `expected.toml` per phase. v1 acceptance: ≥ 80% of in-scope entries pass at SSIM ≥ 90 on all five surfaces (Android, Desktop, iOS, Web, headless JVM). Text-heavy entries get ±5 SSIM per-target tolerance (documented exception per `expected.toml`). Out-of-scope entries are `skip` and not counted in the denominator. Pure-Kotlin deterministic SSIM implementation lives in `:vektor-render` test sources.

2. **Compose UI tests** (`:vektor-compose` test sources): the highest seam for the on-screen interactive flagship flow. Use `createComposeRule()` to mount `Vektor(document, slotResolver)` with a fixture document. Assert: slot composables render at the matched node's bounds; non-matched nodes draw to canvas; mutating one slot's underlying node via `doc.set(...)` triggers exactly one slot re-render and zero sibling slot recompositions (verified via a Compose-side recomposition counter injected into the slot composable); changing the `slotResolver` reference triggers re-projection; changing the canvas size triggers `toCanvas` but not `renderTree`.

3. **Headless JVM CI test** (`:vektor-render` JVM test sources, separate task from the resvg suite): imports `:vektor-render` from a plain JVM `main()` (no `compose-runtime`, no compose-ui session, no main thread requirement), calls `suspend rasterize(...)` inside `runBlocking`, asserts the returned `ImageBitmap` is non-null and has the requested dimensions. Establishes the "no Compose runtime needed" guarantee for tier-1 headless JVM consumers.

4. **`Vektor.parse` tests** (`:vektor-parser` test sources): parse fixture SVGs spanning the in-scope features, assert on the returned `SvgDocument` structure (via the public `walk` / `findById` / `getElementById` API) and the `issues: List<SvgIssue>` list (severity, message, source location). Cover: `strict = true` throws on `Severity.Error`; `UnknownPolicy.Drop` produces zero nodes for unsupported elements; `UnknownPolicy.RecurseChildren` keeps walking; entity decoding works; the POC `XmlPull` self-close-pop bug is fixed.

5. **Mutation API tests** (`:vektor-core` test sources): for each shape's `object SvgX`, assert that `doc.set(id, SvgX.SomeAttr, v).get(id, SvgX.SomeAttr) == v`; that the returned doc is a different instance; that unrelated subtrees in the returned doc are reference-equal to the input doc (the structural-sharing contract); that `append` / `remove` / `replace` produce the expected tree structure; that `doc.set` on a 1000-node-deep tree completes in O(depth) measurable time.

6. **Per-stage projection tests** (`:vektor-core` test sources, structured per R3): `expandUses` — target in `<defs>`, nested `<use>` chains, transform composition (use's `x/y` + use's `transform=` + target's `transform=`), NodeId preservation. `cascadeStyle` — child overrides parent, child inherits unset, `currentColor` resolution, every inheritable attribute from the SVG spec. `projectGeometry` — CTM accumulation, defs lookup, gradient `userSpaceOnUse` vs `objectBoundingBox` math, bounds union for containers, slot predicate → `SlotMarker` emission with subtree exclusion. `toCanvas` — viewBox-fit math, `preserveAspectRatio` align × meet/slice combinations.

7. **`SvgRenderer.draw` tests** (`:vektor-render` test sources): a small `FakeDrawScope` records draw calls; assert that each `Renderable` variant produces the expected call sequence (PathLike → `drawPath`, Container → iterate children, etc.). Heavier visual correctness is covered by the resvg-suite gate (seam 1); this seam exists to assert dispatch correctness in isolation.

8. **`DataUriAssetResolver` + asset behavior tests** (`:vektor-core` and `:vektor-render` test sources): parse `data:image/png;base64,...` strings into bytes via `DataUriAssetResolver`; assert the lenient-runtime contract end-to-end (missing image → transparent rect of declared bounds; failed decode → same; resolver returns null → same; runtime issue appended to the observable list).

9. **Cross-cutting algebra tests** (`:vektor-core` test sources, one focused file each per R4 Phase 0): `Affine` (`*`, `decompose`, factory ops, identity, inverse, associativity), `Length` + `LengthUnit` (`resolve` for each unit, percentage normalization), `Color` (parsing of `#rgb`, `#rrggbb`, `rgb(...)`, named colors, `currentColor`), `Rect` (union, intersect, contains), `Size`, `NodeId` (opaque identity, hash distribution).

**Prior art:** the POC has a small unit-test footprint already in `/Users/pj/VeKTor/vektor-core/src/commonTest/`; the v1 rewrite expands this dramatically. There is no existing test infrastructure to follow as a pattern; this PRD establishes the seams. Use Kotlin's `kotlin.test` for cross-platform tests; use `androidx.compose.ui.test` (`createComposeRule`) for seam #2 in commonTest where Compose MP supports it (otherwise per-target).

## Out of Scope

**SVG features not implemented in v1** (parsed-but-ignored or rejected per `UnknownPolicy`):
- Filters: `<filter>`, `feGaussianBlur`, `feColorMatrix`, `feOffset`, `feMerge`, `feFlood`, `feComposite`, and the entire feFoo family.
- Masks: `<mask>` (alpha + luminance).
- Patterns: `<pattern>` fills.
- Markers: `<marker>`, `marker-start`, `marker-mid`, `marker-end`.
- SMIL animation: `<animate>`, `<animateTransform>`, `<animateMotion>`, `<set>`.
- Scripting: `<script>`.
- `<foreignObject>` (HTML-in-SVG) — slots replace it as the recommended mechanism.
- CSS `<style>` element / external CSS — only the per-element `style="…"` attribute is parsed.
- `<textPath>` (text-on-path).
- Variable fonts / OpenType feature flags.
- ICC color profiles / color management.
- `<cursor>`.
- `<a>` (hyperlinks).
- `<switch>` / `requiredFeatures` / `systemLanguage`.

**Library shape:**
- No standalone CLI binary (`:vektor-cli`). Headless JVM is a *library use case*, not a shipped artifact.
- No batch rasterize API (`rasterizeBatch(doc, sizes)`) in v1.
- No pluggable `Encoder` interface — PNG is the only built-in encoder; consumers wanting JPEG/WebP/AVIF do their own bitmap-to-bytes conversion.
- No built-in `https://` / `file://` / platform-resource resolver — consumer-supplied via `AssetResolver`.
- No `MutableSvgDocument`, no `Flow<DomChange>`, no `rememberSvgDocumentState` — pure-functions only.
- No `ContentScale` enum duplicated in the domain (drop the v1-plan duplication ceremony).

**Performance:**
- No CI-gated performance benchmarks in v1. Soft targets are documented in the PRD and verified manually per phase; regressions are flagged in PR review.
- No commitment to byte-identical cross-platform rasterize output. The per-surface SSIM bar (≥ 90, ±5 for text-heavy) is the v1 cross-platform contract; byte parity is a v2 goal.

**Process:**
- No external acceptance gate for v1.0.0. The two commercial apps motivating the design are not required to integrate v1 before release.
- No fixed timeline / target date for v1.0.0.

## Further Notes

**Architectural plan reference:** the full architectural plan is `/Users/pj/VeKTor/Vektor_plan1.md`. This PRD layers the *what* and *who* on top of that document's *how*. When the two diverge, this PRD's amendments (R9 dropped → all-targets-every-phase; clipPath added to scope; rasterize API expanded to two functions; threading model made explicit; error-handling philosophy made explicit; asset-loading split between built-in `data:` and BYO-rest) supersede.

**Carried-forward decisions still in force (from `Vektor_plan1.md`):** D1 (domain = SVG-the-spec), D3 (NodeId opaque, distinct from SVG `id=`), D10 (POC archived to `vektor-core-poc-archive/`), D13 (port `XmlPull` from POC, fix self-close-pop, hoist entity table, `Sequence<XmlEvent>` API), D16 (`<use>` expansion preserves `<use>`'s NodeId on emitted geometry), D17 (`UnknownPolicy.{Drop, RecurseChildren}`, no `SvgUnknown`), D18 (`ImageRef` with opaque `Key` interface), D20 (`PathCommand.ArcTo` survives in `PathData`), and the full C1–C11 "do not regress" constraint set.

**Risks captured for follow-up triage:**
- **iOS / WASM text rendering divergence** — Compose MP backs all four KMP targets with Skia/Skiko, but font fallback chains differ. The text-heavy ±5 SSIM per-target tolerance handles this in principle; magnitude unknown until Phase 8 (text) lands.
- **Headless JVM `:vektor-render` dependency on `compose-ui-graphics` / `compose-ui-text`** — plausible to use without a Compose UI session (stateless Skia wrappers) but assumed, not tested. Seam #3 (Phase 0 headless CI test) validates this.
- **WASM image decoder availability** — `<image>` rendering on Web needs PNG/JPEG decode through `ImageBitmap`. WASM target's image-decoding capability needs Phase-0 validation before Phase 10 (image loading) plans solidify.
- **Real clipPath rendering** is in scope but not in `Vektor_plan1.md`'s phase list — slotted in between Phase 5 (cascade) and Phase 6 (gradients).

**No CONTEXT.md or ADRs exist yet** in this repo. The domain-docs producer skill (`/grill-with-docs`) creates these lazily as terms get resolved during execution. This PRD uses the vocabulary that already appears in `Vektor_plan1.md` and the POC source — when implementation surfaces a new term worth pinning, that's a signal to add it to a CONTEXT.md and/or ADR at that moment, not upfront.
