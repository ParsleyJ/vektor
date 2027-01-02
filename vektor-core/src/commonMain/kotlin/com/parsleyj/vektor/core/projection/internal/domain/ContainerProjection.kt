package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.document.path.internal.domain.pathTightBounds
import com.parsleyj.vektor.scene.projection.BackdropRoot
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.document.projection.internal.domain.ctmOf
import com.parsleyj.vektor.document.style.EnableBackground
import com.parsleyj.vektor.document.style.Isolation
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import com.parsleyj.vektor.document.style.internal.domain.resolved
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
        val layers =
            resolveLayers(node = node, children = children, fontSize = resolved.fontSize, scope = scope) ?: return null
        val svgViewBox = viewportRectOf(node = node)
        val group =
            Container(
                nodeId = node.nodeId,
                ctm = ctmOf(node = node, viewport = scope.viewport),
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
                        resolved.viewportFill?.let { fill ->
                            resolveViewportFill(
                                fill = fill,
                                viewportFillOpacity = resolved.viewportFillOpacity,
                                viewport = svgViewBox,
                                scope = scope,
                            )
                        }
                    },
                viewportRect = svgViewBox,
                mask = layers.mask,
                href = node.href,
                backdropRoot = backdropRootOf(children = children, resolved = resolved, scope = scope),
            )
        return EffectWrapping.withGlyphClip(group = group, mask = layers.clipMask)
    }
}

/**
 * The backdrop root this container forms, or `null` (ADR-0037, Decision 4).
 *
 * A container whose resolved `enable-background` is [EnableBackground.New]
 * is a root ONLY when a possible reader — a [RenderEffectSpec.Shader]
 * step — sits below it and belongs to it as its nearest root
 * ([hasPendingReader]). The container's OWN shader step never makes it a
 * root: that step reads the nearest root ABOVE the container and propagates
 * upward through [hasPendingReader] instead. A candidate whose readers all
 * sit under a nearer root is not a root either — those readers were claimed
 * below and do not reach this container.
 *
 * Reference content (clip paths, masks, markers, patterns, filter
 * fragments) projects with a non-empty [ProjectionScope.visited] and never
 * forms roots there: shader effects inside them are ignored, as they are at
 * draw time. `<use>`-expanded content is part of the document's own walk
 * (empty [ProjectionScope.visited]), so roots and readers inside it count
 * where they land after expansion.
 */
private fun backdropRootOf(
    children: List<Renderable>,
    resolved: ResolvedStyle,
    scope: ProjectionScope,
): BackdropRoot? {
    if (scope.visited.isNotEmpty()) {
        return null
    }
    val region =
        when (val enableBackground = resolved.enableBackground) {
            is EnableBackground.New -> enableBackground.region
            EnableBackground.Accumulate -> return null
        }
    return if (children.any(predicate = ::hasPendingReader)) {
        BackdropRoot(region = region)
    } else {
        null
    }
}

/**
 * Whether [node]'s subtree holds a possible reader that no root inside the
 * subtree has claimed — a reader whose nearest root lies above [node].
 *
 * A container is a reader when its effect graph carries a
 * [RenderEffectSpec.Shader] step. A root claims the pending readers below
 * it, so they do not propagate past it — but its OWN shader step still
 * propagates (it reads the nearest root above the root itself). Clip,
 * mask, marker and pattern content is never descended: readers inside them
 * are ignored, matching the draw-time suppression.
 */
private fun hasPendingReader(node: Renderable): Boolean =
    when (node) {
        is Container ->
            node.carriesShaderStep() ||
                (node.backdropRoot == null && node.children.any(predicate = ::hasPendingReader))

        is PathLike,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> false
    }

/** Whether this container's effect graph carries a shader step — a possible backdrop reader. */
private fun Container.carriesShaderStep(): Boolean =
    effect?.nodes?.any { node -> node.op.shaderStepOrNull() != null } == true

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
    val clipMask: MaskSpec? = null,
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
    val childBounds = unionMappedBounds(children = children)
    if (node.style.filter == null && node.style.clipPath == null && node.style.mask == null && node.effect == null) {
        return ContainerLayers(bounds = childBounds, clip = null, effect = null, mask = null)
    }
    val referenceBounds = objectBoundingBoxOf(children = children) ?: childBounds
    val effect =
        FilterProjection.appendShaderStep(
            graph =
                FilterProjection.project(
                    scope = scope,
                    filter = node.style.filter,
                    subjectBounds = referenceBounds,
                    currentColor = PaintProjection.projectColorForCurrentColor(resolved = node.style.resolved()),
                ),
            effect = node.effect,
        )
    val clip =
        ClipProjection.project(
            scope = scope,
            clipPath = node.style.clipPath,
            targetBounds = referenceBounds,
            fontSize = fontSize,
        )
    if (clip == ClipProjection.ClipResolution.Hidden) {
        return null
    }
    val maskSpec =
        when (
            val mask =
                MaskProjection.project(
                    scope = scope,
                    mask = node.style.mask,
                    targetBounds = referenceBounds,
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
                FilterProjection.outsetBounds(bounds = childBounds, graph = effect)
            } else {
                childBounds
            },
        clip = clip.definition,
        effect = effect,
        mask = maskSpec,
        clipMask = clip.mask,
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
        .map { it.ctm.apply(r = it.localBounds) }
        .filterNot { it.isEmpty }
        .reduceOrNull(operation = Rect::union)
        ?: Rect(x = 0f, y = 0f, width = 0f, height = 0f)

/**
 * The children that make up this node's geometry. In the group of a shape and
 * its markers those are the parts of the shape, which carry the group's own node
 * id; everywhere else, all children.
 */
internal val Container.geometryChildren: List<Renderable>
    get() = children.filter { child -> child.nodeId == nodeId }.ifEmpty { children }

/** Whether this is the group of a shape and its markers, which holds the shape itself under its own node id. */
private val Container.isMarkedShape: Boolean
    get() = children.size > 1 && children.any { child -> child.nodeId == nodeId }

/**
 * The object bounding box of [children] together, in the space of their parent, or `null` when they have no
 * geometry. A line counts, although its own box has no area.
 */
internal fun objectBoundingBoxOf(children: List<Renderable>): Rect? =
    children
        .mapNotNull { child -> child.objectBoundingBox()?.let { box -> child.ctm.apply(r = box) } }
        .reduceOrNull { all, box ->
            val left = minOf(a = all.x, b = box.x)
            val top = minOf(a = all.y, b = box.y)
            Rect(
                x = left,
                y = top,
                width = maxOf(a = all.right, b = box.right) - left,
                height =
                    maxOf(a = all.bottom, b = box.bottom) - top,
            )
        }

/**
 * The object bounding box of this node in its own space: its geometry, without stroke, markers, clip path,
 * mask and filter; `null` when it has no geometry. Bounding-box units measure it.
 */
internal fun Renderable.objectBoundingBox(): Rect? =
    when (this) {
        is Container -> objectBoundingBoxOf(children = geometryChildren)
        is PathLike -> pathTightBounds(data = path)
        is ImageLike -> dst
        is TextLike -> geometryBox
        is SlotMarker -> null
    }

/**
 * Resolve the `viewport-fill` [Paint] to a [ResolvedPaint] for the root `<svg>`
 * container through the paint owner, [PaintProjection.projectPaint].
 *
 * `viewport-fill` is a document-level paint with no element style, so the three arguments the style-driven façades ([PaintProjection.projectFill])
 * would derive are supplied directly here:
 *
 * - `currentColor` = [SvgInitialValues.COLOR] (black). Defensive: the cascade
 *   (`InheritingCascadeStyle.resolveStyle`) rewrites `viewport-fill: currentColor`
 *   to [Paint.Solid] of the element's own cascaded `color` before this function is
 *   called, so the sentinel only survives when the cascade was bypassed (e.g.
 *   `IdentityCascadeStyle`).
 * - `bounds` = [viewport], the rectangle the paint covers (the box that
 *   objectBoundingBox units map onto).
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
    viewport: Rect,
    scope: ProjectionScope,
): ResolvedPaint? {
    val resolved =
        PaintProjection.projectPaint(
            paint = fill,
            currentColor = SvgInitialValues.COLOR,
            alpha = viewportFillOpacity,
            bounds = viewport,
            references =
                ReferenceResolution(
                    doc = scope.doc,
                    visited = emptySet(),
                    onIssue = scope.onIssue,
                    viewportMemo = scope.ctx.viewportLookup,
                ),
        )
    return if (resolved == ResolvedPaint.None) {
        null
    } else {
        resolved
    }
}
