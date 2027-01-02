package com.parsleyj.vektor.document.model.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.model.Attribute
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode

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
@InternalVektorApi
public fun <N : SvgNode, V> SvgDocument.setAttrInternal(
    id: NodeId,
    attr: Attribute<N, V>,
    value: V,
): SvgDocument {
    // Attribute.narrow is the reified type proof: a wrong-typed
    // node fails HERE with the documented IllegalArgumentException, not
    // downstream inside attr.set with a bare ClassCastException.
    val node =
        findById(id = id)?.let(block = attr::narrow)
            ?: throw IllegalArgumentException("node not found or wrong type: $id")
    val updated = attr.set(node = node, value = value)
    val newRoot = rebuildRoot(targetId = id, replacement = updated)
    // set preserves every NodeId and the tree shape, so parentOf
    // and childIndexOf are reusable as-is — no reindex. The id index is
    // shared too unless the edit changed this node's SVG id.
    val svgIds =
        if (updated.id == node.id) {
            svgIdLazy
        } else {
            lazy { svgIdIndexOf(root = newRoot) }
        }
    return SvgDocument(
        root = newRoot,
        parentOf = parentOf,
        childIndexOf = childIndexOf,
        svgIdLazy = svgIds,
        holdsNodeTwice = holdsNodeTwice,
    )
}

/** Resolves an SVG `id="..."` string to its [NodeId], throwing when absent. */
@InternalVektorApi
public fun SvgDocument.nodeIdForSvgId(svgId: String): NodeId =
    (getElementById(svgId = svgId) ?: throw IllegalArgumentException("no element with id: $svgId")).nodeId

/**
 * Read an attribute from the node identified by [id]. Internal kernel
 * delegated to by the public [get] lens in `:vektor-build`.
 *
 * @throws IllegalArgumentException when [id] is not in the document
 * or its node type does not match [attr]'s receiver type.
 */
@InternalVektorApi
public fun <N : SvgNode, V> SvgDocument.getAttrInternal(
    id: NodeId,
    attr: Attribute<N, V>,
): V {
    // Attribute.narrow is the reified type proof — see
    // setAttrInternal.
    val node =
        findById(id = id)?.let(block = attr::narrow)
            ?: throw IllegalArgumentException("node not found or wrong type: $id")
    return attr.get(node = node)
}
