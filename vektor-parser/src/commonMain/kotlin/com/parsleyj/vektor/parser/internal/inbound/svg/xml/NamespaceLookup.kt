package com.parsleyj.vektor.parser.internal.inbound.svg.xml

/** Resolves a prefix in the current element's scope, or returns `null` when unbound. */
internal fun XmlPull.namespaceUri(prefix: String): String? =
    namespaceScopes.asReversed().firstNotNullOfOrNull { it[prefix] }
