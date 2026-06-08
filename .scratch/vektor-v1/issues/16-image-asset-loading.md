# 16 — `<image>` + `data:` URI + AssetResolver

Status: ready-for-human

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

`<image>` element + built-in `data:` URI resolution + `AssetResolver` SAM interface for consumer-supplied schemes + `loadAssets` use case + `DefaultImageDecoder` per-platform + lenient-runtime missing-image fallback. Real SVGs with embedded raster icons and inline base64 image data work end-to-end.

**Domain (`:vektor-core`):**

- `SvgImage(href: String, x: Float, y: Float, width: Length, height: Length, preserveAspectRatio: PreserveAspectRatio?, transform: Affine = identity())`.
- `ImageRef` sealed:
  - `ImageRef.Unresolved(href: String)` — what the parser produces.
  - `ImageRef.Resolved(key: Key, width: Int, height: Int)` — what `loadAssets` produces. `Key` is an opaque interface per D18; consumer-side resolvers / decoders use it to retrieve the actual bitmap.
- `interface AssetResolver { suspend fun resolve(href: String): ByteArray? }` — returns null if the resolver doesn't handle this href / can't resolve it. Composable: `AssetResolver.chain(other)` returns first non-null.
- `class DataUriAssetResolver : AssetResolver` — handles `data:image/...;base64,...` and `data:image/...,<percent-encoded>` per RFC 2397. Pure parse, no platform deps. Lives in `:vektor-core`.
- `loadAssets(doc: SvgDocument, resolver: AssetResolver, decoder: ImageDecoder): SvgDocument` — `suspend`. Walks the doc, finds every `SvgImage` with `ImageRef.Unresolved`, calls resolver + decoder, returns a new doc with `ImageRef.Resolved` in place. Missing/failed images stay as `Unresolved` (lenient runtime — render-time falls back to transparent rect).
- `interface ImageDecoder { suspend fun decode(bytes: ByteArray): DecodedImage? }` — `DecodedImage(width: Int, height: Int, key: ImageRef.Key)` carries platform-decoded bitmap referenced by key.

**Parser (`:vektor-parser`):**

- `<image>` recognized.
- `href=` and `xlink:href=` both parsed.
- `preserveAspectRatio=` parsed (handler reused from issue 17 if available; for this issue, parse to a struct, defer rendering interpretation).

**Render (`:vektor-render`):**

- `DefaultImageDecoder` per platform:
  - Android: `BitmapFactory.decodeByteArray(...) → Bitmap → ImageBitmap`.
  - JVM Desktop / headless: Skia `Image.makeFromEncoded(bytes) → ImageBitmap` (via Skiko).
  - iOS: Skiko same as JVM (Compose MP iOS uses Skiko).
  - Web/WASM: Skiko same path.
- `Renderable.ImageLike` per R5:

```kotlin
data class ImageLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val source: ImageRef,         // either Resolved or Unresolved (lenient render handles both)
    val dst: Rect,                // declared destination rect
) : Renderable
```

- `SvgRenderer.draw` for `ImageLike`:
  - If `source is ImageRef.Resolved`: retrieve bitmap by key, apply `preserveAspectRatio` math to fit source into `dst`, `scope.drawImage(...)`.
  - If `source is ImageRef.Unresolved`: append `SvgIssue(Warning, "image not loaded", null)` to runtime-issues list; draw a transparent rect at `dst` (no visible output but layout preserved per PRD lenient-runtime contract).
  - Catch any decode/draw exception; append issue; fall back to transparent rect.

**Projection (`:vektor-core`):**

- `projectGeometry` emits `ImageLike(nodeId, ctm, source = node.href as ImageRef, dst = Rect(x, y, x+width, y+height))`.
- Note: projection does NOT call `loadAssets` — the consumer is responsible for calling `loadAssets` before projecting (Compose adapter and `rasterize` provide convenience wrappers).

**Compose adapter (`:vektor-compose`):**

- `Vektor(document, slotResolver, contentScale, modifier)` gains an `assetResolver: AssetResolver = DataUriAssetResolver()` parameter. Internally calls `loadAssets(document, assetResolver, DefaultImageDecoder)` via `LaunchedEffect(document, assetResolver)` and exposes the resolved doc to `renderTree`.

**`rasterize` (`:vektor-render`):**

- `rasterize` and `rasterizeToPng` gain an `assetResolver: AssetResolver = DataUriAssetResolver()` parameter. Calls `loadAssets` first, then projects + renders.

**Tests:**

- `DataUriAssetResolver` tests: `data:image/png;base64,iVBORw0KGgo...` (a tiny known PNG) round-trips to the expected bytes; malformed data URI returns null; percent-encoded variant works.
- `loadAssets` tests: a doc with one `<image href="data:...">` resolves to `Resolved`; missing href resolver returns null → image stays `Unresolved` + issue appended.
- Render tests: rasterize a doc with a `data:` URI image → assert pixel sampling matches expected image content; rasterize a doc with a missing image → assert pixels in the image's bounds are the background color (transparent rect fallback) + assert issue list contains the missing-image warning.
- Resvg suite: image fixtures graduate (data-URI variants in particular).

**Demo:**

`App()` adds an `<image href="data:image/png;base64,...">` showing a small embedded raster (e.g., a 32×32 icon) alongside the existing SVG content.

## Acceptance criteria

- [ ] `DataUriAssetResolver` handles `data:image/...;base64,...` and percent-encoded variants on all 5 surfaces.
- [ ] `AssetResolver` SAM is callable in idiomatic Kotlin (`AssetResolver { href -> ... }` lambda + `class`-based impl).
- [ ] `loadAssets` resolves embedded images; missing / failed images stay `Unresolved` and append `SvgIssue`s without throwing.
- [ ] `DefaultImageDecoder` works on Android, Desktop, iOS, Web, headless JVM for PNG + JPEG at minimum.
- [ ] Render: resolved images draw correctly; unresolved/failed images render as transparent rects of declared bounds.
- [ ] `Vektor(...)` Compose entry accepts `assetResolver` parameter; default = `DataUriAssetResolver()`.
- [ ] `rasterize` + `rasterizeToPng` accept `assetResolver` parameter; default = `DataUriAssetResolver()`.
- [ ] Resvg suite: data-URI image fixtures graduate; no regressions.
- [ ] All four KMP demos build and run; the new embedded-image example renders.
- [ ] Headless JVM CI test passes with a `data:` URI image fixture.

## Blocked by

- `05-tracer-bullet-circle-rasterize.md`
