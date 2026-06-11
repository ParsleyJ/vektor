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
 * The current projection: containers → [Container]; the basic shapes
 * (`circle`, `rect`, `ellipse`, `line`, `polygon`, `polyline`) → one
 * [PathLike] each; the a11y nodes (`title`, `desc`, `metadata`) →
 * nothing. Future shape variants land here as `is …` arms; the
 * exhaustive `when` over [SvgNode] flags any missing case at compile
 * time.
 *
 * Geometry guards live here, not in the parser: the spec treats
 * negative/zero dimensions as "error, element not rendered", and the
 * mutation API can introduce such values after parsing — so the
 * projection is the only safe gate. Degenerate shapes project to
 * `null` (no [Renderable] emitted).
 *
 * Fill resolution: a leaf's effective fill is `style.fill` or, when
 * unset, the SVG initial value (solid black). The real inheritance
 * cascade replaces this fallback in issue 09.
 *
 * Each [Renderable]'s `ctm` carries the *node-local* transform; the
 * renderer composes them onto its own draw-scope stack during draw.
 * Each [Renderable]'s `bounds` is in *node-local* space; container
 * bounds union the mapped child bounds (`child.ctm * child.bounds`).
 */
internal class BasicShapesProjectGeometry : ProjectGeometry {

    override fun invoke(
        doc: SvgDocument,
        isSlot: (SvgNode) -> Boolean,
    ): List<Renderable> = listOfNotNull(project(doc.root, isSlot))

    private fun project(node: SvgNode, isSlot: (SvgNode) -> Boolean): Renderable? = when (node) {
        is SvgContainer -> {
            val projectedChildren = node.children.mapNotNull { project(it, isSlot) }
            Container(
                nodeId = node.nodeId,
                ctm = node.transform,
                children = projectedChildren.toPersistentList(),
                bounds = unionMappedBounds(projectedChildren),
            )
        }
        is SvgCircle -> projectCircle(node)
        is SvgRect -> null // TODO(issue 06): rect projection
        is SvgEllipse -> null // TODO(issue 06): ellipse projection
        is SvgLine -> null // TODO(issue 06): line projection
        is SvgPolygon -> null // TODO(issue 06): polygon projection
        is SvgPolyline -> null // TODO(issue 06): polyline projection
        // A11y nodes never render — parse-only, reachable via walk().
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata -> null
    }

    private fun projectCircle(node: SvgCircle): PathLike? {
        if (node.r <= 0f) return null
        return PathLike(
            nodeId = node.nodeId,
            ctm = node.transform,
            path = circlePath(node.cx, node.cy, node.r),
            paint = node.style.fill ?: INITIAL_FILL,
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

        /** SVG initial value of `fill`: solid black. */
        val INITIAL_FILL: Paint = Paint.Solid(Color.Resolved(0f, 0f, 0f, 1f))
    }
}
