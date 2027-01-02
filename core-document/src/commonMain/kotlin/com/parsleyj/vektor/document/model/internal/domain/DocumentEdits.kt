package com.parsleyj.vektor.document.model.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import kotlinx.collections.immutable.toPersistentSet

/**
 * Append [child] to the container at [parentId]. [child]'s [NodeId]
 * (and every descendant's) must not already exist in this document.
 * Re-indexes the inserted subtree. Internal kernel delegated to by
 * the public [append] lens in `:vektor-build`.
 *
 * @throws IllegalArgumentException when [parentId] is not in the
 * document or does not identify a container, or when [child] would put a
 * node beneath itself.
 */
@InternalVektorApi
public fun SvgDocument.appendInternal(
    parentId: NodeId,
    child: SvgNode,
): SvgDocument {
    val node =
        findById(id = parentId)
            ?: throw IllegalArgumentException("parent $parentId not a container or not in document")
    val parent =
        node.asContainerOrThrow {
            IllegalArgumentException("parent $parentId not a container or not in document")
        }
    val newChildren = parent.children.asPersistent().add(element = child)
    val newParent = parent.withChildren(newChildren = newChildren)
    val newRoot = rebuildRoot(targetId = parentId, replacement = newParent)
    val svgIds =
        carriedSvgIdIndex(
            old = svgIdLazy,
            removed = emptyList(),
            added = svgIdEntriesOf(node = child),
            newRoot = newRoot,
        )
    val appended = SvgDocument.fromRoot(root = newRoot, svgIds = svgIds)
    require(
        value =
            !appended.holdsNodeTwice ||
                !liesBeneathItself(node = child, above = pathFromRoot(targetId = parentId).orEmpty().toPersistentSet()),
    ) {
        "cannot append ${child.nodeId} to $parentId: a node would lie beneath itself"
    }
    return appended
}

/**
 * Remove the node at [nodeId] (and its subtree). Re-indexes; sibling
 * indices after the removal shift down by one. Internal kernel
 * delegated to by the public [remove] lens in `:vektor-build`.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not
 * in the document (the root cannot be removed).
 */
@InternalVektorApi
public fun SvgDocument.removeInternal(nodeId: NodeId): SvgDocument {
    val parentId =
        parentOf[nodeId]
            ?: throw IllegalArgumentException("cannot remove root or unknown node: $nodeId")
    val parent =
        (findById(id = parentId) ?: error(message = "parent of $nodeId is not a container: $parentId"))
            .asContainerOrError(where = "parent of $nodeId is not a container: $parentId")
    val idx = childIndexOf[nodeId] ?: error(message = "no childIndex for $nodeId")
    val removed = svgIdEntriesOf(node = parent.children[idx])
    val newChildren = parent.children.asPersistent().removeAt(index = idx)
    val newParent = parent.withChildren(newChildren = newChildren)
    val newRoot = rebuildRoot(targetId = parentId, replacement = newParent)
    val svgIds = carriedSvgIdIndex(old = svgIdLazy, removed = removed, added = emptyList(), newRoot = newRoot)
    return SvgDocument.fromRoot(root = newRoot, svgIds = svgIds)
}

/**
 * Replace the node at [nodeId] with [new]. [new] adopts [nodeId]'s
 * parent slot but contributes its own (different) [NodeId] — the
 * subtree under [nodeId] is dropped, and [new]'s subtree is indexed. The rest
 * of the document keeps its index entries, so many replacements in one
 * document do not each walk all of it ([withSubtreeReplaced] has the exception).
 * Internal kernel delegated to by the public [replace] lens in
 * `:vektor-build`.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not
 * in the document (the root cannot be replaced), or when [new] would put a
 * node beneath itself.
 */
@InternalVektorApi
public fun SvgDocument.replaceInternal(
    nodeId: NodeId,
    new: SvgNode,
): SvgDocument {
    val parentId =
        parentOf[nodeId]
            ?: throw IllegalArgumentException("cannot replace root or unknown node: $nodeId")
    val parent =
        (findById(id = parentId) ?: error(message = "parent of $nodeId is not a container: $parentId"))
            .asContainerOrError(where = "parent of $nodeId is not a container: $parentId")
    val idx = childIndexOf[nodeId] ?: error(message = "no childIndex for $nodeId")
    val old = parent.children[idx]
    val newChildren = parent.children.asPersistent().set(index = idx, element = new)
    val newParent = parent.withChildren(newChildren = newChildren)
    val newRoot = rebuildRoot(targetId = parentId, replacement = newParent)
    val svgIds =
        carriedSvgIdIndex(
            old = svgIdLazy,
            removed = svgIdEntriesOf(node = old),
            added = svgIdEntriesOf(node = new),
            newRoot = newRoot,
        )
    val replaced = withSubtreeReplaced(old = old, new = new, newRoot = newRoot, svgIds = svgIds)
    require(
        value =
            !replaced.holdsNodeTwice ||
                !liesBeneathItself(node = new, above = pathFromRoot(targetId = parentId).orEmpty().toPersistentSet()),
    ) {
        "cannot replace $nodeId: a node would lie beneath itself"
    }
    return replaced
}

/**
 * Reparent or reorder the node at [nodeId] under the container at [parentId],
 * placing it at [index] among the new parent's children counted after the node
 * has left its old slot. The node keeps its [NodeId] and its subtree by
 * reference; ancestors of both the old and the new slot are rebuilt. In a
 * document that holds a node twice, the siblings that shift may have their
 * entries from another place, so the whole tree is indexed after each of the two
 * steps. Internal kernel delegated to by the public `move` in `:vektor-build`.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not in the
 * document, when [parentId] is not in the document or not a container, when
 * [parentId] is [nodeId] or lies beneath it, when a node would otherwise lie
 * beneath itself, or when [index] is outside `0..size` of the new parent's children.
 */
@InternalVektorApi
public fun SvgDocument.moveInternal(
    nodeId: NodeId,
    parentId: NodeId,
    index: Int,
): SvgDocument {
    require(value = nodeId != root.nodeId) { "cannot move root: $nodeId" }
    val node = requireNotNull(value = findById(id = nodeId)) { "node not in document: $nodeId" }
    val target = requireNotNull(value = findById(id = parentId)) { "parent $parentId not in document" }
    require(value = target.asContainerOrNull() != null) { "parent $parentId is not a container" }
    require(value = pathFromRoot(targetId = parentId)?.contains(element = nodeId) != true) {
        "cannot move $nodeId into its own subtree"
    }
    if (!holdsNodeTwice) {
        return detachForMove(nodeId = nodeId).insertChildInternal(parentId = parentId, index = index, child = node)
    }
    require(
        value = !liesBeneathItself(node = node, above = pathFromRoot(targetId = parentId).orEmpty().toPersistentSet()),
    ) {
        "cannot move $nodeId into $parentId: a node would lie beneath itself"
    }
    val detached = detachForMove(nodeId = nodeId)
    val moved =
        SvgDocument
            .fromRoot(
                root = detached.root,
                svgIds = detached.svgIdLazy,
            ).insertChildInternal(parentId = parentId, index = index, child = node)
    return SvgDocument.fromRoot(root = moved.root, svgIds = moved.svgIdLazy)
}

/**
 * Take the node at [nodeId] out of its parent for [moveInternal], updating the
 * index maps in one pass over the old parent's children instead of re-indexing
 * the whole tree: the siblings after its old slot shift down by one, its own
 * entry goes, and its subtree keeps its entries. Only reached from [moveInternal].
 */
private fun SvgDocument.detachForMove(nodeId: NodeId): SvgDocument {
    val parentId = parentOf[nodeId] ?: error(message = "no parent for $nodeId")
    val parent =
        (findById(id = parentId) ?: error(message = "parent of $nodeId is not a container: $parentId"))
            .asContainerOrError(where = "parent of $nodeId is not a container: $parentId")
    val idx = childIndexOf[nodeId] ?: error(message = "no childIndex for $nodeId")
    val removed = svgIdEntriesOf(node = parent.children[idx])
    val newRoot =
        rebuildRoot(
            targetId = parentId,
            replacement = parent.withChildren(newChildren = parent.children.asPersistent().removeAt(index = idx)),
        )
    val svgIds = carriedSvgIdIndex(old = svgIdLazy, removed = removed, added = emptyList(), newRoot = newRoot)
    val indices = childIndexOf.builder()
    indices.remove(key = nodeId)
    parent.children.drop(n = idx + 1).forEachIndexed { offset, sibling -> indices[sibling.nodeId] = idx + offset }
    return SvgDocument(
        root = newRoot,
        parentOf = parentOf.remove(key = nodeId),
        childIndexOf = indices.build(),
        svgIdLazy = svgIds,
        holdsNodeTwice = holdsNodeTwice,
    )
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
        (findById(id = parentId) ?: error(message = "parent $parentId not in document"))
            .asContainerOrError(where = "parent $parentId")
    require(value = index in 0..parent.children.size) {
        "index $index outside 0..${parent.children.size} for parent $parentId"
    }
    val newChildren = parent.children.asPersistent().add(index = index, element = child)
    val newRoot = rebuildRoot(targetId = parentId, replacement = parent.withChildren(newChildren = newChildren))
    val svgIds =
        carriedSvgIdIndex(
            old = svgIdLazy,
            removed = emptyList(),
            added = svgIdEntriesOf(node = child),
            newRoot = newRoot,
        )
    val indices = childIndexOf.builder()
    parent.children.drop(n = index).forEachIndexed { offset, sibling -> indices[sibling.nodeId] = index + offset + 1 }
    indices[child.nodeId] = index
    return SvgDocument(
        root = newRoot,
        parentOf = parentOf.put(key = child.nodeId, value = parentId),
        childIndexOf = indices.build(),
        svgIdLazy = svgIds,
        holdsNodeTwice = holdsNodeTwice,
    )
}

/**
 * The container holding the node at [nodeId], or `null` for the root or an
 * unknown id. Internal kernel delegated to by the public `parentOf` in
 * `:vektor-build`.
 */
@InternalVektorApi
public fun SvgDocument.parentContainerInternal(nodeId: NodeId): SvgContainer? {
    val parentId = parentOf[nodeId] ?: return null
    return findById(id = parentId)?.asContainerOrNull()
}

/**
 * Zero-based position of the node at [nodeId] among its parent's children, or
 * `null` for the root or an unknown id. Internal kernel delegated to by the
 * public `indexInParent` in `:vektor-build`.
 */
@InternalVektorApi
public fun SvgDocument.indexInParentInternal(nodeId: NodeId): Int? = childIndexOf[nodeId]

/**
 * Narrow [this] node to its [SvgContainer] type, throwing the exception
 * produced by [onLeaf] on any non-container node. Used by [append],
 * whose public contract is [IllegalArgumentException] (not the
 * [IllegalStateException] of [asContainerOrError]).
 */
private inline fun SvgNode.asContainerOrThrow(onLeaf: () -> Throwable): SvgContainer =
    asContainerOrNull() ?: throw onLeaf()
