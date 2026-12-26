package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.core.style.internal.domain.SvgInitialValues
import com.parsleyj.vektor.core.style.internal.domain.resolved
import kotlinx.collections.immutable.toPersistentList

/**
 * Container assembly (split from `ProjectGeometry.kt`): turn an
 * [SvgContainer] plus its ALREADY-projected children into one [Container].
 *
 * A stateless collaborator of `BasicShapesProjectGeometry`. The child
 * recursion stays with the projector — it is the walk, and only the walk
 * knows about the memo and the cull gate; what lives here is everything that
 * happens *after* the children come back: bounds union, filter/clip/mask
 * resolution against those bounds, and the group-compositing fields.
 *
 * The container path resolves clip and mask against the UN-OUTSET child
 * bounds while carrying filter-outset bounds on the [Container] itself, which
 * is why it cannot share [ShapeProjection]'s leaf assembler.
 */
internal object ContainerProjection {
    /**
     * Assemble the [Container] for [node] from its projected [children].
     *
     * The node's OWN opacity rides as group-compositing alpha (the cascade no
     * longer bakes products; the renderer saveLayers). Filter outsets
     * the container bounds so the blur/shadow halo is not clipped by the
     * parent layer; clip and mask still resolve against the un-outset
     * geometry bounds per spec.
     *
     * For [SvgSvg] nodes that carry a `viewport-fill` style property
     * (currently root `<svg>` only), the resolved paint and
     * the viewport rect are carried on the returned [Container] so the
     * renderer can paint the background before the children.
     *
     * Returns `null` — the subtree renders nothing — when either the
     * `clip-path` or the `mask` reference resolves to fully-empty coverage
     * ([ClipProjection.ClipResolution.Hidden] /
     * [MaskProjection.MaskResolution.Hidden]).
     */
    internal fun container(
        node: SvgContainer,
        children: List<Renderable>,
        scope: ProjectionScope,
    ): Container? {
        val resolved = node.style.resolved()
        val layers = resolveLayers(node, children, resolved.fontSize, scope) ?: return null
        val svgViewBox = viewportRectOf(node)
        return Container(
            nodeId = node.nodeId,
            ctm = pivotedCtm(node.style, node.transform, scope.rootViewBox),
            children = children.toPersistentList(),
            bounds = layers.bounds,
            opacity = resolved.opacity,
            clip = layers.clip,
            effect = layers.effect,
            blendMode = resolved.mixBlendMode,
            isolated = resolved.isolation == Isolation.ISOLATE,
            viewportFill =
                if (svgViewBox == null) {
                    null
                } else {
                    resolved.viewportFill?.let { fill -> resolveViewportFill(fill, resolved.viewportFillOpacity, scope) }
                },
            viewportRect = svgViewBox,
            mask = layers.mask,
            href = node.href,
        )
    }
}

/**
 * The `<a>` hyperlink target carried by [node], or `null` for
 * every [SvgContainer] variant except [SvgG] — only `<a>` (which parses as a
 * transparent [SvgG]) can carry one.
 */
private val SvgContainer.href: String?
    get() =
        when (this) {
            is SvgG -> href

            is SvgSvg,
            is SvgClipPath,
            is SvgMask,
            is SvgDefs,
            is SvgSymbol,
            is SvgMarker,
            -> null
        }

/**
 * A container's resolved compositing layers: the bounds the [Container]
 * advertises (filter-outset when an effect applies) plus the three optional
 * coverage/effect payloads the renderer needs.
 *
 * Exists so [ContainerProjection.container] reads as "resolve the layers, then
 * assemble" instead of interleaving three multi-branch resolutions with the
 * constructor call.
 *
 * @property bounds container bounds — [FilterProjection.outsetBounds] applied when [effect] is non-null.
 * @property clip resolved `clip-path` region, or `null` when none applies.
 * @property effect resolved filter graph, or `null` when none applies.
 * @property mask resolved `mask` coverage, or `null` when none applies.
 */
private class ContainerLayers(
    val bounds: Rect,
    val clip: ClipDefinition?,
    val effect: FilterGraphSpec?,
    val mask: MaskSpec?,
)

/**
 * Resolve [node]'s `filter`, `clip-path` and `mask` references against the
 * union bounds of its projected [children], with [fontSize] as the
 * font-relative length reference for the clip and mask reference boxes.
 * Markers are drawn, so they count for the reported bounds, but they are not
 * geometry, so bounding-box units leave them out.
 *
 * Returns `null` when either clip or mask resolves to fully-empty coverage
 * ([ClipProjection.ClipResolution.Hidden] /
 * [MaskProjection.MaskResolution.Hidden]) — the container renders nothing and
 * the caller must prune it.
 *
 * Filter outsets the reported bounds so the blur/shadow halo is not
 * clipped by the parent layer; clip and mask still resolve against the
 * un-outset geometry bounds per spec.
 */
private fun resolveLayers(
    node: SvgContainer,
    children: List<Renderable>,
    fontSize: Float,
    scope: ProjectionScope,
): ContainerLayers? {
    val childBounds = unionMappedBounds(children)
    if (node.style.filter == null && node.style.clipPath == null && node.style.mask == null) {
        return ContainerLayers(bounds = childBounds, clip = null, effect = null, mask = null)
    }
    val referenceBounds =
        if (children.any { child -> child.holdsMarkers() }) {
            unionMappedBounds(children.map { child -> child.withoutMarkers() })
        } else {
            childBounds
        }
    val effect =
        FilterProjection.project(
            scope,
            node.style.filter,
            subjectBounds = referenceBounds,
            currentColor = PaintProjection.projectColorForCurrentColor(node.style.resolved()),
        )
    val clipDefinition =
        when (
            val clip =
                ClipProjection.project(
                    scope,
                    node.style.clipPath,
                    referenceBounds,
                    fontSize = fontSize,
                )
        ) {
            ClipProjection.ClipResolution.Hidden -> return null
            ClipProjection.ClipResolution.None -> null
            is ClipProjection.ClipResolution.Clipped -> clip.definition
        }
    val maskSpec =
        when (
            val mask =
                MaskProjection.project(
                    scope,
                    node.style.mask,
                    referenceBounds,
                    fontSize = fontSize,
                )
        ) {
            MaskProjection.MaskResolution.Hidden -> return null
            MaskProjection.MaskResolution.None -> null
            is MaskProjection.MaskResolution.Masked -> mask.spec
        }
    return ContainerLayers(
        bounds =
            if (effect != null) {
                FilterProjection.outsetBounds(childBounds, effect)
            } else {
                childBounds
            },
        clip = clipDefinition,
        effect = effect,
        mask = maskSpec,
    )
}

/**
 * The viewport rectangle a container establishes for `viewport-fill`
 * purposes: the `<svg>` element's own `viewBox`, or `null` for every other
 * container type.
 *
 * The definitional containers (`<defs>`, `<symbol>`, `<clipPath>`, `<mask>`,
 * `<marker>`) never reach [ContainerProjection.container] — the dispatcher
 * prunes them earlier — and `<g>` establishes no viewport, so all of them
 * answer `null`. An exhaustive `when` (rather than `if (node is SvgSvg)`) so a
 * new container type has to make this decision explicitly.
 */
private fun viewportRectOf(node: SvgContainer): Rect? =
    when (node) {
        is SvgSvg -> node.viewBox

        is SvgG,
        is SvgDefs,
        is SvgSymbol,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        -> null
    }

/**
 * Union of [children]'s bounds mapped through their own CTMs — the parent's
 * geometry bounds in its local space. An empty (or entirely empty-bounded)
 * child list unions to a zero rect at the origin.
 */
internal fun unionMappedBounds(children: List<Renderable>): Rect =
    children
        .map { it.ctm.apply(it.localBounds) }
        .filterNot { it.isEmpty }
        .reduceOrNull(Rect::union)
        ?: Rect(0f, 0f, 0f, 0f)

/**
 * The children that make up this node's geometry. In the group of a shape and
 * its markers those are the parts of the shape, which carry the group's own node
 * id; everywhere else, all children.
 */
internal val Container.geometryChildren: List<Renderable>
    get() = children.filter { child -> child.nodeId == nodeId }.ifEmpty { children }

/** Whether this is the group of a shape and its markers, which holds the shape itself under its own node id. */
internal val Container.isMarkedShape: Boolean
    get() = children.size > 1 && children.any { child -> child.nodeId == nodeId }

/** Whether a shape in this subtree draws markers. */
private fun Renderable.holdsMarkers(): Boolean =
    when (this) {
        is Container -> isMarkedShape || children.any { child -> child.holdsMarkers() }

        is PathLike,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> false
    }

/** This subtree without the markers of its shapes, and with the bounds that leaves; the same instance when there are none. */
private fun Renderable.withoutMarkers(): Renderable =
    when (this) {
        is Container -> {
            val remaining = geometryChildren.map { child -> child.withoutMarkers() }
            if (remaining == children) {
                this
            } else {
                val bounds = unionMappedBounds(remaining)
                copy(
                    children = remaining.toPersistentList(),
                    bounds = effect?.let { graph -> FilterProjection.outsetBounds(bounds, graph) } ?: bounds,
                )
            }
        }

        is PathLike,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> {
            this
        }
    }

/**
 * Resolve the `viewport-fill` [Paint] to a [ResolvedPaint] for the root `<svg>`
 * container through the paint owner, [PaintProjection.projectPaint].
 *
 * `viewport-fill` is a document-level paint with no element style and no element
 * bbox, so the three arguments the style-driven façades ([PaintProjection.projectFill])
 * would derive are supplied directly here:
 *
 * - `currentColor` = [SvgInitialValues.COLOR] (black). Defensive: the cascade
 *   (`InheritingCascadeStyle.resolveStyle`) rewrites `viewport-fill: currentColor`
 *   to [Paint.Solid] of the element's own cascaded `color` before this function is
 *   called, so the sentinel only survives when the cascade was bypassed (e.g.
 *   `IdentityCascadeStyle`).
 * - `bounds` = a zero-area rect (objectBoundingBox units have no box to map).
 * - `visited` = empty (this is the head of a paint-reference chain).
 *
 * [viewportFillOpacity] rides in as the composed alpha. Returns `null` — no
 * background rect drawn — when the paint resolves to [ResolvedPaint.None]
 * (`none`, an un-substituted context paint, or a server that paints nothing).
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun resolveViewportFill(
    fill: Paint,
    viewportFillOpacity: Float,
    scope: ProjectionScope,
): ResolvedPaint? {
    val resolved =
        PaintProjection.projectPaint(
            paint = fill,
            currentColor = SvgInitialValues.COLOR,
            alpha = viewportFillOpacity,
            bounds = Rect(0f, 0f, 0f, 0f),
            references = ReferenceResolution(scope.doc, emptySet(), scope.onIssue),
        )
    return if (resolved == ResolvedPaint.None) {
        null
    } else {
        resolved
    }
}
