package com.parsleyj.vektor.document

import com.parsleyj.vektor.document.model.Attribute
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.internal.domain.appendInternal
import com.parsleyj.vektor.document.model.internal.domain.getAttrInternal
import com.parsleyj.vektor.document.model.internal.domain.indexInParentInternal
import com.parsleyj.vektor.document.model.internal.domain.nodeIdForSvgId
import com.parsleyj.vektor.document.model.internal.domain.parentContainerInternal
import com.parsleyj.vektor.document.model.internal.domain.removeInternal
import com.parsleyj.vektor.document.model.internal.domain.replaceInternal
import com.parsleyj.vektor.document.model.internal.domain.setAttrInternal

/**
 * Replace one attribute on the node identified by [id] with [value],
 * returning a new document. Unrelated subtrees (including sibling
 * subtrees of the target) remain reference-equal to the input — the
 * structural-sharing contract that makes per-slot recomposition
 * cheap in the Compose adapter.
 *
 * O(depth-of-node) in time.
 *
 * @throws IllegalArgumentException when [id] is not in the document
 * or its node type does not match [attr]'s receiver type.
 */
public fun <N : SvgNode, V> SvgDocument.set(
    id: NodeId,
    attr: Attribute<N, V>,
    value: V,
): SvgDocument = setAttrInternal(id = id, attr = attr, value = value)

/**
 * Read an attribute from the node identified by [id].
 *
 * @throws IllegalArgumentException when [id] is not in the document
 * or its node type does not match [attr]'s receiver type.
 */
public fun <N : SvgNode, V> SvgDocument.get(
    id: NodeId,
    attr: Attribute<N, V>,
): V = getAttrInternal(id = id, attr = attr)

/**
 * Replace one attribute on the node whose SVG `id` attribute equals [svgId],
 * returning a new document with the same structural-sharing and O(depth-of-node)
 * guarantees as [set(NodeId, attr, value)][set].
 *
 * Duplicated ids resolve to the first occurrence in document order (same
 * first-occurrence-wins index as [SvgDocument.getElementById]).
 *
 * @throws IllegalArgumentException when no node carries [svgId] (a `<tspan>` is
 * not a node), or when the matched node's type does not match [attr]'s
 * receiver type.
 */
public fun <N : SvgNode, V> SvgDocument.set(
    svgId: String,
    attr: Attribute<N, V>,
    value: V,
): SvgDocument = setAttrInternal(id = nodeIdForSvgId(svgId = svgId), attr = attr, value = value)

/**
 * Read one attribute from the node whose SVG `id` attribute equals [svgId].
 * Delegates to [get(NodeId, attr)][get] after resolving the id.
 *
 * Duplicated ids resolve to the first occurrence in document order (same
 * first-occurrence-wins index as [SvgDocument.getElementById]).
 *
 * @throws IllegalArgumentException when no node carries [svgId] (a `<tspan>` is
 * not a node), or when the matched node's type does not match [attr]'s
 * receiver type.
 */
public fun <N : SvgNode, V> SvgDocument.get(
    svgId: String,
    attr: Attribute<N, V>,
): V = getAttrInternal(id = nodeIdForSvgId(svgId = svgId), attr = attr)

/**
 * Append [child] to the container at [parentId]. [child]'s [NodeId]
 * (and every descendant's) must not already exist in this document.
 * Re-indexes the inserted subtree.
 *
 * @throws IllegalArgumentException when [parentId] is not in the
 * document or does not identify a container, or when [child] would put a
 * node beneath itself.
 */
public fun SvgDocument.append(
    parentId: NodeId,
    child: SvgNode,
): SvgDocument = appendInternal(parentId = parentId, child = child)

/**
 * Remove the node at [nodeId] (and its subtree). Re-indexes; sibling
 * indices after the removal shift down by one.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not
 * in the document (the root cannot be removed).
 */
public fun SvgDocument.remove(nodeId: NodeId): SvgDocument = removeInternal(nodeId = nodeId)

/**
 * Replace the node at [nodeId] with [new]. [new] adopts [nodeId]'s
 * parent slot but contributes its own (different) [NodeId] — the
 * subtree under [nodeId] is dropped, and [new]'s subtree is indexed.
 *
 * @throws IllegalArgumentException when [nodeId] is the root or is not
 * in the document (the root cannot be replaced), or when [new] would put a
 * node beneath itself.
 */
public fun SvgDocument.replace(
    nodeId: NodeId,
    new: SvgNode,
): SvgDocument = replaceInternal(nodeId = nodeId, new = new)

/**
 * The container that holds the node at [nodeId], or `null` when [nodeId] is
 * the root or is not in the document.
 */
public fun SvgDocument.parentOf(nodeId: NodeId): SvgContainer? = parentContainerInternal(nodeId = nodeId)

/**
 * Zero-based position of the node at [nodeId] among its parent's children, or
 * `null` when [nodeId] is the root or is not in the document.
 */
public fun SvgDocument.indexInParent(nodeId: NodeId): Int? = indexInParentInternal(nodeId = nodeId)
