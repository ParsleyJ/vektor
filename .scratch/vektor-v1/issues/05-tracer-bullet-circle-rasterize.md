# 05 — Tracer bullet: SvgCircle off-screen rasterize + public API

Status: ready-for-human

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

Promote the stub `rasterize` from issue 03 to the real PRD-pinned public API surface, validated on the SvgCircle from issue 04. Headless JVM CI test (from issue 03) gets a real call to assert on. This completes the tracer bullet: same `SvgDocument` drives both on-screen (issue 04) and off-screen (this issue) rendering.

**Render (`:vektor-render`):**

Replace the stub `rasterize` with:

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

Implementation flow:
- Project the doc: `val tree = doc.renderTree()`.
- Apply `toCanvas` with an identity viewBox-fit for this slice (real viewBox handling lands in issue 17).
- Create an offscreen `ImageBitmap(size.width, size.height)`, get a `Canvas` for it, fill `background`, apply `padding` as a translate.
- Run `SvgRenderer.draw(canvasScope, transformedTree)`.
- Return the bitmap. For `rasterizeToPng`, encode via Compose MP's per-platform bitmap-to-PNG path (or Skia-Skiko `Image.encodeToData(EncodedImageFormat.PNG)` where available on JVM).

PNG encoder selection per surface:
- Android / iOS / Desktop JVM: Skia-Skiko `Image.makeFromBitmap(skiaBitmap).encodeToData(PNG)`.
- WASM: same Skiko path (Skiko on WASM exposes PNG encoding).
- Headless JVM: Skiko PNG encoding (available without Compose runtime).

**Headless CI test (`:vektor-render` jvmTest):**

Update `HeadlessJvmRasterizeTest` to call the real `rasterize` (and `rasterizeToPng`) with a single-SvgCircle document. Assert:
- Returned `ImageBitmap` has the requested dimensions.
- A pixel sampled at the circle's expected center has non-transparent color (the fill).
- A pixel sampled in a known background area has the requested `background` color.
- PNG bytes have a valid PNG header (`0x89 0x50 0x4E 0x47`) and decode back to a bitmap with matching dimensions.
- No `androidx.compose.runtime.*` class is loaded during the call (reflection check).

**Resvg suite:**

The harness now drives the real `rasterize`. More circle-only fixtures graduate to numbered entries in `expected.toml`. Per-target SSIM tolerances exercised for the first time.

**Tests:**

- `:vektor-render` unit test for `rasterize`: round-trip `rasterize(circleDoc, IntSize(100, 100), background = Color.White)` → assert pixel sampling at circle center is the fill color and at corner is white.
- `:vektor-render` unit test for `rasterizeToPng`: assert PNG magic bytes; decode the PNG via the platform's bitmap loader and SSIM-compare against the `rasterize` output (should be ≥ 99 — same source, same pipeline, just encoded round-trip).

## Acceptance criteria

- [ ] `rasterize` and `rasterizeToPng` are public, `suspend`, in `:vektor-render` with the exact signatures above.
- [ ] `./gradlew :vektor-render:jvmTest --tests com.parsleyj.vektor.render.headless.HeadlessJvmRasterizeTest` passes; assertions on dimensions, pixel sampling, background color, PNG header, and "no compose-runtime loaded" all hold.
- [ ] `./gradlew :vektor-render:jvmTest --tests com.parsleyj.vektor.render.suite.ResvgSuiteTest` passes with additional circle-only fixtures graduated to numbered entries.
- [ ] PNG round-trip test passes (encoded PNG decodes back to ≥ 99 SSIM of the source bitmap).
- [ ] All four Compose MP demos still build and run; this issue does not modify on-screen behavior.

## Blocked by

- `04-tracer-bullet-circle-onscreen.md`
