package com.parsleyj.vektor.core.model.internal.domain

import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgSvg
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
internal fun SvgDocument.withSubtreeReplaced(
    old: SvgNode,
    new: SvgNode,
    newRoot: SvgSvg,
    svgIds: Lazy<Map<String, NodeId>>,
): SvgDocument {
    if (holdsNodeTwice) {
        return SvgDocument.fromRoot(newRoot, svgIds)
    }
    val parentId = parentOf.getValue(old.nodeId)
    val position = childIndexOf.getValue(old.nodeId)
    val parents = parentOf.builder()
    val indices = childIndexOf.builder()
    val kept = mutableMapOf<NodeId, SvgNode>()
    collectKeptSubtrees(new, kept)
    removeFromIndex(old, kept, parents, indices)
    val isPlacedElsewhere = parents.put(new.nodeId, parentId) != null
    indices[new.nodeId] = position
    val holdsPlacedNode = kept[new.nodeId] !== new && indexInto(new, parents, indices, kept)
    return if (isPlacedElsewhere || holdsPlacedNode || newRoot.nodeId in parents) {
        SvgDocument.fromRoot(newRoot, svgIds)
    } else {
        SvgDocument(newRoot, parents.build(), indices.build(), svgIds, holdsNodeTwice = false)
    }
}

/**
 * Put an entry for every node beneath [node], but not beneath a node in [kept], into [parents] and [indices].
 * Returns whether one of these nodes had an entry already, which means that it stands in two places.
 */
internal fun indexInto(
    node: SvgNode,
    parents: PersistentMap.Builder<NodeId, NodeId>,
    indices: PersistentMap.Builder<NodeId, Int>,
    kept: Map<NodeId, SvgNode> = emptyMap(),
): Boolean {
    var holdsPlacedNode = false
    node.asContainerOrNull()?.children?.forEachIndexed { index, child ->
        if (parents.put(child.nodeId, node.nodeId) != null) {
            holdsPlacedNode = true
        }
        indices[child.nodeId] = index
        if (kept[child.nodeId] !== child && indexInto(child, parents, indices, kept)) {
            holdsPlacedNode = true
        }
    }
    return holdsPlacedNode
}

/**
 * Whether [node], standing beneath nodes with the ids [above], or a node beneath it, has the id of a node above it.
 * The parent entries of such a tree can form a circle, in which the way up to the root never ends.
 */
internal fun liesBeneathItself(
    node: SvgNode,
    above: PersistentSet<NodeId>,
): Boolean {
    if (node.nodeId in above) {
        return true
    }
    val children = node.asContainerOrNull()?.children ?: return false
    val aboveChildren = above.add(node.nodeId)
    return children.any { child -> liesBeneathItself(child, aboveChildren) }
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
    if (node.nodeId in parentOf && findById(node.nodeId) === node) {
        kept[node.nodeId] = node
    } else {
        node.asContainerOrNull()?.children?.forEach { child -> collectKeptSubtrees(child, kept) }
    }
}

/** Remove the entries of [node] and of every node beneath it, except beneath a [kept] one, from [parents] and [indices]. */
private fun removeFromIndex(
    node: SvgNode,
    kept: Map<NodeId, SvgNode>,
    parents: PersistentMap.Builder<NodeId, NodeId>,
    indices: PersistentMap.Builder<NodeId, Int>,
) {
    parents.remove(node.nodeId)
    indices.remove(node.nodeId)
    if (kept[node.nodeId] !== node) {
        node.asContainerOrNull()?.children?.forEach { child -> removeFromIndex(child, kept, parents, indices) }
    }
}
