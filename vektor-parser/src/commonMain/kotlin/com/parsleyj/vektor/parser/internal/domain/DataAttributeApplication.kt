package com.parsleyj.vektor.parser.internal.domain

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.ImmutableMap

/**
 * Write the captured `data-*` maps onto the freshly built [root], one
 * [Attributes.Data] set per recorded [NodeId]. Returns [root] unchanged when
 * nothing was recorded, so documents without `data-*` are not rebuilt.
 *
 * A recorded node that the document cannot address is skipped, not thrown on.
 * [SvgPattern] tile children are not in the document's node index, so their
 * `data-*` is dropped for now (ADR-0025 section 5).
 */
internal fun applyDataAttributes(
    dataAttrs: Map<NodeId, ImmutableMap<String, String>>,
    root: SvgSvg,
): SvgSvg {
    if (dataAttrs.isEmpty()) {
        return root
    }
    var doc = Build.document(root)
    for (entry in dataAttrs) {
        val nodeId = entry.key
        val map = entry.value
        if (doc.findById(nodeId) != null) {
            doc = doc.set(nodeId, Attributes.Data, map)
        }
    }
    return doc.root
}
