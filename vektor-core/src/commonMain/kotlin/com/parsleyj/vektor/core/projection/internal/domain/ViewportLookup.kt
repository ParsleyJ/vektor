package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.document.model.internal.domain.asGroupOrNull
import com.parsleyj.vektor.document.model.internal.domain.pathFromRoot
import com.parsleyj.vektor.core.paint.internal.domain.DEFAULT_FONT_SIZE
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.projection.internal.domain.nestedViewportOf
import com.parsleyj.vektor.document.projection.internal.domain.rootViewportOf

/** Finds the viewport surrounding a node. */
@InternalVektorApi
public fun interface ViewportLookup {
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
