package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.style.internal.domain.presentationProps

/**
 * The set of CSS property names covered by the presentation-property
 * table ([presentationProps]).
 *
 * Exposed publicly so the cross-module parser-linkage test (in
 * `vektor-parser`) can assert the core table and the parser's
 * `styleHandlers` cover the same CSS names. This is the only new public
 * member the descriptor-table work adds to `vektor-core`.
 */
public val Style.Companion.presentationPropertyNames: Set<String>
    get() = presentationProps.map { it.cssName }.toSet()
