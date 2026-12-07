package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.render.PreparedSvg
import com.parsleyj.vektor.render.reportUnresolvedFonts

/**
 * Maps a document's viewBox extent to a Compose [Size]: returns the viewBox
 * width × height, or [Size.Unspecified] when [viewBox] is `null` (signals
 * Compose to size the painter entirely from layout constraints).
 *
 * TODO(#76): when `SvgDocument.intrinsicBounds()` lands on `main`, prefer tight
 * content bounds over the raw viewBox extent. Do NOT depend on it now.
 */
internal fun intrinsicSizeOf(viewBox: Rect?): Size = viewBox?.let { Size(it.width, it.height) } ?: Size.Unspecified

/**
 * Compose [Painter] adapter that draws a prepared [SvgDocument] through
 * VeKTor's draw pipeline. Intended to be created only by [rememberSvgPainter].
 */
private class SvgPainter(
    private val prepared: PreparedSvg,
    private val contentScale: ContentScale,
    private val alignment: Alignment,
    private val layoutDirection: LayoutDirection,
    private val textMeasurer: TextMeasurer?,
    private val fontResolver: FontResolver?,
) : Painter() {
    override val intrinsicSize: Size = intrinsicSizeOf(prepared.viewBox)

    override fun DrawScope.onDraw() {
        val fit =
            composeContentFit(
                viewBox = prepared.viewBox,
                canvasSize = size,
                contentScale = contentScale,
                alignment = alignment,
                layoutDirection = layoutDirection,
            )
        prepared.draw(this, fit, textMeasurer, fontResolver)
    }
}

/**
 * Bridges [document] into any Compose API that accepts a [Painter] — `Image`,
 * `Icon`, `Modifier.paint()`, button icon slots, etc. — so VeKTor documents
 * compose with the full Compose ecosystem without wrapping in a custom widget.
 *
 * Prepares and memoizes the document asynchronously through the same
 * load + project + draw seam as `Vektor`: frame 0 draws the document immediately
 * with unresolved images reserving their bounds, then the fully loaded tree swaps
 * in when asset load completes. The returned [Painter] reuses VeKTor's render
 * pipeline with no duplicate draw logic.
 *
 * [intrinsicSize][Painter.intrinsicSize] is the document's viewBox extent, or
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
 * composition to overlay into. Use `Vektor` directly for slot dispatch.
 *
 * **Intrinsic size is the raw viewBox extent today.** Once `#76`
 * (`SvgDocument.intrinsicBounds()`) lands on `main`, this will tighten to the
 * actual content bounds, which may be smaller than the viewBox.
 *
 * @param document the parsed SVG model to render.
 * @param contentScale how the document's viewBox is scaled to fit the available
 *   space. Semantics match `androidx.compose.foundation.Image`:
 *   [ContentScale.Fit] (the default) scales uniformly to the smaller axis,
 *   letterboxing the other; [ContentScale.Crop] fills and clips;
 *   [ContentScale.FillBounds] stretches non-uniformly; [ContentScale.None]
 *   applies no scaling. Ignored when [document] has no viewBox.
 * @param alignment where scaled content is anchored within the canvas when
 *   [contentScale] leaves empty space. Defaults to [Alignment.Center]; RTL is
 *   honoured for start/end-relative alignments.
 * @param assetResolver maps `<image>` hrefs to encoded bytes. The default
 *   handles `data:` URIs only; chain a custom resolver for files/network.
 * @param fontResolver supplies blocking fonts by name, also to text inside nested-SVG `<image>`s. Pass a stable instance: a new one re-runs the font diagnostics and, when the document rasterized nested-SVG images, re-loads its assets.
 * @param onIssue receiver for runtime [SvgIssue]s (unresolved references,
 *   undecodable images, …). Read live via
 *   [androidx.compose.runtime.rememberUpdatedState], so a callback swapped
 *   mid-load still receives that load's issues. Defaults to dropping them.
 */
@Composable
public fun rememberSvgPainter(
    document: SvgDocument,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
    assetResolver: AssetResolver = DefaultAssetResolver,
    fontResolver: FontResolver? = null,
    onIssue: (SvgIssue) -> Unit = {},
): Painter {
    val currentOnIssue by rememberUpdatedState(onIssue)
    // Stable wrapper re-reading the state at EMISSION time, so a prepareSvg
    // suspended across an onIssue swap still reports to the live callback
    // (issue #50 — same contract as [Vektor]).
    val liveOnIssue: (SvgIssue) -> Unit = remember { { issue -> currentOnIssue(issue) } }
    if (fontResolver != null) {
        LaunchedEffect(document, fontResolver) {
            reportUnresolvedFonts(VektorRasterizer.prepareSvgUnloaded(document).tree, fontResolver, liveOnIssue)
        }
    }
    val prepared by producePreparedSvg(document, assetResolver, null, NO_SLOTS, fontResolver, liveOnIssue)
    val textMeasurer = rememberTextMeasurer()
    val layoutDirection = LocalLayoutDirection.current
    return remember(prepared, contentScale, alignment, layoutDirection, textMeasurer, fontResolver) {
        SvgPainter(prepared, contentScale, alignment, layoutDirection, textMeasurer, fontResolver)
    }
}

/** Stable no-slot predicate, so the painter's load key never changes on its account. */
private val NO_SLOTS: (SvgNode) -> Boolean = { false }
