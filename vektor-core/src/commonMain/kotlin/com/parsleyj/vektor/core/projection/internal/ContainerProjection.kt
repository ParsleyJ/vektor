package com.parsleyj.vektor.core.projection.internal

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
import com.parsleyj.vektor.core.paint.internal.PaintProjection
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.ProjectionScope
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.core.style.SvgInitialValues
import com.parsleyj.vektor.core.style.resolved
import kotlinx.collections.immutable.toPersistentList

/**
 * Container assembly (#267, split from `ProjectGeometry.kt`): turn an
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
     * longer bakes products; the renderer saveLayers). Filter (#70) outsets
     * the container bounds so the blur/shadow halo is not clipped by the
     * parent layer; clip and mask still resolve against the un-outset
     * geometry bounds per spec.
     *
     * For [SvgSvg] nodes that carry a `viewport-fill` style property
     * (issue #227, currently root `<svg>` only), the resolved paint and
     * the viewport rect are carried on the returned [Container] so the
     * renderer can paint the background before the children.
     *
     * Returns `null` — the subtree renders nothing — when either the
     * `clip-path` or the `mask` reference resolves to fully-empty coverage
     * ([ClipProjection.ClipResolution.Hidden] /
     * [MaskProjection.MaskResolution.Hidden]).
     */
    fun container(
        node: SvgContainer,
        children: List<Renderable>,
        scope: ProjectionScope,
    ): Container? {
        val childBounds = unionMappedBounds(children)
        val resolved = node.style.resolved()
        val layers = resolveLayers(node, childBounds, resolved.fontSize, scope) ?: return null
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
 * The `<a>` hyperlink target carried by [node] (issue #237), or `null` for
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
 * union child bounds [childBounds], with [fontSize] as the font-relative
 * length reference for the clip and mask reference boxes.
 *
 * Returns `null` when either clip or mask resolves to fully-empty coverage
 * ([ClipProjection.ClipResolution.Hidden] /
 * [MaskProjection.MaskResolution.Hidden]) — the container renders nothing and
 * the caller must prune it.
 *
 * Filter (#70) outsets the reported bounds so the blur/shadow halo is not
 * clipped by the parent layer; clip and mask still resolve against the
 * un-outset geometry bounds per spec.
 */
private fun resolveLayers(
    node: SvgContainer,
    childBounds: Rect,
    fontSize: Float,
    scope: ProjectionScope,
): ContainerLayers? {
    val effect =
        FilterProjection.resolve(
            scope.doc,
            node.style.filter,
            scope.onIssue,
            subjectBounds = childBounds,
            viewport = scope.rootViewBox,
            fragments = scope.fragments(),
        )
    val clipDefinition =
        when (
            val clip =
                ClipProjection.resolve(
                    scope.doc,
                    node.style.clipPath,
                    childBounds,
                    scope.visited,
                    scope.clipChildren(),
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
                MaskProjection.resolve(
                    scope.doc,
                    node.style.mask,
                    childBounds,
                    scope.visited,
                    scope.maskChildren(),
                    fontSize = fontSize,
                )
        ) {
            MaskProjection.MaskResolution.Hidden -> return null
            MaskProjection.MaskResolution.None -> null
            is MaskProjection.MaskResolution.Masked -> mask.spec
        }
    return ContainerLayers(
        bounds = if (effect != null) FilterProjection.outsetBounds(childBounds, effect) else childBounds,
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
private fun unionMappedBounds(children: List<Renderable>): Rect =
    children
        .map { it.ctm.apply(it.localBounds) }
        .filterNot { it.isEmpty }
        .reduceOrNull(Rect::union)
        ?: Rect(0f, 0f, 0f, 0f)

/**
 * Resolve the `viewport-fill` [Paint] to a [ResolvedPaint] for the root `<svg>`
 * container (issue #227) through the paint owner, [PaintProjection.resolvePaint].
 *
 * `viewport-fill` is a document-level paint with no element style and no element
 * bbox, so the three arguments the style-driven façades ([PaintProjection.resolveFill])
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
        PaintProjection.resolvePaint(
            paint = fill,
            currentColor = SvgInitialValues.COLOR,
            alpha = viewportFillOpacity,
            doc = scope.doc,
            bounds = Rect(0f, 0f, 0f, 0f),
            onIssue = scope.onIssue,
            visited = emptySet(),
        )
    return if (resolved == ResolvedPaint.None) null else resolved
}
