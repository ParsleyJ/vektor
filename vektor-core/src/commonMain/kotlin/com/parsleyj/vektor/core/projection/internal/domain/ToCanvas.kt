package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.withCtm

/**
 * Pipeline stage 4: maps a viewBox-space [Renderable] tree into canvas space
 * by composing [fit] — the affine produced by [viewBoxFit] — onto each
 * root-level node's CTM.
 *
 * Separated from [VektorPipeline.renderTree] (stages 1–3) so the projected tree can be
 * memoized on the document while [fit] is recomputed on canvas-size or
 * content-scale changes without re-projecting.
 *
 * @see VektorPipeline.toCanvas
 */
internal fun interface ToCanvas {
    public operator fun invoke(
        tree: List<Renderable>,
        fit: Affine,
    ): List<Renderable>
}

/**
 * Production [ToCanvas] implementation: composes [fit] onto each top-level
 * [Renderable]'s CTM, returning a new list with those CTMs updated and all
 * nested children preserved unchanged.
 *
 * [fit] is applied at the root level only. Applying it at every depth would
 * compound the transform once per nesting level, because the renderer applies
 * each node's CTM independently via nested `withTransform` calls.
 */
internal class RootFitToCanvas : ToCanvas {
    override fun invoke(
        tree: List<Renderable>,
        fit: Affine,
    ): List<Renderable> = tree.map { it.withCtm(ctm = fit * it.ctm) }
}

/**
 * Identity stub: returns [tree] unchanged, ignoring [fit]. Not the
 * default binding — kept available for tests that need a no-op stage.
 */
internal class IdentityToCanvas : ToCanvas {
    override fun invoke(
        tree: List<Renderable>,
        fit: Affine,
    ): List<Renderable> = tree
}
