package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.paint.ResolvedStroke
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.document.path.internal.domain.pathTightBounds
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.document.projection.internal.domain.pivotedCtm
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.Visibility
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import com.parsleyj.vektor.document.style.internal.domain.resolved
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs

internal class ProjectedLeaf<T : Renderable>(
    internal val node: T,
    internal val clipMask: MaskSpec?,
)

/**
 * Geometry lowering for the six path-shaped basic shapes — `circle`, `rect`,
 * `ellipse`, `line`, `polygon`/`polyline`, `path` — into one [PathLike] each
 * (split from `ProjectGeometry.kt`).
 *
 * A stateless collaborator of `BasicShapesProjectGeometry`: everything it
 * needs about the walk arrives in the [ProjectionScope], and the only way it
 * re-enters the walk is via [ClipProjection.project], which itself re-enters
 * through [ProjectionScope.lower]. It never sees the projection memo, the slot
 * gate, or the effect wraps.
 *
 * Every shape funnels through the private [pathLike] assembler, which is where
 * paint resolution, the element-opacity rule and the stroke outset live —
 * `<image>` and `<text>` do NOT (they derive bounds differently and have their
 * own clip handling), which is why they live in [ImageProjection] and the
 * file-level `projectText` in `ProjectGeometry.kt` instead.
 *
 * Geometry guards live here, not in the parser: the spec treats negative/zero
 * dimensions as "error, element not rendered", and the mutation API can
 * introduce such values after parsing — so the projection is the only safe
 * gate. Degenerate shapes project to `null` (no [PathLike] emitted). Lines are
 * *not* degenerate: they have zero fillable area but carry geometry for
 * stroking.
 */
internal object ShapeProjection {
    /** Project a `<circle>`; a non-positive radius renders nothing. */
    internal fun circle(
        node: SvgCircle,
        scope: ProjectionScope,
    ): ProjectedLeaf<PathLike>? {
        if (node.r <= 0f) {
            return null
        }
        return pathLike(
            node = node,
            style = node.style,
            path = ShapeGeometry.ellipsePath(cx = node.cx, cy = node.cy, rx = node.r, ry = node.r),
            bounds = Rect(x = node.cx - node.r, y = node.cy - node.r, width = 2f * node.r, height = 2f * node.r),
            scope = scope,
        )
    }

    /**
     * Project a `<rect>`; non-positive width or height renders nothing.
     *
     * Corner radii: negative values are invalid → treated as auto; auto mirrors
     * the other radius; both auto → sharp. Effective radii clamp to half the
     * rect's extent (SVG2 geometry rules).
     */
    internal fun rect(
        node: SvgRect,
        scope: ProjectionScope,
    ): ProjectedLeaf<PathLike>? {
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
        val rx = minOf(a = rxIn ?: ryIn ?: 0f, b = node.width / 2f)
        val ry = minOf(a = ryIn ?: rxIn ?: 0f, b = node.height / 2f)
        val path =
            if (rx <= 0f || ry <= 0f) {
                ShapeGeometry.sharpRectPath(x = node.x, y = node.y, w = node.width, h = node.height)
            } else {
                ShapeGeometry.roundedRectPath(
                    rect = Rect(x = node.x, y = node.y, width = node.width, height = node.height),
                    rx = rx,
                    ry = ry,
                )
            }
        return pathLike(
            node = node,
            style = node.style,
            path = path,
            bounds = Rect(x = node.x, y = node.y, width = node.width, height = node.height),
            scope = scope,
        )
    }

    /**
     * Project an `<ellipse>`.
     *
     * SVG2 §10.4 negative-radius auto-mirroring: a negative radius is
     * invalid; when one is negative and the other is positive, the
     * negative takes the other's value (producing a circle). When both
     * are negative, or when either effective radius is zero, nothing
     * is rendered.
     */
    internal fun ellipse(
        node: SvgEllipse,
        scope: ProjectionScope,
    ): ProjectedLeaf<PathLike>? {
        val rx = ShapeGeometry.mirroredEllipseRadius(value = node.rx, fallback = node.ry) ?: return null
        val ry = ShapeGeometry.mirroredEllipseRadius(value = node.ry, fallback = node.rx) ?: return null
        if (rx <= 0f || ry <= 0f) {
            return null
        }
        return pathLike(
            node = node,
            style = node.style,
            path = ShapeGeometry.ellipsePath(cx = node.cx, cy = node.cy, rx = rx, ry = ry),
            bounds = Rect(x = node.cx - rx, y = node.cy - ry, width = 2f * rx, height = 2f * ry),
            scope = scope,
        )
    }

    /**
     * Project a `<line>` as a two-command path. Never degenerate: a
     * zero-length line still carries geometry for stroking (round/square
     * caps paint a dot).
     */
    internal fun line(
        node: SvgLine,
        scope: ProjectionScope,
    ): ProjectedLeaf<PathLike>? =
        pathLike(
            node = node,
            style = node.style,
            path =
                PathData(
                    commands =
                        persistentListOf(
                            PathCommand.MoveTo(x = node.x1, y = node.y1),
                            PathCommand.LineTo(x = node.x2, y = node.y2),
                        ),
                ),
            bounds =
                Rect(
                    x = minOf(a = node.x1, b = node.x2),
                    y = minOf(a = node.y1, b = node.y2),
                    width = abs(x = node.x2 - node.x1),
                    height = abs(x = node.y2 - node.y1),
                ),
            scope = scope,
        )

    /**
     * Project a `<path>`: [SvgPath.d] passes through by REFERENCE (the
     * renderer's translation cache keys on it); bounds come from
     * [pathTightBounds] (tight extrema — see its contract). A path with no
     * geometry projects to nothing.
     */
    internal fun path(
        node: SvgPath,
        scope: ProjectionScope,
    ): ProjectedLeaf<PathLike>? {
        val bounds = pathTightBounds(data = node.d) ?: return null
        return pathLike(
            node = node,
            style = node.style,
            path = node.d,
            bounds = bounds,
            scope = scope,
        )
    }

    /**
     * Project a `<polygon>` ([closed] `true`) or `<polyline>` ([closed]
     * `false`) from its [points] chain. Fewer than two points renders nothing.
     */
    internal fun pointChain(
        node: SvgNode,
        points: List<Point>,
        style: Style,
        closed: Boolean,
        scope: ProjectionScope,
    ): ProjectedLeaf<PathLike>? {
        if (points.size < 2) {
            return null
        }
        val commands =
            buildList {
                add(element = PathCommand.MoveTo(x = points[0].x, y = points[0].y))
                for (i in 1 until points.size) {
                    add(element = PathCommand.LineTo(x = points[i].x, y = points[i].y))
                }
                if (closed) {
                    add(element = PathCommand.Close)
                }
            }
        // pointsGeometryBound is non-null here: points.size ≥ 2 ensures the list is non-empty.
        val bounds =
            checkNotNull(
                value = pointsGeometryBound(points = points),
            ) { "pointsGeometryBound returned null for non-empty list" }
        return pathLike(
            node = node,
            style = style,
            path = PathData(commands = commands.toPersistentList()),
            bounds = bounds,
            scope = scope,
        )
    }

    /**
     * Assembles a [PathLike] for [node] from the pre-computed [path] and
     * geometry-only [bounds] (no stroke outset yet).
     *
     * Delegates fill/stroke resolution to [PaintProjection.projectFill] and
     * [PaintProjection.projectStroke] (whose alphas exclude element `opacity`),
     * then applies the hybrid element-opacity rule:
     * - at most one of fill/stroke paints → element opacity folds into
     *   that paint's alpha exactly; [PathLike.opacity] stays `1` (no
     *   layer cost for the common case);
     * - both paint and `opacity < 1` → paint alphas stay unmultiplied
     *   and [PathLike.opacity] carries the compositing alpha for the
     *   renderer's `saveLayer` (the stroke must cover the fill edge,
     *   not blend against it);
     * - a `filter` reference forces the carry regardless of paint count:
     *   element opacity is GROUP alpha and multiplies the
     *   FILTERED result, so it must not contaminate the paint alphas the
     *   filter reads as SourceGraphic — `EffectWrapping` then hoists
     *   [PathLike.opacity] onto the effect wrapper for the render seam;
     * - markers force the carry too: element opacity covers them together with
     *   the shape, so `EffectWrapping` moves it onto the group of both.
     *
     * When a stroke is present, [bounds] is outset (via
     * [ShapeGeometry.strokeBounds]) by `stroke.width / 2` so the returned
     * [PathLike.bounds] already accounts for stroke width.
     */
    private fun pathLike(
        node: SvgNode,
        style: Style,
        path: PathData,
        bounds: Rect,
        scope: ProjectionScope,
    ): ProjectedLeaf<PathLike>? {
        // Clip resolves against the GEOMETRY bounds (pre-stroke-outset):
        // the object bounding box per spec excludes stroke width.
        // Pass the element's effective stroke width so StrokeBox can outset
        // the reference box by half-stroke.
        val resolved = style.resolved()
        val clip =
            ClipProjection.project(
                scope = scope,
                clipPath = style.clipPath,
                targetBounds = bounds,
                strokeWidth = effectiveStrokeWidth(style = style),
                fontSize = resolved.fontSize,
            )
        if (clip == ClipProjection.ClipResolution.Hidden) {
            return null
        }
        val elementOpacity = shapeOpacity(opacity = resolved.opacity, mode = scope.mode)
        val fill = shapeFill(style = style, bounds = bounds, scope = scope)
        val stroke = shapeStroke(style = style, bounds = bounds, scope = scope)
        val fillPaints = hasFillPaint(fill = fill)
        val composite =
            elementOpacity < 1f && (style.filter != null || style.hasMarkers || (fillPaints && stroke != null))
        val shape =
            PathLike(
                nodeId = node.nodeId,
                ctm = pivotedCtm(style = style, nodeTransform = node.transform, viewport = scope.viewport),
                path = path,
                fill =
                    if (composite) {
                        fill
                    } else {
                        PaintProjection.scaleAlpha(paint = fill, factor = elementOpacity)
                    },
                fillRule = shapeFillRule(style = resolved, mode = scope.mode),
                stroke =
                    if (composite) {
                        stroke
                    } else {
                        stroke?.let { PaintProjection.scaleAlpha(stroke = it, factor = elementOpacity) }
                    },
                bounds =
                    if (stroke != null) {
                        ShapeGeometry.strokeBounds(
                            path = path,
                            geometryBounds = bounds,
                            width = stroke.width,
                            lineJoin = stroke.lineJoin,
                            miterLimit = stroke.miterLimit,
                        )
                    } else {
                        bounds
                    },
                opacity =
                    if (composite) {
                        elementOpacity
                    } else {
                        1f
                    },
                clip = clip.definition,
                visible = resolved.visibility == Visibility.Visible,
                paintOrder = resolved.paintOrder,
                blendMode = resolved.mixBlendMode,
            )
        return ProjectedLeaf(node = shape, clipMask = clip.mask)
    }

    private fun hasFillPaint(fill: ResolvedPaint): Boolean =
        when (fill) {
            ResolvedPaint.None -> false

            is ResolvedPaint.Solid,
            is ResolvedPaint.Linear,
            is ResolvedPaint.Radial,
            is ResolvedPaint.Pattern,
            -> true
        }
}

private fun shapeOpacity(
    opacity: Float,
    mode: ProjectionMode,
): Float =
    if (mode == ProjectionMode.ClipSilhouette) {
        1f
    } else {
        opacity
    }

private fun shapeFillRule(
    style: ResolvedStyle,
    mode: ProjectionMode,
): FillRule =
    if (mode == ProjectionMode.ClipSilhouette) {
        style.clipRule
    } else {
        style.fillRule
    }

private fun shapeFill(
    style: Style,
    bounds: Rect,
    scope: ProjectionScope,
): ResolvedPaint =
    if (scope.mode == ProjectionMode.ClipSilhouette) {
        SILHOUETTE_FILL
    } else {
        PaintProjection.projectFill(
            style = style,
            doc = scope.doc,
            bounds = bounds,
            onIssue = scope.onIssue,
            visited = scope.visited,
            viewportMemo = scope.ctx.viewportLookup,
        )
    }

private fun shapeStroke(
    style: Style,
    bounds: Rect,
    scope: ProjectionScope,
): ResolvedStroke? =
    if (scope.mode == ProjectionMode.ClipSilhouette) {
        null
    } else {
        PaintProjection.projectStroke(
            style = style,
            doc = scope.doc,
            bounds = bounds,
            onIssue = scope.onIssue,
            visited = scope.visited,
            parentCtm = scope.parentCtm,
            viewportMemo = scope.ctx.viewportLookup,
        )
    }

/**
 * The effective stroke width of [style] — the width that actually paints.
 *
 * Returns `stroke-width` when the element has a visible stroke (Solid,
 * CurrentColor, or Ref); returns `0f` when the stroke paints nothing, so
 * neither the clip reference box (`StrokeBox`) nor the viewport cull bound
 * outsets an un-stroked element.
 *
 * Un-substituted context paints (`context-fill` / `context-stroke` outside a
 * marker) resolve to no paint and therefore to zero width.
 *
 * A file-level `internal fun` (not a local fun) per house rules; shared with
 * `ViewportCulling`, whose cull bound must agree with [PathLike.bounds].
 */
internal fun effectiveStrokeWidth(style: Style): Float {
    val stroke = style.stroke ?: SvgInitialValues.STROKE
    return when (stroke) {
        Paint.None,
        Paint.ContextFill,
        Paint.ContextStroke,
        -> 0f

        is Paint.Solid,
        Paint.CurrentColor,
        is Paint.Ref,
        -> style.strokeWidth ?: SvgInitialValues.STROKE_WIDTH
    }
}

/**
 * Compute the axis-aligned bounding rect of a [Point] list (for polygon /
 * polyline geometry and cull bounds). Returns `null` when [points] is empty.
 *
 * A file-level `internal fun` per house rules; no closure over mutable vars.
 */
internal fun pointsGeometryBound(points: List<Point>): Rect? {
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
    return Rect(x = minX, y = minY, width = maxX - minX, height = maxY - minY)
}
