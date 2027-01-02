package com.parsleyj.vektor.raster

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.shaderEffectsOf

private const val DEFAULT_QUALITY: Int = 100

/**
 * Fold parse and rasterize into a single call — the shortest path from raw SVG markup
 * to a rendered [RasterizeResult] without managing a [com.parsleyj.vektor.document.model.SvgDocument]
 * lifetime.
 *
 * Parses [xml] and immediately rasterizes the resulting document. All rasterization
 * parameters ([size], [density], [background], [padding], [assetResolver]) have the
 * same semantics as [VektorRasterizer.rasterize]. Parse diagnostics are prepended to render diagnostics
 * in [RasterizeResult.issues] (causal order); [onIssue] co-fires for every issue from
 * both phases as each is produced.
 *
 * **Gotcha:** [RasterizeResult.issues] contains issues from *both* parse and render
 * phases. When [strict] is `false` (the default), a partially invalid document renders
 * best-effort and the parse issues describe what was dropped; callers that need to
 * distinguish phases must inspect [com.parsleyj.vektor.document.SvgIssue.severity] or
 * parse separately.
 *
 * The media conditions in [xml] are checked against a screen in light mode. For dark mode, print or a size
 * of your own, call [VektorParser.parse] with `css = CssPolicy.Inline(media = …)` and pass its document to
 * [VektorRasterizer.rasterize].
 *
 * @param xml the SVG source markup to parse and render.
 * @param size the output bitmap dimensions in logical pixels (scaled by [density]).
 * @param density scales the output bitmap; see [VektorRasterizer.rasterize].
 * @param background the color the output bitmap is filled with before drawing;
 *   see [VektorRasterizer.rasterize].
 * @param padding inset applied around the rendered content in pixels; see [VektorRasterizer.rasterize].
 * @param assetResolver maps `<image>` hrefs to encoded bytes; see [VektorRasterizer.rasterize].
 * @param fontResolver supplies blocking fonts by name; see [VektorRasterizer.rasterize].
 * @param strict if `true`, throws [IllegalArgumentException] on the first parse error
 *   (not caught here — propagates to the caller).
 * @param unknown policy for elements outside the supported SVG subset
 *   (default [UnknownPolicy.Drop]).
 * @param maxCreatedElements how many elements references may create; see [VektorRasterizer.rasterize].
 * @param onIssue receiver for parse and render [com.parsleyj.vektor.document.SvgIssue]s
 *   as they are emitted. Defaults to dropping them.
 * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings; any other decoder replaces them.
 * @param timeSeconds shader time in seconds; defaults to zero without reading a clock.
 * @return a [RasterizeResult] whose [RasterizeResult.issues] lists parse issues
 *   followed by render issues in causal order.
 * @see VektorRasterizer.rasterize
 */
public suspend fun VektorRasterizer.rasterizeSvg(
    xml: String,
    size: PixelSize,
    density: Density = Density(density = 1f),
    background: ArgbColor = ArgbColor.TRANSPARENT,
    padding: Insets = Insets.ZERO,
    assetResolver: AssetResolver = DataUriAssetResolver(),
    fontResolver: RasterFontResolver? = null,
    strict: Boolean = false,
    unknown: UnknownPolicy = UnknownPolicy.Drop,
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    imageDecoder: com.parsleyj.vektor.document.ImageDecoder? = null,
    effects: ShaderEffects = shaderEffectsOf(),
    timeSeconds: Float = 0f,
    onIssue: (SvgIssue) -> Unit = {},
): RasterizeResult {
    val parsed = VektorParser.Default.parse(xml = xml, strict = strict, unknown = unknown)
    // Replay parse issues into onIssue in causal order, before any render
    // issue fires. Do NOT pass these through rasterize's IssueCollector —
    // that would double-report them.
    parsed.issues.forEach(action = onIssue)
    val rendered =
        rasterize(
            document = parsed.doc,
            size = size,
            density = density,
            background = background,
            padding = padding,
            assetResolver = assetResolver,
            fontResolver = fontResolver,
            maxCreatedElements = maxCreatedElements,
            onIssue = onIssue,
            imageDecoder = imageDecoder,
            effects = effects,
            timeSeconds = timeSeconds,
        )
    // Parse issues prepend render issues (causal order).
    return RasterizeResult(bitmap = rendered.bitmap, issues = parsed.issues + rendered.issues)
}

/**
 * Parse, rasterize, and encode [xml] to [format] bytes in one call — the shortest
 * path from raw SVG markup to an encoded image file without managing intermediate
 * objects.
 *
 * Equivalent to `rasterizeSvg(...).bitmap.encode(format, quality).toByteArray()`. All parse and
 * rasterization parameters have the same semantics as [rasterizeSvg].
 * For dark mode, print or a size of your own in media conditions, parse first and use
 * [VektorRasterizer.rasterizeTo].
 *
 * **Gotcha:** diagnostics emitted during parse and render are accessible only through
 * [onIssue]; the `ByteArray` return carries no issue list. If you need the issues as
 * a value, call [rasterizeSvg] instead and read [RasterizeResult.issues].
 *
 * @param xml the SVG source markup to parse and render.
 * @param size the output bitmap dimensions in logical pixels (scaled by [density]).
 * @param format the output image container ([ImageFormat.PNG], [ImageFormat.WEBP],
 *   [ImageFormat.JPEG]).
 * @param quality lossy-format quality in `0..100` (default 100); ignored for PNG.
 * @param density scales the output bitmap; see [VektorRasterizer.rasterize].
 * @param background the color the output bitmap is filled with before drawing;
 *   see [VektorRasterizer.rasterize].
 * @param padding inset applied around the rendered content in pixels; see [VektorRasterizer.rasterize].
 * @param assetResolver maps `<image>` hrefs to encoded bytes; see [VektorRasterizer.rasterize].
 * @param fontResolver supplies blocking fonts by name; see [VektorRasterizer.rasterize].
 * @param strict if `true`, throws [IllegalArgumentException] on the first parse error.
 * @param unknown policy for elements outside the supported SVG subset
 *   (default [UnknownPolicy.Drop]).
 * @param maxCreatedElements how many elements references create; see [VektorRasterizer.rasterize].
 * @param onIssue receiver for parse and render [com.parsleyj.vektor.document.SvgIssue]s.
 *   Defaults to dropping them.
 * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings; any other decoder replaces them.
 * @return the encoded image as a byte array.
 * @throws IllegalArgumentException if [quality] is outside `0..100`.
 * @see rasterizeSvg
 * @see VektorRasterizer.rasterizeTo
 * @param timeSeconds shader time in seconds; defaults to zero without reading a clock.
 */
public suspend fun VektorRasterizer.rasterizeSvgTo(
    xml: String,
    size: PixelSize,
    format: ImageFormat,
    quality: Int = DEFAULT_QUALITY,
    density: Density = Density(density = 1f),
    background: ArgbColor = ArgbColor.TRANSPARENT,
    padding: Insets = Insets.ZERO,
    assetResolver: AssetResolver = DataUriAssetResolver(),
    fontResolver: RasterFontResolver? = null,
    strict: Boolean = false,
    unknown: UnknownPolicy = UnknownPolicy.Drop,
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    imageDecoder: com.parsleyj.vektor.document.ImageDecoder? = null,
    effects: ShaderEffects = shaderEffectsOf(),
    timeSeconds: Float = 0f,
    onIssue: (SvgIssue) -> Unit = {},
): ByteArray =
    rasterizeSvg(
        xml = xml,
        size = size,
        density = density,
        background = background,
        padding = padding,
        assetResolver = assetResolver,
        fontResolver = fontResolver,
        strict = strict,
        unknown = unknown,
        maxCreatedElements = maxCreatedElements,
        onIssue = onIssue,
        imageDecoder = imageDecoder,
        effects = effects,
        timeSeconds = timeSeconds,
    ).bitmap.encode(format = format, quality = quality).toByteArray()
