package com.parsleyj.vektor.testsupport

import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * The node carrying SVG `id="`[svgId]`"`, failing the test if there is none.
 *
 * The assert-and-unwrap form of [SvgDocument.getElementById]. It replaces the
 * `var captured: SvgRect? = null` dance tests otherwise use to keep a handle
 * on a node they build inside a DSL block: give the node an `id` and look it
 * up afterwards instead.
 *
 * @param svgId the `id` attribute value to look up.
 * @return the matching node.
 */
public fun SvgDocument.node(svgId: String): SvgNode =
    assertNotNull(actual = getElementById(svgId = svgId), message = "no node with id=\"$svgId\" in the document")

/**
 * The node carrying SVG `id="`[svgId]`"`, narrowed to [T].
 *
 * Fails the test if no such node exists, or if it is not a [T] — the two
 * checks tests otherwise spell as nested `assertIs<T>(assertNotNull(...))`.
 *
 * ```
 * val doc = svgDoc { rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "r") }
 * assertEquals(1f, doc.nodeAs<SvgRect>("r").width)
 * ```
 *
 * @param svgId the `id` attribute value to look up.
 * @return the matching node, typed as [T].
 */
public inline fun <reified T : SvgNode> SvgDocument.nodeAs(svgId: String): T =
    assertIs<T>(value = node(svgId = svgId), message = "node id=\"$svgId\" is not a ${T::class.simpleName}")

/**
 * Every node in this document, root first, in depth-first document order.
 *
 * @return the flattened node list, always non-empty (it starts at the root).
 */
public fun SvgDocument.allNodes(): List<SvgNode> = root.subtree()

/**
 * This node followed by all of its descendants, in depth-first document
 * order. Leaf nodes yield a single-element list.
 *
 * @return the flattened subtree, this node first.
 */
public fun SvgNode.subtree(): List<SvgNode> {
    val out = mutableListOf<SvgNode>()
    collectSubtree(node = this, acc = out)
    return out
}

/**
 * The [NodeId]s of this node and all of its descendants.
 *
 * The identity-freshness checks after a clone/reident stage (`<use>`
 * expansion, marker instancing) compare two of these sets for disjointness;
 * every such test used to carry its own recursive collector.
 *
 * @return the subtree's node ids; its size equals `subtree().size` unless
 *   ids collide, which is exactly what such tests assert against.
 */
public fun SvgNode.subtreeNodeIds(): Set<NodeId> = subtree().mapTo(destination = mutableSetOf()) { it.nodeId }

/**
 * Depth-first accumulation helper behind [subtree] — a file-level function
 * rather than a local one, per the house rule.
 */
private fun collectSubtree(
    node: SvgNode,
    acc: MutableList<SvgNode>,
) {
    acc += node
    if (node is SvgContainer) {
        for (child in node.children) {
            collectSubtree(node = child, acc = acc)
        }
    }
}
