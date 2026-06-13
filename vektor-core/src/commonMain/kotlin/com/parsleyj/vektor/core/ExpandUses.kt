package com.parsleyj.vektor.core

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * Pipeline stage 1: rewrite the document so every `<use>` reference
 * is replaced by an inlined copy of its referent. After this stage,
 * the projection logic never has to follow a reference.
 *
 * Runs BEFORE the style cascade, so inlined clones inherit from their
 * use site — the spec's shadow-tree inheritance falls out for free.
 */
internal fun interface ExpandUses {
    operator fun invoke(doc: SvgDocument, onIssue: IssueSink): SvgDocument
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
 *   legal clip child, while container content is not.
 * - CONTAINER target (`<g>`) → an [SvgG] wrapper carrying the use's
 *   NodeId, style, and `use.transform * translate(x,y)`; the cloned
 *   target keeps its own transform/style inside.
 * - `<symbol>` target → the same wrapper, holding an inner [SvgG]
 *   whose transform appends the [viewBoxFit] of the symbol's viewBox
 *   into the use's `width`/`height` box (falling back to the root
 *   viewport's size, then to no fit).
 * - `<use>` target → expanded recursively; a chain bottoming out in a
 *   shape stays a bare shape (transforms and style layers fold).
 *
 * Cloned DESCENDANTS get fresh [NodeId]s — one definition used twice
 * must not produce colliding identities; only the top-level node of
 * each expansion reuses the use's own NodeId (D16).
 *
 * Lenient corners (reported through the [IssueSink], never thrown):
 * - unresolved href → Warning, node dropped;
 * - reference cycle → Error at the repeating edge, node dropped;
 * - non-renderable target (clipPath, defs, a11y nodes) → Warning,
 *   node dropped.
 */
internal class InliningExpandUses : ExpandUses {

    override fun invoke(doc: SvgDocument, onIssue: IssueSink): SvgDocument {
        val newChildren = expandChildren(doc.root.children, doc, onIssue, emptySet())
            ?: return doc
        return SvgDocument.wrap(doc.root.copy(children = newChildren))
    }

    /**
     * Expand every `<use>` under [children]. Returns `null` when
     * nothing changed, so untouched subtrees keep reference identity
     * (the structural-sharing contract).
     *
     * [stack] holds the ids that would make a reference circular: the
     * targets currently being expanded PLUS the ids of enclosing
     * containers (a use referencing its own ancestor is the indirect
     * recursion the spec calls out — pinned by the resvg
     * structure/use/indirect-recursive fixtures).
     */
    private fun expandChildren(
        children: ImmutableList<SvgNode>,
        doc: SvgDocument,
        onIssue: IssueSink,
        stack: Set<String>,
    ): PersistentList<SvgNode>? {
        var changed = false
        val out = children.mapNotNull { child ->
            val expanded = expandNode(child, doc, onIssue, stack)
            if (expanded !== child) changed = true
            expanded
        }
        return if (changed) out.toPersistentList() else null
    }

    /** Rewrite [node]'s subtree; `null` means "drop the node". */
    private fun expandNode(
        node: SvgNode,
        doc: SvgDocument,
        onIssue: IssueSink,
        stack: Set<String>,
    ): SvgNode? = when (node) {
        is SvgUse -> expandUse(node, doc, onIssue, stack)
        is SvgSvg -> expandInto(node, doc, onIssue, stack) { node.copy(children = it) }
        is SvgG -> expandInto(node, doc, onIssue, stack) { node.copy(children = it) }
        is SvgDefs -> expandInto(node, doc, onIssue, stack) { node.copy(children = it) }
        is SvgSymbol -> expandInto(node, doc, onIssue, stack) { node.copy(children = it) }
        is SvgClipPath -> expandInto(node, doc, onIssue, stack) { node.copy(children = it) }
        is SvgCircle,
        is SvgRect,
        is SvgEllipse,
        is SvgLine,
        is SvgPolygon,
        is SvgPolyline,
        is SvgPath,
        is SvgImage,
        is SvgText,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgLinearGradient,
        is SvgRadialGradient -> node
    }

    /** Recurse into a container, adding its id to the ancestor set. */
    private inline fun expandInto(
        node: SvgContainer,
        doc: SvgDocument,
        onIssue: IssueSink,
        stack: Set<String>,
        rebuild: (PersistentList<SvgNode>) -> SvgContainer,
    ): SvgContainer {
        val childStack = node.id?.let { stack + it } ?: stack
        return expandChildren(node.children, doc, onIssue, childStack)?.let(rebuild) ?: node
    }

    /** Resolve and inline one `<use>`; `null` means "drop the node". */
    private fun expandUse(
        use: SvgUse,
        doc: SvgDocument,
        onIssue: IssueSink,
        stack: Set<String>,
    ): SvgNode? {
        val refId = use.href
        if (refId in stack) {
            onIssue.report(
                SvgIssue(
                    Severity.Error,
                    "use cycle: ${stack.joinToString(" -> ")} -> $refId; dropping the repeating <use>",
                    source = null,
                ),
            )
            return null
        }
        val target = doc.elementsById[refId] ?: run {
            onIssue.report(
                SvgIssue(Severity.Warning, "unresolved use href '#$refId'; node dropped", source = null),
            )
            return null
        }
        val nextStack = stack + refId
        // The x/y translate is APPENDED to the use's own transform
        // (SVG2: rendered as a <g> with translate(x,y) added to the
        // END of the transform list).
        val outerTransform = use.transform * Affine.translate(use.x, use.y)
        fun wrapper(children: List<SvgNode>): SvgG = SvgG(
            nodeId = use.nodeId,
            children = children.toPersistentList(),
            style = use.style,
            transform = outerTransform,
            id = use.id,
        )
        return when (target) {
            is SvgCircle,
            is SvgRect,
            is SvgEllipse,
            is SvgLine,
            is SvgPolygon,
            is SvgPolyline,
            is SvgPath,
            is SvgImage,
            is SvgText -> inlineShape(use, target, outerTransform)
            is SvgG -> {
                val expanded = expandChildren(target.children, doc, onIssue, nextStack)
                    ?.let { target.copy(children = it) } ?: target
                wrapper(listOf(reident(expanded)))
            }
            is SvgSymbol -> {
                val expandedChildren =
                    expandChildren(target.children, doc, onIssue, nextStack) ?: target.children
                // The symbol's own `transform` is IGNORED (SVG 1.1
                // semantics; resvg structure/symbol/with-transform).
                val box = viewportBox(target, use, doc)
                val fit = box?.let { viewBoxFor(target, it) } ?: Affine.identity()
                val inner = SvgG(
                    nodeId = NodeId.mint(),
                    children = expandedChildren.map(::reident).toPersistentList(),
                    style = target.style,
                    transform = fit,
                )
                // A symbol establishes a VIEWPORT: content outside the
                // (width × height) box is clipped unless
                // overflow="visible". Synthesized as a regular clipPath
                // node + reference so projection needs no special case;
                // a clip-path already on the use chains through the
                // synthetic definition's own style.
                if (box != null && !target.overflowVisible) {
                    val clipId = "__vektor-use-viewport-${use.nodeId}"
                    val clipRect = SvgRect(
                        nodeId = NodeId.mint(),
                        x = 0f, y = 0f, width = box.width, height = box.height,
                    )
                    val clipNode = SvgClipPath(
                        nodeId = NodeId.mint(),
                        id = clipId,
                        children = persistentListOf(clipRect),
                        style = Style(clipPath = use.style.clipPath),
                    )
                    SvgG(
                        nodeId = use.nodeId,
                        children = persistentListOf(clipNode, inner),
                        style = use.style.copy(clipPath = clipId),
                        transform = outerTransform,
                        id = use.id,
                    )
                } else {
                    wrapper(listOf(inner))
                }
            }
            is SvgUse -> when (val expanded = expandUse(target, doc, onIssue, nextStack)) {
                // The inner use was dropped (cycle / unresolved): this
                // use's content is empty — drop it too.
                null -> null
                is SvgCircle,
                is SvgRect,
                is SvgEllipse,
                is SvgLine,
                is SvgPolygon,
                is SvgPolyline,
                is SvgPath,
                is SvgImage,
                is SvgText -> inlineShape(use, expanded, outerTransform)
                is SvgG,
                is SvgSvg,
                is SvgDefs,
                is SvgSymbol,
                is SvgClipPath,
                is SvgUse,
                is SvgTitle,
                is SvgDesc,
                is SvgMetadata,
                is SvgLinearGradient,
                is SvgRadialGradient -> wrapper(listOf(reident(expanded)))
            }
            is SvgSvg,
            is SvgDefs,
            is SvgClipPath,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            is SvgLinearGradient,
            is SvgRadialGradient -> {
                onIssue.report(
                    SvgIssue(
                        Severity.Warning,
                        "use href '#$refId' targets a non-renderable element; node dropped",
                        source = null,
                    ),
                )
                null
            }
        }
    }

    /**
     * Inline a SHAPE target: the clone carries the use's NodeId, the
     * fully composed transform, and the use's style folded under the
     * shape's own. [target] must be one of the seven shape types.
     */
    private fun inlineShape(use: SvgUse, target: SvgNode, outerTransform: Affine): SvgNode {
        fun t(targetTransform: Affine) = outerTransform * targetTransform
        return when (target) {
            is SvgCircle -> target.copy(
                nodeId = use.nodeId, id = use.id,
                transform = t(target.transform), style = target.style.foldUseLayer(use.style),
            )
            is SvgRect -> target.copy(
                nodeId = use.nodeId, id = use.id,
                transform = t(target.transform), style = target.style.foldUseLayer(use.style),
            )
            is SvgEllipse -> target.copy(
                nodeId = use.nodeId, id = use.id,
                transform = t(target.transform), style = target.style.foldUseLayer(use.style),
            )
            is SvgLine -> target.copy(
                nodeId = use.nodeId, id = use.id,
                transform = t(target.transform), style = target.style.foldUseLayer(use.style),
            )
            is SvgPolygon -> target.copy(
                nodeId = use.nodeId, id = use.id,
                transform = t(target.transform), style = target.style.foldUseLayer(use.style),
            )
            is SvgPolyline -> target.copy(
                nodeId = use.nodeId, id = use.id,
                transform = t(target.transform), style = target.style.foldUseLayer(use.style),
            )
            is SvgPath -> target.copy(
                nodeId = use.nodeId, id = use.id,
                transform = t(target.transform), style = target.style.foldUseLayer(use.style),
            )
            is SvgImage -> target.copy(
                nodeId = use.nodeId, id = use.id,
                transform = t(target.transform), style = target.style.foldUseLayer(use.style),
            )
            is SvgText -> target.copy(
                nodeId = use.nodeId, id = use.id,
                transform = t(target.transform), style = target.style.foldUseLayer(use.style),
            )
            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgClipPath,
            is SvgUse,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            is SvgLinearGradient,
            is SvgRadialGradient -> error("inlineShape called with non-shape ${target::class.simpleName}")
        }
    }

    /**
     * The symbol's viewport box: the use's declared `width`/`height`,
     * each dimension falling back to the root viewport's (the spec's
     * `100%` default). `null` when no size is derivable at all.
     */
    private fun viewportBox(symbol: SvgSymbol, use: SvgUse, doc: SvgDocument): Size? {
        val rootBox = doc.root.viewBox
        val width = use.width ?: rootBox?.width ?: return null
        val height = use.height ?: rootBox?.height ?: return null
        return Size(width, height)
    }

    /** The viewBox→viewport fit, identity when the symbol has no viewBox. */
    private fun viewBoxFor(symbol: SvgSymbol, box: Size): Affine {
        val viewBox = symbol.viewBox ?: return Affine.identity()
        return viewBoxFit(viewBox, box, symbol.preserveAspectRatio)
    }

    /**
     * Deep-clone [node] with FRESH NodeIds throughout — clones of one
     * definition used twice must not collide in identity indices.
     */
    private fun reident(node: SvgNode): SvgNode = when (node) {
        is SvgSvg -> node.copy(nodeId = NodeId.mint(), children = node.children.map(::reident).toPersistentList())
        is SvgG -> node.copy(nodeId = NodeId.mint(), children = node.children.map(::reident).toPersistentList())
        is SvgDefs -> node.copy(nodeId = NodeId.mint(), children = node.children.map(::reident).toPersistentList())
        is SvgSymbol -> node.copy(nodeId = NodeId.mint(), children = node.children.map(::reident).toPersistentList())
        is SvgClipPath -> node.copy(nodeId = NodeId.mint(), children = node.children.map(::reident).toPersistentList())
        is SvgUse -> node.copy(nodeId = NodeId.mint())
        is SvgCircle -> node.copy(nodeId = NodeId.mint())
        is SvgRect -> node.copy(nodeId = NodeId.mint())
        is SvgEllipse -> node.copy(nodeId = NodeId.mint())
        is SvgLine -> node.copy(nodeId = NodeId.mint())
        is SvgPolygon -> node.copy(nodeId = NodeId.mint())
        is SvgPolyline -> node.copy(nodeId = NodeId.mint())
        is SvgPath -> node.copy(nodeId = NodeId.mint())
        is SvgImage -> node.copy(nodeId = NodeId.mint())
        is SvgText -> node.copy(nodeId = NodeId.mint())
        is SvgTitle -> node.copy(nodeId = NodeId.mint())
        is SvgDesc -> node.copy(nodeId = NodeId.mint())
        is SvgMetadata -> node.copy(nodeId = NodeId.mint())
        is SvgLinearGradient -> node.copy(nodeId = NodeId.mint())
        is SvgRadialGradient -> node.copy(nodeId = NodeId.mint())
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
 *   region against the clone is equivalent).
 */
internal fun Style.foldUseLayer(use: Style): Style = Style(
    fill = fill ?: use.fill,
    stroke = stroke ?: use.stroke,
    strokeWidth = strokeWidth ?: use.strokeWidth,
    strokeLineCap = strokeLineCap ?: use.strokeLineCap,
    strokeLineJoin = strokeLineJoin ?: use.strokeLineJoin,
    strokeMiterLimit = strokeMiterLimit ?: use.strokeMiterLimit,
    strokeDashArray = strokeDashArray ?: use.strokeDashArray,
    strokeDashOffset = strokeDashOffset ?: use.strokeDashOffset,
    fillOpacity = fillOpacity ?: use.fillOpacity,
    strokeOpacity = strokeOpacity ?: use.strokeOpacity,
    opacity = when {
        opacity == null -> use.opacity
        use.opacity == null -> opacity
        else -> opacity * use.opacity
    },
    fillRule = fillRule ?: use.fillRule,
    color = color ?: use.color,
    clipPath = clipPath ?: use.clipPath,
    clipRule = clipRule ?: use.clipRule,
)
