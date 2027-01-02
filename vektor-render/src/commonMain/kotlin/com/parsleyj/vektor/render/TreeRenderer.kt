package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker

/**
 * Strategy for emitting a projected [Renderable] tree onto a Compose
 * [DrawScope].
 *
 * The default binding is the Compose-canvas walker
 * ([com.parsleyj.vektor.render.internal.outbound.ComposeCanvasRenderer]);
 * an alternate backend swaps in by rebinding this interface in the render
 * container. [com.parsleyj.vektor.render.PreparedSvg] is the public draw seam,
 * so callers never see which implementation is live.
 */
internal fun interface TreeRenderer {
    /**
     * Draw every element of [tree] into [scope] using [fontResolver] for named families. [textMeasurer] lays
     * out `TextLike` nodes; when `null`, text draws nothing (the
     * caller is responsible for surfacing the gap as an issue).
     *
     * [slotPainter] paints every [com.parsleyj.vektor.core.projection.SlotMarker] in paint order; `null`
     * draws slots as nothing. [initialAmbientScale] is the scale the caller already applied
     * to [scope] outside the tree (a view zoom), so scale-dependent drawing such as
     * `vector-effect` and hairlines sees the on-screen scale.
     * [effects] resolves document effect names and [onIssue] receives drawing failures.
     * [canvasToDocument] removes any fit already folded into the tree's roots, so
     * shader uniform scopes report document-space bounds.
     * [timeSeconds] supplies shader time explicitly; the renderer never reads a clock.
     */
    @Suppress("LongParameterList")
    fun draw(
        scope: DrawScope,
        tree: List<Renderable>,
        textMeasurer: TextMeasurer?,
        fontResolver: FontResolver?,
        slotPainter: SlotPainter?,
        initialAmbientScale: Float,
        effects: ShaderEffects,
        onIssue: (SvgIssue) -> Unit,
        canvasToDocument: Affine,
        timeSeconds: Float,
    )
}

/**
 * Paints a slot at its place in the paint order. [scope] is already under the marker's full
 * CTM and inside every enclosing clip, mask, opacity, blend and filter.
 */
public fun interface SlotPainter {
    /** Paint [marker]'s slot content into [scope]. */
    public fun paint(
        scope: DrawScope,
        marker: SlotMarker,
    )
}
