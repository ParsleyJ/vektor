package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.loadAssets
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.projection.Renderable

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
public class PreparedSvg internal constructor(
    public val viewBox: Rect?,
    public val tree: List<Renderable>,
    // Render-internal: held only so the headless [documentFit] can read the
    // resolved root's preserveAspectRatio without re-naming loadAssets. Compose
    // never touches it. Unused on the compose path collapsed by #47; the
    // headless rasterize adoption that consumes it is a FOLLOW-UP.
    internal val resolved: SvgDocument,
    /**
     * True when loading rasterized at least one nested-SVG `<image>`, so the
     * [tree] holds bitmaps drawn with the `fontResolver` given to
     * [prepareSvg] (issue #342). Only then does a resolver change need a new
     * [prepareSvg]; otherwise the resolver acts at draw time alone.
     */
    public val dependsOnFontResolver: Boolean = false,
) {
    /**
     * Map the viewBox-space [tree] into canvas space via [fit] and draw it into
     * [scope] — the fast path (no slots): one `toCanvas` allocation per call.
     * [fontResolver] supplies fonts by family name during layout.
     */
    public fun draw(
        scope: DrawScope,
        fit: Affine,
        textMeasurer: TextMeasurer?,
        fontResolver: FontResolver? = null,
    ) {
        SvgRenderer.draw(scope, VektorPipeline.toCanvas(tree, fit), textMeasurer, fontResolver)
    }

    /**
     * Draw an already-fitted [canvasTree] (from [canvasTree]) — the overlay
     * path, which fits the tree once for the slot walk and draws that same
     * instance here rather than re-fitting.
     * [fontResolver] supplies fonts by family name during layout.
     */
    public fun drawCanvasTree(
        scope: DrawScope,
        canvasTree: List<Renderable>,
        textMeasurer: TextMeasurer?,
        fontResolver: FontResolver? = null,
    ) {
        SvgRenderer.draw(scope, canvasTree, textMeasurer, fontResolver)
    }

    /**
     * The viewBox-space [tree] mapped into canvas space by [fit] — the fitted
     * input the slot overlay walks to place slots, and the same instance
     * [drawCanvasTree] then draws (one `toCanvas` per fit).
     */
    public fun canvasTree(fit: Affine): List<Renderable> = VektorPipeline.toCanvas(tree, fit)
}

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
 * [fontResolver] reaches only the SVG-in-image decoder (issue #342): text
 * inside a nested-SVG `<image>` is rasterized at load time with it, and
 * [PreparedSvg.dependsOnFontResolver] reports whether that happened. Text in
 * [document] itself resolves fonts at draw time ([PreparedSvg.draw]). Font
 * misses inside a nested SVG are not reported (the inner rasterize's issues
 * are dropped, like its other issues).
 *
 * Also the seam where the platform's silent filter degradation is surfaced
 * (issue #294): [reportDroppedEffectPrimitives] names any filter primitive the
 * backend will drop, once per projection instead of once per frame.
 *
 * @see PreparedSvg.draw
 * @see prepareSvgUnloaded
 */
public suspend fun prepareSvg(
    document: SvgDocument,
    resolver: AssetResolver,
    onIssue: (SvgIssue) -> Unit = {},
    isSlot: (SvgNode) -> Boolean = { false },
    fontResolver: FontResolver? = null,
): PreparedSvg {
    val decoder = SvgAwareImageDecoder(DefaultImageDecoder, resolver, fontResolver = fontResolver)
    val loaded = loadAssets(document, resolver, decoder, onIssue)
    val tree = VektorPipeline.renderTree(loaded, isSlot, onIssue = onIssue)
    reportDroppedEffectPrimitives(tree, onIssue)
    return PreparedSvg(loaded.root.viewBox, tree, loaded, decoder.decodedSvg)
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
public fun prepareSvgUnloaded(
    document: SvgDocument,
    isSlot: (SvgNode) -> Boolean = { false },
    onIssue: (SvgIssue) -> Unit = {},
): PreparedSvg {
    val tree = VektorPipeline.renderTree(document, isSlot, onIssue = onIssue)
    reportDroppedEffectPrimitives(tree, onIssue)
    return PreparedSvg(document.root.viewBox, tree, document)
}
