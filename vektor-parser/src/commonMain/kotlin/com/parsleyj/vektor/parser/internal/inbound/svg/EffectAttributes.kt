package com.parsleyj.vektor.parser.internal.inbound.svg

import com.parsleyj.vektor.parser.internal.inbound.svg.handlers.ParseContext
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.namespaceUri

/** The VeKTor namespace URI (ADR-0037): the only binding a `vk:effect` prefix counts under. */
private const val VEKTOR_NAMESPACE_URI = "https://github.com/ParsleyJ/vektor"

/** The local name of the shader-effect attribute. */
private const val EFFECT_LOCAL_NAME = "effect"

/** The name separator between an attribute's prefix and its local name. */
private const val PREFIX_SEPARATOR = ':'

/**
 * Read the current START element's shader-effect attribute (`vk:effect`,
 * ADR-0037): the attribute whose local name is [EFFECT_LOCAL_NAME] and whose
 * prefix is bound to [VEKTOR_NAMESPACE_URI] by an `xmlns:` declaration in
 * scope — the prefix itself is free (`fx:effect` counts when `fx` binds the
 * VeKTor URI). Must run while START is current, so it reads the same
 * attribute loop as [ParseContext.readRawAttributes].
 *
 * An unbound prefix, or one bound to another URI, reads as `null`: the
 * attribute then gets the usual unknown-attribute handling (it is simply
 * never read). Returns the raw value, untrimmed.
 */
internal fun ParseContext.readEffectAttribute(): String? {
    for (i in 0 until pull.attributeCount) {
        val name = pull.attributeName(i = i)
        val separator = name.indexOf(char = PREFIX_SEPARATOR)
        if (separator <= 0 || name.substring(startIndex = separator + 1) != EFFECT_LOCAL_NAME) {
            continue
        }
        if (pull.namespaceUri(prefix = name.substring(startIndex = 0, endIndex = separator)) == VEKTOR_NAMESPACE_URI) {
            return pull.attributeValue(i = i)
        }
    }
    return null
}
