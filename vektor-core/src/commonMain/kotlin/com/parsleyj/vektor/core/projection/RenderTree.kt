package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.CoreKoin
import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.style.CascadeStyle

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
 * **Canonical stage order (#264):** [ExpandUses] (1) → [CascadeStyle] (2) →
 * [ProjectGeometry] (3), encoded HERE and only here — the Koin module binds
 * the stage implementations but not their order. Each stage interface's
 * KDoc states its precondition; calling a stage directly (as
 * stage-isolation tests do) skips the upstream guarantees. The violations
 * fail soft but loud: stage 3 reports a Warning [SvgIssue] when a raw
 * un-expanded `<use>` reaches it.
 *
 * @param isSlot Predicate marking source nodes for slot dispatch: a node it
 *   accepts projects to a [SlotMarker] (its subtree pruned) instead of the
 *   usual renderable. The Compose adapter overlays the resolved composable
 *   there; the headless rasterize path draws nothing in its place.
 * @param viewport Optional cull rectangle in **user/viewBox space** (issue
 *   #78). When `null` (the default), no culling happens and the output is
 *   byte-for-byte identical to pre-#78 behaviour. When supplied, a subtree
 *   whose mapped bounds fall entirely outside this rectangle is skipped
 *   (returns no [Renderable]); nodes that are fully in-view, partially
 *   overlapping the edge, or whose stroke halo straddles the boundary are
 *   kept. The caller maps the canvas viewport into viewBox space itself
 *   (e.g. `fit.inverse().apply(canvasRect)`); no Compose/canvas type
 *   crosses the `vektor-core` boundary.
 *
 *   **Gotcha:** the cull composes with #75's projection cache via a coarse
 *   outward-rounded [ViewportBucket] in the cache key. Small pans that stay
 *   within the same bucket reuse cached entries; a node scrolled back into
 *   view under a *different* bucket is always recomputed — never served a
 *   stale culled `null`. The bucket is a strict superset of the raw viewport,
 *   so the cull can only over-include, never wrongly drop a visible node.
 *
 *   **Note (issue #78 scope):** streaming / large-doc *parse* was descoped
 *   from this issue and deferred; only viewport-culled projection landed.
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
    viewport: Rect? = null,
    onIssue: (SvgIssue) -> Unit = {},
): List<Renderable> {
    val koin = CoreKoin.koin
    val sink = IssueSink(onIssue)
    val expanded = koin.get<ExpandUses>()(this, sink)
    val cascaded = koin.get<CascadeStyle>()(expanded, sink)
    return koin.get<ProjectGeometry>()(cascaded, isSlot, viewport, sink)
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
