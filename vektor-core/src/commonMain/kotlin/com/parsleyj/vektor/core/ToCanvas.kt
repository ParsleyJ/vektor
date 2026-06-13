package com.parsleyj.vektor.core

/**
 * Pipeline stage 4: maps a viewBox-space [Renderable] tree into canvas space
 * by composing [fit] — the affine produced by [viewBoxFit] — onto each
 * root-level node's CTM.
 *
 * Separated from [renderTree] (stages 1–3) so the projected tree can be
 * memoized on the document while [fit] is recomputed on canvas-size or
 * content-scale changes without re-projecting.
 *
 * @see renderTree
 * @see List.toCanvas
 */
internal fun interface ToCanvas {
    operator fun invoke(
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
    ): List<Renderable> =
        tree.map { root ->
            when (root) {
                is PathLike -> root.copy(ctm = fit * root.ctm)
                is Container -> root.copy(ctm = fit * root.ctm)
                is ImageLike -> root.copy(ctm = fit * root.ctm)
                is TextLike -> root.copy(ctm = fit * root.ctm)
                is SlotMarker -> root.copy(ctm = fit * root.ctm)
            }
        }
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

/**
 * Maps this viewBox-space [Renderable] tree into canvas space by applying [fit].
 *
 * The complement to [renderTree]: call `renderTree()` once per document (memo
 * on the document), then `toCanvas(fit)` per canvas size or content-scale
 * change (memo on the tree + fit affine). Only the fit step re-runs when the
 * canvas is resized.
 *
 * Obtain [fit] from [viewBoxFit] for pure-SVG consumers, or from the Compose
 * adapter's `ContentScale` → affine mapping for Compose consumers.
 *
 * @param fit The viewBox-to-canvas affine, typically produced by [viewBoxFit].
 * @return A new list of [Renderable]s with root-level CTMs adjusted for the
 *   target canvas. Nested children are unchanged.
 */
fun List<Renderable>.toCanvas(fit: Affine): List<Renderable> {
    val koin = CoreKoin.koin
    return koin.get<ToCanvas>()(this, fit)
}
