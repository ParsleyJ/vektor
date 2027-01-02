package com.parsleyj.vektor.parser.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.ImmutableMap

/**
 * Write the captured `data-*` maps onto the nodes of the freshly built [root], one
 * [Attributes.Data] set per recorded [NodeId]. Returns [root] unchanged when
 * nothing was recorded, so documents without `data-*` are not rebuilt.
 */
internal fun applyDataAttributes(
    dataAttrs: Map<NodeId, ImmutableMap<String, String>>,
    root: SvgSvg,
): SvgSvg {
    if (dataAttrs.isEmpty()) {
        return root
    }
    val original = Build.document(root = root)
    var doc = original
    original.walk { node ->
        dataAttrs[node.nodeId]?.let { data -> doc = doc.set(id = node.nodeId, attr = Attributes.Data, value = data) }
    }
    return doc.root
}
