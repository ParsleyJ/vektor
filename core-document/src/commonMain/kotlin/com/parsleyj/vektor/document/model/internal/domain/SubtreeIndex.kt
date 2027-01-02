package com.parsleyj.vektor.document.model.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgSvg
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.PersistentSet

/**
 * The document over [newRoot], in which [new] stands where [old] stood in this one.
 * Only the entries of these two subtrees change; the rest of the index is shared.
 *
 * That works only while every node stands in one place: with a node in two places,
 * the entry that goes with one of them may be the entry of the other. When this
 * document holds a node twice, or the new one does, the whole tree is indexed.
 */
@InternalVektorApi
public fun SvgDocument.withSubtreeReplaced(
    old: SvgNode,
    new: SvgNode,
    newRoot: SvgSvg,
    svgIds: Lazy<Map<String, NodeId>>,
): SvgDocument {
    if (holdsNodeTwice) {
        return SvgDocument.fromRoot(root = newRoot, svgIds = svgIds)
    }
    val parentId = parentOf.getValue(key = old.nodeId)
    val position = childIndexOf.getValue(key = old.nodeId)
    val parents = parentOf.builder()
    val indices = childIndexOf.builder()
    val kept = mutableMapOf<NodeId, SvgNode>()
    collectKeptSubtrees(node = new, kept = kept)
    removeFromIndex(node = old, kept = kept, parents = parents, indices = indices)
    val isPlacedElsewhere = parents.put(key = new.nodeId, value = parentId) != null
    indices[new.nodeId] = position
    val holdsPlacedNode =
        kept[new.nodeId] !== new && indexInto(node = new, parents = parents, indices = indices, kept = kept)
    return if (isPlacedElsewhere || holdsPlacedNode || newRoot.nodeId in parents) {
        SvgDocument.fromRoot(root = newRoot, svgIds = svgIds)
    } else {
        SvgDocument(
            root = newRoot,
            parentOf = parents.build(),
            childIndexOf = indices.build(),
            svgIdLazy = svgIds,
            holdsNodeTwice = false,
        )
    }
}

/**
 * Put an entry for every node beneath [node], but not beneath a node in [kept], into [parents] and [indices].
 * Returns whether one of these nodes had an entry already, which means that it stands in two places.
 */
@InternalVektorApi
public fun indexInto(
    node: SvgNode,
    parents: PersistentMap.Builder<NodeId, NodeId>,
    indices: PersistentMap.Builder<NodeId, Int>,
    kept: Map<NodeId, SvgNode> = emptyMap(),
): Boolean {
    var holdsPlacedNode = false
    node.asContainerOrNull()?.children?.forEachIndexed { index, child ->
        if (parents.put(key = child.nodeId, value = node.nodeId) != null) {
            holdsPlacedNode = true
        }
        indices[child.nodeId] = index
        if (kept[child.nodeId] !== child &&
            indexInto(node = child, parents = parents, indices = indices, kept = kept)
        ) {
            holdsPlacedNode = true
        }
    }
    return holdsPlacedNode
}

/**
 * Whether [node], standing beneath nodes with the ids [above], or a node beneath it, has the id of a node above it.
 * The parent entries of such a tree can form a circle, in which the way up to the root never ends.
 */
@InternalVektorApi
public fun liesBeneathItself(
    node: SvgNode,
    above: PersistentSet<NodeId>,
): Boolean {
    if (node.nodeId in above) {
        return true
    }
    val children = node.asContainerOrNull()?.children ?: return false
    val aboveChildren = above.add(element = node.nodeId)
    return children.any { child -> liesBeneathItself(node = child, above = aboveChildren) }
}

/**
 * Collect into [kept] the topmost nodes in the subtree of [node] that this document
 * already holds by reference, so that the entries beneath them stay right. Wrapping a
 * large subtree in a group, or unwrapping it, then costs no walk over its index.
 * [kept] holds the nodes themselves, since [node] may also hold another version of one.
 */
private fun SvgDocument.collectKeptSubtrees(
    node: SvgNode,
    kept: MutableMap<NodeId, SvgNode>,
) {
    if (node.nodeId in parentOf && findById(id = node.nodeId) === node) {
        kept[node.nodeId] = node
    } else {
        node.asContainerOrNull()?.children?.forEach { child -> collectKeptSubtrees(node = child, kept = kept) }
    }
}

/** Remove the entries of [node] and of every node beneath it, except beneath a [kept] one, from [parents] and [indices]. */
private fun removeFromIndex(
    node: SvgNode,
    kept: Map<NodeId, SvgNode>,
    parents: PersistentMap.Builder<NodeId, NodeId>,
    indices: PersistentMap.Builder<NodeId, Int>,
) {
    parents.remove(key = node.nodeId)
    indices.remove(key = node.nodeId)
    if (kept[node.nodeId] !== node) {
        node.asContainerOrNull()?.children?.forEach { child ->
            removeFromIndex(node = child, kept = kept, parents = parents, indices = indices)
        }
    }
}
