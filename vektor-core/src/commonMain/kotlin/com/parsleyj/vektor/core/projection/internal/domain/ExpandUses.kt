package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.internal.domain.isCollapsed
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.internal.domain.issueValue
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgGraphic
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
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.model.internal.domain.withChildren
import com.parsleyj.vektor.core.model.internal.domain.withNodeId
import com.parsleyj.vektor.core.model.internal.domain.withStyle
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.StyleAccumulator
import com.parsleyj.vektor.core.style.internal.domain.StyleProp
import com.parsleyj.vektor.core.style.internal.domain.displayProp
import com.parsleyj.vektor.core.style.internal.domain.fillProp
import com.parsleyj.vektor.core.style.internal.domain.mapPainters
import com.parsleyj.vektor.core.style.internal.domain.opacityProp
import com.parsleyj.vektor.core.style.internal.domain.presentationProps
import com.parsleyj.vektor.core.style.internal.domain.strokeProp
import com.parsleyj.vektor.core.style.internal.domain.within
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList

private const val USE_VIEWPORT_CLIP_PREFIX: String = "__vektor-use-viewport-"

/** How many ids a use cycle message lists before the last one; the ids between them become an ellipsis. */
private const val CYCLE_HEAD: Int = 2
private const val ELLIPSIS: String = "…"

/** The level of the root's children. */
private const val TOP_LEVEL: Int = 2

/**
 * Where an expansion stands.
 *
 * @property enclosing the ids that would make a reference circular: the targets currently being
 *   expanded PLUS the ids of enclosing containers (a use referencing its own ancestor is the
 *   indirect recursion the spec calls out — pinned by the resvg
 *   structure/use/indirect-recursive fixtures).
 * @property viewport the size of the viewport around, or `null` when the document states none.
 * @property level how deep it lies in the expanded tree.
 */
private data class UsePlace(
    val enclosing: Set<String>,
    val viewport: Size?,
    val level: Int,
    val isClipChild: Boolean = false,
) {
    /** The place of the children of [node], which stands here. */
    fun inside(node: SvgNode): UsePlace = UsePlace(node.id?.let { enclosing + it } ?: enclosing, viewportInside(node, viewport), level + 1)
}

/**
 * Pipeline stage 1: rewrite the document so every `<use>` reference
 * is replaced by an inlined copy of its referent. After this stage,
 * the projection logic never has to follow a reference.
 *
 * Runs BEFORE the style cascade, so inlined clones inherit from their
 * use site — the spec's shadow-tree inheritance falls out for free.
 *
 * **Stage contract:** no upstream precondition — the input is the
 * parser's (or builder's) raw document. Postcondition: no [SvgUse] remains
 * anywhere in the output tree (unresolvable, cyclic, or non-renderable
 * references are dropped with an [SvgIssue]). `CascadeStyle` and
 * [ProjectGeometry] both assume this postcondition; the canonical stage
 * order is stated once at [com.parsleyj.vektor.core.VektorPipeline.renderTree].
 */
internal fun interface ExpandUses {
    /** Rewrites the document of [expansion] within its limits. */
    public fun expand(expansion: Expansion): SvgDocument

    /** Rewrites [doc] within the limits it has by itself. */
    public operator fun invoke(
        doc: SvgDocument,
        onIssue: IssueSink,
    ): SvgDocument = expand(Expansion(doc, onIssue))
}

/**
 * The real `<use>` expansion.
 *
 * Per-target shapes of the replacement:
 * - SHAPE target → a bare clone of the shape carrying the use's
 *   [NodeId] (D16: hit tests on the emitted geometry resolve to the
 *   `<use>`), with `use.transform * translate(x,y) * target.transform`
 *   composed into one node-local transform and the use's style folded
 *   UNDER the target's own ([foldUseLayer]). A bare shape keeps the
 *   clone valid as a `<clipPath>` child — `<use>` of a shape is a
 *   legal clip child, while container content is not. With a
 *   `transform-origin` on either of them the clone keeps the target's
 *   transform and stands in a [shapeCopyGroup] with the rest;
 *   the projection makes one bare shape of the two.
 * - CONTAINER target (`<g>`) → an [SvgG] wrapper carrying the use's
 *   NodeId, style, and `use.transform * translate(x,y)`; the cloned
 *   target keeps its own transform/style inside.
 * - `<symbol>` target → the same wrapper, holding an inner [SvgG]
 *   whose transform appends the [viewBoxFit] of the symbol's viewBox
 *   into the use's `width`/`height` box (falling back to the size of the
 *   viewport around the use, then to no fit).
 * - `<use>` target → expanded recursively; a chain bottoming out in a
 *   shape stays the copy of a shape (transforms and style layers fold).
 *
 * Cloned DESCENDANTS get fresh [NodeId]s — one definition used twice
 * must not produce colliding identities; only the top-level node of
 * each expansion reuses the use's own NodeId (D16).
 *
 * Lenient corners (reported through the [IssueSink], never thrown):
 * - unresolved href → Warning, node dropped;
 * - reference cycle → Error at the repeating edge, node dropped;
 * - non-renderable target (clipPath, defs, a11y nodes) → Warning,
 *   node dropped;
 * - more elements than the limit of this document ([Expansion.admits]) → one
 *   Error, this reference and all later ones dropped, what was expanded
 *   before stays;
 * - a tree deeper than [MAX_EXPANDED_LEVELS] → one Error, every reference
 *   that would reach deeper dropped, the others expanded.
 */
internal class InliningExpandUses : ExpandUses {
    override fun expand(expansion: Expansion): SvgDocument {
        val doc = expansion.doc
        val newChildren =
            expandChildren(doc.root.children, expansion, UsePlace(emptySet(), rootViewportOf(doc.root), TOP_LEVEL))
                ?: return doc
        return SvgDocument.fromRoot(doc.root.copy(children = newChildren))
    }

    /**
     * Expand every `<use>` under [children]. Returns `null` when
     * nothing changed, so untouched subtrees keep reference identity
     * (the structural-sharing contract).
     */
    private fun expandChildren(
        children: ImmutableList<SvgNode>,
        expansion: Expansion,
        place: UsePlace,
    ): PersistentList<SvgNode>? {
        var changed = false
        val out =
            children.mapNotNull { child ->
                val expanded = expandNode(child, expansion, place)
                if (expanded !== child) {
                    changed = true
                }
                expanded
            }
        return if (changed) {
            out.toPersistentList()
        } else {
            null
        }
    }

    /** Rewrite [node]'s subtree; `null` means "drop the node". */
    private fun expandNode(
        node: SvgNode,
        expansion: Expansion,
        place: UsePlace,
    ): SvgNode? =
        when (node) {
            is SvgUse -> {
                expandUse(node, expansion, place)
            }

            is SvgClipPath -> {
                expandChildren(node.children, expansion, place.inside(node).copy(isClipChild = true))
                    ?.let { node.withChildren(it) } ?: node
            }

            is SvgContainer -> {
                expandInto(node, expansion, place) { node.withChildren(it) }
            }

            is SvgGraphic,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            is SvgLinearGradient,
            is SvgRadialGradient,
            -> {
                node
            }

            is SvgPattern -> {
                // Tile <use> nodes expand through the same machinery as the main
                // tree: expandChildren recurses over node.tile with a place that
                // includes the pattern's own id, so a tile <use> that
                // references the pattern itself (direct cycle) is caught and
                // dropped. Returns the same pattern reference when nothing in the
                // tile changed (structural-sharing contract). An empty group
                // stands for a tile that lost all: without children the
                // pattern would take the tile that its href names.
                val expandedTile =
                    expandChildren(node.tile, expansion, place.inside(node))
                        ?: return node
                node.copy(
                    tile = expandedTile.ifEmpty { persistentListOf(SvgG(node.tile.first().nodeId, children = persistentListOf())) },
                )
            }
        }

    /** Recurse into a container, adding its id to the ancestor set. */
    private inline fun expandInto(
        node: SvgContainer,
        expansion: Expansion,
        place: UsePlace,
        rebuild: (PersistentList<SvgNode>) -> SvgContainer,
    ): SvgContainer = expandChildren(node.children, expansion, place.inside(node))?.let(rebuild) ?: node

    /** Resolve and inline one `<use>`; `null` means "drop the node". */
    private fun expandUse(
        use: SvgUse,
        expansion: Expansion,
        place: UsePlace,
    ): SvgNode? {
        if (expansion.isExhausted) {
            return null
        }
        val refId = use.href
        val target =
            if (refId in place.enclosing) {
                null
            } else {
                expansion.doc.nodeById(refId)
            }
        val box = viewportBox(use, place.viewport)
        val shapeUse =
            if (place.isClipChild) {
                use.copy(effect = null)
            } else {
                use
            }
        if (!expansion.admits(replacementExtent(shapeUse, target, box), place.level)) {
            return null
        }
        if (refId in place.enclosing) {
            expansion.onIssue.report(
                SvgIssue(
                    Severity.Error,
                    "use cycle: ${quotedChain(
                        place.enclosing,
                    ).joinToString(" -> ")} -> ${refId.issueValue()}; dropping the repeating <use>",
                    source = null,
                ),
            )
            return null
        }
        if (target == null) {
            expansion.onIssue.report(
                SvgIssue(Severity.Warning, "unresolved use href '#${refId.issueValue()}'; node dropped", source = null),
            )
            return null
        }
        val targetPlace = place.copy(enclosing = place.enclosing + refId, level = place.level + 1)
        // The x/y translate is APPENDED to the use's own transform
        // (SVG2: rendered as a <g> with translate(x,y) added to the
        // END of the transform list).
        val outerTransform = use.transform * Affine.translate(use.x, use.y)
        return when (target) {
            is SvgGraphic -> {
                copyOfShape(shapeUse, target, outerTransform)
            }

            is SvgG -> {
                val sizedTarget = viewportSizedForUse(target, use)
                val expanded =
                    expandChildren(sizedTarget.children, expansion, targetPlace.inside(sizedTarget))
                        ?.let { sizedTarget.copy(children = it) } ?: sizedTarget
                // Context paints in the shadow tree defer to the use element's
                // paints; an unset use paint lowers the sentinel to
                // plain inheritance through the wrapper.
                useWrapper(
                    use,
                    outerTransform,
                    listOf(substituteContextPaint(reidentNode(expanded), use.style.fill, use.style.stroke)),
                )
            }

            is SvgSymbol -> {
                val fit = box?.let { viewBoxFor(target, it) } ?: Affine.identity()
                val clipBox = viewportClip(target, box)
                val clipsInside = clipBox != null && isClippedInside(use, target) && !fit.isCollapsed
                val symbolPlace = targetPlace.inside(target)
                val contentPlace =
                    symbolPlace.copy(
                        viewport = target.viewBox?.let { Size(it.width, it.height) } ?: box,
                        level =
                            if (clipsInside) {
                                symbolPlace.level + 1
                            } else {
                                symbolPlace.level
                            },
                    )
                val expandedChildren =
                    expandChildren(target.children, expansion, contentPlace) ?: target.children
                // The symbol's own `transform` is IGNORED (SVG 1.1
                // semantics; resvg structure/symbol/with-transform).
                val inner =
                    SvgG(
                        nodeId = NodeId.mint(),
                        children =
                            expandedChildren
                                .map { substituteContextPaint(reidentNode(it), use.style.fill, use.style.stroke) }
                                .toPersistentList(),
                        style = target.style.withoutTransformOrigin(),
                        transform = fit,
                        data = symbolContentData(target.viewBox?.width ?: use.width, target.viewBox?.height ?: use.height),
                        effect = target.effect,
                    )
                // A symbol establishes a VIEWPORT: content outside the
                // (width × height) box is clipped unless overflow:visible.
                // overflow is not inherited, so the symbol's own style decides;
                // the parser has already applied attributes, inline style and
                // `<style>` rules to it. null/HIDDEN/AUTO/SCROLL all clip; only
                // an explicit VISIBLE suppresses the clip.
                // Synthesized as a regular clipPath node +
                // reference so projection needs no special case; a clip-path
                // already on the use chains through the synthetic
                // definition's own style. A filter takes what is clipped, so with
                // one on the use or the symbol the clip has a group of its own.
                if (clipBox != null) {
                    // One use stands at several places when its parent is used again, each with a viewport of its own.
                    val clipId = "$USE_VIEWPORT_CLIP_PREFIX${use.nodeId}$clipBox"
                    if (!clipsInside) {
                        SvgG(
                            nodeId = use.nodeId,
                            children = persistentListOf(viewportClipPath(clipId, clipBox, Style(clipPath = use.style.clipPath)), inner),
                            style = use.style.copy(clipPath = ClipPathValue.Ref(clipId)),
                            transform = outerTransform,
                            id = use.id,
                            data = use.data,
                            effect = use.effect,
                        )
                    } else {
                        val clip = viewportClipPath(clipId, clipBox, Style(), fit.inverse())
                        val clipped = SvgG(NodeId.mint(), inner.children, style = Style(clipPath = ClipPathValue.Ref(clipId)))
                        useWrapper(use, outerTransform, listOf(inner.copy(children = persistentListOf(clip, clipped))))
                    }
                } else {
                    useWrapper(use, outerTransform, listOf(inner))
                }
            }

            is SvgUse -> {
                when (val expanded = expandUse(target, expansion, targetPlace)) {
                    // The inner use was dropped (cycle / unresolved): this
                    // use's content is empty — drop it too.
                    null -> {
                        null
                    }

                    is SvgGraphic -> {
                        if (place.isClipChild) {
                            useWrapper(
                                use,
                                outerTransform,
                                listOf(substituteContextPaint(reidentNode(expanded), use.style.fill, use.style.stroke)),
                            )
                        } else {
                            copyOfShape(use, expanded, outerTransform)
                        }
                    }

                    is SvgG,
                    is SvgSvg,
                    is SvgDefs,
                    is SvgSymbol,
                    is SvgClipPath,
                    is SvgMask,
                    is SvgMarker,
                    is SvgFilter,
                    is SvgUse,
                    is SvgTitle,
                    is SvgDesc,
                    is SvgMetadata,
                    is SvgLinearGradient,
                    is SvgRadialGradient,
                    is SvgPattern,
                    is SvgSolidColor,
                    is SvgView,
                    -> {
                        val innerUse =
                            if (use.effect != null) {
                                use.copy(id = null, data = persistentMapOf(), effect = null, style = Style())
                            } else {
                                use
                            }
                        val innerTransform =
                            if (use.effect != null) {
                                Affine.identity()
                            } else {
                                outerTransform
                            }
                        val copy = copyOfShapeCopy(innerUse, expanded, innerTransform)
                        if (copy == null) {
                            useWrapper(
                                use,
                                outerTransform,
                                listOf(substituteContextPaint(reidentNode(expanded), use.style.fill, use.style.stroke)),
                            )
                        } else if (use.effect != null) {
                            if (expansion.admits(Extent(1, extentOf(copy).levelsBelow + 1), place.level)) {
                                useWrapper(use.copy(nodeId = NodeId.mint()), outerTransform, listOf(copy))
                            } else {
                                null
                            }
                        } else {
                            copy
                        }
                    }
                }
            }

            is SvgSvg,
            is SvgDefs,
            is SvgClipPath,
            is SvgMask,
            is SvgMarker,
            is SvgFilter,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgPattern,
            is SvgSolidColor,
            is SvgView,
            -> {
                expansion.onIssue.report(
                    SvgIssue(
                        Severity.Warning,
                        "use href '#${refId.issueValue()}' targets a non-renderable element; node dropped",
                        source = null,
                    ),
                )
                null
            }
        }
    }

    /**
     * The `<g>` wrapper a non-shape `<use>` expands into: carries the
     * use's NodeId/style and the composed [outerTransform] over the
     * (re-identified) expanded target [children].
     */
    private fun useWrapper(
        use: SvgUse,
        outerTransform: Affine,
        children: List<SvgNode>,
    ): SvgG =
        SvgG(
            nodeId = use.nodeId,
            children = children.toPersistentList(),
            style = use.style,
            transform = outerTransform,
            id = use.id,
            data = use.data,
            effect = use.effect,
        )

    /**
     * What [use] makes of one shape: a bare clone, or a [shapeCopyGroup]
     * around it when the `<use>` or the shape has a `transform-origin`.
     * Each transform turns around its own origin, and that point depends on the
     * font size and the viewport, which the later stages know.
     */
    private fun copyOfShape(
        use: SvgUse,
        target: SvgGraphic,
        outerTransform: Affine,
    ): SvgNode {
        if (use.effect != null && target.effect != null) {
            val innerUse = use.copy(id = null, data = persistentMapOf(), effect = null)
            return useWrapper(
                use.copy(nodeId = NodeId.mint()),
                outerTransform,
                listOf(
                    substituteContextPaint(
                        inlineShape(innerUse, target, target.transform, target.style),
                        use.style.fill,
                        use.style.stroke,
                    ),
                ),
            )
        }
        val style = target.style.foldUseLayer(use.style)
        return if (use.style.transformOrigin == null && target.style.transformOrigin == null) {
            inlineShape(use, target, outerTransform * target.transform, style)
        } else {
            val anonymous = use.copy(id = null, data = persistentMapOf())
            val shape = inlineShape(anonymous, target, target.transform, style.copy(transformOrigin = target.style.transformOrigin))
            shapeCopyGroup(use, outerTransform, shape)
        }
    }

    /**
     * Inline a graphics-leaf target: the clone carries the use's
     * NodeId, the composed [transform] and the folded [style]. Total over
     * [SvgGraphic] — no unreachable arms.
     */
    private fun inlineShape(
        use: SvgUse,
        target: SvgGraphic,
        transform: Affine,
        style: Style,
    ): SvgGraphic =
        when (target) {
            is SvgCircle -> {
                target.copy(
                    nodeId = use.nodeId,
                    id = use.id,
                    data = use.data,
                    transform = transform,
                    style = style,
                    effect = target.effect ?: use.effect,
                )
            }

            is SvgRect -> {
                target.copy(
                    nodeId = use.nodeId,
                    id = use.id,
                    data = use.data,
                    transform = transform,
                    style = style,
                    effect = target.effect ?: use.effect,
                )
            }

            is SvgEllipse -> {
                target.copy(
                    nodeId = use.nodeId,
                    id = use.id,
                    data = use.data,
                    transform = transform,
                    style = style,
                    effect = target.effect ?: use.effect,
                )
            }

            is SvgLine -> {
                target.copy(
                    nodeId = use.nodeId,
                    id = use.id,
                    data = use.data,
                    transform = transform,
                    style = style,
                    effect = target.effect ?: use.effect,
                )
            }

            is SvgPolygon -> {
                target.copy(
                    nodeId = use.nodeId,
                    id = use.id,
                    data = use.data,
                    transform = transform,
                    style = style,
                    effect = target.effect ?: use.effect,
                )
            }

            is SvgPolyline -> {
                target.copy(
                    nodeId = use.nodeId,
                    id = use.id,
                    data = use.data,
                    transform = transform,
                    style = style,
                    effect = target.effect ?: use.effect,
                )
            }

            is SvgPath -> {
                target.copy(
                    nodeId = use.nodeId,
                    id = use.id,
                    data = use.data,
                    transform = transform,
                    style = style,
                    effect = target.effect ?: use.effect,
                )
            }

            is SvgImage -> {
                target.copy(
                    nodeId = use.nodeId,
                    id = use.id,
                    data = use.data,
                    transform = transform,
                    style = style,
                    effect = target.effect ?: use.effect,
                )
            }

            is SvgText -> {
                target.copy(
                    nodeId = use.nodeId,
                    id = use.id,
                    data = use.data,
                    transform = transform,
                    style = style,
                    effect = target.effect ?: use.effect,
                )
            }
        }

    /**
     * The symbol's viewport box: the use's declared `width`/`height`,
     * each dimension falling back to that of the viewport [around] the use
     * (the spec's `100%` default). `null` when no size is derivable at all.
     */
    private fun viewportBox(
        use: SvgUse,
        around: Size?,
    ): Size? {
        val width = use.width ?: around?.width ?: return null
        val height = use.height ?: around?.height ?: return null
        return Size(width, height)
    }

    /** The viewBox→viewport fit, identity when the symbol has no viewBox. */
    private fun viewBoxFor(
        symbol: SvgSymbol,
        box: Size,
    ): Affine {
        val viewBox = symbol.viewBox ?: return Affine.identity()
        return viewBoxFit(viewBox, box, symbol.preserveAspectRatio)
    }
}

/** The `<clipPath>` that stands for the [box] of a symbol; [transform] leads from the units of the box to those around it. */
private fun viewportClipPath(
    id: String,
    box: Size,
    style: Style,
    transform: Affine = Affine.identity(),
): SvgClipPath =
    SvgClipPath(
        nodeId = NodeId.mint(),
        id = id,
        children =
            persistentListOf(
                SvgRect(nodeId = NodeId.mint(), x = 0f, y = 0f, width = box.width, height = box.height, transform = transform),
            ),
        style = style,
    )

/** The ids of a use cycle as its message quotes them, each one bounded, and of a long chain only its ends. */
private fun quotedChain(ids: Set<String>): List<String> {
    val quoted = ids.map { it.issueValue() }
    return if (quoted.size <= CYCLE_HEAD + 1) {
        quoted
    } else {
        quoted.take(CYCLE_HEAD) + ELLIPSIS + quoted.last()
    }
}

/**
 * Deep-clone [node] with FRESH [NodeId]s throughout the subtree — clones of one
 * definition used at multiple vertices must not collide in identity indices.
 *
 * [withNodeId] re-mints this node's identity; containers then recurse through
 * [withChildren], leaves are already complete once their own id is replaced.
 * [SvgPattern] tile children are NOT inside the container-tree (the type is not
 * an [SvgContainer]), so they must be re-identified explicitly in that arm.
 * Copied definitions lose their SVG `id`, see [withoutDefinitionId].
 *
 * Package-internal so both [InliningExpandUses] and
 * [com.parsleyj.vektor.core.projection.internal.domain.MarkerProjection] can share this
 * logic without duplication.
 */
internal fun reidentNode(node: SvgNode): SvgNode {
    val fresh = withoutDefinitionId(node.withNodeId(NodeId.mint()))
    return when (fresh) {
        is SvgContainer -> fresh.withChildren(fresh.children.map(::reidentNode).toPersistentList())

        is SvgGraphic,
        is SvgUse,
        is SvgFilter,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgLinearGradient,
        is SvgRadialGradient,
        -> fresh

        // Tile children are NOT in the container-tree (not an SvgContainer),
        // so they must be re-identified explicitly here rather than via
        // the SvgContainer arm's withChildren recursion.
        is SvgPattern -> fresh.copy(tile = fresh.tile.map(::reidentNode).toPersistentList())
    }
}

/**
 * [node] without its `id` when it is a definition whose content inherits. The copy sits in a `<use>` and
 * inherits from it, and a reference must find the original, also when the copy comes first in the document.
 * The clip that stands for the viewport of a nested `<use>` has no original outside the copy, so it keeps its id.
 */
private fun withoutDefinitionId(node: SvgNode): SvgNode =
    when (node) {
        is SvgClipPath -> {
            if (node.id?.startsWith(USE_VIEWPORT_CLIP_PREFIX) == true) {
                node
            } else {
                node.copy(id = null)
            }
        }

        is SvgMask -> {
            node.copy(id = null)
        }

        is SvgMarker -> {
            node.copy(id = null)
        }

        is SvgPattern -> {
            node.copy(id = null)
        }

        is SvgLinearGradient -> {
            node.copy(id = null)
        }

        is SvgRadialGradient -> {
            node.copy(id = null)
        }

        is SvgGraphic,
        is SvgSvg,
        is SvgG,
        is SvgDefs,
        is SvgSymbol,
        is SvgUse,
        is SvgFilter,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> {
            node
        }
    }

/**
 * Substitute the SVG 2 context-paint sentinels ([Paint.ContextFill] /
 * [Paint.ContextStroke]) throughout [node]'s subtree with the
 * referencing element's paints: [contextFill] and [contextStroke]. A `null`
 * replacement REMOVES the property (the clone then inherits through its
 * instantiation position — how `<use>` shadow content picks up the use
 * element's computed paints). Recurses through container children and
 * `<text>` run styles; nodes without a context sentinel are returned as-is.
 *
 * Shared by [InliningExpandUses] (use shadow trees, null replacements) and
 * [com.parsleyj.vektor.core.projection.internal.domain.MarkerProjection] (marker
 * content, replaced with the marker-bearing shape's resolved paints).
 */
internal fun substituteContextPaint(
    node: SvgNode,
    contextFill: Paint?,
    contextStroke: Paint?,
): SvgNode {
    val restyled: SvgNode =
        if (node is SvgStylable) {
            val style = rewriteStyleContextPaint(node.style, contextFill, contextStroke)
            if (style != node.style) {
                node.withStyle(style)
            } else {
                node
            }
        } else {
            node
        }
    val withRuns =
        if (restyled is SvgText) {
            restyled.copy(
                runs =
                    restyled.runs
                        .map { substituteRunContextPaint(it, contextFill, contextStroke) }
                        .toPersistentList(),
            )
        } else {
            restyled
        }
    return when (withRuns) {
        is SvgContainer -> {
            withRuns.withChildren(
                withRuns.children
                    .map { substituteContextPaint(it, contextFill, contextStroke) }
                    .toPersistentList(),
            )
        }

        else -> {
            withRuns
        }
    }
}

/** Map a context-paint sentinel to its replacement; all other paints pass through. */
private fun resolveContextPaint(
    paint: Paint?,
    contextFill: Paint?,
    contextStroke: Paint?,
): Paint? =
    when (paint) {
        Paint.ContextFill -> contextFill
        Paint.ContextStroke -> contextStroke
        else -> paint
    }

/** Apply [resolveContextPaint] to the fill and stroke of a style and of its text lines; identity when none is a sentinel. */
private fun rewriteStyleContextPaint(
    style: Style,
    contextFill: Paint?,
    contextStroke: Paint?,
): Style {
    val newFill = resolveContextPaint(style.fill, contextFill, contextStroke)
    val newStroke = resolveContextPaint(style.stroke, contextFill, contextStroke)
    val newLines = style.textDecoration?.mapPainters { rewriteStyleContextPaint(it, contextFill, contextStroke) }
    return if (newFill != style.fill || newStroke != style.stroke || newLines != style.textDecoration) {
        style.copy(fill = newFill, stroke = newStroke, textDecoration = newLines)
    } else {
        style
    }
}

/** Recurse [substituteContextPaint]'s style rewrite through a `<text>` run tree. */
private fun substituteRunContextPaint(
    run: SvgTextRun,
    contextFill: Paint?,
    contextStroke: Paint?,
): SvgTextRun =
    when (run) {
        is SvgTextRun.Text -> {
            run
        }

        is SvgTextRun.Tspan -> {
            run.copy(
                style = rewriteStyleContextPaint(run.style, contextFill, contextStroke),
                runs = run.runs.map { substituteRunContextPaint(it, contextFill, contextStroke) }.toPersistentList(),
            )
        }

        is SvgTextRun.Tref -> {
            run.copy(style = rewriteStyleContextPaint(run.style, contextFill, contextStroke))
        }

        is SvgTextRun.TextPath -> {
            run.copy(
                style = rewriteStyleContextPaint(run.style, contextFill, contextStroke),
                runs = run.runs.map { substituteRunContextPaint(it, contextFill, contextStroke) }.toPersistentList(),
            )
        }
    }

/**
 * Fold a `<use>`'s style UNDER this (the target's own) style — the
 * use acts as one extra cascade layer between the target and the
 * use-site parent:
 *
 * - inherited properties: the target's own value wins; the use's
 *   value fills the gap;
 * - `opacity` (non-inherited, group-multiplicative): the two values
 *   MULTIPLY — a use layer composites its content like a group;
 * - `clip-path` (non-inherited): the target's own wins; the use's
 *   applies only when the target has none (with shape-only content
 *   the use's content bounds equal the shape's, so resolving the
 *   region against the clone is equivalent);
 * - `text-decoration`: the lines of both, each with the paints of its own element.
 * - context paints: a target `context-fill`/`context-stroke`
 *   defers to the USE's corresponding paint (which may itself be unset —
 *   the clone then inherits the use element's computed value through its
 *   instantiation position).
 */
internal fun Style.foldUseLayer(use: Style): Style {
    val acc = StyleAccumulator()
    for (row in presentationProps) {
        when (row.cssName) {
            // Specials: bespoke fold semantics, kept explicit (see the KDoc above).
            fillProp.cssName, strokeProp.cssName, opacityProp.cssName, displayProp.cssName -> Unit

            else -> foldGenericRow(row, this, use, acc)
        }
    }
    acc.fill = resolveContextPaint(fill, use.fill, use.stroke) ?: use.fill
    acc.stroke = resolveContextPaint(stroke, use.fill, use.stroke) ?: use.stroke
    acc.opacity =
        when {
            opacity == null -> use.opacity
            use.opacity == null -> opacity
            else -> opacity * use.opacity
        }
    // display is NOT inherited; a display:none <use> suppresses the entire subtree
    // unconditionally — the use's None beats the target's own non-null display.
    // In all other cases the target's own value wins over the use's.
    acc.display =
        if (use.display == Display.None) {
            Display.None
        } else {
            (display ?: use.display)
        }
    val style = acc.toStyle()
    if (style.textDecoration == null) {
        return style
    }
    val around = use.textDecoration?.within(around = null, use)
    return style.copy(textDecoration = textDecoration?.within(around, style) ?: around)
}

/**
 * Folds one generic (non-special) row: the target's own value wins;
 * the use's value fills the gap. A file-level helper (not inlined into
 * [foldUseLayer]'s loop body) so the per-row type parameter `T` of
 * [StyleProp] stays scoped to a single call, per the no-local-functions
 * house rule.
 */
private fun <T> foldGenericRow(
    row: StyleProp<T, *>,
    target: Style,
    use: Style,
    acc: StyleAccumulator,
) {
    row.writeInto(acc, row.get(target) ?: row.get(use))
}
