package com.parsleyj.vektor.parser.internal.inbound.svg

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.parser.internal.inbound.svg.handlers.ParseContext
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentMap

/** The `data-*` attribute name prefix (ADR-0025). */
private const val DATA_PREFIX = "data-"

/**
 * Read the `data-*` attributes of the current START element, keyed without the
 * `data-` prefix and with the raw values. Must run while START is current, so
 * it reads the same attribute loop as [ParseContext.readRawAttributes].
 *
 * Namespaced names (`foo:data-x`) and a bare `data-` are skipped. Returns the
 * shared empty map when the element carries none.
 */
internal fun ParseContext.readDataAttributes(): ImmutableMap<String, String> {
    val entries = mutableMapOf<String, String>()
    for (i in 0 until pull.attributeCount) {
        val name = pull.attributeName(i)
        if (name.length > DATA_PREFIX.length && name.startsWith(DATA_PREFIX) && ':' !in name) {
            entries[name.removePrefix(DATA_PREFIX)] = pull.attributeValue(i)
        }
    }
    return if (entries.isEmpty()) {
        persistentMapOf()
    } else {
        entries.toPersistentMap()
    }
}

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
    ctx: ParseContext,
    root: SvgSvg,
): SvgSvg {
    if (ctx.dataAttrs.isEmpty()) {
        return root
    }
    var doc = Build.document(root)
    for (entry in ctx.dataAttrs) {
        val nodeId = entry.key
        val map = entry.value
        if (doc.findById(nodeId) != null) {
            doc = doc.set(nodeId, Attributes.Data, map)
        }
    }
    return doc.root
}
