package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.FontResolver
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.compose.internal.inbound.DefaultAssetResolver
import com.parsleyj.vektor.compose.internal.inbound.PreparedDocument
import com.parsleyj.vektor.compose.internal.inbound.ReportUnresolvedFonts
import com.parsleyj.vektor.compose.internal.inbound.composeContentFit
import com.parsleyj.vektor.compose.internal.inbound.intrinsicSizeOf
import com.parsleyj.vektor.compose.internal.inbound.producePreparedSvg
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.raster.measurer
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly

/**
 * Compose [Painter] adapter that draws a prepared [SvgDocument] through
 * VeKTor's draw pipeline. Intended to be created only by [rememberSvgPainter].
 *
 * [preparation] is read while drawing and measuring, never in the composition of
 * the caller: every finished load would compose the caller again, and one that makes
 * a new resolver each time would then load the document without end. The one thing
 * composition learns from a load is whether the font resolver counts ([producePreparedSvg]).
 */
private class SvgPainter(
    private val preparation: State<PreparedDocument>,
    private val contentScale: ContentScale,
    private val alignment: Alignment,
    private val layoutDirection: LayoutDirection,
    private val textMeasurer: TextMeasurer?,
    private val fontResolver: FontResolver?,
) : Painter() {
    override val intrinsicSize: Size by derivedStateOf { intrinsicSizeOf(viewBox = preparation.value.prepared.viewBox) }

    override fun DrawScope.onDraw() {
        val prepared = preparation.value.prepared
        val fit =
            composeContentFit(
                viewBox = prepared.viewBox,
                canvasSize = size,
                contentScale = contentScale,
                alignment = alignment,
                layoutDirection = layoutDirection,
            )
        prepared.draw(scope = this, fit = fit, textMeasurer = textMeasurer, fontResolver = fontResolver)
    }
}

/**
 * Bridges [document] into any Compose API that accepts a [Painter] — `Image`,
 * `Icon`, `Modifier.paint()`, button icon slots, etc. — so VeKTor documents
 * compose with the full Compose ecosystem without wrapping in a custom widget.
 *
 * Prepares and memoizes the document through the same project + load + draw
 * seam as `Vektor`: the painter draws a new document at once, with the images
 * that are still loading reserving their bounds, then the fully loaded tree
 * swaps in when the asset load completes. An edit keeps the pictures that are
 * already loaded. The returned [Painter] reuses VeKTor's render pipeline with
 * no duplicate draw logic.
 *
 * [intrinsicSize][Painter.intrinsicSize] is the viewBox extent of [document], or
 * [Size.Unspecified] when the document has no viewBox (Compose then sizes the
 * painter entirely from layout constraints). Fit is driven by [contentScale] +
 * [alignment] for parity with `androidx.compose.foundation.Image`, **not** by
 * the document's own `preserveAspectRatio`.
 *
 * ```kotlin
 * Image(
 *     painter = rememberSvgPainter(document),
 *     contentDescription = "…",
 * )
 * ```
 *
 * **Slots are not supported** through this path — a [Painter] has no
 * composition to lay slot content out in. Use `Vektor` directly for slots.
 *
 * Use [ProjectAssembly.pipeline().intrinsicBounds] to measure projected content separately
 * from the painter's viewBox-based intrinsic size.
 *
 * @param document the parsed SVG model to render.
 * @param contentScale how the document's viewBox is scaled to fit the available
 *   space. Semantics match `androidx.compose.foundation.Image`:
 *   [ContentScale.Fit] (the default) scales uniformly to the smaller axis,
 *   letterboxing the other; [ContentScale.Crop] scales to fill;
 *   [ContentScale.FillBounds] stretches non-uniformly; [ContentScale.None]
 *   applies no scaling. Ignored when [document] has no viewBox. The painter
 *   does not clip: content that overflows the draw size (as with Crop) is
 *   cut only if the host clips, as `Image` does.
 * @param alignment where scaled content is anchored within the canvas when
 *   [contentScale] leaves empty space. Defaults to [Alignment.Center]; RTL is
 *   honoured for start/end-relative alignments.
 * @param assetResolver maps `<image>` hrefs to encoded bytes. The default
 *   handles `data:` URIs only; chain a custom resolver for files/network.
 *   When it throws, that image is left out and a warning to [onIssue] says why;
 *   it is asked again once [document] or the resolver changes.
 * @param fontResolver supplies blocking fonts by name, also to text inside nested-SVG `<image>`s. Pass a stable instance: a new one re-runs the font diagnostics and, when the document rasterized nested-SVG images, re-loads its assets.
 * @param maxCreatedElements how many elements the references of [document] and of the SVG pictures inside it
 *   may create together; see [DEFAULT_MAX_CREATED_ELEMENTS].
 * @param onIssue receiver for runtime [SvgIssue]s (unresolved references,
 *   undecodable images, …). Read live via
 *   [androidx.compose.runtime.rememberUpdatedState], so a callback swapped
 *   mid-load still receives that load's issues. An image that is still loading
 *   gives no issue, and an edit of a document does not repeat what the drawing
 *   before it reported. Defaults to dropping them.
 * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings; any other decoder replaces them. Keep custom instances stable.
 */
@Composable
public fun rememberSvgPainter(
    document: SvgDocument,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
    assetResolver: AssetResolver = DefaultAssetResolver,
    fontResolver: FontResolver? = null,
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    imageDecoder: ImageDecoder? = null,
    projectionCache: ProjectionCache = rememberProjectionCache(),
    textMeasureCache: TextMeasureCache = rememberTextMeasureCache(),
    onIssue: (SvgIssue) -> Unit = {},
): Painter {
    val rasterizer =
        remember(key1 = projectionCache, key2 = textMeasureCache) {
            VektorRasterizer(projectionCache = projectionCache, textMeasureCache = textMeasureCache)
        }
    val currentOnIssue by rememberUpdatedState(newValue = onIssue)
    // Stable wrapper re-reading the state at EMISSION time, so a load
    // suspended across an onIssue swap still reports to the live callback
    // (same contract as [Vektor]).
    val liveOnIssue: (SvgIssue) -> Unit = remember { { issue -> currentOnIssue(issue) } }
    val preparation =
        producePreparedSvg(
            document = document,
            assetResolver = assetResolver,
            fontResolver = fontResolver,
            maxCreatedElements = maxCreatedElements,
            onIssue = liveOnIssue,
            imageDecoder = imageDecoder,
            rasterizer = rasterizer,
        )
    if (fontResolver != null) {
        ReportUnresolvedFonts(
            document = document,
            preparation = preparation,
            fontResolver = fontResolver,
            maxCreatedElements = maxCreatedElements,
            onIssue = liveOnIssue,
        )
    }
    val textMeasurer =
        textMeasureCache.measurer(
            resolver = LocalFontFamilyResolver.current,
            density = LocalDensity.current,
            direction = LocalLayoutDirection.current,
        )
    val layoutDirection = LocalLayoutDirection.current
    return remember(preparation, contentScale, alignment, layoutDirection, textMeasurer, fontResolver) {
        SvgPainter(
            preparation = preparation,
            contentScale = contentScale,
            alignment = alignment,
            layoutDirection = layoutDirection,
            textMeasurer = textMeasurer,
            fontResolver = fontResolver,
        )
    }
}
