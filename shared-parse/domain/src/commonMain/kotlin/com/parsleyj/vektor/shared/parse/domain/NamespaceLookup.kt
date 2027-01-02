package com.parsleyj.vektor.shared.parse.domain

/** Resolves a prefix in the current element's scope, or returns `null` when unbound. */
internal fun XmlPull.namespaceUri(prefix: String): String? =
    namespaceScopes.asReversed().firstNotNullOfOrNull { it[prefix] }
