package com.parsleyj.vektor.core.paint.internal.domain

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.PatternContentUnits
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.core.path.internal.domain.pathBounds
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.withCtm
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.resolved
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs

/**
 * Projects a `<pattern>`'s tile template into [Renderable]s, applying the
 * [contentUnits] coordinate mapping to each result and threading [visited]
 * so nested pattern fills on tile children resolve under the cycle guard.
 *
 * Nodes that are definitional, degenerate, or non-renderable produce no
 * output (equivalent to `projectNode` returning `null`).
 */
internal fun projectTileChildren(
    tile: List<SvgNode>,
    contentUnits: PatternContentUnits,
    hostBounds: Rect,
    doc: SvgDocument,
    onIssue: IssueSink,
    visited: Set<String>,
): List<Renderable> {
    // patternContentUnits=objectBoundingBox: child coordinates are in OBB
    // fractions (0..1 spans the bbox width/height).  We scale those fractions
    // to pixel positions in the offscreen tile bitmap, which is sized as
    // `tileRect.w × scaleX` × `tileRect.h × scaleY` (where scaleX/scaleY are
    // the column magnitudes of the OBB transform).  For the default
    // patternUnits=objectBoundingBox that simplifies to
    // `scale(bounds.width, bounds.height)`.  The translate component of the
    // full OBB mapping (`translate(bx,by)*scale(bw,bh)`) is intentionally
    // OMITTED here: the bitmap is a local tile coordinate system with its
    // origin at (0,0); the absolute bbox translation is already encoded in
    // `ResolvedPaint.Pattern.transform` and consumed by the `localMatrix` in
    // PatternBrush.  Including the translate here causes a double-mapping —
    // children end up placed at `(bx,by)` in the bitmap instead of `(0,0)`,
    // which is outside a `tileRect.w × scaleX`-pixel bitmap for typical bbox
    // positions, clipping all content off-screen.
    val contentCtm =
        when (contentUnits) {
            PatternContentUnits.OBJECT_BOUNDING_BOX -> {
                Affine.scale(hostBounds.width, hostBounds.height)
            }

            PatternContentUnits.USER_SPACE_ON_USE -> {
                Affine.identity()
            }
        }
    val projected = tile.mapNotNull { child -> projectTileChild(child, doc, onIssue, visited) }
    return if (contentCtm == Affine.identity()) {
        projected
    } else {
        projected.map { r -> r.withCtm(contentCtm * r.ctm) }
    }
}

/**
 * Project a single tile child [SvgNode] into a [Renderable], or `null` for
 * definitional / degenerate / non-renderable nodes.
 */
private fun projectTileChild(
    node: SvgNode,
    doc: SvgDocument,
    onIssue: IssueSink,
    visited: Set<String>,
): Renderable? =
    when (node) {
        is SvgStylable if node.style.display == Display.None -> {
            null
        }

        is SvgRect -> {
            projectTileRect(node, doc, onIssue, visited)
        }

        is SvgCircle -> {
            projectTileCircle(node, doc, onIssue, visited)
        }

        is SvgEllipse -> {
            projectTileEllipse(node, doc, onIssue, visited)
        }

        is SvgLine -> {
            projectTileLine(node, doc, onIssue, visited)
        }

        is SvgPolygon -> {
            projectTilePointChain(node, node.points, node.style, closed = true, doc, onIssue, visited)
        }

        is SvgPolyline -> {
            projectTilePointChain(node, node.points, node.style, closed = false, doc, onIssue, visited)
        }

        is SvgPath -> {
            projectTilePath(node, doc, onIssue, visited)
        }

        is SvgSvg -> {
            val children = node.children.mapNotNull { c -> projectTileChild(c, doc, onIssue, visited) }
            buildTileContainer(node, children)
        }

        is SvgG -> {
            val children = node.children.mapNotNull { c -> projectTileChild(c, doc, onIssue, visited) }
            buildTileContainer(node, children)
        }

        is SvgImage -> {
            projectTileImage(node)
        }

        // Definitional containers, filters, gradients, patterns, a11y — emit nothing.
        // SvgUse stays null: by projection time ExpandUses has already replaced tile
        // <use> with inlined shapes; a residual SvgUse is an intentionally-dropped
        // unresolved or cyclic reference.
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgDefs,
        is SvgSymbol,
        is SvgFilter,
        is SvgUse,
        is SvgText,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgPattern,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> {
            null
        }
    }

private fun projectTileRect(
    node: SvgRect,
    doc: SvgDocument,
    onIssue: IssueSink,
    visited: Set<String>,
): PathLike? {
    if (node.width <= 0f || node.height <= 0f) {
        return null
    }
    val rxIn =
        node.rx?.let {
            if (it >= 0f) {
                it
            } else {
                null
            }
        }
    val ryIn =
        node.ry?.let {
            if (it >= 0f) {
                it
            } else {
                null
            }
        }
    val rx = minOf(rxIn ?: ryIn ?: 0f, node.width / 2f)
    val ry = minOf(ryIn ?: rxIn ?: 0f, node.height / 2f)
    val path =
        if (rx <= 0f || ry <= 0f) {
            ShapeGeometry.sharpRectPath(node.x, node.y, node.width, node.height)
        } else {
            ShapeGeometry.roundedRectPath(Rect(node.x, node.y, node.width, node.height), rx, ry)
        }
    return tilePath(node, node.style, path, Rect(node.x, node.y, node.width, node.height), doc, onIssue, visited)
}

private fun projectTileCircle(
    node: SvgCircle,
    doc: SvgDocument,
    onIssue: IssueSink,
    visited: Set<String>,
): PathLike? {
    if (node.r <= 0f) {
        return null
    }
    return tilePath(
        node,
        node.style,
        ShapeGeometry.ellipsePath(node.cx, node.cy, node.r, node.r),
        Rect(node.cx - node.r, node.cy - node.r, 2f * node.r, 2f * node.r),
        doc,
        onIssue,
        visited,
    )
}

private fun projectTileEllipse(
    node: SvgEllipse,
    doc: SvgDocument,
    onIssue: IssueSink,
    visited: Set<String>,
): PathLike? {
    val rx = ShapeGeometry.mirroredEllipseRadius(node.rx, fallback = node.ry) ?: return null
    val ry = ShapeGeometry.mirroredEllipseRadius(node.ry, fallback = node.rx) ?: return null
    if (rx <= 0f || ry <= 0f) {
        return null
    }
    return tilePath(
        node,
        node.style,
        ShapeGeometry.ellipsePath(node.cx, node.cy, rx, ry),
        Rect(node.cx - rx, node.cy - ry, 2f * rx, 2f * ry),
        doc,
        onIssue,
        visited,
    )
}

private fun projectTileLine(
    node: SvgLine,
    doc: SvgDocument,
    onIssue: IssueSink,
    visited: Set<String>,
): PathLike =
    tilePath(
        node,
        node.style,
        PathData(
            persistentListOf(
                PathCommand.MoveTo(node.x1, node.y1),
                PathCommand.LineTo(node.x2, node.y2),
            ),
        ),
        Rect(
            minOf(node.x1, node.x2),
            minOf(node.y1, node.y2),
            abs(node.x2 - node.x1),
            abs(node.y2 - node.y1),
        ),
        doc,
        onIssue,
        visited,
    )

private fun projectTilePointChain(
    node: SvgNode,
    points: List<Point>,
    style: Style,
    closed: Boolean,
    doc: SvgDocument,
    onIssue: IssueSink,
    visited: Set<String>,
): PathLike? {
    if (points.size < 2) {
        return null
    }
    val commands =
        buildList {
            add(PathCommand.MoveTo(points[0].x, points[0].y))
            for (i in 1 until points.size) {
                add(PathCommand.LineTo(points[i].x, points[i].y))
            }
            if (closed) {
                add(PathCommand.Close)
            }
        }
    val bounds = tilePointsBound(points) ?: return null
    return tilePath(node, style, PathData(commands.toPersistentList()), bounds, doc, onIssue, visited)
}

private fun projectTilePath(
    node: SvgPath,
    doc: SvgDocument,
    onIssue: IssueSink,
    visited: Set<String>,
): PathLike? {
    val bounds = pathBounds(node.d) ?: Rect(0f, 0f, 0f, 0f)
    return tilePath(node, node.style, node.d, bounds, doc, onIssue, visited)
}

/**
 * Build a [PathLike] for a tile child, resolving fill/stroke via [PaintProjection]
 * with [visited] threaded for cycle detection.
 */
private fun tilePath(
    node: SvgNode,
    style: Style,
    path: PathData,
    bounds: Rect,
    doc: SvgDocument,
    onIssue: IssueSink,
    visited: Set<String>,
): PathLike {
    val resolved = style.resolved()
    val elementOpacity = resolved.opacity
    val fill = PaintProjection.projectFill(style, doc, bounds, onIssue, visited)
    val stroke = PaintProjection.projectStroke(style, doc, bounds, onIssue, visited)
    val fillPaints =
        when (fill) {
            ResolvedPaint.None -> false

            is ResolvedPaint.Solid,
            is ResolvedPaint.Linear,
            is ResolvedPaint.Radial,
            is ResolvedPaint.Pattern,
            -> true
        }
    val composite = elementOpacity < 1f && fillPaints && stroke != null
    val finalBounds =
        if (stroke != null) {
            ShapeGeometry.strokeBounds(path, bounds, stroke.width, stroke.lineJoin, stroke.miterLimit)
        } else {
            bounds
        }
    return PathLike(
        nodeId = node.nodeId,
        ctm = node.transform,
        path = path,
        fill =
            if (composite) {
                fill
            } else {
                PaintProjection.scaleAlpha(fill, elementOpacity)
            },
        fillRule = resolved.fillRule,
        stroke =
            if (composite) {
                stroke
            } else {
                stroke?.let { PaintProjection.scaleAlpha(it, elementOpacity) }
            },
        bounds = finalBounds,
        opacity =
            if (composite) {
                elementOpacity
            } else {
                1f
            },
    )
}

/** Build a [Container] Renderable for a tile container node with already-projected [children]. */
private fun buildTileContainer(
    node: SvgContainer,
    children: List<Renderable>,
): Container? {
    if (children.isEmpty()) {
        return null
    }
    val childBounds = unionMappedChildBounds(children)
    val opacity = node.style.resolved().opacity
    return Container(
        nodeId = node.nodeId,
        ctm = node.transform,
        children = children.toPersistentList(),
        bounds = childBounds,
        opacity = opacity,
    )
}

/** Union of mapped child bounds for a Container. */
private fun unionMappedChildBounds(children: List<Renderable>): Rect =
    children
        .map { it.ctm.apply(it.localBounds) }
        .filterNot { it.isEmpty }
        .reduceOrNull(Rect::union)
        ?: Rect(0f, 0f, 0f, 0f)

/**
 * Project a tile [SvgImage] node into an [ImageLike].
 *
 * Intentional partial mirror of `ImageProjection.image`
 * (`core.projection.internal.domain`): uses the
 * node's own [SvgImage.transform] directly as [ImageLike.ctm] (tile
 * children live in tile-local space). Sizing follows SVG2 default sizing:
 * a single `auto` dimension derives from the declared one through the
 * intrinsic aspect ratio; both `auto` → the intrinsic size. An unresolved
 * source with declared dims is emitted (lenient-runtime: bounds reserved,
 * renderer paints nothing). An unresolved source with `auto` dims returns
 * `null` (nothing to reserve).
 *
 * **Gotcha:** clip, visibility, and `transform-origin` pivot are deliberately
 * omitted. The tile container layer (`<g>`/`<svg>` wrappers via
 * [buildTileContainer]) and the [projectTileChildren] content-units scaling
 * handle those concerns for the tile as a whole; applying them here would
 * double-apply. Element opacity, however, is applied directly here (mirroring
 * [buildTileContainer]) because a bare tile image has no composite stroke/fill
 * split that would require the container to own it.
 */
private fun projectTileImage(node: SvgImage): ImageLike? {
    val intrinsic: Pair<Float, Float>? =
        when (val ref = node.href) {
            is ImageRef.Resolved -> ref.width.toFloat() to ref.height.toFloat()
            is ImageRef.Unresolved -> null
        }
    val width =
        node.width ?: intrinsic?.let { size ->
            val iw = size.first
            val ih = size.second
            node.height?.let { h ->
                if (ih > 0f) {
                    h * iw / ih
                } else {
                    iw
                }
            } ?: iw
        }
    val height =
        node.height ?: intrinsic?.let { size ->
            val iw = size.first
            val ih = size.second
            node.width?.let { w ->
                if (iw > 0f) {
                    w * ih / iw
                } else {
                    ih
                }
            } ?: ih
        }
    if (width == null || height == null) {
        return null
    }
    if (width <= 0f || height <= 0f) {
        return null
    }
    val dst = Rect(node.x, node.y, width, height)
    return ImageLike(
        nodeId = node.nodeId,
        ctm = node.transform,
        source = node.href,
        dst = dst,
        fit = node.preserveAspectRatio,
        opacity = node.style.resolved().opacity,
    )
}

/** Axis-aligned bounding rect of a [Point] list; null when list is empty. */
private fun tilePointsBound(points: List<Point>): Rect? {
    if (points.isEmpty()) {
        return null
    }
    var minX = points[0].x
    var minY = points[0].y
    var maxX = minX
    var maxY = minY
    for (p in points) {
        if (p.x < minX) {
            minX = p.x
        }
        if (p.x > maxX) {
            maxX = p.x
        }
        if (p.y < minY) {
            minY = p.y
        }
        if (p.y > maxY) {
            maxY = p.y
        }
    }
    return Rect(minX, minY, maxX - minX, maxY - minY)
}
