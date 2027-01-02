package com.parsleyj.vektor.shared.parse.domain

import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument

/**
 * What the parser produces: the parsed document and every issue raised while parsing it.
 *
 * The assembly converts this into the facade result type.
 *
 * @property doc the parsed (possibly best-effort partial) document.
 * @property issues every issue raised during parsing, in order.
 */
public data class ParseOutcome(
    public val doc: SvgDocument,
    public val issues: List<SvgIssue>,
)
