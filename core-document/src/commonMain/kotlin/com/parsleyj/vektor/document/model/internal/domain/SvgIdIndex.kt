package com.parsleyj.vektor.document.model.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgSvg

/** One node's SVG `id` string, paired with the node's [NodeId]. */
@InternalVektorApi
public class SvgIdEntry(
    @InternalVektorApi
    public val svgId: String,
    @InternalVektorApi
    public val nodeId: NodeId,
)

/**
 * The first-occurrence-wins index from SVG `id` string to [NodeId], built lazily per document.
 * It stores ids, not nodes, so an edit that keeps the ids in place can share it unchanged.
 */
@InternalVektorApi
public fun svgIdIndexOf(root: SvgSvg): Map<String, NodeId> =
    buildMap {
        for (entry in svgIdEntriesOf(node = root)) {
            if (entry.svgId !in this) {
                put(key = entry.svgId, value = entry.nodeId)
            }
        }
    }

/** Every node in the subtree of [node] (itself included) that carries an SVG id, in document order. */
@InternalVektorApi
public fun svgIdEntriesOf(node: SvgNode): List<SvgIdEntry> {
    val entries = mutableListOf<SvgIdEntry>()
    collectSvgIdEntries(node = node, entries = entries)
    return entries
}

private fun collectSvgIdEntries(
    node: SvgNode,
    entries: MutableList<SvgIdEntry>,
) {
    node.id?.let { svgId -> entries += SvgIdEntry(svgId = svgId, nodeId = node.nodeId) }
    node.asContainerOrNull()?.children?.forEach { child -> collectSvgIdEntries(node = child, entries = entries) }
}

/**
 * The id index of a document whose subtree [removed] was replaced by the subtree [added] at the
 * same position (a removal passes no [added], an append passes no [removed]).
 *
 * Ids are re-pointed in place only when [removed] and [added] carry the same ids in the same order:
 * a replacement with the same ids, or an edit touching only id-free subtrees. Any other change,
 * including appending, removing or moving an id-bearing subtree, rebuilds lazily over [newRoot].
 */
@InternalVektorApi
public fun carriedSvgIdIndex(
    old: Lazy<Map<String, NodeId>>,
    removed: List<SvgIdEntry>,
    added: List<SvgIdEntry>,
    newRoot: SvgSvg,
): Lazy<Map<String, NodeId>> {
    val sameIds = removed.map { it.svgId } == added.map { it.svgId }
    val remap: Map<NodeId, NodeId> =
        removed
            .zip(
                other = added,
            ) { before, after -> before.nodeId to after.nodeId }
            .toMap()
    return when {
        !sameIds -> lazy { svgIdIndexOf(root = newRoot) }
        remap.isEmpty() -> old
        old.isInitialized() -> lazyOf(value = old.value.mapValues { entry -> remap[entry.value] ?: entry.value })
        else -> lazy { svgIdIndexOf(root = newRoot) }
    }
}
