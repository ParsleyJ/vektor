package com.parsleyj.vektor.compose

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.rememberTextMeasurer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.loadAssets
import com.parsleyj.vektor.core.renderTree
import com.parsleyj.vektor.core.toCanvas
import com.parsleyj.vektor.render.DefaultImageDecoder
import com.parsleyj.vektor.render.SvgRenderer

/**
 * Compose entry point — draw [document] into a [Canvas].
 *
 * `<image>` assets resolve asynchronously: the document renders
 * immediately (unresolved images reserve their bounds and paint
 * nothing), and a [produceState] keyed on [document] + [assetResolver]
 * swaps in the loaded document when [loadAssets] completes. Documents
 * without images resolve to the same instance and pay nothing.
 *
 * The projected `Renderable` tree is memoized on the resolved
 * document's reference: recompositions that supply the same [document]
 * instance pay no re-projection cost. When [document] changes identity
 * (e.g. after mutation via the document API), the tree is rebuilt from
 * the root.
 *
 * The tree memo holds **viewBox-space** renderables. The viewBox→canvas
 * fit is computed per frame inside the draw lambda by [computeContentFit]
 * — pure O(roots) affine math that intentionally does not flow through
 * Compose state, so a resize repaints without recomposing. This is the
 * second level of the two-level memo: tree memoized on the document,
 * fit recomputed on canvas size / [contentScale] / [alignment] change.
 *
 * Fit is driven by [contentScale] + [alignment] (parity with
 * `androidx.compose.foundation.Image`), **not** by the document's own
 * `preserveAspectRatio` — see [computeContentFit] for the rationale.
 *
 * @param document the parsed SVG model to render.
 * @param modifier the [Modifier] applied to the backing [Canvas].
 * @param contentScale how the document's viewBox is scaled to fit the canvas.
 *   Semantics match `androidx.compose.foundation.Image`: [ContentScale.Fit]
 *   (the default) scales uniformly to fit the smaller axis, letterboxing the
 *   other (SVG `xMidYMid meet` equivalent); [ContentScale.Crop] scales to fill
 *   and clips; [ContentScale.FillBounds] stretches non-uniformly;
 *   [ContentScale.None] applies no scaling. When [document] has no `viewBox`,
 *   this parameter is ignored and the content renders at its intrinsic size.
 * @param alignment where the scaled content is anchored within the canvas when
 *   [contentScale] leaves empty space (e.g. the letterbox bars produced by
 *   [ContentScale.Fit]). Defaults to [Alignment.Center]. RTL is honoured for
 *   start/end-relative alignments via the ambient [androidx.compose.ui.unit.LayoutDirection].
 * @param assetResolver maps `<image>` hrefs to encoded bytes. The default
 *   handles `data:` URIs only; chain a custom resolver for files/network.
 * @param onIssue receiver for runtime [SvgIssue]s (unresolved references,
 *   undecodable images, …). Defaults to dropping them.
 */
@Composable
fun Vektor(
    document: SvgDocument,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
    assetResolver: AssetResolver = DataUriAssetResolver(),
    onIssue: (SvgIssue) -> Unit = {},
) {
    val resolved by produceState(initialValue = document, document, assetResolver) {
        value = loadAssets(document, assetResolver, DefaultImageDecoder, onIssue)
    }
    val tree = remember(resolved) { resolved.renderTree(onIssue = onIssue) }
    val viewBox = resolved.root.viewBox
    // The ambient-resolver measurer renders text on EVERY target —
    // including Android, where the headless path has no Context.
    val textMeasurer = rememberTextMeasurer()
    Canvas(modifier = modifier) {
        val fit = computeContentFit(
            viewBox = viewBox,
            canvasSize = size,
            contentScale = contentScale,
            alignment = alignment,
            layoutDirection = layoutDirection,
        )
        SvgRenderer.draw(this, tree.toCanvas(fit), textMeasurer)
    }
}
