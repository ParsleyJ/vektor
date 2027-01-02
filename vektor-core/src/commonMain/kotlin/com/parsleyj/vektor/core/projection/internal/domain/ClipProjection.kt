package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.document.model.ClipPathUnits
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.model.NodeId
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
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.DEFAULT_FONT_SIZE
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.scene.projection.ClipChild
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.withCtm
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.ClipEdge
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.ClipValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.GeometryBox
import com.parsleyj.vektor.document.style.InsetCorner
import com.parsleyj.vektor.document.style.ShapeRadius
import com.parsleyj.vektor.document.style.internal.domain.clipPathProp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.math.sqrt

/** There is no authored mask region: compositing takes place within the current canvas clip. */
internal val GLYPH_CLIP_REGION: Rect =
    Rect(
        x = Float.NEGATIVE_INFINITY,
        y = Float.NEGATIVE_INFINITY,
        width = Float.POSITIVE_INFINITY,
        height = Float.POSITIVE_INFINITY,
    )

internal val SILHOUETTE_FILL: ResolvedPaint.Solid =
    ResolvedPaint.Solid(
        color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
    )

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
    ): ClipResolution =
        resolveWithVisited(
            scope = scope,
            clipPath = clipPath,
            targetBounds = targetBounds,
            visited = scope.visited,
            strokeWidth = strokeWidth,
            fontSize = fontSize,
        )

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
            is ClipValue.Rect -> resolveRectClip(rect = clip, refBounds = refBounds, fontSize = fontSize)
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
                    return resolveBasicShape(
                        clipPathValue = clipPath,
                        targetBounds = targetBounds,
                        viewport = scope.viewport,
                        strokeWidth = strokeWidth,
                        fontSize = fontSize,
                    )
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
        val clipNode = doc.clipPathById(svgId = refId)
        if (clipNode == null) {
            scope.onIssue.reportMissing(property = clipPathProp, id = refId)
            return ClipResolution.None
        }
        val nextVisited = visited + refId
        val unitsCtm =
            when (clipNode.clipPathUnits) {
                ClipPathUnits.USER_SPACE_ON_USE -> {
                    Affine.identity()
                }

                ClipPathUnits.OBJECT_BOUNDING_BOX -> {
                    Affine.translate(tx = targetBounds.x, ty = targetBounds.y) *
                        Affine.scale(sx = targetBounds.width, sy = targetBounds.height)
                }
            }
        // The clipPath's transform applies in USER space, OUTSIDE the
        // units mapping (transform ∘ units ∘ childCtm) — pinned by the
        // transform-on-clipPath fixture, whose translate would otherwise
        // be read in bounding-box fractions.
        val baseCtm = clipNode.transform * unitsCtm
        val children = mutableListOf<Renderable>()
        var hasGlyphClip = false
        val content = scope.inside(viewport = scope.ctx.viewportLookup.around(nodeId = clipNode.nodeId))
        for (original in clipNode.children) {
            val child = original.withoutCopyGroup(viewport = content.viewport)
            when (
                val lowered =
                    content.lower(
                        node = child,
                        visited = nextVisited,
                        mode = ProjectionMode.ClipSilhouette,
                    )
            ) {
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
                    if (isLegalClipLeaf(child = child)) {
                        // A legal leaf wrapped for its own glyph clip.
                        children += lowered
                        hasGlyphClip = true
                    } else {
                        reportSkippedClipChild(child = child, lowered = lowered, clipId = refId, scope = scope)
                    }
                }

                is ImageLike, is SlotMarker -> {
                    reportSkippedClipChild(child = child, lowered = lowered, clipId = refId, scope = scope)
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
            resolveWithVisited(
                scope = scope,
                clipPath = clipNode.style.clipPath,
                targetBounds = targetBounds,
                visited = nextVisited,
                fontSize = fontSize,
            )
        if (ownIntersect == ClipResolution.Hidden) {
            return ClipResolution.Hidden
        }
        if (hasGlyphClip || ownIntersect.mask != null) {
            return glyphClip(nodeId = clipNode.nodeId, baseCtm = baseCtm, children = children, intersect = ownIntersect)
        }
        val paths =
            children.map { child ->
                when (child) {
                    is PathLike ->
                        ClipChild(
                            path = child.path,
                            ctm = baseCtm * child.ctm,
                            fillRule = child.fillRule,
                            intersect = child.clip,
                        )

                    is TextLike, is Container, is ImageLike, is SlotMarker ->
                        error(
                            message = "A shape-only clip must contain paths",
                        )
                }
            }
        return ClipResolution.Clipped(
            definition = ClipDefinition(children = paths.toPersistentList(), intersect = ownIntersect.definition),
        )
    }

    private fun glyphClip(
        nodeId: NodeId,
        baseCtm: Affine,
        children: List<Renderable>,
        intersect: ClipResolution,
    ): ClipResolution.Masked {
        val silhouettes = children.map { child -> child.withCtm(ctm = baseCtm * child.ctm) }.toPersistentList()
        val content =
            if (intersect == ClipResolution.None) {
                silhouettes
            } else {
                persistentListOf(
                    Container(
                        nodeId = nodeId,
                        ctm = Affine.identity(),
                        children = silhouettes,
                        bounds = unionMappedBounds(children = silhouettes),
                        clip = intersect.definition,
                        mask = intersect.mask,
                    ),
                )
            }
        return ClipResolution.Masked(
            mask = MaskSpec(content = content, region = GLYPH_CLIP_REGION, maskType = MaskType.ALPHA),
        )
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
        val refBox =
            referenceBoxRect(
                box = clipPathValue.referenceBox,
                targetBounds = targetBounds,
                viewport = viewport,
                strokeWidth = strokeWidth,
            )
        val shape = clipPathValue.shape
        val fillRule = shapeFillRule(shape = shape)
        val path = synthesisePath(shape = shape, refBox = refBox, fontSize = fontSize)
        val child =
            ClipChild(
                path = path,
                ctm = originOf(shape = shape, refBox = refBox),
                fillRule = fillRule,
                intersect = null,
            )
        return ClipResolution.Clipped(definition = ClipDefinition(children = persistentListOf(child), intersect = null))
    }

    /** What moves the path of [shape] into user space: only the data of a `path()` doesn't know [refBox] yet. */
    private fun originOf(
        shape: BasicShape,
        refBox: Rect,
    ): Affine =
        when (shape) {
            is BasicShape.Path -> Affine.translate(tx = refBox.x, ty = refBox.y)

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
        val top = resolveClipEdgeTop(edge = rect.top, refBounds = refBounds, fontSize = fontSize)
        val right = resolveClipEdgeRight(edge = rect.right, refBounds = refBounds, fontSize = fontSize)
        val bottom = resolveClipEdgeBottom(edge = rect.bottom, refBounds = refBounds, fontSize = fontSize)
        val left = resolveClipEdgeLeft(edge = rect.left, refBounds = refBounds, fontSize = fontSize)
        val w = right - left
        val h = bottom - top
        val path = ShapeGeometry.sharpRectPath(x = left, y = top, w = w, h = h)
        val child = ClipChild(path = path, ctm = Affine.identity(), fillRule = FillRule.NonZero, intersect = null)
        return ClipDefinition(children = persistentListOf(child), intersect = null)
    }

    private fun resolveClipEdgeTop(
        edge: ClipEdge,
        refBounds: Rect,
        fontSize: Float,
    ): Float =
        when (edge) {
            ClipEdge.Auto -> refBounds.y

            is ClipEdge.Offset ->
                refBounds.y +
                    resolveLengthOffset(length = edge.length, axisLength = refBounds.height, fontSize = fontSize)
        }

    private fun resolveClipEdgeLeft(
        edge: ClipEdge,
        refBounds: Rect,
        fontSize: Float,
    ): Float =
        when (edge) {
            ClipEdge.Auto -> refBounds.x

            is ClipEdge.Offset ->
                refBounds.x +
                    resolveLengthOffset(length = edge.length, axisLength = refBounds.width, fontSize = fontSize)
        }

    private fun resolveClipEdgeRight(
        edge: ClipEdge,
        refBounds: Rect,
        fontSize: Float,
    ): Float =
        when (edge) {
            ClipEdge.Auto -> refBounds.right

            is ClipEdge.Offset ->
                refBounds.right -
                    resolveLengthOffset(length = edge.length, axisLength = refBounds.width, fontSize = fontSize)
        }

    private fun resolveClipEdgeBottom(
        edge: ClipEdge,
        refBounds: Rect,
        fontSize: Float,
    ): Float =
        when (edge) {
            ClipEdge.Auto -> refBounds.bottom

            is ClipEdge.Offset ->
                refBounds.bottom -
                    resolveLengthOffset(length = edge.length, axisLength = refBounds.height, fontSize = fontSize)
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
                    ShapeGeometry.outset(rect = targetBounds, d = hw)
                } else {
                    targetBounds
                }
            }

            GeometryBox.ViewBox -> {
                viewport?.let { size -> Rect(x = 0f, y = 0f, width = size.width, height = size.height) } ?: targetBounds
            }
        }

    /** Synthesise a [PathData] clip region from [shape] resolved against [refBox]. */
    private fun synthesisePath(
        shape: BasicShape,
        refBox: Rect,
        fontSize: Float,
    ): PathData =
        when (shape) {
            is BasicShape.Circle -> synthesiseCirclePath(shape = shape, refBox = refBox, fontSize = fontSize)
            is BasicShape.Ellipse -> synthesiseEllipsePath(shape = shape, refBox = refBox, fontSize = fontSize)
            is BasicShape.Inset -> synthesiseInsetPath(shape = shape, refBox = refBox, fontSize = fontSize)
            is BasicShape.Polygon -> synthesisePolygonPath(shape = shape, refBox = refBox, fontSize = fontSize)
            is BasicShape.Path -> shape.data
        }

    private fun synthesiseCirclePath(
        shape: BasicShape.Circle,
        refBox: Rect,
        fontSize: Float,
    ): PathData {
        val cx = resolveLengthH(length = shape.cx, refBox = refBox, fontSize = fontSize)
        val cy = resolveLengthV(length = shape.cy, refBox = refBox, fontSize = fontSize)
        val r = resolveCircleRadius(radius = shape.radius, cx = cx, cy = cy, refBox = refBox, fontSize = fontSize)
        return ShapeGeometry.ellipsePath(cx = cx, cy = cy, rx = r, ry = r)
    }

    private fun synthesiseEllipsePath(
        shape: BasicShape.Ellipse,
        refBox: Rect,
        fontSize: Float,
    ): PathData {
        val cx = resolveLengthH(length = shape.cx, refBox = refBox, fontSize = fontSize)
        val cy = resolveLengthV(length = shape.cy, refBox = refBox, fontSize = fontSize)
        val rx =
            resolveEllipseRadius(
                radius = shape.rx,
                center = cx - refBox.x,
                axisLength = refBox.width,
                fontSize = fontSize,
            )
        val ry =
            resolveEllipseRadius(
                radius = shape.ry,
                center = cy - refBox.y,
                axisLength = refBox.height,
                fontSize = fontSize,
            )
        return ShapeGeometry.ellipsePath(cx = cx, cy = cy, rx = rx, ry = ry)
    }

    private fun synthesiseInsetPath(
        shape: BasicShape.Inset,
        refBox: Rect,
        fontSize: Float,
    ): PathData {
        // Inset values are offsets from the reference box edges (not absolute coords).
        val top = resolveLengthOffset(length = shape.top, axisLength = refBox.height, fontSize = fontSize)
        val right = resolveLengthOffset(length = shape.right, axisLength = refBox.width, fontSize = fontSize)
        val bottom = resolveLengthOffset(length = shape.bottom, axisLength = refBox.height, fontSize = fontSize)
        val left = resolveLengthOffset(length = shape.left, axisLength = refBox.width, fontSize = fontSize)
        val x = refBox.x + left
        val y = refBox.y + top
        // Insets that meet leave an area without a width or a height.
        val w = (refBox.width - left - right).coerceAtLeast(minimumValue = 0f)
        val h = (refBox.height - top - bottom).coerceAtLeast(minimumValue = 0f)
        val radii = shape.radii
        val tl = resolveInsetCorner(corner = radii.topLeft, refBox = refBox, fontSize = fontSize)
        val tr = resolveInsetCorner(corner = radii.topRight, refBox = refBox, fontSize = fontSize)
        val br = resolveInsetCorner(corner = radii.bottomRight, refBox = refBox, fontSize = fontSize)
        val bl = resolveInsetCorner(corner = radii.bottomLeft, refBox = refBox, fontSize = fontSize)
        if (listOf(tl, tr, br, bl).all { it.x == 0f || it.y == 0f }) {
            return ShapeGeometry.sharpRectPath(x = x, y = y, w = w, h = h)
        }
        val fit =
            minOf(
                a = 1f,
                insetFit(side = w, radii = tl.x + tr.x),
                insetFit(side = w, radii = bl.x + br.x),
                insetFit(
                    side = h,
                    radii =
                        tl.y + bl.y,
                ),
                insetFit(side = h, radii = tr.y + br.y),
            )
        val topLeft = scaledInsetCorner(corner = tl, fit = fit)
        val topRight = scaledInsetCorner(corner = tr, fit = fit)
        val bottomRight = scaledInsetCorner(corner = br, fit = fit)
        val bottomLeft = scaledInsetCorner(corner = bl, fit = fit)
        return insetPath(
            rect = Rect(x = x, y = y, width = w, height = h),
            topLeft = topLeft,
            topRight = topRight,
            bottomRight = bottomRight,
            bottomLeft = bottomLeft,
        )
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
            commands =
                persistentListOf(
                    PathCommand.MoveTo(x = x + topLeft.x, y = y),
                    PathCommand.LineTo(x = rightEdge - topRight.x, y = y),
                    PathCommand.CubicTo(
                        x1 = rightEdge - topRight.x + topRight.x * ShapeGeometry.KAPPA,
                        y1 = y,
                        x2 = rightEdge,
                        y2 = y + topRight.y - topRight.y * ShapeGeometry.KAPPA,
                        x = rightEdge,
                        y = y + topRight.y,
                    ),
                    PathCommand.LineTo(x = rightEdge, y = bottomEdge - bottomRight.y),
                    PathCommand.CubicTo(
                        x1 = rightEdge,
                        y1 = bottomEdge - bottomRight.y + bottomRight.y * ShapeGeometry.KAPPA,
                        x2 = rightEdge - bottomRight.x + bottomRight.x * ShapeGeometry.KAPPA,
                        y2 = bottomEdge,
                        x = rightEdge - bottomRight.x,
                        y = bottomEdge,
                    ),
                    PathCommand.LineTo(x = x + bottomLeft.x, y = bottomEdge),
                    PathCommand.CubicTo(
                        x1 = x + bottomLeft.x - bottomLeft.x * ShapeGeometry.KAPPA,
                        y1 = bottomEdge,
                        x2 = x,
                        y2 = bottomEdge - bottomLeft.y + bottomLeft.y * ShapeGeometry.KAPPA,
                        x = x,
                        y = bottomEdge - bottomLeft.y,
                    ),
                    PathCommand.LineTo(x = x, y = y + topLeft.y),
                    PathCommand.CubicTo(
                        x1 = x,
                        y1 = y + topLeft.y - topLeft.y * ShapeGeometry.KAPPA,
                        x2 = x + topLeft.x - topLeft.x * ShapeGeometry.KAPPA,
                        y2 = y,
                        x = x + topLeft.x,
                        y = y,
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
        val x =
            resolveLengthOffset(
                length = corner.horizontal,
                axisLength = refBox.width,
                fontSize = fontSize,
            ).coerceAtLeast(minimumValue = 0f)
        val y =
            resolveLengthOffset(
                length = corner.vertical,
                axisLength = refBox.height,
                fontSize = fontSize,
            ).coerceAtLeast(minimumValue = 0f)
        return ResolvedInsetCorner(x = x, y = y)
    }

    private fun scaledInsetCorner(
        corner: ResolvedInsetCorner,
        fit: Float,
    ): ResolvedInsetCorner =
        if (corner.x == 0f || corner.y == 0f) {
            ResolvedInsetCorner(x = 0f, y = 0f)
        } else {
            ResolvedInsetCorner(x = corner.x * fit, y = corner.y * fit)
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
            val px = resolveLengthH(length = point.first, refBox = refBox, fontSize = fontSize)
            val py = resolveLengthV(length = point.second, refBox = refBox, fontSize = fontSize)
            if (i == 0) {
                cmds.add(element = PathCommand.MoveTo(x = px, y = py))
            } else {
                cmds.add(element = PathCommand.LineTo(x = px, y = py))
            }
        }
        cmds.add(element = PathCommand.Close)
        return PathData(commands = cmds.toPersistentList())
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
                minOf(
                    a = closestSide(center = cx - refBox.x, axisLength = refBox.width),
                    b =
                        closestSide(
                            center =
                                cy - refBox.y,
                            axisLength = refBox.height,
                        ),
                )
            }

            ShapeRadius.FarthestSide -> {
                maxOf(
                    a = farthestSide(center = cx - refBox.x, axisLength = refBox.width),
                    b =
                        farthestSide(
                            center =
                                cy - refBox.y,
                            axisLength = refBox.height,
                        ),
                )
            }

            is ShapeRadius.Fixed -> {
                val diagonalRef = sqrt(x = (refBox.width * refBox.width + refBox.height * refBox.height) / 2f)
                radius.length.resolve(ctx = LengthContext(viewportRefLength = diagonalRef, fontSize = fontSize))
            }
        }

    /** How far a centre at [center] on an axis from 0 to [axisLength] is from the nearer end. */
    private fun closestSide(
        center: Float,
        axisLength: Float,
    ): Float = minOf(a = abs(x = center), b = abs(x = axisLength - center))

    /** How far a centre at [center] on an axis from 0 to [axisLength] is from the other end. */
    private fun farthestSide(
        center: Float,
        axisLength: Float,
    ): Float = maxOf(a = abs(x = center), b = abs(x = axisLength - center))

    /** Resolve an ellipse radius on an axis from 0 to [axisLength] with the centre at [center]. */
    private fun resolveEllipseRadius(
        radius: ShapeRadius,
        center: Float,
        axisLength: Float,
        fontSize: Float,
    ): Float =
        when (radius) {
            ShapeRadius.ClosestSide -> {
                closestSide(center = center, axisLength = axisLength)
            }

            ShapeRadius.FarthestSide -> {
                farthestSide(center = center, axisLength = axisLength)
            }

            is ShapeRadius.Fixed -> {
                radius.length.resolve(ctx = LengthContext(viewportRefLength = axisLength, fontSize = fontSize))
            }
        }

    /** Resolve a [Length] as a horizontal coordinate that begins at the edge of [refBox]. */
    private fun resolveLengthH(
        length: Length,
        refBox: Rect,
        fontSize: Float,
    ): Float = refBox.x + resolveLengthOffset(length = length, axisLength = refBox.width, fontSize = fontSize)

    /** Resolve a [Length] as a vertical coordinate that begins at the edge of [refBox]. */
    private fun resolveLengthV(
        length: Length,
        refBox: Rect,
        fontSize: Float,
    ): Float = refBox.y + resolveLengthOffset(length = length, axisLength = refBox.height, fontSize = fontSize)

    /**
     * Resolve a [Length] as a scalar offset/size against [axisLength] (no origin offset).
     * Used for inset edges and corner radii.
     */
    private fun resolveLengthOffset(
        length: Length,
        axisLength: Float,
        fontSize: Float,
    ): Float = length.resolve(ctx = LengthContext(viewportRefLength = axisLength, fontSize = fontSize))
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
