package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.loadAssets
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.renderTree
import com.parsleyj.vektor.core.projection.toCanvas

/**
 * A document made ready to draw: the async-loaded assets and the viewBox-space
 * [Renderable] tree (projection output), bundled so callers name ONE seam
 * instead of `loadAssets → renderTree → toCanvas → draw` across three modules.
 *
 * [tree] is in **viewBox space** (no fit applied), so the same prepared value
 * is reused across every canvas size: [draw] applies the per-frame `fit` via
 * `toCanvas` at draw time, preserving the two-level memo. [viewBox] is the
 * resolved root's viewBox — the input a caller's fit computation needs.
 *
 * NOT `@Immutable`: `androidx.compose.runtime.Immutable` lives in
 * `compose-runtime`, which `:vektor-render` does not depend on. Stability for
 * the Compose memo comes from the caller's `remember` key (keyed exactly as the
 * raw `tree` was), not from an annotation.
 *
 * @property viewBox the resolved root's viewBox, for the caller's fit math.
 * @property tree the viewBox-space projection output (carries `SlotMarker`s
 *   when, and only when, the caller's `isSlot` matched a node).
 */
class PreparedSvg internal constructor(
    val viewBox: Rect?,
    val tree: List<Renderable>,
    // Render-internal: held only so the headless [documentFit] can read the
    // resolved root's preserveAspectRatio without re-naming loadAssets. Compose
    // never touches it. Unused on the compose path collapsed by #47; the
    // headless rasterize adoption that consumes it is a FOLLOW-UP.
    internal val resolved: SvgDocument,
) {
    /**
     * Map the viewBox-space [tree] into canvas space via [fit] and draw it into
     * [scope] — the fast path (no slots): one `toCanvas` allocation per call.
     */
    fun draw(
        scope: DrawScope,
        fit: Affine,
        textMeasurer: TextMeasurer?,
    ) {
        SvgRenderer.draw(scope, tree.toCanvas(fit), textMeasurer)
    }

    /**
     * Draw an already-fitted [canvasTree] (from [canvasTree]) — the overlay
     * path, which fits the tree once for the slot walk and draws that same
     * instance here rather than re-fitting.
     */
    fun drawCanvasTree(
        scope: DrawScope,
        canvasTree: List<Renderable>,
        textMeasurer: TextMeasurer?,
    ) {
        SvgRenderer.draw(scope, canvasTree, textMeasurer)
    }

    /**
     * The viewBox-space [tree] mapped into canvas space by [fit] — the fitted
     * input the slot overlay walks to place slots, and the same instance
     * [drawCanvasTree] then draws (one `toCanvas` per fit).
     */
    fun canvasTree(fit: Affine): List<Renderable> = tree.toCanvas(fit)
}

/**
 * Resolve [document]'s `<image>` assets through [resolver] (plus the platform
 * [DefaultImageDecoder], with SVG-in-`<image>` support) and return the loaded
 * document — the asset half of [prepareSvg], without the projection.
 *
 * Returns the **same instance** when nothing is pending: only
 * `ImageRef.Unresolved` hrefs trigger work, so a document whose images are
 * already resolved passes through as a cheap walk. This makes it suitable for
 * loading a base document ONCE and then deriving per-frame variants via
 * `set(...)` — the derived documents inherit the resolved refs and re-preparing
 * them does no asset work.
 *
 * Lenient: asset problems report through [onIssue] and never throw. `suspend`
 * because asset resolution is asynchronous.
 *
 * @see prepareSvg
 */
suspend fun loadSvgAssets(
    document: SvgDocument,
    resolver: AssetResolver,
    onIssue: (SvgIssue) -> Unit = {},
): SvgDocument = loadAssets(document, resolver, SvgAwareImageDecoder(DefaultImageDecoder, resolver), onIssue)

/**
 * Prepare [document] for drawing: resolve `<image>` assets through [resolver]
 * (plus the platform [DefaultImageDecoder]) and project to a viewBox-space
 * renderable tree.
 *
 * [isSlot] marks nodes for slot dispatch (default: none — the headless
 * contract); pass the Compose slot resolver's matcher to engage overlay slots.
 * Lenient: asset problems report through [onIssue] and never throw. `suspend`
 * because asset resolution is asynchronous.
 *
 * @see PreparedSvg.draw
 * @see prepareSvgUnloaded
 */
suspend fun prepareSvg(
    document: SvgDocument,
    resolver: AssetResolver,
    onIssue: (SvgIssue) -> Unit = {},
    isSlot: (SvgNode) -> Boolean = { false },
): PreparedSvg {
    val loaded = loadSvgAssets(document, resolver, onIssue)
    val tree = loaded.renderTree(isSlot, onIssue = onIssue)
    return PreparedSvg(loaded.root.viewBox, tree, loaded)
}

/**
 * Synchronous projection of the **unloaded** [document] (no asset load),
 * used as the Compose `produceState` initial value so frame 0 draws the
 * document immediately — unresolved `<image>` nodes reserve their bounds and
 * paint nothing until the `suspend` [prepareSvg] swaps in the loaded version
 * once its asset load completes.
 *
 * @see prepareSvg
 */
fun prepareSvgUnloaded(
    document: SvgDocument,
    isSlot: (SvgNode) -> Boolean = { false },
    onIssue: (SvgIssue) -> Unit = {},
): PreparedSvg {
    val tree = document.renderTree(isSlot, onIssue = onIssue)
    return PreparedSvg(document.root.viewBox, tree, document)
}
