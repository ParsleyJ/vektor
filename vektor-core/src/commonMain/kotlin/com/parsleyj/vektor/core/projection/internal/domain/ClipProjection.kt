package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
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
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.DEFAULT_FONT_SIZE
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.core.projection.ClipChild
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.withCtm
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.ClipEdge
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.ClipValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.GeometryBox
import com.parsleyj.vektor.core.style.InsetCorner
import com.parsleyj.vektor.core.style.ShapeRadius
import com.parsleyj.vektor.core.style.internal.domain.clipPathProp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.math.sqrt

/** There is no authored mask region: compositing takes place within the current canvas clip. */
internal val GLYPH_CLIP_REGION: Rect =
    Rect(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)

internal val SILHOUETTE_FILL: ResolvedPaint.Solid = ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f))

private data class ResolvedInsetCorner(
    val x: Float,
    val y: Float,
)

/**
 * `clip-path` reference resolution. A stateless collaborator of
 * `BasicShapesProjectGeometry` (the projection-stage contract owner) that
 * re-enters the walk only through [ProjectionScope.lower] — never on the
 * class or the slot gate.
 */
internal object ClipProjection {
    /** Outcome of resolving an element's `clip-path` reference. */
    internal sealed interface ClipResolution {
        public val definition: ClipDefinition? get() = null
        public val mask: MaskSpec? get() = null

        /** No clip applies (unset, `none`, or a lenient missing id). */
        public data object None : ClipResolution

        /** Clip to [definition]. */
        public data class Clipped(
            override val definition: ClipDefinition,
        ) : ClipResolution

        /** Clip to [mask]'s alpha, including glyphs and any intersecting clip. */
        public data class Masked(
            override val mask: MaskSpec,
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
     * are lowered, so it guards the cycle). A child's clip stays in that child's
     * frame. The `<clipPath>` element's own clip intersects the union of the
     * children in the target frame. Shape-only clips use path geometry; glyphs
     * and clips that intersect them use alpha coverage.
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
        val children = mutableListOf<Renderable>()
        var hasGlyphClip = false
        val content = scope.inside(scope.ctx.viewportLookup.around(clipNode.nodeId))
        for (original in clipNode.children) {
            val child = original.withoutCopyGroup(content.viewport)
            when (val lowered = content.lower(child, nextVisited, ProjectionMode.ClipSilhouette)) {
                is PathLike -> {
                    children += lowered
                }

                is TextLike -> {
                    if (lowered.runs.any { it.content.isNotEmpty() && it.style.visible }) {
                        children += lowered
                        hasGlyphClip = true
                    }
                }

                is Container -> {
                    if (isLegalClipLeaf(child)) {
                        // A legal leaf wrapped for its own glyph clip.
                        children += lowered
                        hasGlyphClip = true
                    } else {
                        reportSkippedClipChild(child, lowered, refId, scope)
                    }
                }

                is ImageLike, is SlotMarker -> {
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
        val ownIntersect = resolveWithVisited(scope, clipNode.style.clipPath, targetBounds, nextVisited, fontSize = fontSize)
        if (ownIntersect == ClipResolution.Hidden) {
            return ClipResolution.Hidden
        }
        if (hasGlyphClip || ownIntersect.mask != null) {
            return glyphClip(clipNode.nodeId, baseCtm, children, ownIntersect)
        }
        val paths =
            children.map { child ->
                when (child) {
                    is PathLike -> ClipChild(child.path, baseCtm * child.ctm, child.fillRule, child.clip)
                    is TextLike, is Container, is ImageLike, is SlotMarker -> error("A shape-only clip must contain paths")
                }
            }
        return ClipResolution.Clipped(ClipDefinition(paths.toPersistentList(), ownIntersect.definition))
    }

    private fun glyphClip(
        nodeId: NodeId,
        baseCtm: Affine,
        children: List<Renderable>,
        intersect: ClipResolution,
    ): ClipResolution.Masked {
        val silhouettes = children.map { child -> child.withCtm(baseCtm * child.ctm) }.toPersistentList()
        val content =
            if (intersect == ClipResolution.None) {
                silhouettes
            } else {
                persistentListOf(
                    Container(
                        nodeId,
                        Affine.identity(),
                        silhouettes,
                        unionMappedBounds(silhouettes),
                        clip = intersect.definition,
                        mask = intersect.mask,
                    ),
                )
            }
        return ClipResolution.Masked(MaskSpec(content, GLYPH_CLIP_REGION, MaskType.ALPHA))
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
     *    - Inset → a rounded rectangle when round > 0 else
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
        val x = refBox.x + left
        val y = refBox.y + top
        // Insets that meet leave an area without a width or a height.
        val w = (refBox.width - left - right).coerceAtLeast(0f)
        val h = (refBox.height - top - bottom).coerceAtLeast(0f)
        val radii = shape.radii
        val tl = resolveInsetCorner(radii.topLeft, refBox, fontSize)
        val tr = resolveInsetCorner(radii.topRight, refBox, fontSize)
        val br = resolveInsetCorner(radii.bottomRight, refBox, fontSize)
        val bl = resolveInsetCorner(radii.bottomLeft, refBox, fontSize)
        if (listOf(tl, tr, br, bl).all { it.x == 0f || it.y == 0f }) {
            return ShapeGeometry.sharpRectPath(x, y, w, h)
        }
        val fit = minOf(1f, insetFit(w, tl.x + tr.x), insetFit(w, bl.x + br.x), insetFit(h, tl.y + bl.y), insetFit(h, tr.y + br.y))
        val topLeft = scaledInsetCorner(tl, fit)
        val topRight = scaledInsetCorner(tr, fit)
        val bottomRight = scaledInsetCorner(br, fit)
        val bottomLeft = scaledInsetCorner(bl, fit)
        return insetPath(Rect(x, y, w, h), topLeft, topRight, bottomRight, bottomLeft)
    }

    private fun insetPath(
        rect: Rect,
        topLeft: ResolvedInsetCorner,
        topRight: ResolvedInsetCorner,
        bottomRight: ResolvedInsetCorner,
        bottomLeft: ResolvedInsetCorner,
    ): PathData {
        val x = rect.x
        val y = rect.y
        val rightEdge = rect.right
        val bottomEdge = rect.bottom
        return PathData(
            persistentListOf(
                PathCommand.MoveTo(x + topLeft.x, y),
                PathCommand.LineTo(rightEdge - topRight.x, y),
                PathCommand.CubicTo(
                    rightEdge - topRight.x + topRight.x * ShapeGeometry.KAPPA,
                    y,
                    rightEdge,
                    y + topRight.y - topRight.y * ShapeGeometry.KAPPA,
                    rightEdge,
                    y + topRight.y,
                ),
                PathCommand.LineTo(rightEdge, bottomEdge - bottomRight.y),
                PathCommand.CubicTo(
                    rightEdge,
                    bottomEdge - bottomRight.y + bottomRight.y * ShapeGeometry.KAPPA,
                    rightEdge - bottomRight.x + bottomRight.x * ShapeGeometry.KAPPA,
                    bottomEdge,
                    rightEdge - bottomRight.x,
                    bottomEdge,
                ),
                PathCommand.LineTo(x + bottomLeft.x, bottomEdge),
                PathCommand.CubicTo(
                    x + bottomLeft.x - bottomLeft.x * ShapeGeometry.KAPPA,
                    bottomEdge,
                    x,
                    bottomEdge - bottomLeft.y + bottomLeft.y * ShapeGeometry.KAPPA,
                    x,
                    bottomEdge - bottomLeft.y,
                ),
                PathCommand.LineTo(x, y + topLeft.y),
                PathCommand.CubicTo(
                    x,
                    y + topLeft.y - topLeft.y * ShapeGeometry.KAPPA,
                    x + topLeft.x - topLeft.x * ShapeGeometry.KAPPA,
                    y,
                    x + topLeft.x,
                    y,
                ),
                PathCommand.Close,
            ),
        )
    }

    private fun resolveInsetCorner(
        corner: InsetCorner,
        refBox: Rect,
        fontSize: Float,
    ): ResolvedInsetCorner {
        val x = resolveLengthOffset(corner.horizontal, refBox.width, fontSize).coerceAtLeast(0f)
        val y = resolveLengthOffset(corner.vertical, refBox.height, fontSize).coerceAtLeast(0f)
        return ResolvedInsetCorner(x, y)
    }

    private fun scaledInsetCorner(
        corner: ResolvedInsetCorner,
        fit: Float,
    ): ResolvedInsetCorner =
        if (corner.x == 0f || corner.y == 0f) {
            ResolvedInsetCorner(0f, 0f)
        } else {
            ResolvedInsetCorner(corner.x * fit, corner.y * fit)
        }

    private fun insetFit(
        side: Float,
        radii: Float,
    ): Float =
        if (radii == 0f) {
            1f
        } else {
            side / radii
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
}

/** Whether [child] may be a leaf wrapped for its own glyph clip. */
private fun isLegalClipLeaf(child: SvgNode): Boolean =
    when (child) {
        is SvgCircle,
        is SvgEllipse,
        is SvgLine,
        is SvgPath,
        is SvgPolygon,
        is SvgPolyline,
        is SvgRect,
        is SvgText,
        -> true

        is SvgClipPath,
        is SvgDefs,
        is SvgDesc,
        is SvgFilter,
        is SvgG,
        is SvgImage,
        is SvgLinearGradient,
        is SvgMarker,
        is SvgMask,
        is SvgMetadata,
        is SvgPattern,
        is SvgRadialGradient,
        is SvgSolidColor,
        is SvgSvg,
        is SvgSymbol,
        is SvgTitle,
        is SvgUse,
        is SvgView,
        -> false
    }
