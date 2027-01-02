package com.parsleyj.vektor.parser

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument

/**
 * The output of `VektorParser.parse(xml, ...)` — the parsed document plus every
 * issue raised during parsing.
 *
 * In non-strict mode (the default), [issues] may contain
 * [Severity.Error] entries; the document is the best-effort
 * partial parse. In strict mode, any [Severity.Error] aborts
 * parsing with `IllegalArgumentException` and no [ParseResult] is
 * returned.
 *
 * @property doc the parsed (possibly best-effort partial) document.
 * @property issues every issue raised during parsing, in order.
 */
public data class ParseResult(
    val doc: SvgDocument,
    val issues: List<SvgIssue>,
)
