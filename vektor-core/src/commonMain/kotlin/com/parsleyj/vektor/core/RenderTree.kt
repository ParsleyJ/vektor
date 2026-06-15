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
