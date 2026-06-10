package com.parsleyj.vektor.core

import kotlinx.collections.immutable.toPersistentList

/**
 * Pipeline stage 3: lower the (post-cascade, post-expand) [SvgDocument]
 * into a tree of [Renderable]s ready for the on-screen [SvgRenderer]
 * or the off-screen rasterize path.
 *
 * The [isSlot] predicate routes a node into a future `SlotMarker`
 * variant instead of a `PathLike`/`Container`. The current binding
 * ignores it (no slot variant ships yet), but the parameter is part
 * of the v1 `renderTree` signature.
 */
internal fun interface ProjectGeometry {
    operator fun invoke(
        doc: SvgDocument,
        isSlot: (SvgNode) -> Boolean,
    ): List<Renderable>
}

/**
 * The current projection: SvgSvg → [Container]; SvgCircle → one
 * [PathLike] holding the standard 4-cubic-Bézier approximation of
 * the circle. Future shape variants land here as `is …` arms; the
 * exhaustive `when` over [SvgNode] flags any missing case at compile
 * time.
 *
 * Each [Renderable]'s `ctm` carries the *node-local* transform; the
 * renderer composes them onto its own draw-scope stack during draw.
 * Each [Renderable]'s `bounds` is in *node-local* space; container
 * bounds union the mapped child bounds (`child.ctm * child.bounds`).
 */
internal class CircleAndSvgProjectGeometry : ProjectGeometry {

    override fun invoke(
        doc: SvgDocument,
        isSlot: (SvgNode) -> Boolean,
    ): List<Renderable> = listOf(project(doc.root, isSlot))

    private fun project(node: SvgNode, isSlot: (SvgNode) -> Boolean): Renderable = when (node) {
        is SvgContainer -> {
            val projectedChildren = node.children.map { project(it, isSlot) }
            Container(
                nodeId = node.nodeId,
                ctm = node.transform,
                children = projectedChildren.toPersistentList(),
                bounds = unionMappedBounds(projectedChildren),
            )
        }
        is SvgCircle -> PathLike(
            nodeId = node.nodeId,
            ctm = node.transform,
            path = circlePath(node.cx, node.cy, node.r),
            paint = node.fill,
            bounds = Rect(node.cx - node.r, node.cy - node.r, 2f * node.r, 2f * node.r),
        )
    }

    private fun unionMappedBounds(children: List<Renderable>): Rect =
        children
            .map { it.ctm.apply(it.boundsLocal()) }
            .filterNot { it.isEmpty }
            .reduceOrNull(Rect::union)
            ?: Rect(0f, 0f, 0f, 0f)

    private fun Renderable.boundsLocal(): Rect = when (this) {
        is PathLike -> bounds
        is Container -> bounds
    }

    private fun circlePath(cx: Float, cy: Float, r: Float): PathData {
        val k = r * KAPPA
        return PathData(
            kotlinx.collections.immutable.persistentListOf(
                PathCommand.MoveTo(cx + r, cy),
                PathCommand.CubicTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r),
                PathCommand.CubicTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy),
                PathCommand.CubicTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r),
                PathCommand.CubicTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy),
                PathCommand.Close,
            )
        )
    }

    companion object {
        /**
         * The standard Bézier approximation constant for a quarter
         * circle: `4 * (√2 − 1) / 3`. With this multiplier, four
         * cubic Béziers reproduce a circle with maximum radial error
         * of about `0.00027 · r`.
         */
        const val KAPPA: Float = 0.5522847498f
    }
}
