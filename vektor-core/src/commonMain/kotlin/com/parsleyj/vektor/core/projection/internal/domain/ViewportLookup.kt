package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.core.model.internal.domain.asGroupOrNull
import com.parsleyj.vektor.core.model.internal.domain.pathFromRoot
import com.parsleyj.vektor.core.paint.internal.domain.DEFAULT_FONT_SIZE

/** Finds the viewport surrounding a node. */
internal fun interface ViewportLookup {
    public fun around(nodeId: NodeId): Size?
}

/** Viewport lookups for one projection of one document. */
internal class ViewportMemo(
    private val doc: SvgDocument,
) : ViewportLookup {
    private var values: MutableMap<NodeId, Size?>? = null

    override fun around(nodeId: NodeId): Size? {
        val values = values ?: mutableMapOf<NodeId, Size?>().also { values = it }
        if (!values.containsKey(key = nodeId)) {
            values[nodeId] = doc.viewportAround(nodeId = nodeId)
        }
        return values[nodeId]
    }
}

/**
 * What 100% of a user-space length of the definition at [nodeId] is: the size,
 * in its own user units, of the nearest nested `<svg>` around the definition,
 * else of the root's `viewBox`, else of the root's absolute `width` and
 * `height`. `null` when the document has none of these.
 *
 * A `<symbol>` around the definition does not count, although it sets up a
 * viewport of its own: browsers measure the viewport outside it, and an id
 * inside a `<symbol>` also names its copy in every `<use>`, so the result would
 * depend on which of the two comes first.
 */
internal fun SvgDocument.viewportAround(nodeId: NodeId): Size? {
    var viewport = rootViewportOf(root = root)
    var node: SvgNode = root
    for (id in pathFromRoot(targetId = nodeId).orEmpty().dropLast(n = 1).asReversed()) {
        viewport = nestedViewportOf(node = node) ?: viewport
        node = node.asContainerOrNull()?.children?.get(index = childIndexOf.getValue(key = id)) ?: return viewport
    }
    return viewport
}

/** The size of the viewport that [root] sets up for its content, or `null` when it states none. */
internal fun rootViewportOf(root: SvgSvg): Size? =
    root.viewBox?.let { box -> Size(width = box.width, height = box.height) } ?: absoluteSizeOf(root = root)

/** The size of the viewport that a nested `<svg>`, lowered to the group [node], sets up for its content. */
internal fun nestedViewportOf(node: SvgNode): Size? =
    node.asGroupOrNull()?.viewport?.let { viewport ->
        viewport.viewBox?.let { box -> Size(width = box.width, height = box.height) } ?: viewport.size
    }

/**
 * The size of the viewport that the children of [node] stand in, when [node] stands in [around].
 * A walk down the tree carries it, so that nothing has to look it up per element.
 *
 * Unlike [viewportAround], it counts the content of a `<symbol>` that a `<use>` copied: there the
 * place of the copy is known.
 */
internal fun viewportInside(
    node: SvgNode,
    around: Size?,
): Size? = nestedViewportOf(node = node) ?: symbolViewportInside(node = node, around = around)

/** The `width` and `height` of [root], or `null` unless both are given and neither is a percentage. */
private fun absoluteSizeOf(root: SvgSvg): Size? {
    val fontSize = root.style.fontSize ?: DEFAULT_FONT_SIZE
    val width = absoluteOrNull(length = root.width, fontSize = fontSize) ?: return null
    val height = absoluteOrNull(length = root.height, fontSize = fontSize) ?: return null
    return Size(width = width, height = height)
}

private fun absoluteOrNull(
    length: Length?,
    fontSize: Float,
): Float? =
    if (length == null || length.unit == LengthUnit.PERCENT) {
        null
    } else {
        length.resolve(ctx = LengthContext(viewportRefLength = 0f, fontSize = fontSize))
    }
