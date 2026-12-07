package com.parsleyj.vektor

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.parser.UnknownPolicy

/**
 * Fold parse and rasterize into a single call — the shortest path from raw SVG markup
 * to a rendered [RasterizeResult] without managing a [com.parsleyj.vektor.core.model.SvgDocument]
 * lifetime.
 *
 * Parses [xml] and immediately rasterizes the resulting document. All rasterization
 * parameters ([size], [density], [background], [padding], [assetResolver]) have the
 * same semantics as [rasterize]. Parse diagnostics are prepended to render diagnostics
 * in [RasterizeResult.issues] (causal order); [onIssue] co-fires for every issue from
 * both phases as each is produced.
 *
 * **Gotcha:** [RasterizeResult.issues] contains issues from *both* parse and render
 * phases. When [strict] is `false` (the default), a partially invalid document renders
 * best-effort and the parse issues describe what was dropped; callers that need to
 * distinguish phases must inspect [com.parsleyj.vektor.core.SvgIssue.severity] or
 * parse separately.
 *
 * @param xml the SVG source markup to parse and render.
 * @param size the output bitmap dimensions in logical pixels (scaled by [density]).
 * @param density scales the output bitmap and dp-based [padding]; see [rasterize].
 * @param background the color the output bitmap is filled with before drawing;
 *   see [rasterize].
 * @param padding inset applied around the rendered content in dp; see [rasterize].
 * @param assetResolver maps `<image>` hrefs to encoded bytes; see [rasterize].
 * @param fontResolver supplies blocking fonts by name; see [rasterize].
 * @param strict if `true`, throws [IllegalArgumentException] on the first parse error
 *   (not caught here — propagates to the caller).
 * @param unknown policy for elements outside the supported SVG subset
 *   (default [UnknownPolicy.Drop]).
 * @param onIssue receiver for parse and render [com.parsleyj.vektor.core.SvgIssue]s
 *   as they are emitted. Defaults to dropping them.
 * @return a [RasterizeResult] whose [RasterizeResult.issues] lists parse issues
 *   followed by render issues in causal order.
 * @see rasterize
 */
public suspend fun rasterizeSvg(
    xml: String,
    size: IntSize,
    density: Density = Density(1f),
    background: Color = Color.Transparent,
    padding: PaddingValues = PaddingValues(0.dp),
    assetResolver: AssetResolver = DataUriAssetResolver(),
    fontResolver: FontResolver? = null,
    strict: Boolean = false,
    unknown: UnknownPolicy = UnknownPolicy.Drop,
    onIssue: (SvgIssue) -> Unit = {},
): RasterizeResult {
    val parsed = VektorParser.parse(xml, strict = strict, unknown = unknown)
    // Replay parse issues into onIssue in causal order, before any render
    // issue fires. Do NOT pass these through rasterize's IssueCollector —
    // that would double-report them.
    parsed.issues.forEach(onIssue)
    val rendered =
        rasterize(
            document = parsed.doc,
            size = size,
            density = density,
            background = background,
            padding = padding,
            assetResolver = assetResolver,
            fontResolver = fontResolver,
            onIssue = onIssue,
        )
    // Parse issues prepend render issues (causal order).
    return RasterizeResult(rendered.bitmap, parsed.issues + rendered.issues)
}

/**
 * Parse, rasterize, and encode [xml] to [format] bytes in one call — the shortest
 * path from raw SVG markup to an encoded image file without managing intermediate
 * objects.
 *
 * Equivalent to `rasterizeSvg(...).bitmap.encode(format, quality)`. All parse and
 * rasterization parameters have the same semantics as [rasterizeSvg].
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
 * @param density scales the output bitmap and dp-based [padding]; see [rasterize].
 * @param background the color the output bitmap is filled with before drawing;
 *   see [rasterize].
 * @param padding inset applied around the rendered content in dp; see [rasterize].
 * @param assetResolver maps `<image>` hrefs to encoded bytes; see [rasterize].
 * @param fontResolver supplies blocking fonts by name; see [rasterize].
 * @param strict if `true`, throws [IllegalArgumentException] on the first parse error.
 * @param unknown policy for elements outside the supported SVG subset
 *   (default [UnknownPolicy.Drop]).
 * @param onIssue receiver for parse and render [com.parsleyj.vektor.core.SvgIssue]s.
 *   Defaults to dropping them.
 * @return the encoded image as a byte array.
 * @throws IllegalArgumentException if [quality] is outside `0..100`.
 * @see rasterizeSvg
 * @see rasterizeTo
 */
public suspend fun rasterizeSvgTo(
    xml: String,
    size: IntSize,
    format: ImageFormat,
    quality: Int = 100,
    density: Density = Density(1f),
    background: Color = Color.Transparent,
    padding: PaddingValues = PaddingValues(0.dp),
    assetResolver: AssetResolver = DataUriAssetResolver(),
    fontResolver: FontResolver? = null,
    strict: Boolean = false,
    unknown: UnknownPolicy = UnknownPolicy.Drop,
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
        onIssue = onIssue,
    ).bitmap.encode(format, quality)
