package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.core.model.internal.domain.carriedSvgIdIndex
import com.parsleyj.vektor.core.model.internal.domain.svgIdEntriesOf
import com.parsleyj.vektor.core.model.internal.domain.svgIdIndexOf
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList

/**
 * The parsed, in-memory model of an SVG document — the value type that
 * flows from the parser into the projection pipeline.
 *
 * Holds the immutable [root] plus two internal indices keyed on
 * [NodeId]: [parentOf] maps every non-root node to its parent's id;
 * [childIndexOf] maps every non-root node to its zero-based position
 * within its parent's `children` list. Together they give an O(depth)
 * find-and-rebuild for the mutation API ([set], [append], [remove],
 * [replace]) without having to walk the tree from the root.
 *
 * Instances live behind an `internal` constructor — consumers obtain
 * an [SvgDocument] through `Build.document(...)` or by parsing.
 *
 * Ownership/threading: an instance is immutable — edits return a new
 * document rather than mutating this one — so one instance may be shared
 * and read from multiple threads (the lazily built id index is
 * synchronized on first use); keep no mutable per-document state outside it.
 */
public class SvgDocument internal constructor(
    /** The single `<svg>` root of the document. */
    public val root: SvgSvg,
    internal val parentOf: PersistentMap<NodeId, NodeId>,
    internal val childIndexOf: PersistentMap<NodeId, Int>,
    internal val svgIdLazy: Lazy<Map<String, NodeId>>,
) {
    /**
     * Every SVG string `id` in the document, mapped to the [NodeId] of the node
     * carrying it; the FIRST occurrence of a duplicated id wins (SVG ids are
     * unique by contract — duplicates are author error). Built lazily on first
     * reference resolution and cached for the document's lifetime. Documents are
     * immutable: an edit mints a new document whose index is carried over when
     * the edit cannot change which NodeId an id maps to, and rebuilt otherwise.
     * Resolve to a node through [nodeById]; this is the single resolution surface
     * for every `url(#id)` / `href="#id"` reference form.
     */
    internal val elementsById: Map<String, NodeId>
        get() = svgIdLazy.value

    /** The node carrying SVG id [svgId] under the same first-occurrence-wins rule as [elementsById]. */
    internal fun nodeById(svgId: String): SvgNode? = elementsById[svgId]?.let { findById(it) }

    /**
     * Look up a node by its [NodeId]. O(depth-of-node) when present.
     * Returns `null` when [id] is not in this document.
     */
    public fun findById(id: NodeId): SvgNode? {
        if (id == root.nodeId) {
            return root
        }
        val chain = pathFromRoot(id) ?: return null
        // Walk root→target using childIndexOf at each step.
        var node: SvgNode = root
        for (i in chain.size - 2 downTo 0) {
            val container = node.asContainerOrNull() ?: return null
            val idx = childIndexOf[chain[i]] ?: return null
            if (idx !in 0 until container.children.size) {
                return null
            }
            node = container.children[idx]
        }
        return node
    }

    /**
     * Find a node by its SVG `id="..."` string attribute, or `null`
     * when no node carries [svgId]. Duplicated ids resolve to the
     * first occurrence in document order. Cost: an O(1) index lookup
     * plus O(depth) node resolution; the lazy index is built on the
     * first call and cached per document instance.
     */
    public fun getElementById(svgId: String): SvgNode? = nodeById(svgId)

    /**
     * The `<clipPath>` carrying [svgId], or `null` when no node has that id
     * OR the id maps to a non-clipPath node. The single typed resolution
     * surface for `clip-path: url(#id)` — callers branch on the `null`,
     * never on the node's runtime type. Cost: an O(1) index lookup plus
     * O(depth) node resolution (shares the cached [getElementById] index).
     */
    internal fun clipPathById(svgId: String): SvgClipPath? =
        when (val target = nodeById(svgId)) {
            is SvgClipPath -> target

            // Every non-clipPath node (and a missing id) resolves to null.
            // Folded onto SvgGraphic / SvgGradient so the dead arms list
            // intermediate sealed types, not every leaf; the five sibling
            // non-clipPath nodes (SvgSvg, SvgG, SvgDefs, SvgSymbol, SvgFilter)
            // stay explicit so a new SvgContainer subtype — which could itself
            // be clip-like — still breaks this branch at compile time.
            null,
            is SvgGraphic,
            is SvgGradient,
            is SvgPattern,
            is SvgUse,
            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgMask,
            is SvgMarker,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * Return the [SvgMask] identified by [svgId], or `null` when no node
     * carries that SVG string id OR the id resolves to a non-mask node.
     *
     * The single typed resolution surface for `mask="url(#id)"` —
     * [MaskProjection.project] calls this; callers branch on `null`
     * (missing or wrong-type id) without inspecting the node's runtime
     * type. Cost: an O(1) index lookup plus O(depth) node resolution
     * (shares the lazy [elementsById] index; the index caches for the
     * document's lifetime).
     * Mirrors [clipPathById].
     */
    internal fun maskById(svgId: String): SvgMask? =
        when (val target = nodeById(svgId)) {
            is SvgMask -> target

            // Every non-mask node (and a missing id) resolves to null.
            // The sibling containers stay explicit so a new SvgContainer
            // subtype — which could itself be mask-like — still breaks this
            // branch at compile time; the rest folds onto the sealed
            // sub-interfaces.
            null,
            is SvgGraphic,
            is SvgGradient,
            is SvgPattern,
            is SvgUse,
            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgClipPath,
            is SvgMarker,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * Return the [SvgMarker] identified by [svgId], or `null` when no node
     * carries that SVG string id OR the id resolves to a non-marker node.
     *
     * The single typed resolution surface for `marker-start`/`marker-mid`/
     * `marker-end: url(#id)` — the marker-placement stage calls
     * this; callers branch on `null` (missing or wrong-type id) without
     * inspecting the node's runtime type. Cost: an O(1) index lookup plus
     * O(depth) node resolution (shares the lazy [elementsById] index; the
     * index caches for the document's lifetime). Mirrors [maskById] / [clipPathById].
     */
    internal fun markerById(svgId: String): SvgMarker? =
        when (val target = nodeById(svgId)) {
            is SvgMarker -> target

            // Every non-marker node (and a missing id) resolves to null.
            // The sibling containers stay explicit so a new SvgContainer
            // subtype — which could itself be marker-like — still breaks this
            // branch at compile time; the rest folds onto the sealed
            // sub-interfaces.
            null,
            is SvgGraphic,
            is SvgGradient,
            is SvgPattern,
            is SvgUse,
            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgClipPath,
            is SvgMask,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * The `<filter>` carrying [svgId], or `null` when no node has that id
     * OR the id maps to a non-filter node. The single typed resolution
     * surface for `filter: url(#id)` — callers branch on the `null`,
     * never on the node's runtime type. Cost: an O(1) index lookup plus
     * O(depth) node resolution (shares the cached [getElementById] index). Mirrors
     * [clipPathById] / [gradientById].
     */
    internal fun filterById(svgId: String): SvgFilter? =
        when (val target = nodeById(svgId)) {
            is SvgFilter -> target

            // Every non-filter node (and a missing id) resolves to null.
            // SvgFilter is not SvgStylable, so the whole stylable world
            // (shapes, containers incl. clipPath, <use>) folds onto one
            // arm; the non-stylable gradient/pattern/a11y nodes stay explicit
            // so a new non-stylable SvgNode subtype still breaks this branch at
            // compile time.
            null,
            is SvgStylable,
            is SvgGradient,
            is SvgPattern,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * The gradient paint server (`<linearGradient>` / `<radialGradient>`)
     * carrying [svgId], or `null` for a missing id or a non-gradient node.
     * The single typed resolution surface for `fill: url(#id)` /
     * `stroke: url(#id)` — callers branch on the `null`, never on the node's
     * runtime type. Cost: an O(1) index lookup plus O(depth) node
     * resolution (shares the cached [getElementById] index).
     *
     * Gotcha: a `null` return CONFLATES "no such id" with "id present but not
     * a gradient". A caller that must tell the two apart (e.g. to emit
     * distinct diagnostics) does so itself via a presence check against
     * [getElementById] — this accessor deliberately does not surface the
     * distinction.
     */
    internal fun gradientById(svgId: String): SvgGradient? =
        when (val target = nodeById(svgId)) {
            is SvgLinearGradient,
            is SvgRadialGradient,
            -> target

            // Every non-gradient node (and a missing id) resolves to null.
            // No gradient is an SvgStylable, so the whole stylable world
            // (shapes, containers, <use>) folds onto one arm; the non-stylable
            // a11y nodes, <pattern> (a non-gradient paint server) and the
            // definitional <filter> stay explicit.
            null,
            is SvgStylable,
            is SvgPattern,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * The `<pattern>` paint server carrying [svgId], or `null` for a missing
     * id or a non-pattern node. The typed resolution surface for
     * `fill: url(#id)` / `stroke: url(#id)` when the target is a pattern —
     * mirrors [gradientById]. Cost: an O(1) index lookup plus O(depth)
     * node resolution.
     */
    internal fun patternById(svgId: String): SvgPattern? =
        when (val target = nodeById(svgId)) {
            is SvgPattern -> target

            // Every non-pattern node (and a missing id) resolves to null.
            null,
            is SvgStylable,
            is SvgGradient,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * The `<text>` element carrying [svgId], or `null` when no node has that
     * id OR the id maps to a non-text node. The single typed resolution
     * surface for `<tref xlink:href="#id">` — callers branch on the `null`,
     * never on the node's runtime type. Cost: an O(1) index lookup plus
     * O(depth) node resolution (shares the cached [getElementById] index). Mirrors
     * [clipPathById] / [gradientById].
     */
    internal fun textById(svgId: String): SvgText? =
        when (val target = nodeById(svgId)) {
            is SvgText -> target

            // Every non-text node (and a missing id) resolves to null.
            // SvgText is a graphics leaf (SvgGraphic); the remaining SvgGraphic
            // leaves plus all containers, definitional nodes, and a11y nodes
            // fold onto their sealed sub-interfaces so a new graphics leaf still
            // breaks compilation here, while a new non-graphic SvgNode leaf
            // (uncovered) forces a compile-time decision in exactly one place.
            null,
            is SvgContainer,
            is SvgUse,
            is SvgCircle,
            is SvgRect,
            is SvgEllipse,
            is SvgLine,
            is SvgPolygon,
            is SvgPolyline,
            is SvgPath,
            is SvgImage,
            is SvgFilter,
            is SvgGradient,
            is SvgPattern,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * The `<path>` element carrying [svgId], or `null` when no node has that
     * id OR the id maps to a non-path node. The single typed resolution
     * surface for `<textPath xlink:href="#id">` — the text-flattening stage
     * calls this during projection (where the document id-map is available)
     * to bake the referenced geometry into the projected text model; callers
     * branch on the `null`, never on the node's runtime type. Cost: an O(1)
     * index lookup plus O(depth) node resolution (shares the cached
     * [getElementById] index).
     * Mirrors [textById] (both targets are [SvgGraphic] leaves).
     *
     * Currently only `<path>` is a valid `<textPath>` reference target.
     * SVG also permits basic shapes (`<rect>`, `<circle>`, …) as textPath
     * references; resolving those to path geometry is not currently supported and a
     * non-path id resolves to `null` here.
     */
    internal fun pathById(svgId: String): SvgPath? =
        when (val target = nodeById(svgId)) {
            is SvgPath -> target

            // Every non-path node (and a missing id) resolves to null. SvgPath
            // is a graphics leaf (SvgGraphic); the remaining SvgGraphic leaves
            // plus all containers, definitional nodes, and a11y nodes fold onto
            // their sealed sub-interfaces so a new graphics leaf still breaks
            // compilation here, while a new non-graphic SvgNode leaf (uncovered)
            // forces a compile-time decision in exactly one place. Mirrors
            // textById.
            null,
            is SvgContainer,
            is SvgUse,
            is SvgCircle,
            is SvgRect,
            is SvgEllipse,
            is SvgLine,
            is SvgPolygon,
            is SvgPolyline,
            is SvgText,
            is SvgImage,
            is SvgFilter,
            is SvgGradient,
            is SvgPattern,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /** Visit every node in document order (root, then children, depth-first). */
    public fun walk(visit: (SvgNode) -> Unit) {
        walkNode(root, visit)
    }

    private fun walkNode(
        node: SvgNode,
        visit: (SvgNode) -> Unit,
    ) {
        visit(node)
        if (node is SvgContainer) {
            for (child in node.children) {
                walkNode(child, visit)
            }
        }
    }

    /** Factories for documents built from an SVG root or used as placeholders. */
    public companion object {
        /**
         * An empty document — a root `<svg>` with no `viewBox` and
         * no children. Kept as the existing test-harness stand-in
         * (`SuiteHarness`, `HeadlessJvmRasterizeTest`) until those
         * grow real fixtures.
         */
        public fun placeholder(): SvgDocument {
            val root =
                SvgSvg(
                    nodeId = NodeId.mint(),
                    viewBox = null,
                    children = persistentListOf(),
                )
            return fromRoot(root)
        }

        /**
         * Wrap [root] in an [SvgDocument], building the parent and
         * child-index maps by walking the tree once.
         */
        internal fun fromRoot(
            root: SvgSvg,
            svgIds: Lazy<Map<String, NodeId>>? = null,
        ): SvgDocument {
            val (parent, childIndex) = indexSubtree(root)
            return SvgDocument(root, parent, childIndex, svgIds ?: lazy { svgIdIndexOf(root) })
        }
    }
}

/**
 * Build parent + childIndex maps for every node beneath [root]
 * (excluding [root] itself, which has no parent).
 */
private fun indexSubtree(root: SvgSvg): Pair<PersistentMap<NodeId, NodeId>, PersistentMap<NodeId, Int>> {
    val parent = persistentMapOf<NodeId, NodeId>().builder()
    val childIndex = persistentMapOf<NodeId, Int>().builder()
    indexInto(root, parent, childIndex)
    return parent.build() to childIndex.build()
}

private fun indexInto(
    node: SvgNode,
    parent: PersistentMap.Builder<NodeId, NodeId>,
    childIndex: PersistentMap.Builder<NodeId, Int>,
) {
    if (node !is SvgContainer) {
        return
    }
    node.children.forEachIndexed { i, child ->
        parent[child.nodeId] = node.nodeId
        childIndex[child.nodeId] = i
        indexInto(child, parent, childIndex)
    }
}

/**
 * Single-attribute structural-sharing replace — the internal edit kernel
 * for [set]. Finds the node at [id], applies [attr].set, rebuilds the
 * ancestor chain, and returns a new [SvgDocument] reusing the unchanged
 * [parentOf]/[childIndexOf] indices (the tree shape is preserved).
 *
 * O(depth-of-node) in time.
 *
 * @throws IllegalArgumentException when [id] is not in the document
 * or its node type does not match [attr]'s receiver type.
 */
internal fun <N : SvgNode, V> SvgDocument.setAttrInternal(
    id: NodeId,
    attr: Attribute<N, V>,
    value: V,
): SvgDocument {
    // Attribute.narrow is the reified type proof: a wrong-typed
    // node fails HERE with the documented IllegalArgumentException, not
    // downstream inside attr.set with a bare ClassCastException.
    val node =
        findById(id)?.let(attr::narrow)
            ?: throw IllegalArgumentException("node not found or wrong type: $id")
    val updated = attr.set(node, value)
    val newRoot = rebuildRoot(id, updated)
    // set preserves every NodeId and the tree shape, so parentOf
    // and childIndexOf are reusable as-is — no reindex. The id index is
    // shared too unless the edit changed this node's SVG id.
    val svgIds =
        if (updated.id == node.id) {
            svgIdLazy
        } else {
            lazy { svgIdIndexOf(newRoot) }
        }
    return SvgDocument(newRoot, parentOf, childIndexOf, svgIds)
}

/** Resolves an SVG `id="..."` string to its [NodeId], throwing when absent. */
internal fun SvgDocument.nodeIdForSvgId(svgId: String): NodeId =
    (getElementById(svgId) ?: throw IllegalArgumentException("no element with id: $svgId")).nodeId

/**
 * Read an attribute from the node identified by [id]. Internal kernel
 * delegated to by the public [get] lens in `:vektor-build`.
 *
 * @throws IllegalArgumentException when [id] is not in the document
 * or its node type does not match [attr]'s receiver type.
 */
internal fun <N : SvgNode, V> SvgDocument.getAttrInternal(
    id: NodeId,
    attr: Attribute<N, V>,
): V {
    // Attribute.narrow is the reified type proof — see
    // setAttrInternal.
    val node =
        findById(id)?.let(attr::narrow)
            ?: throw IllegalArgumentException("node not found or wrong type: $id")
    return attr.get(node)
}

/**
 * Append [child] to the container at [parentId]. [child]'s [NodeId]
 * (and every descendant's) must not already exist in this document.
 * Re-indexes the inserted subtree. Internal kernel delegated to by
 * the public [append] lens in `:vektor-build`.
 *
 * @throws IllegalArgumentException when [parentId] is not in the
 * document or does not identify a container.
 */
internal fun SvgDocument.appendInternal(
    parentId: NodeId,
    child: SvgNode,
): SvgDocument {
    val node =
        findById(parentId)
            ?: throw IllegalArgumentException("parent $parentId not a container or not in document")
    val parent =
        node.asContainerOrThrow {
            IllegalArgumentException("parent $parentId not a container or not in document")
        }
    val newChildren = parent.children.asPersistent().add(child)
    val newParent = parent.withChildren(newChildren)
    val newRoot = rebuildRoot(parentId, newParent)
    val svgIds = carriedSvgIdIndex(svgIdLazy, removed = emptyList(), added = svgIdEntriesOf(child), newRoot = newRoot)
    return SvgDocument.fromRoot(newRoot, svgIds)
}

/**
 * Remove the node at [nodeId] (and its subtree). Re-indexes; sibling
 * indices after the removal shift down by one. Internal kernel
 * delegated to by the public [remove] lens in `:vektor-build`.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not
 * in the document (the root cannot be removed).
 */
internal fun SvgDocument.removeInternal(nodeId: NodeId): SvgDocument {
    val parentId =
        parentOf[nodeId]
            ?: throw IllegalArgumentException("cannot remove root or unknown node: $nodeId")
    val parent =
        (findById(parentId) ?: error("parent of $nodeId is not a container: $parentId"))
            .asContainerOrError("parent of $nodeId is not a container: $parentId")
    val idx = childIndexOf[nodeId] ?: error("no childIndex for $nodeId")
    val removed = svgIdEntriesOf(parent.children[idx])
    val newChildren = parent.children.asPersistent().removeAt(idx)
    val newParent = parent.withChildren(newChildren)
    val newRoot = rebuildRoot(parentId, newParent)
    val svgIds = carriedSvgIdIndex(svgIdLazy, removed = removed, added = emptyList(), newRoot = newRoot)
    return SvgDocument.fromRoot(newRoot, svgIds)
}

/**
 * Replace the node at [nodeId] with [new]. [new] adopts [nodeId]'s
 * parent slot but contributes its own (different) [NodeId] — the
 * subtree under [nodeId] is dropped, and [new]'s subtree is indexed.
 * Internal kernel delegated to by the public [replace] lens in
 * `:vektor-build`.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not
 * in the document (the root cannot be replaced).
 */
internal fun SvgDocument.replaceInternal(
    nodeId: NodeId,
    new: SvgNode,
): SvgDocument {
    val parentId =
        parentOf[nodeId]
            ?: throw IllegalArgumentException("cannot replace root or unknown node: $nodeId")
    val parent =
        (findById(parentId) ?: error("parent of $nodeId is not a container: $parentId"))
            .asContainerOrError("parent of $nodeId is not a container: $parentId")
    val idx = childIndexOf[nodeId] ?: error("no childIndex for $nodeId")
    val removed = svgIdEntriesOf(parent.children[idx])
    val newChildren = parent.children.asPersistent().set(idx, new)
    val newParent = parent.withChildren(newChildren)
    val newRoot = rebuildRoot(parentId, newParent)
    val svgIds = carriedSvgIdIndex(svgIdLazy, removed = removed, added = svgIdEntriesOf(new), newRoot = newRoot)
    return SvgDocument.fromRoot(newRoot, svgIds)
}

/**
 * Reparent or reorder the node at [nodeId] under the container at [parentId],
 * placing it at [index] among the new parent's children counted after the node
 * has left its old slot. The node keeps its [NodeId] and its subtree by
 * reference; ancestors of both the old and the new slot are rebuilt. Internal
 * kernel delegated to by the public `move` in `:vektor-build`.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not in the
 * document, when [parentId] is not in the document or not a container, when
 * [parentId] is [nodeId] or lies beneath it, or when [index] is outside
 * `0..size` of the new parent's children.
 */
internal fun SvgDocument.moveInternal(
    nodeId: NodeId,
    parentId: NodeId,
    index: Int,
): SvgDocument {
    require(nodeId != root.nodeId) { "cannot move root: $nodeId" }
    val node = requireNotNull(findById(nodeId)) { "node not in document: $nodeId" }
    val target = requireNotNull(findById(parentId)) { "parent $parentId not in document" }
    require(target.asContainerOrNull() != null) { "parent $parentId is not a container" }
    require(pathFromRoot(parentId)?.contains(nodeId) != true) { "cannot move $nodeId into its own subtree" }
    return detachForMove(nodeId).insertChildInternal(parentId, index, node)
}

/**
 * Take the node at [nodeId] out of its parent for [moveInternal], updating the
 * index maps in one pass over the old parent's children instead of re-indexing
 * the whole tree: the siblings after its old slot shift down by one, its own
 * entry goes, and its subtree keeps its entries. Only reached from [moveInternal].
 */
private fun SvgDocument.detachForMove(nodeId: NodeId): SvgDocument {
    val parentId = parentOf[nodeId] ?: error("no parent for $nodeId")
    val parent =
        (findById(parentId) ?: error("parent of $nodeId is not a container: $parentId"))
            .asContainerOrError("parent of $nodeId is not a container: $parentId")
    val idx = childIndexOf[nodeId] ?: error("no childIndex for $nodeId")
    val removed = svgIdEntriesOf(parent.children[idx])
    val newRoot = rebuildRoot(parentId, parent.withChildren(parent.children.asPersistent().removeAt(idx)))
    val svgIds = carriedSvgIdIndex(svgIdLazy, removed = removed, added = emptyList(), newRoot = newRoot)
    val indices = childIndexOf.builder()
    indices.remove(nodeId)
    parent.children.drop(idx + 1).forEachIndexed { offset, sibling -> indices[sibling.nodeId] = idx + offset }
    return SvgDocument(newRoot, parentOf.remove(nodeId), indices.build(), svgIds)
}

/**
 * Insert [child] at [index] among the children of the container at [parentId],
 * updating the index maps in one pass over that parent's children: the siblings
 * from [index] on shift up by one and [child] gets its new entry. Only reached
 * from [moveInternal], which has already validated the target, so a missing or
 * non-container parent is a programming error here, not a caller error.
 *
 * @throws IllegalArgumentException when [index] is outside `0..size`.
 */
private fun SvgDocument.insertChildInternal(
    parentId: NodeId,
    index: Int,
    child: SvgNode,
): SvgDocument {
    val parent =
        (findById(parentId) ?: error("parent $parentId not in document"))
            .asContainerOrError("parent $parentId")
    require(index in 0..parent.children.size) {
        "index $index outside 0..${parent.children.size} for parent $parentId"
    }
    val newChildren = parent.children.asPersistent().add(index, child)
    val newRoot = rebuildRoot(parentId, parent.withChildren(newChildren))
    val svgIds = carriedSvgIdIndex(svgIdLazy, removed = emptyList(), added = svgIdEntriesOf(child), newRoot = newRoot)
    val indices = childIndexOf.builder()
    parent.children.drop(index).forEachIndexed { offset, sibling -> indices[sibling.nodeId] = index + offset + 1 }
    indices[child.nodeId] = index
    return SvgDocument(newRoot, parentOf.put(child.nodeId, parentId), indices.build(), svgIds)
}

/**
 * The container holding the node at [nodeId], or `null` for the root or an
 * unknown id. Internal kernel delegated to by the public `parentOf` in
 * `:vektor-build`.
 */
internal fun SvgDocument.parentContainerInternal(nodeId: NodeId): SvgContainer? {
    val parentId = parentOf[nodeId] ?: return null
    return findById(parentId)?.asContainerOrNull()
}

/**
 * Zero-based position of the node at [nodeId] among its parent's children, or
 * `null` for the root or an unknown id. Internal kernel delegated to by the
 * public `indexInParent` in `:vektor-build`.
 */
internal fun SvgDocument.indexInParentInternal(nodeId: NodeId): Int? = childIndexOf[nodeId]

/**
 * Build the root→[targetId] ancestor chain, bottom-up, via [parentOf].
 *
 * Returns `chain[0] == targetId` … `chain.last() == root.nodeId`, or
 * `null` when the chain is broken (i.e. [targetId] is unreachable from
 * the root). The single source of the chain walk shared by [findById]
 * (which honours the `null`) and [rebuildRoot] (where a broken chain is
 * a programming error).
 */
private fun SvgDocument.pathFromRoot(targetId: NodeId): List<NodeId>? {
    if (targetId == root.nodeId) {
        return listOf(targetId)
    }
    val chain = mutableListOf(targetId)
    while (chain.last() != root.nodeId) {
        val next = parentOf[chain.last()] ?: return null
        chain.add(next)
    }
    return chain
}

/**
 * Replace one subtree at [targetId] with [replacement] (which must
 * carry the same [NodeId] for the doc.set/replace path or a fresh
 * one for the append/remove paths). Rebuilds every container on the
 * path from [targetId] to the root; nodes off the path are reused
 * by reference.
 *
 * Returns the new root as a statically-typed [SvgSvg] — the single
 * root-narrowing surface for the mutation API, so no caller needs an
 * unsafe root cast. A new `SvgContainer` subtype is still forced into a
 * compile-time decision at the descent's [asContainerOrError] `when`.
 */
private fun SvgDocument.rebuildRoot(
    targetId: NodeId,
    replacement: SvgNode,
): SvgSvg {
    if (targetId == root.nodeId) {
        return replacement.asSvgOrError("root replacement")
    }
    val chain = pathFromRoot(targetId) ?: error("broken parent chain to $targetId")
    // chain[0] == targetId, chain[last] == root.nodeId.
    // Resolve the container instance at each depth from root down.
    val containers = mutableListOf<SvgContainer>(root)
    for (i in chain.size - 2 downTo 1) {
        val parent = containers.last()
        val idx = childIndexOf[chain[i]] ?: error("no childIndex for ${chain[i]}")
        val child =
            parent.children[idx].asContainerOrError("expected container at depth ${chain.size - 1 - i}")
        containers.add(child)
    }
    // Rebuild from leaf up. containers[i] sits at chain[chain.size-1-i],
    // so the path child being replaced INSIDE it is the chain entry one
    // step further down: chain[containers.size - 1 - i]. All containers
    // above the root rebuild via withChildren; the root (containers[0],
    // statically SvgSvg) rebuilds via copy so the return type is SvgSvg.
    var current: SvgNode = replacement
    for (i in containers.size - 1 downTo 1) {
        val parent = containers[i]
        val pathChild = chain[containers.size - 1 - i]
        val idx = childIndexOf[pathChild] ?: error("no childIndex for $pathChild")
        val newChildren = parent.children.asPersistent().set(idx, current)
        current = parent.withChildren(newChildren)
    }
    val rootPathChild = chain[containers.size - 1]
    val rootIdx = childIndexOf[rootPathChild] ?: error("no childIndex for $rootPathChild")
    return root.copy(children = root.children.asPersistent().set(rootIdx, current))
}

/**
 * Narrow [this] node to its [SvgContainer] type via an exhaustive
 * `when` over the sealed [SvgNode] hierarchy (no `else`), returning
 * `null` on any non-container node.
 *
 * This is the single container-narrowing surface for the mutation API:
 * [asContainerOrError] and [asContainerOrThrow] are thin wrappers that
 * turn the `null` into their respective failure, and [findById]'s walk
 * consumes the `null` directly. Keeping one `when` means a new
 * `SvgContainer` subtype forces a compile-time decision in exactly one
 * place.
 *
 * The non-container side is folded onto the sealed sub-interfaces
 * ([SvgGraphic] for the drawable leaves, [SvgUse]) plus the handful of
 * direct [SvgNode] leaves, rather than re-listing every concrete type:
 * a new graphics leaf is correctly a non-container and needs no edit
 * here, while a new container (positive arm) or a new non-graphic
 * direct [SvgNode] leaf (uncovered) still breaks compilation.
 */
internal fun SvgNode.asContainerOrNull(): SvgContainer? =
    when (this) {
        is SvgSvg,
        is SvgG,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgDefs,
        is SvgSymbol,
        -> this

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
        is SvgPattern,
        -> null
    }

/**
 * Narrow [this] node to its [SvgContainer] type, throwing
 * [IllegalStateException] (via [error]) on any non-container node —
 * the "can't happen" contract for the [remove]/[replace] entry points
 * and the [rebuildRoot] descent. [where] describes the call context.
 */
internal fun SvgNode.asContainerOrError(where: String): SvgContainer =
    asContainerOrNull()
        ?: error("$where: expected a container, got ${this::class.simpleName}")

/**
 * Narrow [this] node to its [SvgContainer] type, throwing the exception
 * produced by [onLeaf] on any non-container node. Used by [append],
 * whose public contract is [IllegalArgumentException] (not the
 * [IllegalStateException] of [asContainerOrError]).
 */
private inline fun SvgNode.asContainerOrThrow(onLeaf: () -> Throwable): SvgContainer = asContainerOrNull() ?: throw onLeaf()

/**
 * Narrow [this] node to [SvgSvg] via an exhaustive `when` over the
 * sealed [SvgNode] hierarchy (no `else`), throwing [IllegalStateException]
 * (via [error]) on every non-`SvgSvg` subtype — the root-position
 * narrowing for [rebuildRoot]'s `targetId == root` path (a "can't
 * happen" case: that replacement is always the rebuilt [SvgSvg] root).
 *
 * The non-`SvgSvg` side folds onto the remaining containers plus the
 * sealed leaf sub-interfaces; only [SvgSvg] is singled out, so a new
 * container subtype still breaks compilation here.
 */
private fun SvgNode.asSvgOrError(where: String): SvgSvg =
    when (this) {
        is SvgSvg -> this

        is SvgG,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgDefs,
        is SvgSymbol,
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
        is SvgPattern,
        -> error("$where: expected an svg root, got ${this::class.simpleName}")
    }

/**
 * Return a copy of [this] container with its [SvgContainer.children]
 * replaced. The exhaustive `when` flags every newly-added container
 * subtype at compile time.
 */
internal fun SvgContainer.withChildren(newChildren: ImmutableList<SvgNode>): SvgContainer =
    when (this) {
        is SvgSvg -> this.copy(children = newChildren)
        is SvgG -> this.copy(children = newChildren)
        is SvgClipPath -> this.copy(children = newChildren)
        is SvgMask -> this.copy(children = newChildren)
        is SvgMarker -> this.copy(children = newChildren)
        is SvgDefs -> this.copy(children = newChildren)
        is SvgSymbol -> this.copy(children = newChildren)
    }

private fun ImmutableList<SvgNode>.asPersistent(): PersistentList<SvgNode> = this as? PersistentList<SvgNode> ?: this.toPersistentList()
