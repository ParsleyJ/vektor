package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.SvgIssue

/**
 * The output of `parse(xml, ...)` — the parsed document plus every
 * issue raised during parsing.
 *
 * In non-strict mode (the default), [issues] may contain
 * [Severity.Error] entries; the document is the best-effort
 * partial parse. In strict mode, any [Severity.Error] aborts
 * parsing with `IllegalArgumentException` and no [ParseResult] is
 * returned.
 */
data class ParseResult(
    val doc: SvgDocument,
    val issues: List<SvgIssue>,
)
