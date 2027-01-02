package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.render.inbound.facade.inverseFit
import com.parsleyj.vektor.render.internal.outbound.asFontLookup
import com.parsleyj.vektor.scene.shaderEffectsOf
import com.parsleyj.vektor.infra.draw.assembly.SlotPainter as InfraSlotPainter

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
 * @property tree the viewBox-space projection output.
 */
public class PreparedSvg internal constructor(
    // The rasterizer that prepared this value; draws and fits through its
    // injected renderer and pipeline.
    private val rasterizer: VektorRasterizer,
    public val viewBox: Rect?,
    public val tree: List<Renderable>,
    // Render-internal: held only so the headless fit can read the
    // resolved root's preserveAspectRatio without re-naming loadAssets. Compose
    // never touches it. Unused on the compose path collapsed; the
    // headless rasterize adoption that consumes it is a FOLLOW-UP.
    internal val resolved: SvgDocument,
    /**
     * True when loading rasterized at least one nested-SVG `<image>`, or failed
     * while doing so: the [tree] then depends on the `fontResolver` given to
     * [VektorRasterizer.prepareSvg]. Only then does a resolver change need a new
     * [VektorRasterizer.prepareSvg]; otherwise the resolver acts at draw time alone.
     */
    public val dependsOnFontResolver: Boolean = false,
) {
    /**
     * Map the viewBox-space [tree] into canvas space via [fit] and draw it into
     * [scope] — the fast path (no slots): one `toCanvas` allocation per call.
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
        rasterizer.treeRenderer.draw(
            scope = scope,
            tree = rasterizer.pipeline.toCanvas(tree = tree, fit = fit),
            textMeasurer = textMeasurer,
            fontResolver = fontResolver?.asFontLookup(),
            slotPainter = null,
            initialAmbientScale = 1f,
            effects = effects,
            onIssue = onIssue,
            canvasToDocument = inverseFit(fit = fit),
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
        rasterizer.treeRenderer.draw(
            scope = scope,
            tree = canvasTree,
            textMeasurer = textMeasurer,
            fontResolver = fontResolver?.asFontLookup(),
            slotPainter =
                slotPainter?.let { painter ->
                    InfraSlotPainter { scope, marker -> painter.paint(scope = scope, marker = marker) }
                },
            initialAmbientScale = initialAmbientScale,
            effects = effects,
            onIssue = onIssue,
            canvasToDocument = inverseFit(fit = fit),
            timeSeconds = timeSeconds,
        )
    }

    /**
     * The viewBox-space [tree] mapped into canvas space by [fit] — the fitted
     * input the slot overlay walks to place slots, and the same instance
     * [drawCanvasTree] then draws (one `toCanvas` per fit).
     */
    public fun canvasTree(fit: Affine): List<Renderable> = rasterizer.pipeline.toCanvas(tree = tree, fit = fit)
}
