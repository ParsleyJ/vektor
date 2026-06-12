package com.parsleyj.vektor.core

import kotlinx.collections.immutable.persistentListOf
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
 * `null` (no [Renderable] emitted). Lines are *not* degenerate: they
 * have zero fillable area but carry geometry for stroking (issue 09).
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
        is SvgRect -> projectRect(node)
        is SvgEllipse -> projectEllipse(node)
        is SvgLine -> projectLine(node)
        is SvgPolygon -> projectPointChain(node, node.points, node.style, closed = true)
        is SvgPolyline -> projectPointChain(node, node.points, node.style, closed = false)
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
            path = ellipsePath(node.cx, node.cy, node.r, node.r),
            paint = resolveFill(node.style),
            bounds = Rect(node.cx - node.r, node.cy - node.r, 2f * node.r, 2f * node.r),
        )
    }

    private fun projectRect(node: SvgRect): PathLike? {
        if (node.width <= 0f || node.height <= 0f) return null
        // Corner radii: negative values are invalid → treated as auto;
        // auto mirrors the other radius; both auto → sharp. Effective
        // radii clamp to half the rect's extent (SVG2 geometry rules).
        val rxIn = node.rx?.takeIf { it >= 0f }
        val ryIn = node.ry?.takeIf { it >= 0f }
        val rx = minOf(rxIn ?: ryIn ?: 0f, node.width / 2f)
        val ry = minOf(ryIn ?: rxIn ?: 0f, node.height / 2f)
        val path = if (rx <= 0f || ry <= 0f) {
            sharpRectPath(node.x, node.y, node.width, node.height)
        } else {
            roundedRectPath(node.x, node.y, node.width, node.height, rx, ry)
        }
        return PathLike(
            nodeId = node.nodeId,
            ctm = node.transform,
            path = path,
            paint = resolveFill(node.style),
            bounds = Rect(node.x, node.y, node.width, node.height),
        )
    }

    /**
     * SVG2 §10.4 negative-radius auto-mirroring: a negative radius is
     * invalid; when one is negative and the other is positive, the
     * negative takes the other's value (producing a circle). When both
     * are negative, or when either effective radius is zero, nothing
     * is rendered.
     */
    private fun projectEllipse(node: SvgEllipse): PathLike? {
        val rx = mirroredEllipseRadius(node.rx, fallback = node.ry) ?: return null
        val ry = mirroredEllipseRadius(node.ry, fallback = node.rx) ?: return null
        if (rx <= 0f || ry <= 0f) return null
        return PathLike(
            nodeId = node.nodeId,
            ctm = node.transform,
            path = ellipsePath(node.cx, node.cy, rx, ry),
            paint = resolveFill(node.style),
            bounds = Rect(node.cx - rx, node.cy - ry, 2f * rx, 2f * ry),
        )
    }

    /**
     * Returns the effective radius for one ellipse axis per SVG2 §10.4:
     * a negative [value] is invalid and auto-mirrors to [fallback] if
     * [fallback] is positive; if [fallback] is also non-positive, the
     * element must not render — returns `null`.
     */
    private fun mirroredEllipseRadius(value: Float, fallback: Float): Float? =
        if (value < 0f) fallback.takeIf { it > 0f } else value

    private fun projectLine(node: SvgLine): PathLike {
        return PathLike(
            nodeId = node.nodeId,
            ctm = node.transform,
            path = PathData(
                persistentListOf(
                    PathCommand.MoveTo(node.x1, node.y1),
                    PathCommand.LineTo(node.x2, node.y2),
                )
            ),
            paint = resolveFill(node.style),
            bounds = Rect(
                minOf(node.x1, node.x2),
                minOf(node.y1, node.y2),
                kotlin.math.abs(node.x2 - node.x1),
                kotlin.math.abs(node.y2 - node.y1),
            ),
        )
    }

    private fun projectPointChain(
        node: SvgNode,
        points: List<Point>,
        style: Style,
        closed: Boolean,
    ): PathLike? {
        if (points.size < 2) return null
        val commands = buildList {
            add(PathCommand.MoveTo(points[0].x, points[0].y))
            for (i in 1 until points.size) add(PathCommand.LineTo(points[i].x, points[i].y))
            if (closed) add(PathCommand.Close)
        }
        var minX = points[0].x
        var minY = points[0].y
        var maxX = minX
        var maxY = minY
        for (p in points) {
            minX = minOf(minX, p.x); maxX = maxOf(maxX, p.x)
            minY = minOf(minY, p.y); maxY = maxOf(maxY, p.y)
        }
        return PathLike(
            nodeId = node.nodeId,
            ctm = node.transform,
            path = PathData(commands.toPersistentList()),
            paint = resolveFill(style),
            bounds = Rect(minX, minY, maxX - minX, maxY - minY),
        )
    }

    private fun resolveFill(style: Style): Paint = style.fill ?: INITIAL_FILL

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

    /**
     * The standard 4-cubic-Bézier ellipse approximation, with the
     * control distance scaled per-axis by [KAPPA]. Starts at the
     * rightmost point and winds clockwise (+y down).
     */
    private fun ellipsePath(cx: Float, cy: Float, rx: Float, ry: Float): PathData {
        val kx = rx * KAPPA
        val ky = ry * KAPPA
        return PathData(
            persistentListOf(
                PathCommand.MoveTo(cx + rx, cy),
                PathCommand.CubicTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry),
                PathCommand.CubicTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy),
                PathCommand.CubicTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry),
                PathCommand.CubicTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy),
                PathCommand.Close,
            )
        )
    }

    private fun sharpRectPath(x: Float, y: Float, w: Float, h: Float): PathData = PathData(
        persistentListOf(
            PathCommand.MoveTo(x, y),
            PathCommand.LineTo(x + w, y),
            PathCommand.LineTo(x + w, y + h),
            PathCommand.LineTo(x, y + h),
            PathCommand.Close,
        )
    )

    /**
     * Rounded rect outline: clockwise from the end of the top-left
     * corner arc, alternating edge [PathCommand.LineTo]s with
     * quarter-ellipse corner cubics ([KAPPA]-scaled controls).
     */
    private fun roundedRectPath(
        x: Float, y: Float, w: Float, h: Float, rx: Float, ry: Float,
    ): PathData {
        val kx = rx * KAPPA
        val ky = ry * KAPPA
        val right = x + w
        val bottom = y + h
        return PathData(
            persistentListOf(
                PathCommand.MoveTo(x + rx, y),
                PathCommand.LineTo(right - rx, y),
                PathCommand.CubicTo(right - rx + kx, y, right, y + ry - ky, right, y + ry),
                PathCommand.LineTo(right, bottom - ry),
                PathCommand.CubicTo(right, bottom - ry + ky, right - rx + kx, bottom, right - rx, bottom),
                PathCommand.LineTo(x + rx, bottom),
                PathCommand.CubicTo(x + rx - kx, bottom, x, bottom - ry + ky, x, bottom - ry),
                PathCommand.LineTo(x, y + ry),
                PathCommand.CubicTo(x, y + ry - ky, x + rx - kx, y, x + rx, y),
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
