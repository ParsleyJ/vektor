package com.parsleyj.vektor

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.Container
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.ImageLike
import com.parsleyj.vektor.core.PathLike
import com.parsleyj.vektor.core.Renderable
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SlotMarker
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.TextLike
import com.parsleyj.vektor.core.chain
import com.parsleyj.vektor.core.loadAssets
import com.parsleyj.vektor.core.renderTree
import com.parsleyj.vektor.core.toCanvas
import com.parsleyj.vektor.core.viewBoxFit
import com.parsleyj.vektor.internal.encodeImage
import com.parsleyj.vektor.render.DefaultImageDecoder
import com.parsleyj.vektor.render.SvgRenderer
import com.parsleyj.vektor.render.platformTextMeasurer
import com.parsleyj.vektor.core.Size as CoreSize

/**
 * Off-screen rasterization entry point.
 *
 * Callable from a plain `main()` without spinning up the Compose runtime —
 * `:vektor-render` is the headless-JVM tier boundary. The `suspend` signature
 * allows future pipeline stages to be offloaded to background dispatchers
 * without breaking callers.
 *
 * @param document the parsed SVG model produced by [parse].
 * @param size the output bitmap dimensions in physical pixels.
 * @param density density used when resolving length units that
 *   depend on dp (defaults to 1.0). Forwarded into [CanvasDrawScope]
 *   but currently unobservable — viewBox-fit (where density would
 *   matter) is the identity stub.
 * @param background the color the output is filled with before
 *   drawing (defaults to fully transparent).
 * @param padding inset applied around the rendered content,
 *   expressed in dp (defaults to no padding). Signature-locked but
 *   currently a no-op — padding semantics are defined in concert
 *   with viewBox-fit and land in that slice.
 * @param assetResolver maps `<image>` hrefs to encoded bytes before
 *   rendering (via [loadAssets] + [DefaultImageDecoder]). The default
 *   handles `data:` URIs only; [chain] a custom resolver in front or
 *   behind for files/network.
 * @param onIssue receiver for runtime [SvgIssue]s (unresolved
 *   references, undecodable images, …). Defaults to dropping them.
 * @return an [ImageBitmap] of `size.width × size.height` pixels.
 */
suspend fun rasterize(
    document: SvgDocument,
    size: IntSize,
    density: Density = Density(1f),
    background: Color = Color.Transparent,
    @Suppress("UNUSED_PARAMETER") padding: PaddingValues = PaddingValues(0.dp),
    assetResolver: AssetResolver = DataUriAssetResolver(),
    onIssue: (SvgIssue) -> Unit = {},
): ImageBitmap {
    val bitmap =
        ImageBitmap(
            width = size.width,
            height = size.height,
            config = ImageBitmapConfig.Argb8888,
        )
    val canvas = Canvas(bitmap)
    canvas.drawRect(
        left = 0f,
        top = 0f,
        right = size.width.toFloat(),
        bottom = size.height.toFloat(),
        paint = Paint().apply { color = background },
    )
    val loaded = loadAssets(document, assetResolver, DefaultImageDecoder, onIssue)
    val tree = loaded.renderTree(onIssue = onIssue)
    val measurer = platformTextMeasurer()
    if (measurer == null && tree.containsText()) {
        onIssue(
            SvgIssue(
                Severity.Warning,
                "no headless TextMeasurer on this platform; text elements are skipped " +
                    "(the Vektor composable renders them via rememberTextMeasurer)",
                null,
            ),
        )
    }
    val fit = documentFit(loaded, size.width, size.height)
    val drawSize = Size(size.width.toFloat(), size.height.toFloat())
    CanvasDrawScope().draw(
        density = density,
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = drawSize,
    ) {
        SvgRenderer.draw(this, tree.toCanvas(fit), measurer)
    }
    return bitmap
}

// Intentionally a separate, cheap pre-pass from the draw walk: it
// decides whether to emit the "no headless TextMeasurer" warning BEFORE
// drawing, in the very case (measurer == null) where drawTextNode returns
// at its guard and so the draw pass cannot itself report that it saw text.
private fun List<Renderable>.containsText(): Boolean =
    any { node ->
        when (node) {
            is TextLike -> true

            is Container -> node.children.containsText()

            is PathLike,
            is ImageLike,
            // Slots never carry text to the headless path — rasterize
            // ignores them and draws nothing in their place.
            is SlotMarker,
            -> false
        }
    }

/**
 * Computes the viewBox-to-canvas fit affine for the headless rasterize path,
 * mapping the document's viewBox user-space into a [width] × [height] pixel
 * canvas.
 *
 * Unlike the Compose adapter (which derives fit from a caller-supplied
 * `ContentScale` + `Alignment`), `rasterize` honours the document's **own**
 * `preserveAspectRatio`: the caller controls geometry purely through [width] /
 * [height], and the SVG decides how its viewBox fits that box. This is the
 * behaviour the resvg acceptance suite exercises.
 *
 * - `document.root.viewBox == null` → returns [Affine.identity] (the tree is
 *   already in the only meaningful coordinate space).
 * - otherwise → returns `viewBoxFit(viewBox, Size(width, height),
 *   document.root.preserveAspectRatio)`.
 *
 * @param document the document whose root carries the `viewBox` and
 *   `preserveAspectRatio`.
 * @param width target canvas width in pixels.
 * @param height target canvas height in pixels.
 * @return an [Affine] mapping viewBox user-space points to canvas pixels.
 */
internal fun documentFit(
    document: SvgDocument,
    width: Int,
    height: Int,
): Affine {
    val viewBox = document.root.viewBox ?: return Affine.identity()
    return viewBoxFit(
        viewBox,
        CoreSize(width.toFloat(), height.toFloat()),
        document.root.preserveAspectRatio,
    )
}

/**
 * Encode this rasterized bitmap to [format] bytes. [quality] (0..100,
 * default 100) applies to the lossy formats (WEBP, JPEG) and is ignored
 * for PNG (lossless).
 *
 * The encode is platform-specific (Skiko targets and Android each have
 * their own implementation) and fails loud if the platform cannot emit
 * bytes for the requested format.
 *
 * @param format the output container ([ImageFormat.PNG] / [ImageFormat.WEBP]
 *   / [ImageFormat.JPEG]).
 * @param quality lossy-format quality in `0..100`; ignored for PNG.
 * @return the encoded byte stream.
 * @throws IllegalArgumentException if [quality] is outside `0..100`.
 */
fun ImageBitmap.encode(
    format: ImageFormat,
    quality: Int = 100,
): ByteArray {
    require(quality in 0..100) { "quality must be in 0..100, was $quality" }
    return encodeImage(this, format, quality)
}

/**
 * Rasterize [document] (see [rasterize] for parameter semantics) and
 * encode the resulting bitmap to [format] bytes.
 *
 * Convenience for callers (CI, snapshot tests, file-emitting tools) that
 * want bytes instead of an `ImageBitmap`, for any format. Equivalent to
 * `rasterize(...).encode(format, quality)` and pays one render-pipeline
 * pass plus one encode per call. [quality] (0..100, default 100) applies
 * to the lossy formats (WEBP, JPEG) and is ignored for PNG.
 *
 * @throws IllegalArgumentException if [quality] is outside `0..100`.
 */
suspend fun rasterizeTo(
    document: SvgDocument,
    size: IntSize,
    format: ImageFormat,
    quality: Int = 100,
    density: Density = Density(1f),
    background: Color = Color.Transparent,
    padding: PaddingValues = PaddingValues(0.dp),
    assetResolver: AssetResolver = DataUriAssetResolver(),
    onIssue: (SvgIssue) -> Unit = {},
): ByteArray =
    rasterize(
        document = document,
        size = size,
        density = density,
        background = background,
        padding = padding,
        assetResolver = assetResolver,
        onIssue = onIssue,
    ).encode(format, quality)

/**
 * Rasterize [document] (see [rasterize] for parameter semantics) and
 * encode the resulting bitmap as a PNG byte stream.
 *
 * Uses a platform-specific PNG encoder (Skiko targets and Android each
 * have their own implementation).
 *
 * Convenience for callers (CI, snapshot tests, file-emitting tools)
 * that want bytes instead of an `ImageBitmap`. Equivalent to
 * `rasterize(...).encode(ImageFormat.PNG)` and pays one render-pipeline
 * pass plus one PNG encode per call.
 */
suspend fun rasterizeToPng(
    document: SvgDocument,
    size: IntSize,
    density: Density = Density(1f),
    background: Color = Color.Transparent,
    padding: PaddingValues = PaddingValues(0.dp),
    assetResolver: AssetResolver = DataUriAssetResolver(),
    onIssue: (SvgIssue) -> Unit = {},
): ByteArray =
    rasterize(
        document = document,
        size = size,
        density = density,
        background = background,
        padding = padding,
        assetResolver = assetResolver,
        onIssue = onIssue,
    ).encode(ImageFormat.PNG)
