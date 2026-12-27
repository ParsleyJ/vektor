package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.paint.internal.domain.DEFAULT_FONT_SIZE
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.core.projection.ClipChild
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.ClipEdge
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.ClipValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.GeometryBox
import com.parsleyj.vektor.core.style.ShapeRadius
import com.parsleyj.vektor.core.style.internal.domain.SvgInitialValues
import com.parsleyj.vektor.core.style.internal.domain.clipPathProp
import com.parsleyj.vektor.core.style.internal.domain.resolved
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * `clip-path` reference resolution. A stateless collaborator of
 * `BasicShapesProjectGeometry` (the projection-stage contract owner) that
 * re-enters the walk only through [ProjectionScope.lower] — never on the
 * class or the slot gate.
 */
internal object ClipProjection {
    /** Outcome of resolving an element's `clip-path` reference. */
    internal sealed interface ClipResolution {
        /** No clip applies (unset, `none`, or a lenient missing id). */
        public data object None : ClipResolution

        /** Clip to [definition]. */
        public data class Clipped(
            val definition: ClipDefinition,
        ) : ClipResolution

        /**
         * The clip region is empty (an empty `<clipPath>`): the element renders
         * NOTHING. (Reference cycles do NOT land here — they are leniently
         * ignored, per the resvg oracle.)
         */
        public data object Hidden : ClipResolution
    }

    /**
     * Resolve [clipPath] against [doc]'s clipPath index into a [ClipResolution]
     * relative to the clipped element's geometry-only [targetBounds] (used by
     * OBJECT_BOUNDING_BOX units).
     *
     * Dispatches on the [ClipPathValue] form:
     * - `null` (none/unset) → [ClipResolution.None];
     * - [ClipPathValue.Ref] → the `url(#id)` resolution;
     * - [ClipPathValue.Shape] → [resolveBasicShape] synthesises the clip
     *   region from the CSS `<basic-shape>` geometry.
     *
     * For the [ClipPathValue.Ref] form: clip children are lowered through
     * [lower] with [visited] extended by the ref id (added BEFORE the children
     * are lowered, so it guards the cycle): a child's own `clip-path` lands on
     * its PathLike.clip and becomes [ClipChild.intersect] (its
     * OBJECT_BOUNDING_BOX, if any, resolves against the CHILD's bounds — the
     * child is the referencing element). The `<clipPath>` element's own
     * `clip-path` chains as [ClipDefinition.intersect] against [targetBounds].
     *
     * Lenient corners (both pinned by resvg's masking fixtures): a missing id
     * resolves to [ClipResolution.None], and a reference CYCLE is ignored at the
     * repeating edge (the [visited] set still guarantees termination).
     */
    internal fun project(
        scope: ProjectionScope,
        clipPath: ClipPathValue?,
        targetBounds: Rect,
        strokeWidth: Float = 0f,
        fontSize: Float = DEFAULT_FONT_SIZE,
    ): ClipResolution = resolveWithVisited(scope, clipPath, targetBounds, scope.visited, strokeWidth, fontSize)

    /**
     * Synthesise a [ClipDefinition] from the deprecated `clip="rect(...)"`
     * property ([clip]) against the element's [refBounds] (the nearest
     * viewport's bounds, which `auto` edges and `%` lengths resolve
     * against).
     *
     * Returns `null` when no rectangular clip applies: `clip` unset
     * ([clip] == `null`) or the `auto` keyword ([ClipValue.Auto]).
     * A [ClipValue.Rect] always produces a single-child [ClipDefinition]
     * regardless of whether edges are `auto` (each `auto` edge collapses to
     * the matching [refBounds] edge).
     */
    internal fun projectDeprecatedClip(
        clip: ClipValue?,
        refBounds: Rect,
        fontSize: Float = DEFAULT_FONT_SIZE,
    ): ClipDefinition? {
        if (clip == null) {
            return null
        }
        return when (clip) {
            ClipValue.Auto -> null
            is ClipValue.Rect -> resolveRectClip(clip, refBounds, fontSize)
        }
    }

    /**
     * The actual recursive resolver, threading an explicit [visited] set
     * rather than re-reading [ProjectionScope.visited] on every call: the
     * `ownIntersect` self-recursion below extends [visited] with the ref id
     * BEFORE recursing, and re-reading `scope.visited` there would silently
     * drop that extension, regressing the clipPath-on-clipPath cycle guard
     */
    private fun resolveWithVisited(
        scope: ProjectionScope,
        clipPath: ClipPathValue?,
        targetBounds: Rect,
        visited: Set<String>,
        strokeWidth: Float = 0f,
        fontSize: Float = DEFAULT_FONT_SIZE,
    ): ClipResolution {
        val doc = scope.doc
        val refId =
            when (clipPath) {
                null -> {
                    return ClipResolution.None
                }

                is ClipPathValue.Shape -> {
                    return resolveBasicShape(clipPath, targetBounds, scope.viewport, strokeWidth, fontSize)
                }

                is ClipPathValue.Ref -> {
                    clipPath.id
                }
            }
        // A cyclic reference is IGNORED (as if this clip-path were
        // absent), matching resvg's masking/clipPath/recursive* oracle —
        // NOT the spec's render-nothing error semantics.
        if (refId in visited) {
            return ClipResolution.None
        }
        // Resolve through the typed clipPath accessor; a reference to a
        // node that is not a <clipPath> (or a missing id) is
        // lenient-ignored as ClipResolution.None, with a warning.
        val clipNode = doc.clipPathById(refId)
        if (clipNode == null) {
            scope.onIssue.reportMissing(clipPathProp, refId)
            return ClipResolution.None
        }
        val nextVisited = visited + refId
        val unitsCtm =
            when (clipNode.clipPathUnits) {
                ClipPathUnits.USER_SPACE_ON_USE -> {
                    Affine.identity()
                }

                ClipPathUnits.OBJECT_BOUNDING_BOX -> {
                    Affine.translate(targetBounds.x, targetBounds.y) *
                        Affine.scale(targetBounds.width, targetBounds.height)
                }
            }
        // The clipPath's transform applies in USER space, OUTSIDE the
        // units mapping (transform ∘ units ∘ childCtm) — pinned by the
        // transform-on-clipPath fixture, whose translate would otherwise
        // be read in bounding-box fractions.
        val baseCtm = clipNode.transform * unitsCtm
        val children = mutableListOf<ClipChild>()
        val content = scope.inside(doc.viewportAround(clipNode.nodeId))
        for (child in clipNode.children.map { it.withoutCopyGroup(content.viewport) }) {
            when (val lowered = content.lower(child, nextVisited, ProjectionMode.ClipSilhouette)) {
                is PathLike -> {
                    children +=
                        ClipChild(
                            path = lowered.path,
                            ctm = baseCtm * lowered.ctm,
                            fillRule = clipRuleOf(child),
                            intersect = lowered.clip,
                        )
                }

                // Only shapes clip: containers, images and text are skipped
                // with a warning. A slot-matched clip child is ignored without
                // one: a composable cannot contribute clip geometry.
                is Container,
                is ImageLike,
                is TextLike,
                is SlotMarker,
                -> {
                    reportSkippedClipChild(child, lowered, refId, scope)
                }

                null -> {
                    Unit
                }
            }
        }
        if (children.isEmpty()) {
            return ClipResolution.Hidden
        }
        val ownIntersect =
            when (val r = resolveWithVisited(scope, clipNode.style.clipPath, targetBounds, nextVisited, fontSize = fontSize)) {
                ClipResolution.None -> null
                is ClipResolution.Clipped -> r.definition
                ClipResolution.Hidden -> return ClipResolution.Hidden
            }
        return ClipResolution.Clipped(ClipDefinition(children.toPersistentList(), ownIntersect))
    }

    /**
     * Synthesise a [ClipResolution.Clipped] from a CSS `<basic-shape>` clip-path
     * (the [ClipPathValue.Shape] arm of [project]).
     *
     * Resolution steps:
     * 1. Determine the reference box from [clipPathValue.referenceBox]:
     *    - FillBox → [targetBounds] (geometry-only, no stroke).
     *    - BorderBox / StrokeBox → [targetBounds] outset by [strokeWidth]/2.
     *    - ViewBox → the size of the [viewport] around the element, from 0,0, or [targetBounds] without one.
     * 2. Synthesise [PathData] from the [BasicShape]:
     *    - Circle / Ellipse → [ShapeGeometry.ellipsePath] (% radius resolves
     *      against `sqrt((w²+h²)/2)` for circle; % cx/cy against box w/h).
     *    - Inset → [ShapeGeometry.roundedRectPath] when round > 0 else
     *      [ShapeGeometry.sharpRectPath]; insets are edge-relative (% of w/h).
     *    - Polygon → MoveTo + LineTo chain + Close (% of box w/h).
     *    - Path → data verbatim, moved to the corner of the box by the CTM.
     *    All lengths begin at the corner of the box.
     * 3. Wrap the path in a single-child [ClipDefinition] with
     *    [FillRule.NonZero] (or the shape's own rule for polygon/path).
     */
    private fun resolveBasicShape(
        clipPathValue: ClipPathValue.Shape,
        targetBounds: Rect,
        viewport: Size?,
        strokeWidth: Float,
        fontSize: Float,
    ): ClipResolution {
        val refBox = referenceBoxRect(clipPathValue.referenceBox, targetBounds, viewport, strokeWidth)
        val shape = clipPathValue.shape
        val fillRule = shapeFillRule(shape)
        val path = synthesisePath(shape, refBox, fontSize)
        val child = ClipChild(path = path, ctm = originOf(shape, refBox), fillRule = fillRule, intersect = null)
        return ClipResolution.Clipped(ClipDefinition(persistentListOf(child), intersect = null))
    }

    /** What moves the path of [shape] into user space: only the data of a `path()` doesn't know [refBox] yet. */
    private fun originOf(
        shape: BasicShape,
        refBox: Rect,
    ): Affine =
        when (shape) {
            is BasicShape.Path -> Affine.translate(refBox.x, refBox.y)

            is BasicShape.Circle,
            is BasicShape.Ellipse,
            is BasicShape.Inset,
            is BasicShape.Polygon,
            -> Affine.identity()
        }

    /** Resolve a [ClipValue.Rect] against [refBounds] into a single-child [ClipDefinition]. */
    private fun resolveRectClip(
        rect: ClipValue.Rect,
        refBounds: Rect,
        fontSize: Float,
    ): ClipDefinition {
        val top = resolveClipEdgeTop(rect.top, refBounds, fontSize)
        val right = resolveClipEdgeRight(rect.right, refBounds, fontSize)
        val bottom = resolveClipEdgeBottom(rect.bottom, refBounds, fontSize)
        val left = resolveClipEdgeLeft(rect.left, refBounds, fontSize)
        val w = right - left
        val h = bottom - top
        val path = ShapeGeometry.sharpRectPath(left, top, w, h)
        val child = ClipChild(path = path, ctm = Affine.identity(), fillRule = FillRule.NonZero, intersect = null)
        return ClipDefinition(persistentListOf(child), intersect = null)
    }

    private fun resolveClipEdgeTop(
        edge: ClipEdge,
        refBounds: Rect,
        fontSize: Float,
    ): Float =
        when (edge) {
            ClipEdge.Auto -> refBounds.y
            is ClipEdge.Offset -> refBounds.y + resolveLengthOffset(edge.length, refBounds.height, fontSize)
        }

    private fun resolveClipEdgeLeft(
        edge: ClipEdge,
        refBounds: Rect,
        fontSize: Float,
    ): Float =
        when (edge) {
            ClipEdge.Auto -> refBounds.x
            is ClipEdge.Offset -> refBounds.x + resolveLengthOffset(edge.length, refBounds.width, fontSize)
        }

    private fun resolveClipEdgeRight(
        edge: ClipEdge,
        refBounds: Rect,
        fontSize: Float,
    ): Float =
        when (edge) {
            ClipEdge.Auto -> refBounds.right
            is ClipEdge.Offset -> refBounds.right - resolveLengthOffset(edge.length, refBounds.width, fontSize)
        }

    private fun resolveClipEdgeBottom(
        edge: ClipEdge,
        refBounds: Rect,
        fontSize: Float,
    ): Float =
        when (edge) {
            ClipEdge.Auto -> refBounds.bottom
            is ClipEdge.Offset -> refBounds.bottom - resolveLengthOffset(edge.length, refBounds.height, fontSize)
        }

    /** The fill rule carried by [shape] (NonZero for geometry shapes that carry none). */
    private fun shapeFillRule(shape: BasicShape): FillRule =
        when (shape) {
            is BasicShape.Circle -> FillRule.NonZero
            is BasicShape.Ellipse -> FillRule.NonZero
            is BasicShape.Inset -> FillRule.NonZero
            is BasicShape.Polygon -> shape.rule
            is BasicShape.Path -> shape.rule
        }

    /** Determine the reference box [Rect] for a given [GeometryBox] and the target context. */
    private fun referenceBoxRect(
        box: GeometryBox,
        targetBounds: Rect,
        viewport: Size?,
        strokeWidth: Float,
    ): Rect =
        when (box) {
            GeometryBox.FillBox -> {
                targetBounds
            }

            GeometryBox.BorderBox,
            GeometryBox.StrokeBox,
            -> {
                val hw = strokeWidth / 2f
                if (hw > 0f) {
                    ShapeGeometry.outset(targetBounds, hw)
                } else {
                    targetBounds
                }
            }

            GeometryBox.ViewBox -> {
                viewport?.let { size -> Rect(0f, 0f, size.width, size.height) } ?: targetBounds
            }
        }

    /** Synthesise a [PathData] clip region from [shape] resolved against [refBox]. */
    private fun synthesisePath(
        shape: BasicShape,
        refBox: Rect,
        fontSize: Float,
    ): PathData =
        when (shape) {
            is BasicShape.Circle -> synthesiseCirclePath(shape, refBox, fontSize)
            is BasicShape.Ellipse -> synthesiseEllipsePath(shape, refBox, fontSize)
            is BasicShape.Inset -> synthesiseInsetPath(shape, refBox, fontSize)
            is BasicShape.Polygon -> synthesisePolygonPath(shape, refBox, fontSize)
            is BasicShape.Path -> shape.data
        }

    private fun synthesiseCirclePath(
        shape: BasicShape.Circle,
        refBox: Rect,
        fontSize: Float,
    ): PathData {
        val cx = resolveLengthH(shape.cx, refBox, fontSize)
        val cy = resolveLengthV(shape.cy, refBox, fontSize)
        val r = resolveCircleRadius(shape.radius, cx, cy, refBox, fontSize)
        return ShapeGeometry.ellipsePath(cx, cy, r, r)
    }

    private fun synthesiseEllipsePath(
        shape: BasicShape.Ellipse,
        refBox: Rect,
        fontSize: Float,
    ): PathData {
        val cx = resolveLengthH(shape.cx, refBox, fontSize)
        val cy = resolveLengthV(shape.cy, refBox, fontSize)
        val rx = resolveEllipseRadius(shape.rx, cx - refBox.x, refBox.width, fontSize)
        val ry = resolveEllipseRadius(shape.ry, cy - refBox.y, refBox.height, fontSize)
        return ShapeGeometry.ellipsePath(cx, cy, rx, ry)
    }

    private fun synthesiseInsetPath(
        shape: BasicShape.Inset,
        refBox: Rect,
        fontSize: Float,
    ): PathData {
        // Inset values are offsets from the reference box edges (not absolute coords).
        val top = resolveLengthOffset(shape.top, refBox.height, fontSize)
        val right = resolveLengthOffset(shape.right, refBox.width, fontSize)
        val bottom = resolveLengthOffset(shape.bottom, refBox.height, fontSize)
        val left = resolveLengthOffset(shape.left, refBox.width, fontSize)
        val rx = resolveLengthOffset(shape.rx, refBox.width, fontSize)
        val ry = resolveLengthOffset(shape.ry, refBox.height, fontSize)
        val x = refBox.x + left
        val y = refBox.y + top
        // Insets that meet leave an area without a width or a height.
        val w = (refBox.width - left - right).coerceAtLeast(0f)
        val h = (refBox.height - top - bottom).coerceAtLeast(0f)
        return if (rx > 0f && ry > 0f) {
            // Corners that don't fit shrink together and keep their form.
            val fit = minOf(1f, w / (2f * rx), h / (2f * ry))
            ShapeGeometry.roundedRectPath(Rect(x, y, w, h), rx * fit, ry * fit)
        } else {
            ShapeGeometry.sharpRectPath(x, y, w, h)
        }
    }

    private fun synthesisePolygonPath(
        shape: BasicShape.Polygon,
        refBox: Rect,
        fontSize: Float,
    ): PathData {
        val cmds = mutableListOf<PathCommand>()
        for (indexed in shape.points.withIndex()) {
            val i = indexed.index
            val point = indexed.value
            val px = resolveLengthH(point.first, refBox, fontSize)
            val py = resolveLengthV(point.second, refBox, fontSize)
            if (i == 0) {
                cmds.add(PathCommand.MoveTo(px, py))
            } else {
                cmds.add(PathCommand.LineTo(px, py))
            }
        }
        cmds.add(PathCommand.Close)
        return PathData(cmds.toPersistentList())
    }

    /** Resolve a circle radius against the CSS spec formula: `sqrt((w²+h²)/2)` for %. */
    private fun resolveCircleRadius(
        radius: ShapeRadius,
        cx: Float,
        cy: Float,
        refBox: Rect,
        fontSize: Float,
    ): Float =
        when (radius) {
            ShapeRadius.ClosestSide -> {
                minOf(closestSide(cx - refBox.x, refBox.width), closestSide(cy - refBox.y, refBox.height))
            }

            ShapeRadius.FarthestSide -> {
                maxOf(farthestSide(cx - refBox.x, refBox.width), farthestSide(cy - refBox.y, refBox.height))
            }

            is ShapeRadius.Fixed -> {
                val diagonalRef = sqrt((refBox.width * refBox.width + refBox.height * refBox.height) / 2f)
                radius.length.resolve(LengthContext(viewportRefLength = diagonalRef, fontSize = fontSize))
            }
        }

    /** How far a centre at [center] on an axis from 0 to [axisLength] is from the nearer end. */
    private fun closestSide(
        center: Float,
        axisLength: Float,
    ): Float = minOf(abs(center), abs(axisLength - center))

    /** How far a centre at [center] on an axis from 0 to [axisLength] is from the other end. */
    private fun farthestSide(
        center: Float,
        axisLength: Float,
    ): Float = maxOf(abs(center), abs(axisLength - center))

    /** Resolve an ellipse radius on an axis from 0 to [axisLength] with the centre at [center]. */
    private fun resolveEllipseRadius(
        radius: ShapeRadius,
        center: Float,
        axisLength: Float,
        fontSize: Float,
    ): Float =
        when (radius) {
            ShapeRadius.ClosestSide -> {
                closestSide(center, axisLength)
            }

            ShapeRadius.FarthestSide -> {
                farthestSide(center, axisLength)
            }

            is ShapeRadius.Fixed -> {
                radius.length.resolve(LengthContext(viewportRefLength = axisLength, fontSize = fontSize))
            }
        }

    /** Resolve a [Length] as a horizontal coordinate that begins at the edge of [refBox]. */
    private fun resolveLengthH(
        length: Length,
        refBox: Rect,
        fontSize: Float,
    ): Float = refBox.x + resolveLengthOffset(length, refBox.width, fontSize)

    /** Resolve a [Length] as a vertical coordinate that begins at the edge of [refBox]. */
    private fun resolveLengthV(
        length: Length,
        refBox: Rect,
        fontSize: Float,
    ): Float = refBox.y + resolveLengthOffset(length, refBox.height, fontSize)

    /**
     * Resolve a [Length] as a scalar offset/size against [axisLength] (no origin offset).
     * Used for inset edges and corner radii.
     */
    private fun resolveLengthOffset(
        length: Length,
        axisLength: Float,
        fontSize: Float,
    ): Float = length.resolve(LengthContext(viewportRefLength = axisLength, fontSize = fontSize))

    /** The cascaded `clip-rule` of a clipPath child (initial: nonzero). */
    private fun clipRuleOf(node: SvgNode): FillRule =
        when (node) {
            is SvgStylable -> node.style.resolved().clipRule

            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgPattern,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> SvgInitialValues.CLIP_RULE
        }
}
