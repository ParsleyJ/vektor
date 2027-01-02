package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.internal.domain.isCollapsed
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgGraphic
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
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.model.internal.domain.svgG
import com.parsleyj.vektor.document.model.internal.domain.withChildren
import com.parsleyj.vektor.document.model.internal.domain.withChildrenOf
import com.parsleyj.vektor.document.model.internal.domain.withEdits
import com.parsleyj.vektor.document.model.internal.domain.withId
import com.parsleyj.vektor.document.model.internal.domain.withNodeId
import com.parsleyj.vektor.document.model.internal.domain.withRuns
import com.parsleyj.vektor.document.model.internal.domain.withStyle
import com.parsleyj.vektor.document.model.internal.domain.withTile
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.projection.internal.domain.rootViewportOf
import com.parsleyj.vektor.document.projection.internal.domain.viewportInside
import com.parsleyj.vektor.document.projection.internal.domain.withoutTransformOrigin
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.StyleAccumulator
import com.parsleyj.vektor.document.style.internal.domain.StyleProp
import com.parsleyj.vektor.document.style.internal.domain.displayProp
import com.parsleyj.vektor.document.style.internal.domain.fillProp
import com.parsleyj.vektor.document.style.internal.domain.mapPainters
import com.parsleyj.vektor.document.style.internal.domain.opacityProp
import com.parsleyj.vektor.document.style.internal.domain.presentationProps
import com.parsleyj.vektor.document.style.internal.domain.strokeProp
import com.parsleyj.vektor.document.style.internal.domain.within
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
    fun inside(node: SvgNode): UsePlace =
        UsePlace(
            enclosing = node.id?.let { enclosing + it } ?: enclosing,
            viewport = viewportInside(node = node, around = viewport),
            level =
                level + 1,
        )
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
 * order is stated once at `ProjectAssembly.pipeline().renderTree`.
 */
public fun interface ExpandUses {
    /** Rewrites the document of [expansion] within its limits. */
    public fun expand(expansion: Expansion): SvgDocument

    /** Rewrites [doc] within the limits it has by itself. */
    public operator fun invoke(
        doc: SvgDocument,
        onIssue: IssueSink,
    ): SvgDocument = expand(expansion = Expansion(doc = doc, onIssue = onIssue))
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
public class InliningExpandUses : ExpandUses {
    override fun expand(expansion: Expansion): SvgDocument {
        val doc = expansion.doc
        val newChildren =
            expandChildren(
                children = doc.root.children,
                expansion = expansion,
                place = UsePlace(enclosing = emptySet(), viewport = rootViewportOf(root = doc.root), level = TOP_LEVEL),
            )
                ?: return doc
        return SvgDocument.fromRoot(root = doc.root.withChildrenOf(newChildren = newChildren))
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
                val expanded = expandNode(node = child, expansion = expansion, place = place)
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
                expandUse(use = node, expansion = expansion, place = place)
            }

            is SvgClipPath -> {
                expandChildren(
                    children = node.children,
                    expansion = expansion,
                    place = place.inside(node = node).copy(isClipChild = true),
                )?.let { node.withChildren(newChildren = it) } ?: node
            }

            is SvgContainer -> {
                expandInto(node = node, expansion = expansion, place = place) { node.withChildren(newChildren = it) }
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
                    expandChildren(children = node.tile, expansion = expansion, place = place.inside(node = node))
                        ?: return node
                node.withTile(
                    tile =
                        expandedTile.ifEmpty {
                            persistentListOf(svgG(nodeId = node.tile.first().nodeId, children = persistentListOf()))
                        },
                )
            }
        }

    /** Recurse into a container, adding its id to the ancestor set. */
    private inline fun expandInto(
        node: SvgContainer,
        expansion: Expansion,
        place: UsePlace,
        rebuild: (PersistentList<SvgNode>) -> SvgContainer,
    ): SvgContainer =
        expandChildren(
            children = node.children,
            expansion = expansion,
            place = place.inside(node = node),
        )?.let(block = rebuild)
            ?: node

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
                expansion.doc.nodeById(svgId = refId)
            }
        val box = viewportBox(use = use, around = place.viewport)
        val shapeUse =
            if (place.isClipChild) {
                use.withEdits(effect = null)
            } else {
                use
            }
        if (!expansion.admits(
                replacement = replacementExtent(use = shapeUse, target = target, box = box),
                level = place.level,
            )
        ) {
            return null
        }
        if (refId in place.enclosing) {
            expansion.onIssue.report(
                issue =
                    SvgIssue(
                        severity = Severity.Error,
                        message = "use cycle: ${quotedChain(
                            ids = place.enclosing,
                        ).joinToString(separator = " -> ")} -> ${refId.issueValue()}; dropping the repeating <use>",
                        source = null,
                    ),
            )
            return null
        }
        if (target == null) {
            expansion.onIssue.report(
                issue =
                    SvgIssue(
                        severity = Severity.Warning,
                        message = "unresolved use href '#${refId.issueValue()}'; node dropped",
                        source = null,
                    ),
            )
            return null
        }
        val targetPlace = place.copy(enclosing = place.enclosing + refId, level = place.level + 1)
        // The x/y translate is APPENDED to the use's own transform
        // (SVG2: rendered as a <g> with translate(x,y) added to the
        // END of the transform list).
        val outerTransform = use.transform * Affine.translate(tx = use.x, ty = use.y)
        return when (target) {
            is SvgGraphic -> {
                copyOfShape(use = shapeUse, target = target, outerTransform = outerTransform)
            }

            is SvgG -> {
                val sizedTarget = viewportSizedForUse(target = target, use = use)
                val expanded =
                    expandChildren(
                        children = sizedTarget.children,
                        expansion = expansion,
                        place = targetPlace.inside(node = sizedTarget),
                    )?.let { sizedTarget.withChildrenOf(newChildren = it) } ?: sizedTarget
                // Context paints in the shadow tree defer to the use element's
                // paints; an unset use paint lowers the sentinel to
                // plain inheritance through the wrapper.
                useWrapper(
                    use = use,
                    outerTransform = outerTransform,
                    children =
                        listOf(
                            element =
                                substituteContextPaint(
                                    node = reidentNode(node = expanded),
                                    contextFill = use.style.fill,
                                    contextStroke = use.style.stroke,
                                ),
                        ),
                )
            }

            is SvgSymbol -> {
                val fit = box?.let { viewBoxFor(symbol = target, box = it) } ?: Affine.identity()
                val clipBox = viewportClip(symbol = target, box = box)
                val clipsInside = clipBox != null && isClippedInside(use = use, symbol = target) && !fit.isCollapsed
                val symbolPlace = targetPlace.inside(node = target)
                val contentPlace =
                    symbolPlace.copy(
                        viewport = target.viewBox?.let { Size(width = it.width, height = it.height) } ?: box,
                        level =
                            if (clipsInside) {
                                symbolPlace.level + 1
                            } else {
                                symbolPlace.level
                            },
                    )
                val expandedChildren =
                    expandChildren(children = target.children, expansion = expansion, place = contentPlace)
                        ?: target.children
                // The symbol's own `transform` is IGNORED (SVG 1.1
                // semantics; resvg structure/symbol/with-transform).
                val inner =
                    svgG(
                        nodeId = NodeId.mint(),
                        children =
                            expandedChildren
                                .map {
                                    substituteContextPaint(
                                        node = reidentNode(node = it),
                                        contextFill = use.style.fill,
                                        contextStroke = use.style.stroke,
                                    )
                                }.toPersistentList(),
                        style = target.style.withoutTransformOrigin(),
                        transform = fit,
                        data =
                            symbolContentData(
                                width = target.viewBox?.width ?: use.width,
                                height =
                                    target.viewBox?.height ?: use.height,
                            ),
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
                        svgG(
                            nodeId = use.nodeId,
                            children =
                                persistentListOf(
                                    viewportClipPath(
                                        id = clipId,
                                        box = clipBox,
                                        style = Style(clipPath = use.style.clipPath),
                                    ),
                                    inner,
                                ),
                            style = use.style.copy(clipPath = ClipPathValue.Ref(id = clipId)),
                            transform = outerTransform,
                            id = use.id,
                            data = use.data,
                            effect = use.effect,
                        )
                    } else {
                        val clip =
                            viewportClipPath(id = clipId, box = clipBox, style = Style(), transform = fit.inverse())
                        val clipped =
                            svgG(
                                nodeId = NodeId.mint(),
                                children = inner.children,
                                style = Style(clipPath = ClipPathValue.Ref(id = clipId)),
                            )
                        useWrapper(
                            use = use,
                            outerTransform = outerTransform,
                            children =
                                listOf(
                                    element = inner.withChildrenOf(newChildren = persistentListOf(clip, clipped)),
                                ),
                        )
                    }
                } else {
                    useWrapper(use = use, outerTransform = outerTransform, children = listOf(element = inner))
                }
            }

            is SvgUse -> {
                when (val expanded = expandUse(use = target, expansion = expansion, place = targetPlace)) {
                    // The inner use was dropped (cycle / unresolved): this
                    // use's content is empty — drop it too.
                    null -> {
                        null
                    }

                    is SvgGraphic -> {
                        if (place.isClipChild) {
                            useWrapper(
                                use = use,
                                outerTransform = outerTransform,
                                children =
                                    listOf(
                                        element =
                                            substituteContextPaint(
                                                node = reidentNode(node = expanded),
                                                contextFill = use.style.fill,
                                                contextStroke = use.style.stroke,
                                            ),
                                    ),
                            )
                        } else {
                            copyOfShape(use = use, target = expanded, outerTransform = outerTransform)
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
                        expandChainedCopy(
                            use = use,
                            expanded = expanded,
                            outerTransform = outerTransform,
                            expansion = expansion,
                            place = place,
                        )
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
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "use href '#${refId.issueValue()}' targets a non-renderable element; node dropped",
                            source = null,
                        ),
                )
                null
            }
        }
    }

    private fun expandChainedCopy(
        use: SvgUse,
        expanded: SvgNode,
        outerTransform: Affine,
        expansion: Expansion,
        place: UsePlace,
    ): SvgNode? {
        val innerUse =
            if (use.effect != null) {
                use.withEdits(id = null, data = persistentMapOf(), effect = null, style = Style())
            } else {
                use
            }
        val innerTransform =
            if (use.effect != null) {
                Affine.identity()
            } else {
                outerTransform
            }
        val copy = copyOfShapeCopy(use = innerUse, expanded = expanded, outerTransform = innerTransform)
        if (copy == null) {
            return useWrapper(
                use = use,
                outerTransform = outerTransform,
                children =
                    listOf(
                        element =
                            substituteContextPaint(
                                node = reidentNode(node = expanded),
                                contextFill = use.style.fill,
                                contextStroke = use.style.stroke,
                            ),
                    ),
            )
        }
        if (use.effect == null) {
            return copy
        }
        return if (expansion.admits(
                replacement =
                    Extent(
                        elements = 1,
                        levelsBelow =
                            extentOf(node = copy).levelsBelow + 1,
                    ),
                level = place.level,
            )
        ) {
            useWrapper(
                use = use.withEdits(nodeId = NodeId.mint()),
                outerTransform = outerTransform,
                children = listOf(element = copy),
            )
        } else {
            null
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
        svgG(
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
        if (needsShapeEffectWrapper(use = use, target = target)) {
            val innerUse = use.withEdits(id = null, data = persistentMapOf(), effect = null)
            return useWrapper(
                use = use.withEdits(nodeId = NodeId.mint()),
                outerTransform = outerTransform,
                children =
                    listOf(
                        element =
                            substituteContextPaint(
                                node =
                                    inlineShape(
                                        use = innerUse,
                                        target = target,
                                        transform = target.transform,
                                        style = target.style,
                                    ),
                                contextFill = use.style.fill,
                                contextStroke = use.style.stroke,
                            ),
                    ),
            )
        }
        val style = target.style.foldUseLayer(use = use.style)
        return if (use.style.transformOrigin == null && target.style.transformOrigin == null) {
            inlineShape(use = use, target = target, transform = outerTransform * target.transform, style = style)
        } else {
            val anonymous = use.withEdits(id = null, data = persistentMapOf())
            val shape =
                inlineShape(
                    use = anonymous,
                    target = target,
                    transform = target.transform,
                    style = style.copy(transformOrigin = target.style.transformOrigin),
                )
            shapeCopyGroup(use = use, outerTransform = outerTransform, content = shape)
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
        return Size(width = width, height = height)
    }

    /** The viewBox→viewport fit, identity when the symbol has no viewBox. */
    private fun viewBoxFor(
        symbol: SvgSymbol,
        box: Size,
    ): Affine {
        val viewBox = symbol.viewBox ?: return Affine.identity()
        return viewBoxFit(viewBox = viewBox, canvas = box, par = symbol.preserveAspectRatio)
    }
}

/** The `<clipPath>` that stands for the [box] of a symbol; [transform] leads from the units of the box to those around it. */
private fun viewportClipPath(
    id: String,
    box: Size,
    style: Style,
    transform: Affine = Affine.identity(),
): SvgClipPath =
    Build.clipPath(
        children =
            persistentListOf(
                Build.rect(
                    x = 0f,
                    y = 0f,
                    width = box.width,
                    height = box.height,
                    transform = transform,
                ),
            ),
        id = id,
        style = style,
    )

/** The ids of a use cycle as its message quotes them, each one bounded, and of a long chain only its ends. */
private fun quotedChain(ids: Set<String>): List<String> {
    val quoted = ids.map { it.issueValue() }
    return if (quoted.size <= CYCLE_HEAD + 1) {
        quoted
    } else {
        quoted.take(n = CYCLE_HEAD) + ELLIPSIS + quoted.last()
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
 * [com.parsleyj.vektor.shared.project.domain.MarkerProjection] can share this
 * logic without duplication.
 */
internal fun reidentNode(node: SvgNode): SvgNode {
    val fresh = withoutDefinitionId(node = node.withNodeId(nodeId = NodeId.mint()))
    return when (fresh) {
        is SvgContainer ->
            fresh.withChildren(
                newChildren = fresh.children.map(transform = ::reidentNode).toPersistentList(),
            )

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
        is SvgPattern -> fresh.withTile(tile = fresh.tile.map(transform = ::reidentNode).toPersistentList())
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
            if (node.id?.startsWith(prefix = USE_VIEWPORT_CLIP_PREFIX) == true) {
                node
            } else {
                node.withId(id = null)
            }
        }

        is SvgMask -> {
            node.withId(id = null)
        }

        is SvgMarker -> {
            node.withId(id = null)
        }

        is SvgPattern -> {
            node.withId(id = null)
        }

        is SvgLinearGradient -> {
            node.withId(id = null)
        }

        is SvgRadialGradient -> {
            node.withId(id = null)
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
 * [com.parsleyj.vektor.shared.project.domain.MarkerProjection] (marker
 * content, replaced with the marker-bearing shape's resolved paints).
 */
internal fun substituteContextPaint(
    node: SvgNode,
    contextFill: Paint?,
    contextStroke: Paint?,
): SvgNode {
    val restyled: SvgNode =
        if (node is SvgStylable) {
            val style =
                rewriteStyleContextPaint(style = node.style, contextFill = contextFill, contextStroke = contextStroke)
            if (style != node.style) {
                node.withStyle(style = style)
            } else {
                node
            }
        } else {
            node
        }
    val withRuns =
        if (restyled is SvgText) {
            restyled.withRuns(
                runs =
                    restyled.runs
                        .map {
                            substituteRunContextPaint(
                                run = it,
                                contextFill = contextFill,
                                contextStroke = contextStroke,
                            )
                        }.toPersistentList(),
            )
        } else {
            restyled
        }
    return when (withRuns) {
        is SvgContainer -> {
            withRuns.withChildren(
                newChildren =
                    withRuns.children
                        .map {
                            substituteContextPaint(
                                node = it,
                                contextFill = contextFill,
                                contextStroke = contextStroke,
                            )
                        }.toPersistentList(),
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
    val newFill = resolveContextPaint(paint = style.fill, contextFill = contextFill, contextStroke = contextStroke)
    val newStroke = resolveContextPaint(paint = style.stroke, contextFill = contextFill, contextStroke = contextStroke)
    val newLines =
        style.textDecoration?.mapPainters {
            rewriteStyleContextPaint(style = it, contextFill = contextFill, contextStroke = contextStroke)
        }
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
                style =
                    rewriteStyleContextPaint(
                        style = run.style,
                        contextFill = contextFill,
                        contextStroke = contextStroke,
                    ),
                runs =
                    run.runs
                        .map {
                            substituteRunContextPaint(
                                run = it,
                                contextFill = contextFill,
                                contextStroke = contextStroke,
                            )
                        }.toPersistentList(),
            )
        }

        is SvgTextRun.Tref -> {
            run.copy(
                style =
                    rewriteStyleContextPaint(
                        style = run.style,
                        contextFill = contextFill,
                        contextStroke = contextStroke,
                    ),
            )
        }

        is SvgTextRun.TextPath -> {
            run.copy(
                style =
                    rewriteStyleContextPaint(
                        style = run.style,
                        contextFill = contextFill,
                        contextStroke = contextStroke,
                    ),
                runs =
                    run.runs
                        .map {
                            substituteRunContextPaint(
                                run = it,
                                contextFill = contextFill,
                                contextStroke = contextStroke,
                            )
                        }.toPersistentList(),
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

            else -> foldGenericRow(row = row, target = this, use = use, acc = acc)
        }
    }
    acc.fill = resolveContextPaint(paint = fill, contextFill = use.fill, contextStroke = use.stroke) ?: use.fill
    acc.stroke = resolveContextPaint(paint = stroke, contextFill = use.fill, contextStroke = use.stroke) ?: use.stroke
    val ownOpacity = opacity
    val useOpacity = use.opacity
    acc.opacity =
        when {
            ownOpacity == null -> useOpacity
            useOpacity == null -> ownOpacity
            else -> ownOpacity * useOpacity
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
    val around = use.textDecoration?.within(around = null, style = use)
    return style.copy(textDecoration = textDecoration?.within(around = around, style = style) ?: around)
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
