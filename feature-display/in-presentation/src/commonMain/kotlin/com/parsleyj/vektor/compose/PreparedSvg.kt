package com.parsleyj.vektor.compose

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.infra.draw.assembly.SlotPainter as InfraSlotPainter
import com.parsleyj.vektor.infra.draw.assembly.TreeRenderer
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.shaderEffectsOf

/**
 * A document made ready to draw: the async-loaded assets and the viewBox-space
 * [Renderable] tree (projection output), bundled so callers name ONE seam
 * instead of `loadAssets → renderTree → toCanvas → draw` across three modules.
 *
 * [tree] is in **viewBox space** (no fit applied), so the same prepared value
 * is reused across every canvas size: [draw] applies the per-frame `fit` at
 * draw time, preserving the two-level memo. [viewBox] is the
 * resolved root's viewBox — the input a caller's fit computation needs.
 *
 * NOT `@Immutable`: `androidx.compose.runtime.Immutable` lives in
 * `compose-runtime`, which this module does not depend on. Stability for
 * the Compose memo comes from the caller's `remember` key (keyed exactly as the
 * raw `tree` was), not from an annotation.
 *
 * @property viewBox the resolved root's viewBox, for the caller's fit math.
 * @property tree the viewBox-space projection output.
 * @property resolved the document after its pictures were loaded.
 */
public class PreparedSvg @InternalVektorApi constructor(
    public val viewBox: Rect?,
    public val tree: List<Renderable>,
    @InternalVektorApi public val resolved: SvgDocument,
    /**
     * True when loading rasterized at least one nested-SVG `<image>`, or failed
     * while doing so: the [tree] then depends on the `fontResolver` given to
     * [SvgPreparer.prepareSvg]. Only then does a resolver change need a new
     * [SvgPreparer.prepareSvg]; otherwise the resolver acts at draw time alone.
     */
    public val dependsOnFontResolver: Boolean = false,
    private val fitTree: (List<Renderable>, Affine) -> List<Renderable>,
    private val renderer: TreeRenderer,
    private val toDocument: (Affine) -> Affine,
) {
    /**
     * Map the viewBox-space [tree] into canvas space via [fit] and draw it into
     * [scope] — the fast path (no slots): one fit allocation per call.
     * [fontResolver] supplies fonts by family name during layout.
     * [effects] resolves named shaders; [onIssue] receives failures as the tree draws.
     * [timeSeconds] supplies shader time; it defaults to zero and never reads a clock.
     */
    public fun draw(
        scope: DrawScope,
        fit: Affine,
        textMeasurer: TextMeasurer?,
        fontResolver: FontResolver? = null,
        effects: ShaderEffects = shaderEffectsOf(),
        timeSeconds: Float = 0f,
        onIssue: (SvgIssue) -> Unit = {},
    ) {
        renderer.draw(
            scope = scope,
            tree = fitTree(tree, fit),
            textMeasurer = textMeasurer,
            fontResolver = fontResolver?.asFontLookup(),
            slotPainter = null,
            initialAmbientScale = 1f,
            effects = effects,
            onIssue = onIssue,
            canvasToDocument = toDocument(fit),
            timeSeconds = timeSeconds,
        )
    }

    /**
     * Draw an already-fitted [canvasTree] (from [canvasTree]) — the overlay
     * path, which fits the tree once for the slot walk and draws that same
     * instance here rather than re-fitting. [slotPainter] and [initialAmbientScale] are as in
     * [com.parsleyj.vektor.infra.draw.assembly.TreeRenderer.draw].
     * [fontResolver] supplies fonts by family name during layout.
     * [effects] resolves named shaders, and [onIssue] receives failures during drawing.
     * Pass the [fit] used to make [canvasTree] so uniform scopes expose document-space bounds.
     * [timeSeconds] supplies shader time; it defaults to zero and never reads a clock.
     */
    public fun drawCanvasTree(
        scope: DrawScope,
        canvasTree: List<Renderable>,
        textMeasurer: TextMeasurer?,
        fontResolver: FontResolver? = null,
        slotPainter: SlotPainter? = null,
        initialAmbientScale: Float = 1f,
        effects: ShaderEffects = shaderEffectsOf(),
        onIssue: (SvgIssue) -> Unit = {},
        fit: Affine = Affine.identity(),
        timeSeconds: Float = 0f,
    ) {
        renderer.draw(
            scope = scope,
            tree = canvasTree,
            textMeasurer = textMeasurer,
            fontResolver = fontResolver?.asFontLookup(),
            slotPainter =
                slotPainter?.let { painter ->
                    InfraSlotPainter { slotScope, marker -> painter.paint(scope = slotScope, marker = marker) }
                },
            initialAmbientScale = initialAmbientScale,
            effects = effects,
            onIssue = onIssue,
            canvasToDocument = toDocument(fit),
            timeSeconds = timeSeconds,
        )
    }

    /**
     * The viewBox-space [tree] mapped into canvas space by [fit] — the fitted
     * input the slot overlay walks to place slots, and the same instance
     * [drawCanvasTree] then draws (one fit per call).
     */
    public fun canvasTree(fit: Affine): List<Renderable> = fitTree(tree, fit)
}
