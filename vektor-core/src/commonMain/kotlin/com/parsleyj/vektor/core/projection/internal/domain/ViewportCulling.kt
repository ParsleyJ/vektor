package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.document.path.internal.domain.pathBounds
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.document.style.Style
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The viewport-cull gate (split out of
 * `ProjectGeometry.kt`): decide, from a node's cheap pre-projection bound
 * alone, whether the expensive projection body can be skipped entirely.
 *
 * Lives next to [ProjectionCache] because the two are one mechanism: the
 * SAME bucket rect is both the [ProjectionKey] axis and the intersect operand
 * of the cull test, so the key ⟺ cull-decision mapping is a function (no two
 * raw viewports in one bucket can produce different cull outcomes under the
 * same key). Splitting them would let those two uses drift apart.
 *
 * Stateless and conservative throughout: every case where a cheap bound is
 * unavailable answers "do not cull". Over-projecting an off-screen node costs
 * time; dropping a visible one is a rendering bug.
 */
internal object ViewportCulling {
    /**
     * The cull bucket for a walk over [viewport].
     *
     * `null` (no viewport supplied) → the stable [ViewportBucket.None]
     * sentinel, which keeps the cache key in its pre-culling shape and switches the gate
     * off. A viewport → an outward-rounded [ViewportBucket.Cell] whose rect is
     * a superset of [viewport], so the bucket can only over-include and never
     * wrongly culls a node that is in-viewport.
     *
     * Call this ONCE per walk: the result is both the cache-key axis and the
     * cull operand, and quantising twice would risk them disagreeing.
     */
    internal fun bucketFor(viewport: Rect?): ViewportBucket =
        viewport?.let { ViewportBucket.Cell(rect = quantiseViewport(viewport = it)) } ?: ViewportBucket.None

    /**
     * The viewport-cull decision: `true` when [node]'s mapped bounds fall
     * ENTIRELY outside [bucket] and the node may therefore be skipped before
     * its expensive projection body runs.
     *
     * Maps the node's geometry bound (stroke outset included) by
     * [parentCtm] into bucket space and tests `mapped.intersect(bucket.rect)`;
     * a partial overlap is NOT a cull (the node straddles the edge and stays
     * visible).
     *
     * Containers always return `false` — they have no cheap pre-projection
     * bound; their children self-cull individually. Empty containers under an
     * active viewport are pruned by the dispatcher's `SvgContainer` arm instead.
     *
     * Nodes for which no cheap geometry bound is available (text, images with
     * auto-dimensions, definitional/a11y nodes) also return `false`
     * (conservative: prefer to project a node that might be off-screen over
     * incorrectly dropping a visible node). So do shapes with markers, whose
     * reach is only known once they are projected: see [isMarkedShapeCulled].
     */
    internal fun isCulled(
        node: SvgNode,
        parentCtm: Affine,
        bucket: ViewportBucket.Cell,
    ): Boolean {
        if (node is SvgStylable && node.style.hasMarkers) {
            return false
        }
        val localBound = nodeCullBound(node = node) ?: return false
        return parentCtm.apply(r = localBound).intersect(other = bucket.rect) == null
    }

    /**
     * The decision that [isCulled] leaves open for a shape [node] with markers,
     * made on [drawn], its projection: `true` when the box around the shape and
     * its markers falls ENTIRELY outside [bucket]. A marker with text never
     * culls, because the box of a text is an estimate.
     */
    internal fun isMarkedShapeCulled(
        node: SvgNode,
        drawn: Renderable,
        parentCtm: Affine,
        bucket: ViewportBucket.Cell,
    ): Boolean {
        if (node !is SvgStylable || !node.style.hasMarkers || nodeCullBound(node = node) == null ||
            holdsText(node = drawn)
        ) {
            return false
        }
        return parentCtm.apply(r = drawn.localBounds).intersect(other = bucket.rect) == null
    }
}

/** Whether [node] is or holds a text. */
private fun holdsText(node: Renderable): Boolean =
    when (node) {
        is Container -> node.children.any(predicate = ::holdsText)

        is TextLike -> true

        is PathLike,
        is ImageLike,
        is SlotMarker,
        -> false
    }

/**
 * The coarse grid cell size used by [quantiseViewport] to snap viewports
 * outward into bucket rects. Chosen so a typical document fits in a small
 * handful of buckets (e.g. a 1000-unit-wide viewBox → ≤10 column buckets
 * at cell=100) while still giving fine enough resolution that a large pan
 * (> one cell width) produces a new bucket and recomputes culled nodes.
 * Tunable: override by passing a different value to [quantiseViewport].
 */
private const val VIEWPORT_CELL_SIZE: Float = 100f

/**
 * Quantise a user/viewBox-space [viewport] rect to the coarse, outward-rounded
 * cull bucket that keys the projection cache and operands the cull test.
 * The result is a CONSERVATIVE superset of [viewport]:
 * min edges floored, max edges ceiled to [cell]-sized grid, so small pans land
 * in the same bucket (preserving the incremental-projection win) and a node visible for
 * the real viewport is never wrongly culled (the bucket can only over-include).
 *
 * Outward rounding: floor x/y (expand left/top), ceil right/bottom (expand
 * right/bottom). Result rect always contains the original viewport.
 *
 * A file-level `private fun` (not a local fun, no closed-over mutable state) per
 * house rules.
 */
private fun quantiseViewport(
    viewport: Rect,
    cell: Float = VIEWPORT_CELL_SIZE,
): Rect {
    val x = floor(x = viewport.x / cell) * cell
    val y = floor(x = viewport.y / cell) * cell
    val right = ceil(x = viewport.right / cell) * cell
    val bottom = ceil(x = viewport.bottom / cell) * cell
    return Rect(x = x, y = y, width = right - x, height = bottom - y)
}

/**
 * Compute the local (node-space) cull bound for [node]: the geometry
 * bounding rect outset by stroke-width/2 when the node is stroked.
 * Returns `null` when no conservative bound can be computed cheaply
 * (text, images with auto-dimensions, containers, definitional/a11y
 * nodes) — the caller must NOT cull when `null` is returned.
 *
 * This is the same bound that [ShapeProjection]'s builders compute, so the
 * cull decision is consistent with the eventual [com.parsleyj.vektor.scene.projection.PathLike.bounds]: a node
 * deemed intersecting the viewport here will produce a [com.parsleyj.vektor.scene.projection.PathLike] whose
 * bounds also intersect it.
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun nodeCullBound(node: SvgNode): Rect? =
    when (node) {
        is SvgCircle -> circleCullBound(node = node)

        is SvgRect -> rectCullBound(node = node)

        is SvgEllipse -> ellipseCullBound(node = node)

        is SvgLine -> lineCullBound(node = node)

        is SvgPolygon -> strokedBound(bound = pointsGeometryBound(points = node.points), style = node.style)

        is SvgPolyline -> strokedBound(bound = pointsGeometryBound(points = node.points), style = node.style)

        is SvgPath -> strokedBound(bound = pathBounds(data = node.d), style = node.style)

        is SvgImage -> imageCullBound(node = node)

        // Everything below has no cheap pre-projection bound, so the gate stays
        // conservative and never culls it:
        //  - <text> would need full layout to bound;
        //  - containers (and the definitional <filter>) have no own geometry —
        //    their children self-cull individually;
        //  - <use> is expanded away before projection runs;
        //  - paint servers, <view> and the a11y nodes project to nothing at all,
        //    so culling them would save nothing.
        is SvgText,
        is SvgSvg,
        is SvgG,
        is SvgDefs,
        is SvgSymbol,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgFilter,
        is SvgUse,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgPattern,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> null
    }

/**
 * Cull bound for a `<line>`: the segment's axis-aligned span, outset by the
 * stroke that actually draws it (an unstroked line paints nothing, but the
 * zero-outset bound it yields is still correct and harmless).
 */
private fun lineCullBound(node: SvgLine): Rect =
    outsetBoundForStroke(
        bound =
            Rect(
                x = minOf(a = node.x1, b = node.x2),
                y = minOf(a = node.y1, b = node.y2),
                width = abs(x = node.x2 - node.x1),
                height = abs(x = node.y2 - node.y1),
            ),
        style = node.style,
    )

/**
 * Cull bound for a `<circle>`. Mirrors [ShapeProjection.circle]'s degeneracy
 * guard: a non-positive radius renders nothing, so there is no bound.
 */
private fun circleCullBound(node: SvgCircle): Rect? {
    if (node.r <= 0f) {
        return null
    }
    return outsetBoundForStroke(
        bound = Rect(x = node.cx - node.r, y = node.cy - node.r, width = 2f * node.r, height = 2f * node.r),
        style = node.style,
    )
}

/**
 * Cull bound for a `<rect>`, ignoring corner radii (rounded corners only ever
 * shrink the drawn area, so the sharp rect stays a valid superset). Mirrors
 * [ShapeProjection.rect]'s degeneracy guard on non-positive extents.
 */
private fun rectCullBound(node: SvgRect): Rect? {
    if (node.width <= 0f || node.height <= 0f) {
        return null
    }
    return outsetBoundForStroke(
        bound = Rect(x = node.x, y = node.y, width = node.width, height = node.height),
        style = node.style,
    )
}

/**
 * Cull bound for an `<ellipse>`, applying the same SVG2 §10.4 negative-radius
 * auto-mirroring as [ShapeProjection.ellipse] so the two agree on which
 * ellipses render at all.
 */
private fun ellipseCullBound(node: SvgEllipse): Rect? {
    val rx = ShapeGeometry.mirroredEllipseRadius(value = node.rx, fallback = node.ry)
    val ry = ShapeGeometry.mirroredEllipseRadius(value = node.ry, fallback = node.rx)
    if (rx == null || ry == null || rx <= 0f || ry <= 0f) {
        return null
    }
    return outsetBoundForStroke(
        bound = Rect(x = node.cx - rx, y = node.cy - ry, width = 2f * rx, height = 2f * ry),
        style = node.style,
    )
}

/**
 * Cull bound for an `<image>`. Only culls when BOTH dimensions are declared:
 * an auto-sized image's extent depends on the resolved source's intrinsic
 * size, which the cull gate deliberately does not resolve — conservative,
 * don't cull.
 */
private fun imageCullBound(node: SvgImage): Rect? {
    val w = node.width ?: return null
    val h = node.height ?: return null
    return Rect(x = node.x, y = node.y, width = w, height = h)
}

/**
 * [outsetBoundForStroke] lifted over a nullable [bound]: a shape whose
 * geometry bound could not be computed (empty point chain, empty path) has no
 * cull bound either.
 */
private fun strokedBound(
    bound: Rect?,
    style: Style,
): Rect? = bound?.let { outsetBoundForStroke(bound = it, style = style) }

/**
 * Apply stroke-width outset to [bound] when [style] has a visible stroke,
 * replicating the outset in [ShapeProjection]'s leaf assembler so the cull
 * bound is consistent with the final [com.parsleyj.vektor.scene.projection.PathLike.bounds].
 *
 * Derives the half-width from [effectiveStrokeWidth], the single owner of
 * "does this stroke paint, and how wide" — a stroke that paints nothing
 * yields `0f` and leaves [bound] unchanged.
 *
 * A file-level `private fun` per house rules.
 */
private fun outsetBoundForStroke(
    bound: Rect,
    style: Style,
): Rect {
    val halfWidth = effectiveStrokeWidth(style = style) / 2f
    return if (halfWidth <= 0f) {
        bound
    } else {
        ShapeGeometry.outset(rect = bound, d = halfWidth)
    }
}
