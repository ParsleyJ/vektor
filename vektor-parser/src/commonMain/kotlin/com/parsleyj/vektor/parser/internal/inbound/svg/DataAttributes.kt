package com.parsleyj.vektor.parser.internal.inbound.svg

import com.parsleyj.vektor.parser.internal.inbound.svg.handlers.ParseContext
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
        val name = pull.attributeName(i = i)
        if (name.length > DATA_PREFIX.length && name.startsWith(prefix = DATA_PREFIX) && ':' !in name) {
            entries[name.removePrefix(prefix = DATA_PREFIX)] = pull.attributeValue(i = i)
        }
    }
    return if (entries.isEmpty()) {
        persistentMapOf()
    } else {
        entries.toPersistentMap()
    }
}
