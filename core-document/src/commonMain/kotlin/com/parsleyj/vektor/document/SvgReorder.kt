package com.parsleyj.vektor.document

import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.internal.domain.moveInternal

/**
 * Reparent the node at [nodeId] under the container at [parentId], placing it at
 * [index] among that container's children. [index] is counted after the node has
 * left its old slot, so it ranges over `0..size` of the new parent's children.
 * The node keeps its [NodeId] and its subtree; untouched siblings stay
 * reference-equal.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not in the
 * document, when [parentId] is not in the document or not a container, when
 * [parentId] is [nodeId] or lies beneath it, when a node would otherwise lie
 * beneath itself, or when [index] is out of range.
 */
public fun SvgDocument.move(
    nodeId: NodeId,
    parentId: NodeId,
    index: Int,
): SvgDocument = moveInternal(nodeId = nodeId, parentId = parentId, index = index)

/**
 * Make the node at [nodeId] the last child of its parent, so it draws on top.
 * Returns this document unchanged when the node is already last.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not in the document.
 */
public fun SvgDocument.bringToFront(nodeId: NodeId): SvgDocument = moveWithinParent(nodeId = nodeId) { _, last -> last }

/**
 * Make the node at [nodeId] the first child of its parent, so it draws underneath
 * its siblings. Returns this document unchanged when the node is already first.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not in the document.
 */
public fun SvgDocument.sendToBack(nodeId: NodeId): SvgDocument = moveWithinParent(nodeId = nodeId) { _, _ -> 0 }

/**
 * Move the node at [nodeId] one step towards the front among its siblings. Returns
 * this document unchanged when the node is already last.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not in the document.
 */
public fun SvgDocument.raise(nodeId: NodeId): SvgDocument =
    moveWithinParent(nodeId = nodeId) { index, last ->
        minOf(
            a =
                index + 1,
            b = last,
        )
    }

/**
 * Move the node at [nodeId] one step towards the back among its siblings. Returns
 * this document unchanged when the node is already first.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not in the document.
 */
public fun SvgDocument.lower(nodeId: NodeId): SvgDocument =
    moveWithinParent(nodeId = nodeId) { index, _ ->
        maxOf(
            a =
                index - 1,
            b = 0,
        )
    }

/**
 * Reorder the node at [nodeId] within its own parent. [targetIndex] receives the
 * node's current index and the parent's last index, and returns the index to move
 * to. A target equal to the current index returns this document unchanged.
 */
private fun SvgDocument.moveWithinParent(
    nodeId: NodeId,
    targetIndex: (index: Int, lastIndex: Int) -> Int,
): SvgDocument {
    val parent = parentOf(nodeId = nodeId)
    val index = indexInParent(nodeId = nodeId)
    require(value = parent != null && index != null) { "cannot reorder root or unknown node: $nodeId" }
    val target = targetIndex(index, parent.children.lastIndex)
    if (target == index) {
        return this
    }
    return move(nodeId = nodeId, parentId = parent.nodeId, index = target)
}
