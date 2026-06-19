package com.parsleyj.vektor.core

/**
 * Projects [this] document into a tree of [Renderable]s in **viewBox space**.
 *
 * The output is canvas-agnostic: no fit transform is applied. Callers pass the
 * result to [List.toCanvas] with a [viewBoxFit]-derived affine to obtain
 * canvas-space renderables. Splitting the two steps enables a two-level memo:
 * the viewBox tree is stable for the lifetime of the document; the canvas tree
 * must be recomputed only when canvas size or content-scale changes.
 *
 * The return shape is tree-preserving: for a single-root SVG document the list
 * contains exactly one [Renderable.Container] wrapping the recursively projected
 * children. Future grouping containers (e.g. `<g>`) preserve this structure.
 *
 * @param isSlot Predicate marking source nodes for slot dispatch: a node it
 *   accepts projects to a [SlotMarker] (its subtree pruned) instead of the
 *   usual renderable. The Compose adapter overlays the resolved composable
 *   there; the headless rasterize path draws nothing in its place.
 * @param onIssue Receiver for runtime [SvgIssue]s raised under the
 *   lenient-runtime contract (use cycles, unresolved references); the
 *   default discards them.
 * @return A list of [Renderable]s in viewBox user-space coordinates.
 *
 * @see List.toCanvas
 * @see viewBoxFit
 */
fun SvgDocument.renderTree(
    isSlot: (SvgNode) -> Boolean = { false },
    onIssue: (SvgIssue) -> Unit = {},
): List<Renderable> {
    val koin = CoreKoin.koin
    val sink = IssueSink(onIssue)
    val expanded = koin.get<ExpandUses>()(this, sink)
    val cascaded = koin.get<CascadeStyle>()(expanded, sink)
    return koin.get<ProjectGeometry>()(cascaded, isSlot, sink)
}

/**
 * The document's tight content bounds in **user (viewBox) space**: the
 * union of every projected node's stroke-aware bounds mapped through its CTM.
 *
 * Returns `Rect(0, 0, 0, 0)` for a document that projects to nothing
 * (no geometry, or all nodes empty).
 *
 * Slots are excluded (`isSlot = { false }`): any node that would normally
 * be treated as a slot placeholder contributes its geometric bounds rather
 * than being pruned.
 *
 * @return Tight union of all projected node bounds in viewBox coordinates,
 *   or `Rect(0, 0, 0, 0)` if the document is empty.
 *
 * **Gotcha:** [Renderable.TextLike] nodes contribute a glyph-less core
 * estimate only — true glyph metrics are unavailable at this layer, so the
 * returned bounds may under-report text extents.
 */
fun SvgDocument.intrinsicBounds(): Rect =
    renderTree().fold(Rect(0f, 0f, 0f, 0f)) { acc, r ->
        val mapped = mappedBounds(r)
        if (acc.isEmpty) {
            mapped
        } else if (mapped.isEmpty) {
            acc
        } else {
            acc.union(mapped)
        }
    }

/**
 * Maps a [Renderable]'s local bounds through its CTM, recursing into
 * [Renderable.Container.children]. Empty children are skipped in the union.
 */
private fun mappedBounds(r: Renderable): Rect =
    when (r) {
        is PathLike -> {
            r.ctm.apply(r.localBounds)
        }

        is ImageLike -> {
            r.ctm.apply(r.localBounds)
        }

        is TextLike -> {
            r.ctm.apply(r.localBounds)
        }

        is SlotMarker -> {
            r.ctm.apply(r.localBounds)
        }

        is Container -> {
            val childUnion =
                r.children
                    .map { mappedBounds(it) }
                    .filterNot { it.isEmpty }
                    .reduceOrNull(Rect::union)
                    ?: Rect(0f, 0f, 0f, 0f)
            r.ctm.apply(childUnion)
        }
    }
